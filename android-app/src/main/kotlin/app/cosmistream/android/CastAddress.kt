package app.cosmistream.android

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * A receiver's address typed by hand. The Chromecast socket trusts any certificate (receivers sign their own), so it
 * only goes to addresses of the local network.
 */
object CastAddress {
    /** "host", "host:port", "[v6]:port" or a bare IPv6 address; the port is null when not given. */
    fun parse(typed: String): Pair<String, Int?> {
        val s = typed.trim().removePrefix("http://").removePrefix("https://").trimEnd('/')
        fun port(p: String) = p.toIntOrNull()?.takeIf { it in 1..65535 }
        return when {
            s.startsWith("[") -> s.substringAfter('[').substringBefore(']') to port(s.substringAfter("]:", ""))
            s.count { it == ':' } > 1 -> s to null
            else -> s.substringBefore(':') to port(s.substringAfter(':', ""))
        }
    }

    /** Loopback, link-local, RFC 1918 or IPv6 unique local (fc00::/7). */
    fun isLocal(a: InetAddress): Boolean = a.isLoopbackAddress || a.isLinkLocalAddress ||
        (a is Inet4Address && a.isSiteLocalAddress) ||
        (a is Inet6Address && (a.address[0].toInt() and 0xfe) == 0xfc)

    /**
     * The address to connect to for [host]: resolved once, so the name can't point elsewhere at connect time. Null when
     * it isn't on the local network or can't be looked up. Blocking.
     */
    fun resolveLocal(host: String): String? {
        val all = runCatching { InetAddress.getAllByName(host) }.getOrNull()
        return all?.takeIf { a -> a.isNotEmpty() && a.all(::isLocal) }?.first()?.hostAddress
    }
}
