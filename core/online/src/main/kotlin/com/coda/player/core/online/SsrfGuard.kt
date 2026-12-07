package com.coda.player.core.online

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Validates remote HTTP(S) URLs to prevent SSRF against loopback, private,
 * link-local, metadata, multicast, or internal network targets.
 */
object SsrfGuard {

    private val IPV4_LITERAL_REGEX = Regex("""^\d{1,3}(?:\.\d{1,3}){3}$""")

    /**
     * Returns true iff [url] is a valid `http` or `https` URL targeting a public host/IP.
     */
    fun isSafeRemoteUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val parsed = trimmed.toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        return isSafeRemoteHost(parsed.host)
    }

    /**
     * Returns true iff [url] is a valid TLS WebSocket (`wss://`) URL targeting a public host/IP.
     */
    fun isSafeWebSocketUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (!trimmed.startsWith("wss://", ignoreCase = true)) return false
        val asHttps = "https://" + trimmed.substring(6)
        val parsed = asHttps.toHttpUrlOrNull() ?: return false
        return isSafeRemoteHost(parsed.host)
    }

    /**
     * Validates [url] and returns the trimmed URL if safe, or throws [SecurityException].
     */
    fun requireSafeRemoteUrl(url: String): String {
        val trimmed = url.trim()
        if (!isSafeRemoteUrl(trimmed)) {
            throw SecurityException("Blocked unsafe remote URL: $trimmed")
        }
        return trimmed
    }

    /**
     * Returns true iff [host] is not a localhost/internal domain and, when an IP literal,
     * resolves to a globally routable public address.
     */
    fun isSafeRemoteHost(host: String): Boolean {
        val cleaned = host.trim().removePrefix("[").removeSuffix("]").trim()
        if (cleaned.isEmpty()) return false

        val lower = cleaned.lowercase()
        if (lower == "localhost" ||
            lower.endsWith(".localhost") ||
            lower.endsWith(".local") ||
            lower.endsWith(".internal") ||
            lower == "metadata" ||
            lower == "metadata.google.internal"
        ) {
            return false
        }

        if (isIpLiteral(cleaned)) {
            val addr = runCatching { InetAddress.getByName(cleaned) }.getOrNull() ?: return false
            return isPublicIp(addr)
        }

        return true
    }

    /**
     * Checks whether [address] is a publicly routable unicast IP address.
     */
    fun isPublicIp(address: InetAddress): Boolean {
        return when (address) {
            is Inet4Address -> isPublicIpv4(address)
            is Inet6Address -> isPublicIpv6(address)
            else -> false
        }
    }

    private fun isIpLiteral(host: String): Boolean {
        if (IPV4_LITERAL_REGEX.matches(host)) return true
        if (host.contains(':')) return true
        return false
    }

    private fun isPublicIpv4(addr: Inet4Address): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return false
        }
        val b = addr.address
        val o0 = b[0].toInt() and 0xFF
        val o1 = b[1].toInt() and 0xFF
        val o2 = b[2].toInt() and 0xFF

        // 0.0.0.0/8 ("this" network)
        if (o0 == 0) return false
        // 100.64.0.0/10 (Carrier-Grade NAT / shared address space)
        if (o0 == 100 && o1 in 64..127) return false
        // 192.0.0.0/24 (IETF protocol assignments)
        if (o0 == 192 && o1 == 0 && o2 == 0) return false
        // 192.0.2.0/24, 198.51.100.0/24, 203.0.113.0/24 (TEST-NET documentation)
        if (o0 == 192 && o1 == 0 && o2 == 2) return false
        if (o0 == 198 && o1 == 51 && o2 == 100) return false
        if (o0 == 203 && o1 == 0 && o2 == 113) return false
        // 198.18.0.0/15 (benchmarking)
        if (o0 == 198 && (o1 == 18 || o1 == 19)) return false
        // 240.0.0.0/4 (reserved / broadcast 255.255.255.255)
        if (o0 >= 240) return false

        return true
    }

    private fun isPublicIpv6(addr: Inet6Address): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return false
        }
        val bytes = addr.address
        // Check IPv4-mapped IPv6 (::ffff:a.b.c.d) or IPv4-compatible (::a.b.c.d)
        val isIpv4Mapped = (0 until 10).all { bytes[it].toInt() == 0 } &&
            bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
        if (isIpv4Mapped) {
            val v4 = InetAddress.getByAddress(bytes.copyOfRange(12, 16))
            return isPublicIp(v4)
        }
        // Unique Local Addresses fc00::/7
        val firstByte = bytes[0].toInt() and 0xFF
        if ((firstByte and 0xFE) == 0xFC) return false
        // Link-local fe80::/10
        val secondByte = bytes[1].toInt() and 0xFF
        if (firstByte == 0xFE && (secondByte and 0xC0) == 0x80) return false
        // Documentation 2001:db8::/32
        if (firstByte == 0x20 && secondByte == 0x01 &&
            (bytes[2].toInt() and 0xFF) == 0x0D && (bytes[3].toInt() and 0xFF) == 0xB8
        ) {
            return false
        }
        return true
    }
}
