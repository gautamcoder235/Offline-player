package com.coda.player.core.online.listentogether

import com.coda.player.core.model.ListenTogetherConnectionState
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.ListenTogetherWireMessage
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the encrypted Listen Together room session over [ListenTogetherTransport]:
 * - Room code / key / opaque topic lifecycle
 * - AES-GCM-256 wire encryption & decryption
 * - Guest RTT & clock-offset estimation via PING/PONG
 * - Host listener tracking, sequence numbering, and 5s playback heartbeats
 */
@Singleton
class ListenTogetherSessionManager(
    private val transport: ListenTogetherTransport,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() },
) {
    @Inject
    constructor(transport: ListenTogetherTransport) : this(
        transport = transport,
        ioDispatcher = Dispatchers.IO,
        timeProviderMs = { System.currentTimeMillis() },
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    val localPeerId: String = UUID.randomUUID().toString().replace("-", "").take(12)

    private val _uiState = MutableStateFlow(ListenTogetherUiState())
    val uiState: StateFlow<ListenTogetherUiState> = _uiState.asStateFlow()

    private val _incomingStateSyncs = MutableSharedFlow<ListenTogetherStatePayload>(extraBufferCapacity = 32)
    val incomingStateSyncs: SharedFlow<ListenTogetherStatePayload> = _incomingStateSyncs.asSharedFlow()

    private val _hostEndedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val hostEndedEvents: SharedFlow<Unit> = _hostEndedEvents.asSharedFlow()

    private val _guestJoinedEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val guestJoinedEvents: SharedFlow<String> = _guestJoinedEvents.asSharedFlow()

    private val seqCounter = AtomicLong(0L)
    private val activeListeners = ConcurrentHashMap<String, Long>()
    private var hasClockSample = false

    @Volatile
    private var currentKey: SecretKeySpec? = null

    @Volatile
    private var currentTopicBytes: ByteArray = ByteArray(0)

    @Volatile
    private var lastAppliedHostSeq: Long = 0L

    private var guestPingJob: Job? = null
    private var hostHeartbeatJob: Job? = null
    private var latestHostStateProvider: (() -> ListenTogetherStatePayload?)? = null

    init {
        observeTransportEvents()
        observeIncomingPayloads()
    }

    fun hostRoom(
        pin: String = "",
        customBrokerUrl: String? = null,
        roomCodeOverride: String? = null,
        stateProvider: (() -> ListenTogetherStatePayload?)? = null,
    ): String {
        leaveRoom()
        val roomCode = roomCodeOverride
            ?.let(ListenTogetherCrypto::normalizeRoomCode)
            ?.takeIf(ListenTogetherCrypto::isValidRoomCode)
            ?: ListenTogetherCrypto.generateRoomCode()
        val cleanPin = pin.trim()
        val topic = ListenTogetherCrypto.deriveTopicId(roomCode, cleanPin)
        val key = ListenTogetherCrypto.deriveAesKey(roomCode, cleanPin)

        currentKey = key
        currentTopicBytes = topic.toByteArray(StandardCharsets.UTF_8)
        seqCounter.set(0L)
        lastAppliedHostSeq = 0L
        activeListeners.clear()
        hasClockSample = false
        latestHostStateProvider = stateProvider

        _uiState.value = ListenTogetherUiState(
            role = ListenTogetherRole.HOST,
            connectionState = ListenTogetherConnectionState.CONNECTING,
            roomCode = roomCode,
            pin = cleanPin,
            listenerCount = 0,
            statusMessage = "Connecting to room…",
        )

        transport.connect(topic = topic, customBrokerUrl = customBrokerUrl)
        startHostHeartbeatLoop()
        return roomCode
    }

    fun joinRoom(
        rawRoomCode: String,
        pin: String = "",
        customBrokerUrl: String? = null,
    ): Boolean {
        val normalized = ListenTogetherCrypto.normalizeRoomCode(rawRoomCode)
        if (!ListenTogetherCrypto.isValidRoomCode(normalized)) {
            _uiState.value = _uiState.value.copy(
                connectionState = ListenTogetherConnectionState.ERROR,
                errorMessage = "Enter a valid room code (e.g. CODA-XXXX-XXXX)",
            )
            return false
        }

        leaveRoom()
        val cleanPin = pin.trim()
        val topic = ListenTogetherCrypto.deriveTopicId(normalized, cleanPin)
        val key = ListenTogetherCrypto.deriveAesKey(normalized, cleanPin)

        currentKey = key
        currentTopicBytes = topic.toByteArray(StandardCharsets.UTF_8)
        seqCounter.set(0L)
        lastAppliedHostSeq = 0L
        activeListeners.clear()
        hasClockSample = false
        latestHostStateProvider = null

        _uiState.value = ListenTogetherUiState(
            role = ListenTogetherRole.GUEST,
            connectionState = ListenTogetherConnectionState.CONNECTING,
            roomCode = normalized,
            pin = cleanPin,
            statusMessage = "Joining $normalized…",
        )

        transport.connect(topic = topic, customBrokerUrl = customBrokerUrl)
        startGuestPingLoop()
        return true
    }

    fun leaveRoom() {
        val cur = _uiState.value
        if (cur.isActive) {
            publishWireMessage(
                ListenTogetherWireMessage.Leave(
                    peerId = localPeerId,
                    isHost = cur.role == ListenTogetherRole.HOST,
                    sentAtMs = timeProviderMs(),
                ),
            )
        }
        guestPingJob?.cancel()
        guestPingJob = null
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = null
        latestHostStateProvider = null
        currentKey = null
        currentTopicBytes = ByteArray(0)
        activeListeners.clear()
        hasClockSample = false
        lastAppliedHostSeq = 0L
        transport.disconnect()
        _uiState.value = ListenTogetherUiState()
    }

    fun publishHostState(snapshot: ListenTogetherStatePayload): Boolean {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST) return false
        val stamped = snapshot.copy(
            seq = seqCounter.incrementAndGet(),
            hostId = localPeerId,
            sentAtEpochMs = timeProviderMs(),
        )
        return publishWireMessage(ListenTogetherWireMessage.StateSync(stamped))
    }

    fun setGuestSyncingTrack(syncing: Boolean) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.GUEST) return
        val nextState = when {
            syncing && cur.connectionState == ListenTogetherConnectionState.CONNECTED ->
                ListenTogetherConnectionState.SYNCING_TRACK
            !syncing && cur.connectionState == ListenTogetherConnectionState.SYNCING_TRACK ->
                ListenTogetherConnectionState.CONNECTED
            else -> cur.connectionState
        }
        if (nextState != cur.connectionState) {
            _uiState.value = cur.copy(
                connectionState = nextState,
                statusMessage = if (nextState == ListenTogetherConnectionState.SYNCING_TRACK) {
                    "Syncing track…"
                } else {
                    "Synced with host"
                },
            )
        }
    }

    fun updateGuestDriftMetrics(driftMs: Long, isNudging: Boolean) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.GUEST) return
        _uiState.value = cur.copy(
            lastDriftMs = driftMs,
            isSpeedNudging = isNudging,
        )
    }

    fun hasClockSynchronized(): Boolean = hasClockSample

    private fun observeTransportEvents() {
        scope.launch {
            transport.connectionState.collectLatest { event ->
                val cur = _uiState.value
                if (!cur.isActive) return@collectLatest
                when (event) {
                    is TransportConnectionEvent.Connecting -> {
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.CONNECTING,
                            activeBrokerUrl = event.brokerUrl,
                            statusMessage = "Connecting…",
                            errorMessage = null,
                        )
                    }
                    is TransportConnectionEvent.Connected -> {
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.CONNECTED,
                            activeBrokerUrl = event.brokerUrl,
                            statusMessage = if (cur.role == ListenTogetherRole.HOST) {
                                "Room live"
                            } else {
                                "Connected • Waiting for host"
                            },
                            errorMessage = null,
                        )
                        if (cur.role == ListenTogetherRole.GUEST) {
                            sendJoinAndPing()
                        } else if (cur.role == ListenTogetherRole.HOST) {
                            latestHostStateProvider?.invoke()?.let(::publishHostState)
                        }
                    }
                    is TransportConnectionEvent.Reconnecting -> {
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.RECONNECTING,
                            activeBrokerUrl = event.brokerUrl,
                            statusMessage = "Reconnecting…",
                        )
                    }
                    is TransportConnectionEvent.Error -> {
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.ERROR,
                            errorMessage = event.message,
                            statusMessage = event.message,
                        )
                    }
                    TransportConnectionEvent.Disconnected -> {
                        if (cur.isActive) {
                            _uiState.value = cur.copy(
                                connectionState = ListenTogetherConnectionState.DISCONNECTED,
                                statusMessage = "Disconnected",
                            )
                        }
                    }
                }
            }
        }
    }

    private fun observeIncomingPayloads() {
        scope.launch {
            transport.incomingPayloads.collect { encrypted ->
                val key = currentKey ?: return@collect
                val aad = currentTopicBytes
                if (aad.isEmpty()) return@collect
                val plaintext = runCatching {
                    ListenTogetherCrypto.decrypt(key = key, payload = encrypted, aad = aad)
                }.getOrNull() ?: return@collect

                val msg = runCatching {
                    json.decodeFromString<ListenTogetherWireMessage>(
                        String(plaintext, StandardCharsets.UTF_8),
                    )
                }.getOrNull() ?: return@collect

                handleWireMessage(msg)
            }
        }
    }

    private fun handleWireMessage(msg: ListenTogetherWireMessage) {
        val cur = _uiState.value
        if (!cur.isActive) return
        val nowMs = timeProviderMs()

        when (msg) {
            is ListenTogetherWireMessage.StateSync -> {
                if (cur.role != ListenTogetherRole.GUEST) return
                val payload = msg.payload
                if (payload.hostId == localPeerId) return
                if (payload.seq <= lastAppliedHostSeq) return
                lastAppliedHostSeq = payload.seq
                if (cur.connectionState == ListenTogetherConnectionState.CONNECTING ||
                    cur.connectionState == ListenTogetherConnectionState.RECONNECTING
                ) {
                    _uiState.value = _uiState.value.copy(
                        connectionState = ListenTogetherConnectionState.CONNECTED,
                        statusMessage = "Synced with host",
                    )
                }
                _incomingStateSyncs.tryEmit(payload)
            }
            is ListenTogetherWireMessage.Ping -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                val wasNew = !activeListeners.containsKey(msg.peerId)
                activeListeners[msg.peerId] = nowMs
                pruneAndPublishListenerCount(nowMs)
                if (wasNew) {
                    _guestJoinedEvents.tryEmit(msg.peerId)
                }
                val hostSentAt = timeProviderMs()
                publishWireMessage(
                    ListenTogetherWireMessage.Pong(
                        peerId = msg.peerId,
                        pingId = msg.pingId,
                        clientSentAtMs = msg.clientSentAtMs,
                        hostReceivedAtMs = nowMs,
                        hostSentAtMs = hostSentAt,
                    ),
                )
            }
            is ListenTogetherWireMessage.Pong -> {
                if (cur.role != ListenTogetherRole.GUEST || msg.peerId != localPeerId) return
                val sample = ListenTogetherSyncMath.computeRttAndOffset(
                    clientSentAtMs = msg.clientSentAtMs,
                    hostReceivedAtMs = msg.hostReceivedAtMs,
                    hostSentAtMs = msg.hostSentAtMs,
                    clientReceivedAtMs = nowMs,
                )
                val smoothed = ListenTogetherSyncMath.smoothClockEstimate(
                    previousRttMs = cur.rttMs,
                    previousOffsetMs = cur.clockOffsetMs,
                    hasPreviousSample = hasClockSample,
                    sample = sample,
                )
                hasClockSample = true
                _uiState.value = _uiState.value.copy(
                    rttMs = smoothed.rttMs,
                    clockOffsetMs = smoothed.clockOffsetMs,
                )
            }
            is ListenTogetherWireMessage.Join -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                activeListeners[msg.peerId] = nowMs
                pruneAndPublishListenerCount(nowMs)
                _guestJoinedEvents.tryEmit(msg.peerId)
                latestHostStateProvider?.invoke()?.let(::publishHostState)
            }
            is ListenTogetherWireMessage.Leave -> {
                if (msg.peerId == localPeerId) return
                if (cur.role == ListenTogetherRole.HOST && !msg.isHost) {
                    activeListeners.remove(msg.peerId)
                    pruneAndPublishListenerCount(nowMs)
                } else if (cur.role == ListenTogetherRole.GUEST && msg.isHost) {
                    _hostEndedEvents.tryEmit(Unit)
                    leaveRoom()
                }
            }
        }
    }

    private fun pruneAndPublishListenerCount(nowMs: Long) {
        activeListeners.entries.removeIf { (_, seenAt) -> nowMs - seenAt > LISTENER_STALE_TIMEOUT_MS }
        val count = activeListeners.size
        if (_uiState.value.listenerCount != count) {
            _uiState.value = _uiState.value.copy(listenerCount = count)
        }
    }

    private fun startHostHeartbeatLoop() {
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = scope.launch {
            while (isActive && _uiState.value.role == ListenTogetherRole.HOST) {
                delay(HOST_HEARTBEAT_INTERVAL_MS)
                val cur = _uiState.value
                if (cur.role != ListenTogetherRole.HOST) break
                pruneAndPublishListenerCount(timeProviderMs())
                if (cur.connectionState == ListenTogetherConnectionState.CONNECTED) {
                    val state = latestHostStateProvider?.invoke()
                    if (state != null && state.isPlaying) {
                        publishHostState(state)
                    }
                }
            }
        }
    }

    private fun startGuestPingLoop() {
        guestPingJob?.cancel()
        guestPingJob = scope.launch {
            while (isActive && _uiState.value.role == ListenTogetherRole.GUEST) {
                delay(GUEST_PING_INTERVAL_MS)
                val cur = _uiState.value
                if (cur.role != ListenTogetherRole.GUEST) break
                if (cur.connectionState == ListenTogetherConnectionState.CONNECTED ||
                    cur.connectionState == ListenTogetherConnectionState.SYNCING_TRACK
                ) {
                    sendPing()
                }
            }
        }
    }

    private fun sendJoinAndPing() {
        val now = timeProviderMs()
        publishWireMessage(ListenTogetherWireMessage.Join(peerId = localPeerId, sentAtMs = now))
        sendPing()
    }

    private fun sendPing() {
        publishWireMessage(
            ListenTogetherWireMessage.Ping(
                peerId = localPeerId,
                pingId = UUID.randomUUID().toString().take(8),
                clientSentAtMs = timeProviderMs(),
            ),
        )
    }

    private fun publishWireMessage(msg: ListenTogetherWireMessage): Boolean {
        val key = currentKey ?: return false
        val aad = currentTopicBytes
        if (aad.isEmpty()) return false
        val raw = json.encodeToString(msg).toByteArray(StandardCharsets.UTF_8)
        val encrypted = ListenTogetherCrypto.encrypt(key = key, plaintext = raw, aad = aad)
        return transport.publish(encrypted)
    }

    companion object {
        const val HOST_HEARTBEAT_INTERVAL_MS = 5_000L
        const val GUEST_PING_INTERVAL_MS = 4_000L
        const val LISTENER_STALE_TIMEOUT_MS = 25_000L
    }
}
