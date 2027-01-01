package app.cosmistream.android

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/*
 * Pure (Android-free apart from org.json) logic for online subtitles from Stremio subtitle add-ons: request URLs,
 * manifest / response parsing, language codes and preferences, grouping for the player's panel and the auto-load
 * pick. Covered by SubtitlesCoreTest.
 */

/** One subtitle offered by an add-on. [lang] is a normalised ISO 639-2/T code ("tur", "eng", "pob"). */
internal data class OnlineSubtitle(
    val id: String,
    val url: String,
    val lang: String,
    /** Add-on name ("OpenSubtitles v3"). */
    val source: String,
    /** Release / file name when the add-on gives one. */
    val release: String? = null,
    /** The add-on matched it by the playing file's hash. */
    val hashMatch: Boolean = false
) {
    /** Stable key across add-ons. */
    val key: String get() = "$source|$id|$url"
}

internal object SubtitlesCore {
    const val OPENSUBTITLES_V3 = "https://opensubtitles-v3.strem.io/manifest.json"
    const val OPENSUBTITLES_NAME = "OpenSubtitles v3"
    const val DEFAULT_MAX_PER_LANGUAGE = 5

    /** ISO 639-2/B (bibliographic) codes some add-ons use -> the /T codes Java's Locale reports. */
    private val B_TO_T = mapOf(
        "alb" to "sqi", "arm" to "hye", "baq" to "eus", "bur" to "mya", "chi" to "zho", "cze" to "ces", "dut" to "nld",
        "fre" to "fra", "geo" to "kat", "ger" to "deu", "gre" to "ell", "ice" to "isl", "mac" to "mkd", "mao" to "mri",
        "may" to "msa", "per" to "fas", "rum" to "ron", "slo" to "slk", "tib" to "bod", "wel" to "cym",
        // OpenSubtitles' own spellings
        "scc" to "srp", "scr" to "hrv"
    )

    private val ISO3_TO_2: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (two in Locale.getISOLanguages()) {
            @Suppress("DEPRECATION")
            runCatching { Locale(two).isO3Language }.getOrNull()?.takeIf { it.isNotBlank() }?.let { m.putIfAbsent(it.lowercase(Locale.ROOT), two) }
        }
        m
    }

    /** Codes Java doesn't know but subtitle sites use, with English names. */
    private val SPECIAL_NAMES = mapOf(
        "pob" to "Portuguese (Brazil)", "pb" to "Portuguese (Brazil)", "zht" to "Chinese (Traditional)", "zhe" to "Chinese (bilingual)",
        "spn" to "Spanish (Latin America)", "ea" to "Spanish (Latin America)", "mne" to "Montenegrin", "sme" to "Northern Sami"
    )

    /**
     * Normalises a language code to lower-case ISO 639-2/T: "en" / "eng" / "EN-us" -> "eng", "ger" -> "deu", "pt-BR" -> "pob".
     * Unknown codes are kept (lower-cased) so they still group; blank -> "und".
     */
    fun normalizeLang(raw: String?): String {
        val c = raw?.trim()?.lowercase(Locale.ROOT)?.replace('_', '-') ?: return "und"
        if (c.isEmpty()) return "und"
        if (c == "pt-br" || c == "pb" || c == "pob") return "pob"
        val base = c.substringBefore('-')
        B_TO_T[base]?.let { return it }
        if (base.length == 2) {
            @Suppress("DEPRECATION")
            val iso3 = runCatching { Locale(base).isO3Language }.getOrNull()
            if (!iso3.isNullOrBlank()) return iso3.lowercase(Locale.ROOT)
        }
        return base
    }

    /** English (or [display]-language) name of a normalised code. */
    fun languageName(code: String, display: Locale = Locale.getDefault()): String {
        val c = normalizeLang(code)
        SPECIAL_NAMES[c]?.let { return it }
        if (c == "und") return "Unknown"
        // Display names are reliable for 2-letter codes on every JVM / Android version.
        @Suppress("DEPRECATION")
        val name = runCatching { Locale(ISO3_TO_2[c] ?: c).getDisplayLanguage(display) }.getOrNull()
        return if (name.isNullOrBlank() || name.equals(c, ignoreCase = true)) c.uppercase(Locale.ROOT)
        else name.replaceFirstChar { it.titlecase(display) }
    }

    /** Default preference: the device language, then English. */
    fun defaultPreferred(device: Locale = Locale.getDefault()): List<String> =
        listOf(normalizeLang(device.language), "eng").filter { it != "und" }.distinct()

    fun encodePreferred(codes: List<String>): String = codes.joinToString(",")

    fun decodePreferred(raw: String?, device: Locale = Locale.getDefault()): List<String> {
        if (raw == null) return defaultPreferred(device)
        return raw.split(',').map { normalizeLang(it) }.filter { it != "und" }.distinct()
    }

    /** Languages offered in the preference editor (normalised codes), in a sensible order. */
    val COMMON_LANGUAGES = listOf(
        "eng", "tur", "spa", "fra", "deu", "ita", "por", "pob", "rus", "ara", "nld", "pol", "swe", "nor", "dan", "fin",
        "ell", "heb", "hun", "ces", "slk", "ron", "bul", "hrv", "srp", "slv", "bos", "ukr", "fas", "hin", "ind", "msa",
        "tha", "vie", "zho", "jpn", "kor", "est", "lav", "lit", "isl", "kat", "aze", "kaz", "sqi", "mkd", "cat", "eus", "glg"
    )

    /** `manifest.json` -> true when the add-on serves the `subtitles` resource (string or `{name:"subtitles"}` entries). */
    fun manifestHasSubtitles(manifest: JSONObject?): Boolean {
        val res = manifest?.optJSONArray("resources") ?: return false
        for (i in 0 until res.length()) {
            val r = res.opt(i)
            val name = when (r) {
                is String -> r
                is JSONObject -> r.optString("name")
                else -> null
            }
            if (name == "subtitles") return true
        }
        return false
    }

    fun manifestName(manifest: JSONObject?, fallback: String): String = manifest?.optString("name")?.takeIf { it.isNotBlank() } ?: fallback

    /** "https://host/path/manifest.json" -> "https://host/path". */
    fun baseOf(manifestUrl: String): String = manifestUrl.trim().removeSuffix("/manifest.json").removeSuffix("/")

    /**
     * `{base}/subtitles/{type}/{id}.json`, or with extra properties (videoHash, videoSize, filename)
     * `{base}/subtitles/{type}/{id}/videoHash=…&videoSize=….json`. [videoId] is "tt…" or "tt…:S:E".
     */
    fun requestUrl(manifestUrl: String, type: String, videoId: String, extra: Map<String, String> = emptyMap()): String {
        val base = baseOf(manifestUrl)
        val id = enc(videoId).replace("%3A", ":")
        val extras = extra.filterValues { it.isNotBlank() }.entries.joinToString("&") { (k, v) -> enc(k) + "=" + enc(v) }
        return if (extras.isEmpty()) "$base/subtitles/$type/$id.json" else "$base/subtitles/$type/$id/$extras.json"
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    /** `{"subtitles":[{id, url, lang, …}]}` -> subtitles with http(s) URLs. */
    fun parseResponse(body: JSONObject?, source: String): List<OnlineSubtitle> {
        val arr: JSONArray = body?.optJSONArray("subtitles") ?: return emptyList()
        val out = ArrayList<OnlineSubtitle>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            if (!url.startsWith("https://") && !url.startsWith("http://")) continue
            if (!seen.add(url)) continue
            val release = listOf("movieReleaseName", "subtitleFileName", "title").map { o.optString(it).trim() }
                .firstOrNull { it.isNotEmpty() && it != "null" }
            out += OnlineSubtitle(o.optString("id").ifBlank { url }, url, normalizeLang(o.optString("lang")), source, release,
                hashMatch = o.optString("m") == "h")
        }
        return out
    }

    /**
     * Groups subtitles by language for the player's panel: [preferred] languages first in their order, then the rest by
     * name. Each group keeps the add-ons' order (their ranking) and at most [maxPerLanguage] entries (0 = all).
     */
    fun group(subs: List<OnlineSubtitle>, preferred: List<String>, maxPerLanguage: Int, display: Locale = Locale.getDefault(),
              playing: String? = null): List<Pair<String, List<OnlineSubtitle>>> {
        val byLang = LinkedHashMap<String, MutableList<OnlineSubtitle>>()
        // Within a language: hash matches, then the subtitles made for the playing release, then the add-ons' order.
        for (s in ranked(subs, playing)) byLang.getOrPut(s.lang) { ArrayList() } += s
        val pref = preferred.map { normalizeLang(it) }
        val ordered = pref.filter { it in byLang } +
            byLang.keys.filter { it !in pref }.sortedBy { languageName(it, display).lowercase(display) }
        return ordered.map { lang ->
            val list = byLang.getValue(lang)
            lang to if (maxPerLanguage > 0) list.take(maxPerLanguage) else list
        }
    }

    /**
     * Auto-load: nothing when the stream already has a subtitle track in a preferred language ([embeddedLangs], any
     * code style); otherwise the first result of the first preferred language that has results.
     */
    fun pickAuto(subs: List<OnlineSubtitle>, preferred: List<String>, embeddedLangs: Collection<String?>,
                 playing: String? = null): OnlineSubtitle? {
        val pref = preferred.map { normalizeLang(it) }
        if (pref.isEmpty()) return null
        val embedded = embeddedLangs.filterNotNull().map { normalizeLang(it) }.toSet()
        if (pref.any { it in embedded }) return null
        val order = ranked(subs, playing)
        for (lang in pref) order.firstOrNull { it.lang == lang }?.let { return it }
        return null
    }

    private val CUE = Regex("""-->|^Dialogue:|^\{\d+\}\{\d+\}""", RegexOption.MULTILINE)

    /**
     * True for a file that is a message and not subtitles: some add-ons answer "nothing found" (or "sign in", "limit
     * reached") with a subtitle of a line or two that says so, which would sit on the picture.
     */
    fun isMessageOnly(file: ByteArray): Boolean {
        // UTF-16 text has a zero in every other byte: dropping them leaves the plain marks looked for here.
        val text = String(if (file.any { it == 0.toByte() }) file.filter { it != 0.toByte() }.toByteArray() else file, Charsets.ISO_8859_1)
        return CUE.findAll(text).take(MESSAGE_MAX_CUES + 1).count() <= MESSAGE_MAX_CUES
    }

    private const val MESSAGE_MAX_CUES = 4

    /** Hash matches first, then by how well the release fits [playing] (stable: the add-ons' order breaks ties). */
    fun ranked(subs: List<OnlineSubtitle>, playing: String?): List<OnlineSubtitle> =
        subs.sortedWith(compareBy<OnlineSubtitle> { !it.hashMatch }.thenByDescending { releaseMatch(playing, it.release) })

    /** Words of a release name that tell releases apart: source, resolution, codec, edition, group. */
    private val RELEASE_TAGS = setOf("bluray", "bdrip", "brrip", "bdremux", "remux", "webdl", "webrip", "web", "hdtv",
        "dvdrip", "dvd", "hdrip", "amzn", "nf", "dsnp", "hmax", "atvp", "hulu", "pcok", "2160p", "1080p", "720p", "480p",
        "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "hdr", "dv", "extended", "unrated", "directors",
        "theatrical", "imax", "remastered", "proper", "repack")

    /** How well a subtitle's release name fits the playing file's (0..1): shared tags, the release group most. */
    fun releaseMatch(playing: String?, release: String?): Double {
        if (playing.isNullOrBlank() || release.isNullOrBlank()) return 0.0
        val a = releaseWords(playing)
        val b = releaseWords(release)
        if (a.isEmpty() || b.isEmpty()) return 0.0
        var score = 0.0
        var max = 0.0
        for (w in a) {
            if (w !in RELEASE_TAGS) continue
            max += 1
            if (w in b) score += 1
        }
        max += 3
        val ga = a.last()
        if (ga.length > 1 && ga == b.last() && ga !in RELEASE_TAGS) score += 3
        return score / max
    }

    private fun releaseWords(name: String): List<String> =
        name.lowercase(Locale.ROOT).replace(Regex("""\.(mkv|mp4|avi|m4v|webm|ts|mov|srt|vtt|ass|ssa|sub)$"""), "")
            .replace("web-dl", "webdl").replace("web dl", "webdl").replace("h.264", "h264").replace("h.265", "h265")
            .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }

    /** The video file name at the end of a stream URL ("…/Movie.2019.1080p.WEB-DL.mkv"), or null. */
    fun fileNameOfUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val path = runCatching { java.net.URI(url.trim()).path }.getOrNull() ?: return null
        val last = path.substringAfterLast('/')
        return last.takeIf { it.length > 8 && Regex("""(?i).+\.(mkv|mp4|avi|m4v|webm|mov)""").matches(it) }
    }

    /** File extension for downloaded subtitle text, by content (mpv also sniffs, but libass wants .ass for styling). */
    fun extensionFor(head: String, url: String): String {
        val t = head.trimStart('﻿', ' ', '\n', '\r', '\t')
        return when {
            t.startsWith("WEBVTT") -> "vtt"
            t.startsWith("[Script Info]", ignoreCase = true) -> "ass"
            url.substringBefore('?').lowercase(Locale.ROOT).endsWith(".ass") -> "ass"
            url.substringBefore('?').lowercase(Locale.ROOT).endsWith(".ssa") -> "ssa"
            else -> "srt"
        }
    }
}
