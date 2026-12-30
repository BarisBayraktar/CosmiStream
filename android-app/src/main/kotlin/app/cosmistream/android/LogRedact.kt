package app.cosmistream.android

/**
 * Strips secrets from text before it goes to logcat: URL query strings, user-info and inner path segments
 * (Stremio add-on configs, Xtream `/user/pass/` paths and push endpoints carry keys there), `key=value`
 * tokens and Authorization headers. Logcat can be read by bug-report tools and adb, so log [text] / [url] /
 * [err] instead of raw URLs or exception messages.
 */
internal object LogRedact {
    private val URL_RE = Regex("""(?i)\b([a-z][a-z0-9+.\-]*://)([^\s/?#@]*@)?([^\s/?#]*)([^\s?#]*)(\?[^\s#]*)?(#\S*)?""")
    private val KV_RE = Regex(
        """(?i)\b(api[_-]?key|apikey|access[_-]?token|refresh[_-]?token|token|password|passwd|pass|pwd|secret|auth|key|sig|signature|x-emby-token|x-mediabrowser-token|username|user|mac)=(["']?)([^&\s"',;]+)"""
    )
    private val AUTH_RE = Regex("""(?i)\b(authorization|x-emby-token|x-mediabrowser-token|x-cosmistream-device-key)(\s*[:=]\s*)(bearer\s+|basic\s+|mediabrowser\s+)?([^\s,;"']+)""")
    /** Secrets in JSON text (a parser's exception message quotes the server's whole answer). */
    private val JSON_RE = Regex(
        """(?i)"(access_?token|refresh_?token|token|password|passwd|secret|client_secret|device_code|api_?key|mac)"(\s*:\s*)"[^"]*(?:"|$)"""
    )
    private val BEARER_RE = Regex("""(?i)\b(bearer)\s+[A-Za-z0-9._~+/=-]{8,}""")
    /** Hardware addresses: a Stalker portal's sign-in. */
    private val MAC_RE = Regex("""(?i)\b(?:[0-9a-f]{2}(?::|%3a)){5}[0-9a-f]{2}\b""")
    /** Magnet links can carry a private tracker's passkey. */
    private val MAGNET_RE = Regex("""(?i)magnet:\?\S+""")

    /** Redacts a single URL / URI string: keeps scheme, host and the last path segment only. */
    fun url(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        return text(raw)
    }

    /** Redacts every URL and token-looking `key=value` inside [raw]. */
    fun text(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        var s = URL_RE.replace(raw) { m ->
            val scheme = m.groupValues[1]
            val host = m.groupValues[3]
            val path = m.groupValues[4]
            val query = m.groupValues[5]
            val segments = path.split('/').filter { it.isNotEmpty() }
            val shownPath = when {
                segments.isEmpty() -> path
                segments.size == 1 -> "/" + segments[0].take(48)
                else -> "/…/" + segments.last().take(48)
            }
            buildString {
                append(scheme)
                if (m.groupValues[2].isNotEmpty()) append("***@")
                append(host)
                append(shownPath)
                if (query.isNotEmpty()) append("?…")
            }
        }
        s = AUTH_RE.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + m.groupValues[3] + "***" }
        s = KV_RE.replace(s) { m -> m.groupValues[1] + "=" + m.groupValues[2] + "***" }
        s = JSON_RE.replace(s) { m -> "\"" + m.groupValues[1] + "\"" + m.groupValues[2] + "\"***\"" }
        s = BEARER_RE.replace(s) { m -> m.groupValues[1] + " ***" }
        s = MAC_RE.replace(s, "<mac>")
        s = MAGNET_RE.replace(s, "magnet:?…")
        return s
    }

    /** `ExceptionClass: redacted message` (no stack trace, whose messages may carry URLs). */
    fun err(t: Throwable?): String {
        if (t == null) return ""
        val msg = t.message
        return t.javaClass.simpleName + if (msg.isNullOrBlank()) "" else ": " + text(msg)
    }
}
