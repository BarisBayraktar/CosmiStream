package app.cosmistream.net

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * SSRF guard: classifies IP addresses and validates outbound URLs so that untrusted endpoints
 * (Stremio add-ons, search providers, IntroDB, IPTV playlists, redirects returned by any of them)
 * cannot make the app talk to loopback, link-local, private/CGNAT/ULA, multicast or other
 * special-purpose ranges, including IPv4 addresses smuggled inside IPv6 (IPv4-mapped,
 * IPv4-compatible, 6to4, Teredo, NAT64).
 *
 * Limitation: the JDK HTTP client resolves the host again when it connects, so a hostile DNS
 * server with a near-zero TTL could still rebind between our check and the connect. The check
 * blocks the common attacks (literal private IPs, names that resolve to private IPs, redirects).
 */
internal object NetworkAddressPolicy {

    /** Resolver hook; replaced in tests. */
    @Volatile
    internal var resolver: (String) -> Array<InetAddress> = { host -> InetAddress.getAllByName(host) }

    /** True if [addr] is anything other than a globally routable unicast address. */
    fun isNonPublic(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress || addr.isMulticastAddress
        ) {
            return true
        }
        val b = addr.address
        return when (addr) {
            is Inet4Address -> isNonPublicV4(b)
            is Inet6Address -> isNonPublicV6(b)
            else -> true
        }
    }

    private fun u(b: Byte): Int = b.toInt() and 0xff

    internal fun isNonPublicV4(b: ByteArray): Boolean {
        if (b.size != 4) return true
        val a0 = u(b[0])
        val a1 = u(b[1])
        val a2 = u(b[2])
        return when {
            a0 == 0 -> true // 0.0.0.0/8 "this network"
            a0 == 10 -> true // RFC1918
            a0 == 127 -> true // loopback
            a0 == 100 && a1 in 64..127 -> true // CGNAT 100.64.0.0/10
            a0 == 169 && a1 == 254 -> true // link-local
            a0 == 172 && a1 in 16..31 -> true // RFC1918
            a0 == 192 && a1 == 168 -> true // RFC1918
            a0 == 192 && a1 == 0 && a2 == 0 -> true // IETF protocol assignments
            a0 == 192 && a1 == 0 && a2 == 2 -> true // TEST-NET-1
            a0 == 198 && (a1 == 18 || a1 == 19) -> true // benchmarking 198.18.0.0/15
            a0 == 198 && a1 == 51 && a2 == 100 -> true // TEST-NET-2
            a0 == 203 && a1 == 0 && a2 == 113 -> true // TEST-NET-3
            a0 >= 224 -> true // multicast, reserved 240/4, broadcast
            else -> false
        }
    }

    internal fun isNonPublicV6(b: ByteArray): Boolean {
        if (b.size != 16) return true
        // ::/128 unspecified, ::1 loopback, ::a.b.c.d IPv4-compatible (deprecated) -> check embedded v4.
        if ((0 until 12).all { b[it] == 0.toByte() }) {
            val v4 = b.copyOfRange(12, 16)
            return v4.all { it == 0.toByte() } || isNonPublicV4(v4) ||
                (v4[0] == 0.toByte() && v4[1] == 0.toByte() && v4[2] == 0.toByte()) // ::1 and friends
        }
        // ::ffff:a.b.c.d IPv4-mapped.
        if ((0 until 10).all { b[it] == 0.toByte() } && u(b[10]) == 0xff && u(b[11]) == 0xff) {
            return isNonPublicV4(b.copyOfRange(12, 16))
        }
        val b0 = u(b[0])
        val b1 = u(b[1])
        return when {
            b0 == 0xff -> true // multicast ff00::/8
            (b0 and 0xfe) == 0xfc -> true // ULA fc00::/7
            b0 == 0xfe && (b1 and 0xc0) == 0x80 -> true // link-local fe80::/10
            b0 == 0xfe && (b1 and 0xc0) == 0xc0 -> true // site-local fec0::/10 (deprecated)
            b0 == 0x20 && b1 == 0x01 && u(b[2]) == 0x0d && u(b[3]) == 0xb8 -> true // 2001:db8::/32 docs
            // Teredo 2001:0000::/32: server v4 at bytes 4..7, client v4 = ~bytes 12..15.
            b0 == 0x20 && b1 == 0x01 && b[2] == 0.toByte() && b[3] == 0.toByte() -> {
                val server = b.copyOfRange(4, 8)
                val client = ByteArray(4) { (b[12 + it].toInt() xor 0xff).toByte() }
                isNonPublicV4(server) || isNonPublicV4(client)
            }
            // 6to4 2002::/16: embedded v4 at bytes 2..5.
            b0 == 0x20 && b1 == 0x02 -> isNonPublicV4(b.copyOfRange(2, 6))
            // NAT64 well-known prefix 64:ff9b::/96 and local-use 64:ff9b:1::/48.
            b0 == 0x00 && b1 == 0x64 && u(b[2]) == 0xff && u(b[3]) == 0x9b -> isNonPublicV4(b.copyOfRange(12, 16))
            // 100::/64 discard-only.
            b0 == 0x01 && b1 == 0x00 && (2 until 8).all { b[it] == 0.toByte() } -> true
            else -> false
        }
    }

    /** Strips IPv6 brackets from a URI host. */
    fun bareHost(host: String): String =
        if (host.startsWith("[") && host.endsWith("]")) host.substring(1, host.length - 1) else host

    /** Hostnames that must never be fetched from untrusted input regardless of DNS. */
    private fun isLocalName(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
            h.endsWith(".internal") || h.endsWith(".home.arpa") || h == "metadata.google.internal"
    }

    /**
     * Validates the scheme (http/https) and host, resolves the host and returns true if it points
     * at a non-public address. Throws [IllegalArgumentException] for a
     * malformed URL or, when [allowPrivate] is false, for any non-public target.
     */
    fun checkUrl(uri: URI, allowPrivate: Boolean): Boolean {
        val scheme = uri.scheme?.lowercase()
        require(scheme == "http" || scheme == "https") { "Unsupported URL scheme: ${uri.scheme}" }
        val rawHost = uri.host
        require(!rawHost.isNullOrBlank()) { "URL must include a host" }
        val host = bareHost(rawHost)
        val localName = isLocalName(host)
        if (localName && !allowPrivate) {
            throw IllegalArgumentException("Blocked request to local host name")
        }
        val addrs = try {
            resolver(host)
        } catch (e: Exception) {
            throw IllegalArgumentException("Cannot resolve host", e)
        }
        require(addrs.isNotEmpty()) { "Cannot resolve host" }
        val nonPublic = localName || addrs.any { isNonPublic(it) }
        if (nonPublic && !allowPrivate) {
            throw IllegalArgumentException("Blocked request to a private or reserved network address")
        }
        return nonPublic
    }
}
