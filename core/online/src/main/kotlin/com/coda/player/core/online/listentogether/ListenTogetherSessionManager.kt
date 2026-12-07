package com.coda.player.core.online.listentogether

import com.coda.player.core.model.ListenTogetherCommandAction
import com.coda.player.core.model.ListenTogetherConnectionState
import com.coda.player.core.model.ListenTogetherPeerInfo
import com.coda.player.core.model.ListenTogetherReactionItem
import com.coda.player.core.model.ListenTogetherReactionKind
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.ListenTogetherTrackWarning
import com.coda.player.core.model.ListenTogetherUiState
import com.coda.player.core.model.ListenTogetherWireMessage
import com.coda.player.core.model.PassAuxRequest
import com.coda.player.core.model.SyncedQueueItem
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
 * - Host-as-authority relay: guest controls toggle, room lock, peer list, kick/block,
 *   Pass-the-Aux host handoff, majority Vote-to-Skip, reactions/quick chat, and 45s host reconnect grace window.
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

    private val _uiState = MutableStateFlow(ListenTogetherUiState(peerId = localPeerId))
    val uiState: StateFlow<ListenTogetherUiState> = _uiState.asStateFlow()

    private val _incomingStateSyncs = MutableSharedFlow<ListenTogetherStatePayload>(extraBufferCapacity = 32)
    val incomingStateSyncs: SharedFlow<ListenTogetherStatePayload> = _incomingStateSyncs.asSharedFlow()

    private val _incomingControlCommands =
        MutableSharedFlow<ListenTogetherWireMessage.ControlCommand>(extraBufferCapacity = 32)
    val incomingControlCommands: SharedFlow<ListenTogetherWireMessage.ControlCommand> =
        _incomingControlCommands.asSharedFlow()

    private val _skipVoteThresholdEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val skipVoteThresholdEvents: SharedFlow<Unit> = _skipVoteThresholdEvents.asSharedFlow()

    private val _hostTransferEvents = MutableSharedFlow<ListenTogetherRole>(extraBufferCapacity = 4)
    val hostTransferEvents: SharedFlow<ListenTogetherRole> = _hostTransferEvents.asSharedFlow()

    private val _reactionEvents = MutableSharedFlow<ListenTogetherReactionItem>(extraBufferCapacity = 32)
    val reactionEvents: SharedFlow<ListenTogetherReactionItem> = _reactionEvents.asSharedFlow()

    private val _trackUnavailableEvents =
        MutableSharedFlow<ListenTogetherWireMessage.TrackUnavailable>(extraBufferCapacity = 16)
    val trackUnavailableEvents: SharedFlow<ListenTogetherWireMessage.TrackUnavailable> =
        _trackUnavailableEvents.asSharedFlow()

    private val _hostEndedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val hostEndedEvents: SharedFlow<Unit> = _hostEndedEvents.asSharedFlow()

    private val _kickedEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val kickedEvents: SharedFlow<String> = _kickedEvents.asSharedFlow()

    private val _guestJoinedEvents = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val guestJoinedEvents: SharedFlow<String> = _guestJoinedEvents.asSharedFlow()

    private val seqCounter = AtomicLong(0L)
    private val activeListeners = ConcurrentHashMap<String, ListenTogetherPeerInfo>()
    private val kickedPeers = ConcurrentHashMap.newKeySet<String>()
    private val currentSkipVotes = ConcurrentHashMap.newKeySet<String>()
    private val seenReactionIds = LinkedHashSet<String>()

    private var hasClockSample = false
    private var bestHealthyRttMs: Long = Long.MAX_VALUE
    private var lastHostActivityAtMs: Long = 0L
    private var hasInitialPeerSnapshot = false
    private var wasDisconnectedOrReconnecting = false
    private var lastChatTrackSig: String = ""

    @Volatile
    private var customDisplayName: String = ""

    @Volatile
    private var currentKey: SecretKeySpec? = null

    @Volatile
    private var currentTopicBytes: ByteArray = ByteArray(0)

    @Volatile
    private var lastAppliedHostSeq: Long = 0L

    @Volatile
    private var lastSyncedTrackSignature: String = ""

    private var guestPingJob: Job? = null
    private var hostHeartbeatJob: Job? = null
    private var hostStateProvider: (() -> ListenTogetherStatePayload?)? = null

    init {
        observeTransportEvents()
        observeIncomingPayloads()
    }

    fun registerHostStateProvider(provider: (() -> ListenTogetherStatePayload?)?) {
        hostStateProvider = provider
    }

    fun setDisplayName(rawName: String) {
        val clean = rawName.trim().take(24)
        customDisplayName = clean
        val cur = _uiState.value
        _uiState.value = cur.copy(displayName = clean)
        if (cur.role == ListenTogetherRole.GUEST) {
            publishWireMessage(
                ListenTogetherWireMessage.Join(
                    peerId = localPeerId,
                    displayName = effectiveDisplayName(),
                    sentAtMs = timeProviderMs(),
                ),
            )
        } else if (cur.role == ListenTogetherRole.HOST) {
            hostStateProvider?.invoke()?.let(::publishHostState)
        }
    }

    fun effectiveDisplayName(): String {
        val clean = customDisplayName.trim()
        if (clean.isNotEmpty()) return clean
        return if (_uiState.value.role == ListenTogetherRole.HOST) {
            "Host"
        } else {
            "Listener ${localPeerId.take(4).uppercase()}"
        }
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
        lastSyncedTrackSignature = ""
        activeListeners.clear()
        kickedPeers.clear()
        currentSkipVotes.clear()
        synchronized(seenReactionIds) { seenReactionIds.clear() }
        hasClockSample = false
        if (stateProvider != null) {
            hostStateProvider = stateProvider
        }

        _uiState.value = ListenTogetherUiState(
            peerId = localPeerId,
            hostId = localPeerId,
            displayName = customDisplayName,
            role = ListenTogetherRole.HOST,
            connectionState = ListenTogetherConnectionState.CONNECTING,
            roomCode = roomCode,
            pin = cleanPin,
            listenerCount = 0,
            peers = listOf(hostSelfPeerInfo()),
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
        lastSyncedTrackSignature = ""
        activeListeners.clear()
        kickedPeers.clear()
        currentSkipVotes.clear()
        synchronized(seenReactionIds) { seenReactionIds.clear() }
        hasClockSample = false
        lastHostActivityAtMs = timeProviderMs()

        _uiState.value = ListenTogetherUiState(
            peerId = localPeerId,
            displayName = customDisplayName,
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
        clearSessionInternals(preserveDisplayName = true)
        transport.disconnect()
        _uiState.value = ListenTogetherUiState(
            peerId = localPeerId,
            displayName = customDisplayName,
        )
    }

    fun reconnectTransport() {
        if (_uiState.value.isActive) {
            transport.reconnectNow()
        }
    }

    fun setAllowGuestControl(allow: Boolean) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST || cur.allowGuestControl == allow) return
        _uiState.value = cur.copy(allowGuestControl = allow)
        hostStateProvider?.invoke()?.let(::publishHostState)
    }

    fun setRoomLocked(locked: Boolean) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST || cur.isRoomLocked == locked) return
        _uiState.value = cur.copy(isRoomLocked = locked)
        hostStateProvider?.invoke()?.let(::publishHostState)
    }

    fun kickPeer(targetPeerId: String) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST || targetPeerId == localPeerId) return
        val targetPeer = activeListeners[targetPeerId] ?: return
        kickedPeers.add(targetPeerId)
        activeListeners.remove(targetPeerId)
        currentSkipVotes.remove(targetPeerId)
        val updatedAux = cur.pendingAuxRequests.filterNot { it.peerId == targetPeerId }
        publishWireMessage(
            ListenTogetherWireMessage.KickPeer(
                hostId = localPeerId,
                targetPeerId = targetPeerId,
                reason = "Removed from room by host",
                sentAtMs = timeProviderMs(),
            ),
        )
        _uiState.value = _uiState.value.copy(
            kickedPeerIds = kickedPeers.toSet(),
            pendingAuxRequests = updatedAux,
        )
        recordSystemChatEvent(
            text = "${targetPeer.displayName.ifBlank { "Listener" }} removed",
            kind = ListenTogetherReactionKind.SYSTEM_LEAVE,
            broadcast = true,
        )
        refreshHostRosterAndVotes(timeProviderMs())
        hostStateProvider?.invoke()?.let(::publishHostState)
    }

    fun requestPassAux(): Boolean {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.GUEST) return false
        _uiState.value = cur.copy(hasRequestedAux = true)
        return publishWireMessage(
            ListenTogetherWireMessage.PassAuxRequestMessage(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
                sentAtMs = timeProviderMs(),
            ),
        )
    }

    fun approvePassAux(targetPeerId: String): Boolean = passHostToPeer(targetPeerId)

    fun declinePassAux(targetPeerId: String) {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST) return
        _uiState.value = cur.copy(
            pendingAuxRequests = cur.pendingAuxRequests.filterNot { it.peerId == targetPeerId },
        )
    }

    fun passHostToPeer(targetPeerId: String): Boolean {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST || targetPeerId == localPeerId) return false
        val targetPeer = activeListeners[targetPeerId] ?: return false
        val nowMs = timeProviderMs()
        publishWireMessage(
            ListenTogetherWireMessage.HostTransfer(
                previousHostId = localPeerId,
                newHostId = targetPeerId,
                newHostName = targetPeer.displayName,
                sentAtMs = nowMs,
            ),
        )
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = null
        currentSkipVotes.clear()
        lastAppliedHostSeq = 0L
        lastHostActivityAtMs = nowMs
        hasClockSample = false
        bestHealthyRttMs = Long.MAX_VALUE
        val updatedPeers = cur.peers.map { peer ->
            peer.copy(isHost = peer.peerId == targetPeerId)
        }
        _uiState.value = cur.copy(
            role = ListenTogetherRole.GUEST,
            hostId = targetPeerId,
            peers = updatedPeers,
            pendingAuxRequests = emptyList(),
            skipVotes = emptySet(),
            hasVotedSkip = false,
            hasRequestedAux = false,
            isHostReconnecting = false,
            statusMessage = "Passed Aux to ${targetPeer.displayName.ifBlank { "Host" }}",
        )
        startGuestPingLoop()
        _hostTransferEvents.tryEmit(ListenTogetherRole.GUEST)
        return true
    }

    fun voteSkip(): Boolean {
        val cur = _uiState.value
        if (!cur.isActive) return false
        val nextVoting = !cur.hasVotedSkip
        if (cur.role == ListenTogetherRole.HOST) {
            if (nextVoting) {
                currentSkipVotes.add(localPeerId)
            } else {
                currentSkipVotes.remove(localPeerId)
            }
            refreshHostRosterAndVotes(timeProviderMs())
            val updated = _uiState.value
            val reached = updated.skipVotes.size >= updated.requiredSkipVotes.coerceAtLeast(1)
            if (nextVoting && !reached) {
                recordSystemChatEvent(
                    text = "⏭ ${effectiveDisplayName()} voted to skip (${updated.skipVotes.size}/${updated.requiredSkipVotes})",
                    kind = ListenTogetherReactionKind.SYSTEM_SKIP,
                    broadcast = true,
                )
            }
            checkSkipThresholdAndNotify()
            hostStateProvider?.invoke()?.let(::publishHostState)
            return true
        }
        _uiState.value = cur.copy(hasVotedSkip = nextVoting)
        return publishWireMessage(
            ListenTogetherWireMessage.VoteSkip(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
                isVoting = nextVoting,
                sentAtMs = timeProviderMs(),
            ),
        )
    }

    fun clearSkipVotes() {
        currentSkipVotes.clear()
        val cur = _uiState.value
        if (cur.skipVotes.isNotEmpty() || cur.hasVotedSkip) {
            _uiState.value = cur.copy(skipVotes = emptySet(), hasVotedSkip = false)
        }
    }

    fun sendControlCommand(
        action: ListenTogetherCommandAction,
        positionMs: Long? = null,
        speed: Float? = null,
        queueItem: SyncedQueueItem? = null,
        contextQueue: List<SyncedQueueItem> = emptyList(),
    ): Boolean {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.GUEST) return false
        if (action != ListenTogetherCommandAction.ADD_TO_QUEUE && !cur.allowGuestControl) {
            return false
        }
        return publishWireMessage(
            ListenTogetherWireMessage.ControlCommand(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
                action = action,
                positionMs = positionMs,
                speed = speed,
                queueItem = queueItem,
                contextQueue = contextQueue,
                sentAtMs = timeProviderMs(),
            ),
        )
    }

    fun sendReaction(
        emoji: String,
        message: String = "",
        trackPositionMs: Long = 0L,
    ): Boolean {
        val cur = _uiState.value
        if (!cur.isActive) return false
        val cleanEmoji = emoji.trim().ifBlank { "🎵" }.take(8)
        val cleanMsg = message.trim().take(120)
        val item = ListenTogetherReactionItem(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            peerId = localPeerId,
            displayName = effectiveDisplayName(),
            emoji = cleanEmoji,
            message = cleanMsg,
            trackPositionMs = trackPositionMs.coerceAtLeast(0L),
            sentAtMs = timeProviderMs(),
        )
        recordIncomingReaction(item)
        return publishWireMessage(
            ListenTogetherWireMessage.Reaction(
                id = item.id,
                peerId = item.peerId,
                displayName = item.displayName,
                emoji = item.emoji,
                message = item.message,
                trackPositionMs = item.trackPositionMs,
                sentAtMs = item.sentAtMs,
            ),
        )
    }

    fun reportTrackUnavailable(
        trackTitle: String,
        reason: String,
    ): Boolean {
        val cur = _uiState.value
        if (!cur.isActive) return false
        val nowMs = timeProviderMs()
        _uiState.value = cur.copy(
            statusMessage = reason,
            trackWarning = ListenTogetherTrackWarning(
                trackTitle = trackTitle,
                message = reason,
                listenerName = effectiveDisplayName(),
                reportedAtMs = nowMs,
            ),
        )
        return publishWireMessage(
            ListenTogetherWireMessage.TrackUnavailable(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
                trackTitle = trackTitle,
                reason = reason,
                sentAtMs = nowMs,
            ),
        )
    }

    fun setTrackWarning(
        trackTitle: String,
        message: String,
        listenerName: String = "",
    ) {
        if (!_uiState.value.isActive) return
        _uiState.value = _uiState.value.copy(
            trackWarning = ListenTogetherTrackWarning(
                trackTitle = trackTitle,
                message = message,
                listenerName = listenerName,
                reportedAtMs = timeProviderMs(),
            ),
        )
    }

    fun clearTrackWarning() {
        if (_uiState.value.trackWarning != null) {
            _uiState.value = _uiState.value.copy(trackWarning = null)
        }
    }

    fun publishHostState(snapshot: ListenTogetherStatePayload): Boolean {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST) return false
        val trackSig = "${snapshot.track?.title.orEmpty()}|${snapshot.track?.artist.orEmpty()}|${snapshot.track?.onlineId.orEmpty()}"
        if (trackSig != lastSyncedTrackSignature) {
            lastSyncedTrackSignature = trackSig
            currentSkipVotes.clear()
            if (snapshot.track != null && trackSig != lastChatTrackSig) {
                lastChatTrackSig = trackSig
                recordSystemChatEvent(
                    text = "♪ ${snapshot.track?.title.orEmpty()} — ${snapshot.track?.artist.orEmpty()}",
                    kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                )
            }
        }
        val nowMs = timeProviderMs()
        refreshHostRosterAndVotes(nowMs)
        val latestUi = _uiState.value
        val stamped = snapshot.copy(
            seq = seqCounter.incrementAndGet(),
            hostId = localPeerId,
            hostName = effectiveDisplayName(),
            sentAtEpochMs = nowMs,
            allowGuestControl = latestUi.allowGuestControl,
            isRoomLocked = latestUi.isRoomLocked,
            peers = latestUi.peers,
            skipVotes = latestUi.skipVotes.toList(),
            kickedPeerIds = latestUi.kickedPeerIds.toList(),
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
                        lastHostActivityAtMs = timeProviderMs()
                        val recovered = wasDisconnectedOrReconnecting
                        wasDisconnectedOrReconnecting = false
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.CONNECTED,
                            activeBrokerUrl = event.brokerUrl,
                            isHostReconnecting = false,
                            statusMessage = if (cur.role == ListenTogetherRole.HOST) {
                                "Room live"
                            } else {
                                "Connected • Waiting for host"
                            },
                            errorMessage = null,
                        )
                        if (recovered) {
                            recordSystemChatEvent(
                                text = "Reconnected",
                                kind = ListenTogetherReactionKind.SYSTEM_JOIN,
                            )
                        }
                        if (cur.role == ListenTogetherRole.GUEST) {
                            sendJoinAndPing()
                        } else if (cur.role == ListenTogetherRole.HOST) {
                            hostStateProvider?.invoke()?.let(::publishHostState)
                        }
                    }
                    is TransportConnectionEvent.Reconnecting -> {
                        if (!wasDisconnectedOrReconnecting) {
                            wasDisconnectedOrReconnecting = true
                            recordSystemChatEvent(
                                text = "Disconnected • Reconnecting…",
                                kind = ListenTogetherReactionKind.SYSTEM_DISCONNECT,
                            )
                        }
                        _uiState.value = cur.copy(
                            connectionState = ListenTogetherConnectionState.RECONNECTING,
                            activeBrokerUrl = event.brokerUrl,
                            statusMessage = if (cur.role == ListenTogetherRole.HOST) {
                                "Reconnecting (grace period)…"
                            } else {
                                "Reconnecting…"
                            },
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
                            if (!wasDisconnectedOrReconnecting) {
                                wasDisconnectedOrReconnecting = true
                                recordSystemChatEvent(
                                    text = "Disconnected",
                                    kind = ListenTogetherReactionKind.SYSTEM_DISCONNECT,
                                )
                            }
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

    internal fun handleWireMessage(msg: ListenTogetherWireMessage) {
        val cur = _uiState.value
        if (!cur.isActive) return
        val nowMs = timeProviderMs()

        when (msg) {
            is ListenTogetherWireMessage.StateSync -> {
                if (cur.role != ListenTogetherRole.GUEST) return
                val payload = msg.payload
                if (payload.hostId == localPeerId) return
                if (localPeerId in payload.kickedPeerIds) {
                    handleLocalKicked("Removed from room by host")
                    return
                }
                if (payload.seq <= lastAppliedHostSeq) return
                lastAppliedHostSeq = payload.seq
                lastHostActivityAtMs = nowMs
                val wasHostDisconnected = cur.isHostReconnecting
                val prevPeers = cur.peers
                val totalActive = payload.peers.size.coerceAtLeast(1)
                val requiredVotes = (totalActive / 2) + 1
                val voteSet = payload.skipVotes.toSet()
                val nextStatus = when {
                    cur.connectionState == ListenTogetherConnectionState.CONNECTING ||
                        cur.connectionState == ListenTogetherConnectionState.RECONNECTING ||
                        cur.isHostReconnecting -> "Synced with host"
                    else -> cur.statusMessage
                }
                _uiState.value = _uiState.value.copy(
                    hostId = payload.hostId,
                    connectionState = if (
                        cur.connectionState == ListenTogetherConnectionState.CONNECTING ||
                        cur.connectionState == ListenTogetherConnectionState.RECONNECTING
                    ) {
                        ListenTogetherConnectionState.CONNECTED
                    } else {
                        cur.connectionState
                    },
                    isHostReconnecting = false,
                    allowGuestControl = payload.allowGuestControl,
                    isRoomLocked = payload.isRoomLocked,
                    peers = payload.peers,
                    listenerCount = (payload.peers.count { !it.isHost }).coerceAtLeast(0),
                    kickedPeerIds = payload.kickedPeerIds.toSet(),
                    skipVotes = voteSet,
                    hasVotedSkip = localPeerId in voteSet,
                    requiredSkipVotes = requiredVotes,
                    statusMessage = nextStatus,
                )
                if (wasHostDisconnected) {
                    recordSystemChatEvent(
                        text = "Host reconnected",
                        kind = ListenTogetherReactionKind.SYSTEM_JOIN,
                    )
                }
                if (!hasInitialPeerSnapshot) {
                    hasInitialPeerSnapshot = true
                } else {
                    val prevIds = prevPeers.mapTo(HashSet()) { it.peerId }
                    val newIds = payload.peers.mapTo(HashSet()) { it.peerId }
                    payload.peers.filter { it.peerId !in prevIds && it.peerId != localPeerId }.forEach { added ->
                        recordSystemChatEvent(
                            text = "${added.displayName.ifBlank { "Listener" }} joined",
                            kind = ListenTogetherReactionKind.SYSTEM_JOIN,
                        )
                    }
                    prevPeers.filter { it.peerId !in newIds && it.peerId != localPeerId }.forEach { removed ->
                        recordSystemChatEvent(
                            text = "${removed.displayName.ifBlank { "Listener" }} left",
                            kind = ListenTogetherReactionKind.SYSTEM_LEAVE,
                        )
                    }
                }
                val trackSig = "${payload.track?.title.orEmpty()}|${payload.track?.artist.orEmpty()}|${payload.track?.onlineId.orEmpty()}"
                if (payload.track != null && trackSig != lastChatTrackSig) {
                    lastChatTrackSig = trackSig
                    recordSystemChatEvent(
                        text = "♪ ${payload.track?.title.orEmpty()} — ${payload.track?.artist.orEmpty()}",
                        kind = ListenTogetherReactionKind.SYSTEM_TRACK,
                    )
                }
                _incomingStateSyncs.tryEmit(payload)
            }
            is ListenTogetherWireMessage.Ping -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) return
                if (cur.isRoomLocked && !activeListeners.containsKey(msg.peerId)) return
                val wasNew = !activeListeners.containsKey(msg.peerId)
                val existing = activeListeners[msg.peerId]
                val cleanName = msg.displayName.trim().ifBlank {
                    existing?.displayName?.ifBlank { "Listener ${msg.peerId.take(4).uppercase()}" }
                        ?: "Listener ${msg.peerId.take(4).uppercase()}"
                }
                activeListeners[msg.peerId] = ListenTogetherPeerInfo(
                    peerId = msg.peerId,
                    displayName = cleanName,
                    isHost = false,
                    lastSeenAtMs = nowMs,
                    rttMs = existing?.rttMs,
                )
                refreshHostRosterAndVotes(nowMs)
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
                lastHostActivityAtMs = nowMs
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
                    bestHealthyRttMs = bestHealthyRttMs,
                )
                hasClockSample = true
                if (sample.rttMs < bestHealthyRttMs) {
                    bestHealthyRttMs = sample.rttMs
                }
                _uiState.value = _uiState.value.copy(
                    rttMs = smoothed.rttMs,
                    clockOffsetMs = smoothed.clockOffsetMs,
                    isHostReconnecting = false,
                )
            }
            is ListenTogetherWireMessage.Join -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) {
                    publishWireMessage(
                        ListenTogetherWireMessage.KickPeer(
                            hostId = localPeerId,
                            targetPeerId = msg.peerId,
                            reason = "You were removed from this room by the host",
                            sentAtMs = nowMs,
                        ),
                    )
                    return
                }
                if (cur.isRoomLocked && !activeListeners.containsKey(msg.peerId)) {
                    publishWireMessage(
                        ListenTogetherWireMessage.KickPeer(
                            hostId = localPeerId,
                            targetPeerId = msg.peerId,
                            reason = "This room is locked by the host",
                            sentAtMs = nowMs,
                        ),
                    )
                    return
                }
                val peerName = msg.displayName.trim().ifBlank { "Listener ${msg.peerId.take(4).uppercase()}" }
                val isNewJoin = !activeListeners.containsKey(msg.peerId)
                activeListeners[msg.peerId] = ListenTogetherPeerInfo(
                    peerId = msg.peerId,
                    displayName = peerName,
                    isHost = false,
                    lastSeenAtMs = nowMs,
                )
                if (isNewJoin) {
                    recordSystemChatEvent("$peerName joined", ListenTogetherReactionKind.SYSTEM_JOIN)
                }
                refreshHostRosterAndVotes(nowMs)
                _guestJoinedEvents.tryEmit(msg.peerId)
                hostStateProvider?.invoke()?.let(::publishHostState)
            }
            is ListenTogetherWireMessage.Leave -> {
                if (msg.peerId == localPeerId) return
                if (cur.role == ListenTogetherRole.HOST && !msg.isHost) {
                    val leftPeer = activeListeners.remove(msg.peerId)
                    currentSkipVotes.remove(msg.peerId)
                    _uiState.value = _uiState.value.copy(
                        pendingAuxRequests = _uiState.value.pendingAuxRequests.filterNot { it.peerId == msg.peerId },
                    )
                    if (leftPeer != null) {
                        recordSystemChatEvent(
                            text = "${leftPeer.displayName.ifBlank { "Listener" }} left",
                            kind = ListenTogetherReactionKind.SYSTEM_LEAVE,
                        )
                    }
                    refreshHostRosterAndVotes(nowMs)
                    hostStateProvider?.invoke()?.let(::publishHostState)
                } else if (cur.role == ListenTogetherRole.GUEST && msg.isHost) {
                    recordSystemChatEvent("Host ended session", ListenTogetherReactionKind.SYSTEM_DISCONNECT)
                    _hostEndedEvents.tryEmit(Unit)
                    leaveRoom()
                }
            }
            is ListenTogetherWireMessage.ControlCommand -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) return
                if (cur.isRoomLocked && !activeListeners.containsKey(msg.peerId)) return
                if (msg.action != ListenTogetherCommandAction.ADD_TO_QUEUE && !cur.allowGuestControl) {
                    return
                }
                _incomingControlCommands.tryEmit(msg)
            }
            is ListenTogetherWireMessage.VoteSkip -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) return
                if (msg.isVoting) {
                    currentSkipVotes.add(msg.peerId)
                } else {
                    currentSkipVotes.remove(msg.peerId)
                }
                refreshHostRosterAndVotes(nowMs)
                val updated = _uiState.value
                val reached = updated.skipVotes.size >= updated.requiredSkipVotes.coerceAtLeast(1)
                if (msg.isVoting && !reached) {
                    val voterName = msg.displayName.ifBlank {
                        activeListeners[msg.peerId]?.displayName ?: "Listener"
                    }
                    recordSystemChatEvent(
                        text = "⏭ $voterName voted to skip (${updated.skipVotes.size}/${updated.requiredSkipVotes})",
                        kind = ListenTogetherReactionKind.SYSTEM_SKIP,
                        broadcast = true,
                    )
                }
                checkSkipThresholdAndNotify()
                hostStateProvider?.invoke()?.let(::publishHostState)
            }
            is ListenTogetherWireMessage.PassAuxRequestMessage -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) return
                val reqName = msg.displayName.trim().ifBlank {
                    activeListeners[msg.peerId]?.displayName ?: "Listener ${msg.peerId.take(4).uppercase()}"
                }
                val existing = cur.pendingAuxRequests.filterNot { it.peerId == msg.peerId }
                _uiState.value = cur.copy(
                    pendingAuxRequests = existing + PassAuxRequest(
                        peerId = msg.peerId,
                        displayName = reqName,
                        requestedAtMs = msg.sentAtMs.takeIf { it > 0L } ?: nowMs,
                    ),
                )
            }
            is ListenTogetherWireMessage.HostTransfer -> {
                if (cur.role != ListenTogetherRole.GUEST) return
                lastAppliedHostSeq = 0L
                lastHostActivityAtMs = nowMs
                currentSkipVotes.clear()
                if (msg.newHostId == localPeerId) {
                    guestPingJob?.cancel()
                    guestPingJob = null
                    activeListeners.clear()
                    cur.peers
                        .filter { it.peerId != localPeerId }
                        .forEach { p ->
                            activeListeners[p.peerId] = p.copy(isHost = false, lastSeenAtMs = nowMs)
                        }
                    _uiState.value = cur.copy(
                        role = ListenTogetherRole.HOST,
                        hostId = localPeerId,
                        hasRequestedAux = false,
                        hasVotedSkip = false,
                        skipVotes = emptySet(),
                        isHostReconnecting = false,
                        statusMessage = "You are now the Host",
                    )
                    refreshHostRosterAndVotes(nowMs)
                    startHostHeartbeatLoop()
                    hostStateProvider?.invoke()?.let(::publishHostState)
                    _hostTransferEvents.tryEmit(ListenTogetherRole.HOST)
                } else {
                    val updatedPeers = cur.peers.map { peer ->
                        peer.copy(isHost = peer.peerId == msg.newHostId)
                    }
                    _uiState.value = cur.copy(
                        hostId = msg.newHostId,
                        peers = updatedPeers,
                        hasRequestedAux = false,
                        hasVotedSkip = false,
                        skipVotes = emptySet(),
                        isHostReconnecting = false,
                        statusMessage = "${msg.newHostName.ifBlank { "New Host" }} took over",
                    )
                }
            }
            is ListenTogetherWireMessage.KickPeer -> {
                if (cur.role == ListenTogetherRole.GUEST && msg.targetPeerId == localPeerId) {
                    handleLocalKicked(msg.reason)
                }
            }
            is ListenTogetherWireMessage.Reaction -> {
                if (msg.peerId in kickedPeers) return
                val item = ListenTogetherReactionItem(
                    id = msg.id,
                    peerId = msg.peerId,
                    displayName = msg.displayName.ifBlank {
                        if (msg.peerId == cur.hostId) "Host" else "Listener"
                    },
                    emoji = msg.emoji,
                    message = msg.message,
                    trackPositionMs = msg.trackPositionMs,
                    sentAtMs = msg.sentAtMs.takeIf { it > 0L } ?: nowMs,
                    kind = msg.kind,
                )
                recordIncomingReaction(item)
            }
            is ListenTogetherWireMessage.TrackUnavailable -> {
                if (cur.role != ListenTogetherRole.HOST || msg.peerId == localPeerId) return
                if (msg.peerId in kickedPeers) return
                val who = msg.displayName.trim().ifBlank {
                    activeListeners[msg.peerId]?.displayName ?: "Listener ${msg.peerId.take(4).uppercase()}"
                }
                val banner = "\"${msg.trackTitle}\" can't be played on $who's device in Listen Together"
                _uiState.value = _uiState.value.copy(
                    trackWarning = ListenTogetherTrackWarning(
                        trackTitle = msg.trackTitle,
                        message = banner,
                        listenerName = who,
                        reportedAtMs = nowMs,
                    ),
                )
                _trackUnavailableEvents.tryEmit(msg.copy(displayName = who))
            }
        }
    }

    private fun handleLocalKicked(reason: String) {
        val cleanReason = reason.ifBlank { "Removed from room by host" }
        clearSessionInternals(preserveDisplayName = true)
        transport.disconnect()
        _uiState.value = ListenTogetherUiState(
            peerId = localPeerId,
            displayName = customDisplayName,
            connectionState = ListenTogetherConnectionState.ERROR,
            errorMessage = cleanReason,
            statusMessage = cleanReason,
        )
        _kickedEvents.tryEmit(cleanReason)
    }

    private fun clearSessionInternals(preserveDisplayName: Boolean) {
        guestPingJob?.cancel()
        guestPingJob = null
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = null
        currentKey = null
        currentTopicBytes = ByteArray(0)
        activeListeners.clear()
        kickedPeers.clear()
        currentSkipVotes.clear()
        synchronized(seenReactionIds) { seenReactionIds.clear() }
        hasClockSample = false
        bestHealthyRttMs = Long.MAX_VALUE
        hasInitialPeerSnapshot = false
        wasDisconnectedOrReconnecting = false
        lastAppliedHostSeq = 0L
        lastSyncedTrackSignature = ""
        lastChatTrackSig = ""
        if (!preserveDisplayName) {
            customDisplayName = ""
        }
    }

    fun recordSystemChatEvent(
        text: String,
        kind: ListenTogetherReactionKind,
        broadcast: Boolean = false,
    ) {
        val cleanText = text.trim().take(120)
        if (cleanText.isEmpty()) return
        val item = ListenTogetherReactionItem(
            id = UUID.randomUUID().toString().replace("-", "").take(10),
            peerId = localPeerId,
            displayName = effectiveDisplayName(),
            emoji = "",
            message = cleanText,
            trackPositionMs = 0L,
            sentAtMs = timeProviderMs(),
            kind = kind,
        )
        recordIncomingReaction(item)
        if (broadcast) {
            publishWireMessage(
                ListenTogetherWireMessage.Reaction(
                    id = item.id,
                    peerId = item.peerId,
                    displayName = item.displayName,
                    emoji = item.emoji,
                    message = item.message,
                    trackPositionMs = item.trackPositionMs,
                    sentAtMs = item.sentAtMs,
                    kind = kind,
                ),
            )
        }
    }

    private fun recordIncomingReaction(item: ListenTogetherReactionItem) {
        val isNew = synchronized(seenReactionIds) {
            if (!seenReactionIds.add(item.id)) return
            if (seenReactionIds.size > MAX_SEEN_REACTION_IDS) {
                val oldest = seenReactionIds.firstOrNull()
                if (oldest != null) seenReactionIds.remove(oldest)
            }
            true
        }
        if (!isNew) return
        val cur = _uiState.value
        val updatedList = (cur.reactions + item).takeLast(MAX_REACTION_HISTORY)
        _uiState.value = cur.copy(reactions = updatedList)
        if (item.kind == ListenTogetherReactionKind.MESSAGE) {
            _reactionEvents.tryEmit(item)
        }
    }

    private fun hostSelfPeerInfo(): ListenTogetherPeerInfo = ListenTogetherPeerInfo(
        peerId = localPeerId,
        displayName = effectiveDisplayName(),
        isHost = true,
        lastSeenAtMs = timeProviderMs(),
        rttMs = 0L,
    )

    private fun refreshHostRosterAndVotes(nowMs: Long) {
        activeListeners.entries.removeIf { (_, peer) ->
            nowMs - peer.lastSeenAtMs > LISTENER_STALE_TIMEOUT_MS
        }
        val activeIds = activeListeners.keys + localPeerId
        currentSkipVotes.removeIf { voter -> voter !in activeIds }

        val roster = buildList {
            add(hostSelfPeerInfo())
            addAll(activeListeners.values.sortedBy { it.displayName.lowercase() })
        }
        val totalCount = roster.size.coerceAtLeast(1)
        val required = (totalCount / 2) + 1
        val voteSet = currentSkipVotes.toSet()

        _uiState.value = _uiState.value.copy(
            hostId = localPeerId,
            listenerCount = activeListeners.size,
            peers = roster,
            skipVotes = voteSet,
            hasVotedSkip = localPeerId in voteSet,
            requiredSkipVotes = required,
            kickedPeerIds = kickedPeers.toSet(),
        )
    }

    private fun checkSkipThresholdAndNotify() {
        val cur = _uiState.value
        if (cur.role != ListenTogetherRole.HOST) return
        if (cur.skipVotes.size >= cur.requiredSkipVotes.coerceAtLeast(1)) {
            val req = cur.requiredSkipVotes.coerceAtLeast(1)
            currentSkipVotes.clear()
            _uiState.value = cur.copy(skipVotes = emptySet(), hasVotedSkip = false)
            recordSystemChatEvent(
                text = "⏭ Vote-to-Skip passed ($req/$req)",
                kind = ListenTogetherReactionKind.SYSTEM_SKIP,
                broadcast = true,
            )
            _skipVoteThresholdEvents.tryEmit(Unit)
        }
    }

    private fun startHostHeartbeatLoop() {
        hostHeartbeatJob?.cancel()
        hostHeartbeatJob = scope.launch {
            while (isActive && _uiState.value.role == ListenTogetherRole.HOST) {
                delay(HOST_HEARTBEAT_INTERVAL_MS)
                val cur = _uiState.value
                if (cur.role != ListenTogetherRole.HOST) break
                refreshHostRosterAndVotes(timeProviderMs())
                if (cur.connectionState == ListenTogetherConnectionState.CONNECTED) {
                    val state = hostStateProvider?.invoke()
                    if (state != null) {
                        publishHostState(state.copy(isKeepalive = true))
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
                val nowMs = timeProviderMs()
                val hostSilentMs = nowMs - lastHostActivityAtMs
                if (cur.connectionState == ListenTogetherConnectionState.CONNECTED &&
                    hostSilentMs >= HOST_RECONNECT_WARNING_MS
                ) {
                    val msg = if (hostSilentMs <= HOST_RECONNECT_GRACE_MS) {
                        "Host reconnecting…"
                    } else {
                        "Waiting for host network…"
                    }
                    if (!cur.isHostReconnecting || cur.statusMessage != msg) {
                        if (!cur.isHostReconnecting) {
                            recordSystemChatEvent(
                                text = "Host disconnected • Reconnecting…",
                                kind = ListenTogetherReactionKind.SYSTEM_DISCONNECT,
                            )
                        }
                        _uiState.value = _uiState.value.copy(
                            isHostReconnecting = true,
                            statusMessage = msg,
                        )
                    }
                }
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
        publishWireMessage(
            ListenTogetherWireMessage.Join(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
                sentAtMs = now,
            ),
        )
        sendPing()
    }

    private fun sendPing() {
        publishWireMessage(
            ListenTogetherWireMessage.Ping(
                peerId = localPeerId,
                displayName = effectiveDisplayName(),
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
        const val HOST_RECONNECT_WARNING_MS = 12_000L
        const val HOST_RECONNECT_GRACE_MS = 45_000L
        private const val MAX_REACTION_HISTORY = 100
        private const val MAX_SEEN_REACTION_IDS = 300
    }
}
