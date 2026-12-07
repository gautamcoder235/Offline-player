package com.coda.player.core.online.listentogether

import com.coda.player.core.online.SsrfGuard
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Transport state emitted by [ListenTogetherTransport].
 */
sealed interface TransportConnectionEvent {
    data object Disconnected : TransportConnectionEvent
    data class Connecting(val brokerUrl: String) : TransportConnectionEvent
    data class Connected(val brokerUrl: String) : TransportConnectionEvent
    data class Reconnecting(val brokerUrl: String, val reason: String?) : TransportConnectionEvent
    data class Error(val message: String) : TransportConnectionEvent
}

/**
 * Abstraction over MQTT-over-WebSocket transport so [ListenTogetherSessionManager]
 * can be unit-tested deterministically without live network brokers.
 */
interface ListenTogetherTransport {
    val connectionState: StateFlow<TransportConnectionEvent>
    val incomingPayloads: Flow<ByteArray>

    fun connect(
        topic: String,
        customBrokerUrl: String? = null,
    )

    fun publish(payload: ByteArray): Boolean

    fun disconnect()

    fun reconnectNow() {}
}

/**
 * Zero-signup MQTT v3.1.1 over TLS WebSocket (`wss://`) transport backed by the shared [OkHttpClient],
 * with `cleanStart = true` and automatic failover across public TLS WebSocket brokers.
 */
@Singleton
class MqttWebSocketTransport(
    private val okHttpClient: OkHttpClient,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val timeProviderMs: () -> Long = { System.currentTimeMillis() },
) : ListenTogetherTransport {

    @Inject
    constructor(okHttpClient: OkHttpClient) : this(
        okHttpClient = okHttpClient,
        ioDispatcher = Dispatchers.IO,
        timeProviderMs = { System.currentTimeMillis() },
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private val _connectionState = MutableStateFlow<TransportConnectionEvent>(TransportConnectionEvent.Disconnected)
    override val connectionState: StateFlow<TransportConnectionEvent> = _connectionState.asStateFlow()

    private val _incomingPayloads = MutableSharedFlow<ByteArray>(extraBufferCapacity = 64)
    override val incomingPayloads: Flow<ByteArray> = _incomingPayloads.asSharedFlow()

    private val generation = AtomicLong(0L)
    private val packetIdSeq = AtomicLong(1L)

    @Volatile
    private var activeTopic: String = ""

    @Volatile
    private var activeCustomBrokerUrl: String? = null

    @Volatile
    private var activeWebSocket: WebSocket? = null

    @Volatile
    private var isSubAcked: Boolean = false

    @Volatile
    private var lastInboundAtMs: Long = 0L

    private var connectionJob: Job? = null
    private var disconnectSignal: CompletableDeferred<String?>? = null

    override fun connect(
        topic: String,
        customBrokerUrl: String?,
    ) {
        val cleanTopic = topic.trim()
        if (cleanTopic.isEmpty()) return

        val gen = generation.incrementAndGet()
        activeTopic = cleanTopic
        activeCustomBrokerUrl = customBrokerUrl
        isSubAcked = false
        connectionJob?.cancel()
        closeActiveSocket("Restarting session")

        val brokers = resolveBrokerList(customBrokerUrl)
        if (brokers.isEmpty()) {
            _connectionState.value = TransportConnectionEvent.Error("No valid wss:// MQTT broker available")
            return
        }

        connectionJob = scope.launch {
            runFailoverLoop(gen = gen, topic = cleanTopic, brokers = brokers)
        }
    }

    override fun publish(payload: ByteArray): Boolean {
        val ws = activeWebSocket ?: return false
        val topic = activeTopic
        if (!isSubAcked || topic.isEmpty()) return false
        val frame = MqttWebSocketPacketCodec.encodePublish(topic = topic, payload = payload)
        return runCatching { ws.send(frame.toByteString()) }.getOrDefault(false)
    }

    override fun reconnectNow() {
        val topic = activeTopic
        if (topic.isNotEmpty()) {
            connect(topic = topic, customBrokerUrl = activeCustomBrokerUrl)
        }
    }

    override fun disconnect() {
        generation.incrementAndGet()
        activeTopic = ""
        activeCustomBrokerUrl = null
        isSubAcked = false
        connectionJob?.cancel()
        connectionJob = null
        disconnectSignal?.complete("Disconnected by user")
        disconnectSignal = null
        val ws = activeWebSocket
        activeWebSocket = null
        if (ws != null) {
            runCatching {
                ws.send(MqttWebSocketPacketCodec.encodeDisconnect().toByteString())
                ws.close(1000, "Listen Together left")
            }
        }
        _connectionState.value = TransportConnectionEvent.Disconnected
    }

    private fun closeActiveSocket(reason: String) {
        val ws = activeWebSocket
        activeWebSocket = null
        isSubAcked = false
        if (ws != null) {
            runCatching { ws.close(1000, reason) }
        }
    }

    private suspend fun runFailoverLoop(
        gen: Long,
        topic: String,
        brokers: List<String>,
    ) {
        var attemptIndex = 0
        var lastFailureReason: String? = null

        while (scope.isActive && generation.get() == gen) {
            val brokerUrl = brokers[attemptIndex % brokers.size]
            val isFirstAttempt = attemptIndex == 0
            _connectionState.value = if (isFirstAttempt) {
                TransportConnectionEvent.Connecting(brokerUrl)
            } else {
                TransportConnectionEvent.Reconnecting(brokerUrl, lastFailureReason)
            }

            val result = connectSingleBroker(gen = gen, topic = topic, brokerUrl = brokerUrl)
            if (generation.get() != gen) break

            lastFailureReason = result.failureReason
            attemptIndex++

            // If we've cycled through every broker without success, back off briefly before retrying.
            val completedFullRound = attemptIndex % brokers.size == 0
            val backoffMs = if (completedFullRound) {
                val round = (attemptIndex / brokers.size).coerceAtMost(4)
                minOf(MAX_BACKOFF_MS, BASE_ROUND_BACKOFF_MS shl (round - 1))
            } else {
                FAST_FAILOVER_DELAY_MS
            }
            delay(backoffMs)
        }
    }

    private data class SessionOutcome(val failureReason: String?)

    private suspend fun connectSingleBroker(
        gen: Long,
        topic: String,
        brokerUrl: String,
    ): SessionOutcome {
        val handshakeDeferred = CompletableDeferred<Result<Unit>>()
        val closedDeferred = CompletableDeferred<String?>()
        disconnectSignal = closedDeferred

        val decoder = MqttWebSocketPacketCodec.StreamDecoder()
        val clientId = "coda_${UUID.randomUUID().toString().replace("-", "").take(12)}"
        val subscribeId = (packetIdSeq.getAndIncrement() % 0xFFFE + 1).toInt()
        isSubAcked = false

        val request = try {
            Request.Builder()
                .url(brokerUrl)
                .header("Sec-WebSocket-Protocol", "mqtt")
                .build()
        } catch (t: Throwable) {
            return SessionOutcome(t.message ?: "Invalid broker URL")
        }

        val listener = object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (generation.get() != gen) {
                    webSocket.close(1000, "Stale session")
                    return
                }
                lastInboundAtMs = timeProviderMs()
                val connectBytes = MqttWebSocketPacketCodec.encodeConnect(
                    clientId = clientId,
                    keepAliveSec = KEEP_ALIVE_SEC,
                    cleanSession = true,
                )
                if (!webSocket.send(connectBytes.toByteString())) {
                    handshakeDeferred.complete(Result.failure(IllegalStateException("Failed to send MQTT CONNECT")))
                }
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (generation.get() != gen) return
                lastInboundAtMs = timeProviderMs()
                try {
                    val packets = decoder.feed(bytes.toByteArray())
                    for (pkt in packets) {
                        when (pkt) {
                            is MqttWebSocketPacketCodec.DecodedPacket.ConnAck -> {
                                if (pkt.returnCode == 0) {
                                    val subBytes = MqttWebSocketPacketCodec.encodeSubscribe(
                                        packetId = subscribeId,
                                        topicFilter = topic,
                                        qos = 0,
                                    )
                                    if (!webSocket.send(subBytes.toByteString())) {
                                        handshakeDeferred.complete(
                                            Result.failure(IllegalStateException("Failed to send MQTT SUBSCRIBE")),
                                        )
                                    }
                                } else {
                                    handshakeDeferred.complete(
                                        Result.failure(IllegalStateException("Broker refused CONNECT (code ${pkt.returnCode})")),
                                    )
                                }
                            }
                            is MqttWebSocketPacketCodec.DecodedPacket.SubAck -> {
                                val rejected = pkt.returnCodes.any { it == 0x80 }
                                if (rejected) {
                                    handshakeDeferred.complete(
                                        Result.failure(IllegalStateException("Broker rejected SUBSCRIBE")),
                                    )
                                } else {
                                    isSubAcked = true
                                    handshakeDeferred.complete(Result.success(Unit))
                                }
                            }
                            is MqttWebSocketPacketCodec.DecodedPacket.Publish -> {
                                if (pkt.topic == topic && pkt.payload.isNotEmpty()) {
                                    _incomingPayloads.tryEmit(pkt.payload)
                                }
                            }
                            is MqttWebSocketPacketCodec.DecodedPacket.PingResp -> Unit
                            is MqttWebSocketPacketCodec.DecodedPacket.Disconnect -> {
                                closedDeferred.complete("Broker sent DISCONNECT")
                            }
                            else -> Unit
                        }
                    }
                } catch (t: Throwable) {
                    val msg = t.message ?: "MQTT decode failure"
                    handshakeDeferred.complete(Result.failure(t))
                    closedDeferred.complete(msg)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                if (generation.get() != gen) return
                webSocket.close(code, reason)
                closedDeferred.complete(reason.ifBlank { "Socket closing ($code)" })
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                if (generation.get() != gen) return
                closedDeferred.complete(reason.ifBlank { "Socket closed ($code)" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                if (generation.get() != gen) return
                val msg = t.message ?: response?.message ?: "Connection failed"
                handshakeDeferred.complete(Result.failure(t))
                closedDeferred.complete(msg)
            }
        }

        val ws = okHttpClient.newWebSocket(request, listener)
        activeWebSocket = ws

        val handshakeResult = withTimeoutOrNull(HANDSHAKE_TIMEOUT_MS) {
            handshakeDeferred.await()
        }
        if (generation.get() != gen) {
            ws.close(1000, "Cancelled")
            return SessionOutcome("Cancelled")
        }
        if (handshakeResult == null || handshakeResult.isFailure) {
            val reason = handshakeResult?.exceptionOrNull()?.message ?: "Handshake timeout"
            closeActiveSocket(reason)
            return SessionOutcome(reason)
        }

        _connectionState.value = TransportConnectionEvent.Connected(brokerUrl)

        val keepAliveJob = scope.launch {
            while (isActive && generation.get() == gen && !closedDeferred.isCompleted) {
                delay(PING_INTERVAL_MS)
                if (generation.get() != gen || closedDeferred.isCompleted) break
                val idleMs = timeProviderMs() - lastInboundAtMs
                if (idleMs > INBOUND_STALE_TIMEOUT_MS) {
                    closedDeferred.complete("Keepalive timeout")
                    break
                }
                val sent = runCatching {
                    ws.send(MqttWebSocketPacketCodec.encodePingReq().toByteString())
                }.getOrDefault(false)
                if (!sent) {
                    closedDeferred.complete("Keepalive send failed")
                    break
                }
            }
        }

        val closeReason = closedDeferred.await()
        keepAliveJob.cancel()
        closeActiveSocket("Disconnected")
        return SessionOutcome(closeReason ?: "Connection lost")
    }

    companion object {
        val DEFAULT_BROKERS: List<String> = listOf(
            "wss://broker.emqx.io:8084/mqtt",
            "wss://broker.hivemq.com:8884/mqtt",
            "wss://test.mosquitto.org:8081/mqtt",
        )

        private const val KEEP_ALIVE_SEC = 25
        private const val PING_INTERVAL_MS = 18_000L
        private const val HANDSHAKE_TIMEOUT_MS = 10_000L
        private const val INBOUND_STALE_TIMEOUT_MS = 45_000L
        private const val FAST_FAILOVER_DELAY_MS = 400L
        private const val BASE_ROUND_BACKOFF_MS = 2_000L
        private const val MAX_BACKOFF_MS = 15_000L

        internal fun resolveBrokerList(customBrokerUrl: String?): List<String> {
            val cleanedCustom = customBrokerUrl?.trim().orEmpty()
            val list = ArrayList<String>(DEFAULT_BROKERS.size + 1)
            if (cleanedCustom.isNotEmpty() && SsrfGuard.isSafeWebSocketUrl(cleanedCustom)) {
                list.add(cleanedCustom)
            }
            for (broker in DEFAULT_BROKERS) {
                if (broker !in list) {
                    list.add(broker)
                }
            }
            return list
        }
    }
}
