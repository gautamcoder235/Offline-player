package com.coda.player.core.online.listentogether

import com.coda.player.core.model.ListenTogetherConnectionState
import com.coda.player.core.model.ListenTogetherRole
import com.coda.player.core.model.ListenTogetherStatePayload
import com.coda.player.core.model.SyncedTrackInfo
import com.coda.player.core.online.SsrfGuard
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertThrows
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException

@OptIn(ExperimentalCoroutinesApi::class)
class ListenTogetherCoreTest {

    @Test
    fun roomCodeAndCrypto_derivesOpaqueTopicAndRejectsTamperingOrWrongPin() {
        val generated = ListenTogetherCrypto.generateRoomCode()
        assertThat(generated).matches("""^CODA-[A-Z0-9]{4}-[A-Z0-9]{4}$""")
        assertThat(ListenTogetherCrypto.normalizeRoomCode("  coda abcd 2345 ")).isEqualTo("CODA-ABCD-2345")
        assertThat(ListenTogetherCrypto.isValidRoomCode("abcd2345")).isTrue()
        assertThat(ListenTogetherCrypto.isValidRoomCode("bad")).isFalse()

        val topicNoPin = ListenTogetherCrypto.deriveTopicId("CODA-ABCD-2345")
        val topicWithPin = ListenTogetherCrypto.deriveTopicId("CODA-ABCD-2345", pin = "7890")
        assertThat(topicNoPin).startsWith("coda/lt/v1/")
        assertThat(topicNoPin).doesNotContain("CODA")
        assertThat(topicNoPin).doesNotContain("ABCD")
        assertThat(topicWithPin).isNotEqualTo(topicNoPin)

        val key = ListenTogetherCrypto.deriveAesKey("CODA-ABCD-2345", pin = "7890")
        val wrongPinKey = ListenTogetherCrypto.deriveAesKey("CODA-ABCD-2345", pin = "0000")
        val aad = topicWithPin.toByteArray(StandardCharsets.UTF_8)
        val plaintext = """{"seq":1,"isPlaying":true}""".toByteArray(StandardCharsets.UTF_8)

        val encrypted = ListenTogetherCrypto.encrypt(key, plaintext, aad)
        assertThat(encrypted).isNotEqualTo(plaintext)

        val decrypted = ListenTogetherCrypto.decrypt(key, encrypted, aad)
        assertThat(decrypted).isEqualTo(plaintext)

        // Wrong PIN fails GCM tag check
        assertThrows(GeneralSecurityException::class.java) {
            ListenTogetherCrypto.decrypt(wrongPinKey, encrypted, aad)
        }

        // Tampered ciphertext fails GCM tag check
        val tampered = encrypted.copyOf().apply {
            this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte()
        }
        assertThrows(GeneralSecurityException::class.java) {
            ListenTogetherCrypto.decrypt(key, tampered, aad)
        }

        // Cross-topic AAD mismatch fails GCM tag check
        assertThrows(GeneralSecurityException::class.java) {
            ListenTogetherCrypto.decrypt(key, encrypted, topicNoPin.toByteArray(StandardCharsets.UTF_8))
        }
    }

    @Test
    fun mqttCodec_encodesAndDecodesChunkedAndCoalescedFrames() {
        val connect = MqttWebSocketPacketCodec.encodeConnect(
            clientId = "coda_client_1",
            keepAliveSec = 25,
            cleanSession = true,
        )
        // Protocol name "MQTT", level 4, cleanSession flag 0x02
        assertThat(connect[0].toInt() and 0xFF).isEqualTo(0x10)
        assertThat(String(connect.copyOfRange(4, 8), StandardCharsets.UTF_8)).isEqualTo("MQTT")
        assertThat(connect[8].toInt() and 0xFF).isEqualTo(0x04)
        assertThat(connect[9].toInt() and 0xFF).isEqualTo(0x02)

        val subscribe = MqttWebSocketPacketCodec.encodeSubscribe(packetId = 7, topicFilter = "coda/lt/v1/abc", qos = 0)
        assertThat(subscribe[0].toInt() and 0xFF).isEqualTo(0x82)

        val payload = ByteArray(180) { (it % 127).toByte() } // forces 2-byte MQTT remaining length
        val publish = MqttWebSocketPacketCodec.encodePublish("coda/lt/v1/abc", payload)
        val pingReq = MqttWebSocketPacketCodec.encodePingReq()
        val disconnect = MqttWebSocketPacketCodec.encodeDisconnect()
        assertThat(pingReq).isEqualTo(byteArrayOf(0xC0.toByte(), 0x00))
        assertThat(disconnect).isEqualTo(byteArrayOf(0xE0.toByte(), 0x00))

        // Coalesce CONNACK + SUBACK + PUBLISH + PINGRESP, then feed in uneven slices
        val connAck = byteArrayOf(0x20, 0x02, 0x00, 0x00)
        val subAck = byteArrayOf(0x90.toByte(), 0x03, 0x00, 0x07, 0x00)
        val pingResp = byteArrayOf(0xD0.toByte(), 0x00)
        val streamBytes = connAck + subAck + publish + pingResp

        val decoder = MqttWebSocketPacketCodec.StreamDecoder()
        val decoded = ArrayList<MqttWebSocketPacketCodec.DecodedPacket>()
        var offset = 0
        while (offset < streamBytes.size) {
            val end = minOf(streamBytes.size, offset + 13)
            decoded.addAll(decoder.feed(streamBytes.copyOfRange(offset, end)))
            offset = end
        }

        assertThat(decoded).hasSize(4)
        assertThat(decoded[0]).isEqualTo(MqttWebSocketPacketCodec.DecodedPacket.ConnAck(false, 0))
        assertThat(decoded[1]).isEqualTo(MqttWebSocketPacketCodec.DecodedPacket.SubAck(7, listOf(0)))
        val pubPkt = decoded[2] as MqttWebSocketPacketCodec.DecodedPacket.Publish
        assertThat(pubPkt.topic).isEqualTo("coda/lt/v1/abc")
        assertThat(pubPkt.payload).isEqualTo(payload)
        assertThat(decoded[3]).isEqualTo(MqttWebSocketPacketCodec.DecodedPacket.PingResp)
    }

    @Test
    fun syncMath_computesRttOffsetExpectedPositionAndThreeTierDrift() {
        val sample = ListenTogetherSyncMath.computeRttAndOffset(
            clientSentAtMs = 1_000L,
            hostReceivedAtMs = 1_530L,
            hostSentAtMs = 1_540L,
            clientReceivedAtMs = 1_090L,
        )
        assertThat(sample.rttMs).isEqualTo(80L)
        assertThat(sample.clockOffsetMs).isEqualTo(490L)

        // With clock sync: local 2000 -> host clock 2490 -> elapsed since 2200 is 290ms
        val expectedSynced = ListenTogetherSyncMath.computeExpectedPositionMs(
            hostPositionMs = 10_000L,
            isPlaying = true,
            sentAtEpochMs = 2_200L,
            localNowMs = 2_000L,
            rttMs = 80L,
            clockOffsetMs = 490L,
            hasClockSync = true,
            playbackSpeed = 1.0f,
            durationMs = 200_000L,
        )
        assertThat(expectedSynced).isEqualTo(10_290L)

        // Before first PONG: falls back to (localNow - sentAt) + rtt / 2
        val expectedFallback = ListenTogetherSyncMath.computeExpectedPositionMs(
            hostPositionMs = 10_000L,
            isPlaying = true,
            sentAtEpochMs = 1_900L,
            localNowMs = 2_000L,
            rttMs = 80L,
            clockOffsetMs = 0L,
            hasClockSync = false,
            playbackSpeed = 1.0f,
            durationMs = 200_000L,
        )
        assertThat(expectedFallback).isEqualTo(10_140L)

        // < 250ms ignored
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(expectedPositionMs = 10_200L, actualPositionMs = 10_000L),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.Ignore(restoreHostSpeed = false))

        // 250ms .. 1500ms nudges speed
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(expectedPositionMs = 10_600L, actualPositionMs = 10_000L),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.NudgeSpeed(1.03f))
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(expectedPositionMs = 9_400L, actualPositionMs = 10_000L),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.NudgeSpeed(0.97f))

        // Hysteresis keeps nudging at 180ms if already nudging, releases at <= 100ms
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(
                expectedPositionMs = 10_180L,
                actualPositionMs = 10_000L,
                currentlyNudging = true,
            ),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.NudgeSpeed(1.03f))
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(
                expectedPositionMs = 10_080L,
                actualPositionMs = 10_000L,
                currentlyNudging = true,
            ),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.Ignore(restoreHostSpeed = true))

        // > 1500ms hard seeks
        assertThat(
            ListenTogetherSyncMath.evaluateDrift(expectedPositionMs = 12_000L, actualPositionMs = 10_000L),
        ).isEqualTo(ListenTogetherSyncMath.DriftAction.Seek(12_000L))
    }

    @Test
    fun brokerValidationAndSessionManager_exchangesEncryptedSyncAndRttOverTransport() = runTest {
        assertThat(SsrfGuard.isSafeWebSocketUrl("wss://broker.emqx.io:8084/mqtt")).isTrue()
        assertThat(SsrfGuard.isSafeWebSocketUrl("ws://broker.emqx.io:8083/mqtt")).isFalse()
        assertThat(SsrfGuard.isSafeWebSocketUrl("wss://127.0.0.1:8084/mqtt")).isFalse()
        assertThat(MqttWebSocketTransport.resolveBrokerList("wss://custom.broker.example/mqtt").first())
            .isEqualTo("wss://custom.broker.example/mqtt")

        val dispatcher = StandardTestDispatcher(testScheduler)
        val bus = MutableSharedFlow<Pair<String, ByteArray>>(extraBufferCapacity = 32)
        var nowMs = 5_000L

        class BusTransport : ListenTogetherTransport {
            override val connectionState = MutableStateFlow<TransportConnectionEvent>(TransportConnectionEvent.Disconnected)
            override val incomingPayloads = MutableSharedFlow<ByteArray>(extraBufferCapacity = 32)
            var currentTopic: String = ""

            override fun connect(topic: String, customBrokerUrl: String?) {
                currentTopic = topic
                connectionState.value = TransportConnectionEvent.Connected("wss://broker.emqx.io:8084/mqtt")
            }

            override fun publish(payload: ByteArray): Boolean {
                if (currentTopic.isEmpty()) return false
                bus.tryEmit(currentTopic to payload)
                return true
            }

            override fun disconnect() {
                currentTopic = ""
                connectionState.value = TransportConnectionEvent.Disconnected
            }
        }

        val hostTransport = BusTransport()
        val guestTransport = BusTransport()
        val hostSession = ListenTogetherSessionManager(hostTransport, ioDispatcher = dispatcher, timeProviderMs = { nowMs })
        val guestSession = ListenTogetherSessionManager(guestTransport, ioDispatcher = dispatcher, timeProviderMs = { nowMs + 25L })

        val code = hostSession.hostRoom(pin = "1234", roomCodeOverride = "CODA-TEST-9988")
        assertThat(code).isEqualTo("CODA-TEST-9988")
        runCurrent()

        // Forward bus messages matching subscribed topics
        bus.tryEmit("unrelated/topic" to byteArrayOf(1, 2, 3))
        val joined = guestSession.joinRoom(code, pin = "1234")
        assertThat(joined).isTrue()
        runCurrent()

        val receivedStates = ArrayList<ListenTogetherStatePayload>()
        val collectJob = launch {
            guestSession.incomingStateSyncs.collect { receivedStates.add(it) }
        }
        runCurrent()

        val hostSnapshot = ListenTogetherStatePayload(
            seq = 1L,
            hostId = hostSession.localPeerId,
            track = SyncedTrackInfo(title = "Midnight City", artist = "M83", durationMs = 243_000L),
            isPlaying = true,
            positionMs = 12_000L,
            sentAtEpochMs = nowMs,
        )

        val key = ListenTogetherCrypto.deriveAesKey(code, "1234")
        val topic = ListenTogetherCrypto.deriveTopicId(code, "1234")
        assertThat(hostTransport.currentTopic).isEqualTo(topic)
        assertThat(guestTransport.currentTopic).isEqualTo(topic)

        val encryptedState = ListenTogetherCrypto.encrypt(
            key = key,
            plaintext = kotlinx.serialization.json.Json.encodeToString(
                com.coda.player.core.model.ListenTogetherWireMessage.serializer(),
                com.coda.player.core.model.ListenTogetherWireMessage.StateSync(hostSnapshot),
            ).toByteArray(StandardCharsets.UTF_8),
            aad = topic.toByteArray(StandardCharsets.UTF_8),
        )
        // Tampered packet must be ignored without emitting state
        val tampered = encryptedState.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 1).toByte() }
        guestTransport.incomingPayloads.tryEmit(tampered)
        runCurrent()
        assertThat(receivedStates).isEmpty()

        // Valid encrypted packet is decrypted and emitted
        guestTransport.incomingPayloads.tryEmit(encryptedState)
        runCurrent()
        assertThat(receivedStates).hasSize(1)
        val received = receivedStates.single()
        assertThat(received.track?.title).isEqualTo("Midnight City")
        assertThat(received.positionMs).isEqualTo(12_000L)
        assertThat(guestSession.uiState.value.role).isEqualTo(ListenTogetherRole.GUEST)
        assertThat(guestSession.uiState.value.connectionState).isEqualTo(ListenTogetherConnectionState.CONNECTED)

        collectJob.cancel()
        hostSession.leaveRoom()
        guestSession.leaveRoom()
        runCurrent()
        assertThat(hostSession.uiState.value.role).isEqualTo(ListenTogetherRole.NONE)
        assertThat(guestSession.uiState.value.role).isEqualTo(ListenTogetherRole.NONE)
    }
}
