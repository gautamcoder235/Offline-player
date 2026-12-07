package com.coda.player.core.online.listentogether

import java.nio.charset.StandardCharsets
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Room-code generator, opaque topic derivation, and AES-GCM-256 end-to-end encryption
 * for Listen Together packets sent over public MQTT WebSocket brokers.
 */
object ListenTogetherCrypto {

    private const val ROOM_ALPHABET = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"
    private const val ROOM_PREFIX = "CODA"
    private const val TOPIC_PREFIX = "coda/lt/v1"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    private const val PBKDF2_ITERATIONS = 10_000
    private const val AES_KEY_BITS = 256

    private val secureRandom = SecureRandom()
    private val VALID_ROOM_REGEX = Regex("""^CODA-[A-Z0-9]{4}-[A-Z0-9]{4}$""")

    /**
     * Generates a shareable room code in `CODA-XXXX-XXXX` format using an unambiguous alphabet.
     */
    fun generateRoomCode(): String {
        fun randomBlock(length: Int): String = buildString(length) {
            repeat(length) {
                append(ROOM_ALPHABET[secureRandom.nextInt(ROOM_ALPHABET.length)])
            }
        }
        return "$ROOM_PREFIX-${randomBlock(4)}-${randomBlock(4)}"
    }

    /**
     * Normalizes user-entered or pasted room codes (trims, uppercases, inserts dashes if missing).
     */
    fun normalizeRoomCode(raw: String): String {
        val cleaned = raw.trim()
            .uppercase()
            .replace(Regex("""[^A-Z0-9]"""), "")
        if (cleaned.startsWith(ROOM_PREFIX) && cleaned.length == 12) {
            return "$ROOM_PREFIX-${cleaned.substring(4, 8)}-${cleaned.substring(8, 12)}"
        }
        if (cleaned.length == 8) {
            return "$ROOM_PREFIX-${cleaned.substring(0, 4)}-${cleaned.substring(4, 8)}"
        }
        return raw.trim().uppercase()
    }

    /**
     * Returns true iff [raw] normalizes to a valid `CODA-XXXX-XXXX` room code.
     */
    fun isValidRoomCode(raw: String): Boolean =
        VALID_ROOM_REGEX.matches(normalizeRoomCode(raw))

    data class DeepLinkInvite(
        val roomCode: String,
        val pin: String = "",
    )

    /**
     * Builds a shareable `coda://join/<ROOM_CODE>` deep link (including `?pin=` only when set).
     */
    fun buildDeepLink(roomCode: String, pin: String = "", includePin: Boolean = false): String {
        val normalized = normalizeRoomCode(roomCode)
        val cleanPin = pin.trim()
        return if (includePin && cleanPin.isNotEmpty()) {
            val encodedPin = java.net.URLEncoder.encode(cleanPin, StandardCharsets.UTF_8.name())
            "coda://join/$normalized?pin=$encodedPin"
        } else {
            "coda://join/$normalized"
        }
    }

    /**
     * Builds a clickable `https://` invite URL (WhatsApp/SMS/Telegram auto-linked) that opens
     * CODA directly via Android App/Intent links or falls back to GitHub Pages join redirect.
     */
    fun buildShareUrl(roomCode: String, pin: String = "", includePin: Boolean = false): String {
        val normalized = normalizeRoomCode(roomCode)
        val cleanPin = pin.trim()
        return if (includePin && cleanPin.isNotEmpty()) {
            val encodedPin = java.net.URLEncoder.encode(cleanPin, StandardCharsets.UTF_8.name())
            "https://gautamcoder235.github.io/Offline-player/join?code=$normalized&pin=$encodedPin"
        } else {
            "https://gautamcoder235.github.io/Offline-player/join?code=$normalized"
        }
    }

    /**
     * Parses `coda://join/CODA-XXXX-XXXX`, clickable `https://gautamcoder235.github.io/Offline-player/join?code=...`,
     * or a raw room code.
     */
    fun parseDeepLink(raw: String?): DeepLinkInvite? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (isValidRoomCode(trimmed)) {
            return DeepLinkInvite(roomCode = normalizeRoomCode(trimmed))
        }
        return runCatching {
            val uri = java.net.URI(trimmed)
            val isCustomScheme = uri.scheme.equals("coda", ignoreCase = true) &&
                uri.host.equals("join", ignoreCase = true)
            val isHttpsInvite = (uri.scheme.equals("https", ignoreCase = true) ||
                uri.scheme.equals("http", ignoreCase = true)) &&
                uri.host.equals("gautamcoder235.github.io", ignoreCase = true) &&
                uri.path?.trim('/')?.startsWith("Offline-player/join", ignoreCase = true) == true
            if (!isCustomScheme && !isHttpsInvite) {
                return null
            }
            val queryParams = (uri.rawQuery ?: "")
                .split('&')
                .mapNotNull { pair ->
                    val eq = pair.indexOf('=')
                    if (eq <= 0) null
                    else {
                        val k = java.net.URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8.name())
                        val v = java.net.URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name())
                        k.lowercase() to v
                    }
                }
                .toMap()
            val cleanPath = uri.path?.trim('/').orEmpty()
            val pathSuffix = if (isHttpsInvite) {
                cleanPath.substringAfter("Offline-player/join", "").trim('/')
            } else {
                cleanPath
            }
            val rawPathCode = pathSuffix.substringBefore('/').trim()
            val candidateCode = rawPathCode.ifEmpty { queryParams["code"].orEmpty() }
            val normalized = normalizeRoomCode(candidateCode)
            if (!isValidRoomCode(normalized)) return null
            DeepLinkInvite(
                roomCode = normalized,
                pin = queryParams["pin"]?.trim().orEmpty(),
            )
        }.getOrNull()
    }

    /**
     * Derives an opaque MQTT topic path from SHA-256(roomCode + optional PIN) so neither
     * the room code nor the PIN is ever exposed in topic names on public brokers.
     */
    fun deriveTopicId(roomCode: String, pin: String = ""): String {
        val normalized = normalizeRoomCode(roomCode)
        val cleanPin = pin.trim()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("coda:lt:topic:v1|$normalized|$cleanPin".toByteArray(StandardCharsets.UTF_8))
        val hex = digest.take(16).joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xFF)
        }
        return "$TOPIC_PREFIX/$hex"
    }

    /**
     * Derives a 256-bit AES-GCM key from the room code and optional PIN via PBKDF2-HMAC-SHA256.
     */
    fun deriveAesKey(roomCode: String, pin: String = ""): SecretKeySpec {
        val normalized = normalizeRoomCode(roomCode)
        val cleanPin = pin.trim()
        val password = "$normalized:$cleanPin".toCharArray()
        val salt = "coda:lt:key:v1|$normalized".toByteArray(StandardCharsets.UTF_8)
        val spec = PBEKeySpec(password, salt, PBKDF2_ITERATIONS, AES_KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    /**
     * Encrypts [plaintext] with AES-256-GCM using a fresh 12-byte random IV and binds [aad]
     * (typically the opaque topic UTF-8 bytes) to prevent cross-topic replay.
     */
    fun encrypt(
        key: SecretKeySpec,
        plaintext: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    /**
     * Decrypts and authenticates an AES-256-GCM payload (`iv[12] || ciphertext || tag[16]`).
     * Throws [GeneralSecurityException] on tampering, wrong key/PIN, or truncated payload.
     */
    @Throws(GeneralSecurityException::class)
    fun decrypt(
        key: SecretKeySpec,
        payload: ByteArray,
        aad: ByteArray = ByteArray(0),
    ): ByteArray {
        if (payload.size < GCM_IV_BYTES + GCM_TAG_BYTES) {
            throw GeneralSecurityException("Encrypted Listen Together payload too short (${payload.size} bytes)")
        }
        val iv = payload.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = payload.copyOfRange(GCM_IV_BYTES, payload.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad)
        }
        return cipher.doFinal(ciphertext)
    }
}
