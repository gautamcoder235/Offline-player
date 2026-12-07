package com.coda.player.core.online.listentogether

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Lightweight pure-Kotlin MQTT v3.1.1 packet encoder and streaming decoder for WebSocket transport.
 * Supports CONNECT (cleanSession = true), CONNACK, PUBLISH (QoS 0), SUBSCRIBE, SUBACK,
 * PINGREQ, PINGRESP, and DISCONNECT.
 */
object MqttWebSocketPacketCodec {

    private const val TYPE_CONNECT = 0x10
    private const val TYPE_CONNACK = 0x20
    private const val TYPE_PUBLISH = 0x30
    private const val TYPE_PUBACK = 0x40
    private const val TYPE_SUBSCRIBE = 0x82
    private const val TYPE_SUBACK = 0x90
    private const val TYPE_PINGREQ = 0xC0
    private const val TYPE_PINGRESP = 0xD0
    private const val TYPE_DISCONNECT = 0xE0

    sealed interface DecodedPacket {
        data class ConnAck(val sessionPresent: Boolean, val returnCode: Int) : DecodedPacket
        data class Publish(val topic: String, val payload: ByteArray, val qos: Int) : DecodedPacket {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is Publish) return false
                return topic == other.topic && qos == other.qos && payload.contentEquals(other.payload)
            }

            override fun hashCode(): Int {
                var result = topic.hashCode()
                result = 31 * result + payload.contentHashCode()
                result = 31 * result + qos
                return result
            }
        }

        data class SubAck(val packetId: Int, val returnCodes: List<Int>) : DecodedPacket
        data object PingReq : DecodedPacket
        data object PingResp : DecodedPacket
        data object Disconnect : DecodedPacket
        data class Unsupported(val controlType: Int) : DecodedPacket
    }

    fun encodeConnect(
        clientId: String,
        keepAliveSec: Int = 25,
        cleanSession: Boolean = true,
    ): ByteArray {
        val varHeader = ByteArrayOutputStream().apply {
            // Protocol Name: "MQTT"
            writeUtf8String(this, "MQTT")
            // Protocol Level: 4 (MQTT 3.1.1)
            write(0x04)
            // Connect Flags: bit 1 = Clean Session (cleanStart)
            write(if (cleanSession) 0x02 else 0x00)
            // Keep Alive (big-endian 16-bit)
            val clampedKa = keepAliveSec.coerceIn(5, 65535)
            write((clampedKa ushr 8) and 0xFF)
            write(clampedKa and 0xFF)
            // Payload: Client Identifier
            writeUtf8String(this, clientId)
        }.toByteArray()

        return wrapPacket(TYPE_CONNECT, varHeader)
    }

    fun encodePublish(
        topic: String,
        payload: ByteArray,
    ): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeUtf8String(this, topic)
            write(payload)
        }.toByteArray()
        return wrapPacket(TYPE_PUBLISH, body)
    }

    fun encodeSubscribe(
        packetId: Int,
        topicFilter: String,
        qos: Int = 0,
    ): ByteArray {
        val clampedId = packetId.coerceIn(1, 0xFFFF)
        val body = ByteArrayOutputStream().apply {
            write((clampedId ushr 8) and 0xFF)
            write(clampedId and 0xFF)
            writeUtf8String(this, topicFilter)
            write(qos.coerceIn(0, 2))
        }.toByteArray()
        return wrapPacket(TYPE_SUBSCRIBE, body)
    }

    fun encodePingReq(): ByteArray = byteArrayOf(TYPE_PINGREQ.toByte(), 0x00)

    fun encodeDisconnect(): ByteArray = byteArrayOf(TYPE_DISCONNECT.toByte(), 0x00)

    private fun wrapPacket(headerByte: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(1 + 4 + body.size)
        out.write(headerByte)
        writeRemainingLength(out, body.size)
        out.write(body)
        return out.toByteArray()
    }

    private fun writeUtf8String(out: ByteArrayOutputStream, value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        out.write((bytes.size ushr 8) and 0xFF)
        out.write(bytes.size and 0xFF)
        out.write(bytes)
    }

    private fun writeRemainingLength(out: ByteArrayOutputStream, length: Int) {
        var x = length
        do {
            var encodedByte = x % 128
            x /= 128
            if (x > 0) {
                encodedByte = encodedByte or 0x80
            }
            out.write(encodedByte)
        } while (x > 0)
    }

    /**
     * Accumulates arbitrary WebSocket binary chunks and yields zero or more complete MQTT packets.
     */
    class StreamDecoder {
        private var buffer = ByteArray(0)

        fun feed(chunk: ByteArray): List<DecodedPacket> {
            if (chunk.isEmpty()) return emptyList()
            buffer = if (buffer.isEmpty()) {
                chunk.copyOf()
            } else {
                ByteArray(buffer.size + chunk.size).apply {
                    System.arraycopy(buffer, 0, this, 0, buffer.size)
                    System.arraycopy(chunk, 0, this, buffer.size, chunk.size)
                }
            }

            val packets = ArrayList<DecodedPacket>()
            var offset = 0
            while (offset < buffer.size) {
                if (buffer.size - offset < 2) break

                val header = buffer[offset].toInt() and 0xFF
                var multiplier = 1
                var remainingLength = 0
                var lenBytes = 0
                var completeHeader = false

                var idx = offset + 1
                while (idx < buffer.size && lenBytes < 4) {
                    val encodedByte = buffer[idx].toInt() and 0xFF
                    remainingLength += (encodedByte and 0x7F) * multiplier
                    lenBytes++
                    idx++
                    if ((encodedByte and 0x80) == 0) {
                        completeHeader = true
                        break
                    }
                    multiplier *= 128
                }

                if (!completeHeader) {
                    if (lenBytes >= 4) {
                        throw IllegalArgumentException("Malformed MQTT remaining length (>4 bytes)")
                    }
                    break
                }

                val packetTotalLen = 1 + lenBytes + remainingLength
                if (buffer.size - offset < packetTotalLen) {
                    break
                }

                val bodyStart = offset + 1 + lenBytes
                val bodyEnd = bodyStart + remainingLength
                packets.add(decodeBody(header, buffer, bodyStart, bodyEnd))
                offset += packetTotalLen
            }

            buffer = if (offset >= buffer.size) {
                ByteArray(0)
            } else {
                buffer.copyOfRange(offset, buffer.size)
            }
            return packets
        }

        fun reset() {
            buffer = ByteArray(0)
        }

        private fun decodeBody(
            header: Int,
            data: ByteArray,
            start: Int,
            end: Int,
        ): DecodedPacket {
            val packetType = header and 0xF0
            return when (packetType) {
                TYPE_CONNACK -> {
                    if (end - start < 2) {
                        throw IllegalArgumentException("Truncated CONNACK packet")
                    }
                    val sessionPresent = (data[start].toInt() and 0x01) != 0
                    val returnCode = data[start + 1].toInt() and 0xFF
                    DecodedPacket.ConnAck(sessionPresent, returnCode)
                }
                TYPE_PUBLISH -> {
                    if (end - start < 2) {
                        throw IllegalArgumentException("Truncated PUBLISH packet")
                    }
                    val qos = (header ushr 1) and 0x03
                    var pos = start
                    val topicLen = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
                    pos += 2
                    if (pos + topicLen > end) {
                        throw IllegalArgumentException("PUBLISH topic length exceeds packet bounds")
                    }
                    val topic = String(data, pos, topicLen, StandardCharsets.UTF_8)
                    pos += topicLen
                    if (qos > 0) {
                        if (pos + 2 > end) {
                            throw IllegalArgumentException("Truncated PUBLISH packetId")
                        }
                        pos += 2
                    }
                    val payload = if (pos <= end) data.copyOfRange(pos, end) else ByteArray(0)
                    DecodedPacket.Publish(topic = topic, payload = payload, qos = qos)
                }
                TYPE_SUBACK -> {
                    if (end - start < 3) {
                        throw IllegalArgumentException("Truncated SUBACK packet")
                    }
                    val packetId = ((data[start].toInt() and 0xFF) shl 8) or (data[start + 1].toInt() and 0xFF)
                    val codes = ArrayList<Int>(end - start - 2)
                    for (i in (start + 2) until end) {
                        codes.add(data[i].toInt() and 0xFF)
                    }
                    DecodedPacket.SubAck(packetId, codes)
                }
                TYPE_PINGREQ -> DecodedPacket.PingReq
                TYPE_PINGRESP -> DecodedPacket.PingResp
                TYPE_DISCONNECT -> DecodedPacket.Disconnect
                TYPE_PUBACK -> DecodedPacket.Unsupported(packetType)
                else -> DecodedPacket.Unsupported(packetType)
            }
        }
    }
}
