package app.cosmistream.iptv

import app.cosmistream.net.SafeHttp
import app.cosmistream.player.StreamResolver
import org.w3c.dom.Element
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

class M3uIptvProvider(
    private val http: HttpClient = SafeHttp.newClient()
) : IptvProvider {

    override suspend fun channels(source: IptvSource): List<IptvChannel> {
        val res = getBytes(source.playlistUrl, source.userAgent, SafeHttp.DEFAULT_MAX_BYTES, allowGzip = true)
        return parseM3u(res.toString(StandardCharsets.UTF_8))
    }

    override suspend fun epg(source: IptvSource): List<EpgProgramme> {
        val url = source.epgUrl ?: return emptyList()
        val xmlBytes = getBytes(url, source.userAgent, SafeHttp.EPG_MAX_BYTES, allowGzip = true)
        return parseXmltv(xmlBytes)
    }

    private suspend fun getBytes(
        url: String,
        userAgent: String?,
        maxBytes: Long,
        allowGzip: Boolean
    ): ByteArray {
        val uri = SafeHttp.validateHttpUrl(url)
        val builder = HttpRequest.newBuilder(uri)
            .timeout(SafeHttp.DEFAULT_REQUEST_TIMEOUT)
            .GET()
        if (!userAgent.isNullOrBlank()) {
            builder.header("User-Agent", SafeHttp.sanitizeHeaderValue(userAgent, "User-Agent"))
        }
        return SafeHttp.sendBytes(
            client = http,
            request = builder.build(),
            maxBytes = maxBytes,
            requireSuccess = true,
            allowGzip = allowGzip
        ).bytes
    }

    internal companion object {
        private val ATTR_REGEX = Regex("""([A-Za-z0-9_-]+)="([^"]*)"""")
        private val XMLTV_TIME_REGEX = Regex("""(\d{14})\s*(Z|[+-]\d{4})?""")
        private val XMLTV_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmmssxx")

        fun parseM3u(text: String): List<IptvChannel> {
            val out = mutableListOf<IptvChannel>()
            var attrs: Map<String, String> = emptyMap()
            var name = ""
            text.lineSequence()
                .map(String::trim)
                .filter(String::isNotEmpty)
                .forEach { line ->
                    if (line.startsWith("#EXTINF", ignoreCase = true)) {
                        val (header, title) = splitExtInf(line)
                        attrs = parseAttrs(header)
                        name = title
                    } else if (!line.startsWith("#") && name.isNotBlank()) {
                        val safeUrl = runCatching { StreamResolver.validateStreamUrl(line) }.getOrNull()
                        if (safeUrl != null) {
                            val id = attrs["tvg-id"]?.takeIf(String::isNotBlank)
                                ?: stableHash(safeUrl)
                            val safeLogo = attrs["tvg-logo"]?.let {
                                runCatching { SafeHttp.validateHttpUrl(it).toString() }.getOrNull()
                            }
                            out += IptvChannel(
                                id = id,
                                name = name,
                                streamUrl = safeUrl,
                                group = attrs["group-title"]?.takeIf(String::isNotBlank),
                                logoUrl = safeLogo,
                                tvgId = attrs["tvg-id"]?.takeIf(String::isNotBlank),
                                tvgName = attrs["tvg-name"]?.takeIf(String::isNotBlank),
                                catchup = attrs["catchup"]?.takeIf(String::isNotBlank),
                                catchupSource = attrs["catchup-source"]?.takeIf(String::isNotBlank)
                            )
                        }
                        attrs = emptyMap()
                        name = ""
                    }
                }
            return out
        }

        fun parseXmltv(rawBytes: ByteArray): List<EpgProgramme> {
            val xmlBytes = if (rawBytes.size >= 2 &&
                rawBytes[0] == 0x1f.toByte() &&
                rawBytes[1] == 0x8b.toByte()
            ) {
                GZIPInputStream(rawBytes.inputStream()).use {
                    SafeHttp.readBounded(it, SafeHttp.EPG_MAX_BYTES)
                }
            } else {
                rawBytes
            }

            val factory = DocumentBuilderFactory.newInstance().apply {
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                setFeature("http://xml.org/sax/features/external-general-entities", false)
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
                setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
                isXIncludeAware = false
                isExpandEntityReferences = false
                runCatching { setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "") }
                runCatching { setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "") }
            }

            val doc = factory.newDocumentBuilder().parse(xmlBytes.inputStream())
            val nodes = doc.getElementsByTagName("programme")
            val out = mutableListOf<EpgProgramme>()
            for (i in 0 until nodes.length) {
                val e = nodes.item(i) as? Element ?: continue
                val channel = e.getAttribute("channel").takeIf(String::isNotBlank) ?: continue
                val start = parseXmltvTime(e.getAttribute("start")) ?: continue
                val stop = parseXmltvTime(e.getAttribute("stop")) ?: continue
                val title = e.getElementsByTagName("title").item(0)?.textContent?.trim()
                    ?.takeIf(String::isNotEmpty) ?: continue
                val desc = e.getElementsByTagName("desc").item(0)?.textContent?.trim()
                    ?.takeIf(String::isNotEmpty)
                out += EpgProgramme(channel, start, stop, title, desc)
            }
            return out
        }

        internal fun splitExtInf(line: String): Pair<String, String> {
            var inQuotes = false
            for (i in line.indices) {
                when (line[i]) {
                    '"' -> inQuotes = !inQuotes
                    ',' -> if (!inQuotes) {
                        return line.substring(0, i) to line.substring(i + 1).trim()
                    }
                }
            }
            return line to ""
        }

        private fun parseAttrs(header: String): Map<String, String> =
            ATTR_REGEX.findAll(header).associate { it.groupValues[1] to it.groupValues[2] }

        internal fun parseXmltvTime(value: String): Long? {
            val match = XMLTV_TIME_REGEX.find(value.trim()) ?: return null
            val base = match.groupValues[1]
            val rawOffset = match.groupValues.getOrNull(2)?.takeIf(String::isNotBlank)
            val offset = when (rawOffset) {
                null, "Z" -> "+0000"
                else -> rawOffset
            }
            return runCatching {
                OffsetDateTime.parse(base + offset, XMLTV_FORMATTER).toInstant().toEpochMilli()
            }.getOrNull()
        }

        private fun stableHash(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(value.toByteArray(StandardCharsets.UTF_8))
            return digest.take(8).joinToString("") { "%02x".format(it) }
        }
    }
}
