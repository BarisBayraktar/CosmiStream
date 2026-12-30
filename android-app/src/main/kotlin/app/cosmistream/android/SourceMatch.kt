package app.cosmistream.android

import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * What tells one CloudStream / Kodi / torrent-search / web row from the others, without its (signed, expiring) link:
 * enough to find the same choice again in a freshly asked list, for this episode or the next one.
 */
internal data class SourceTraits(
    /** A stable address of the item ([SourceMatch.stableIdentity]); "" when it has none. */
    val identity: String = "",
    val label: String = "",
    val quality: String = "",
    /** The plugin's source / server name, or the uploader's channel. */
    val source: String = "",
    val type: String = "",
    val languages: List<String> = emptyList(),
    val matchedTitle: String = "",
    val infoHash: String = "",
    /** It was the provider's only link: a single one next time is taken for it. */
    val only: Boolean = false,
    /** The file's size in bytes, when known. */
    val size: Long = 0L
)

internal object SourceMatch {
    /**
     * The candidate that continues [previous], or null (then the viewer picks from the list). For the next episode
     * ([nextEpisode]) addresses and torrents are another episode's: only the link's name, quality and source count,
     * and the torrent just watched is never taken again (a season pack would replay the same file).
     */
    fun <T> pick(previous: SourceTraits, candidates: List<T>, nextEpisode: Boolean, traits: (T) -> SourceTraits): T? {
        val all = candidates.map { it to traits(it) }.filter { (_, t) ->
            !(nextEpisode && previous.infoHash.isNotEmpty() && t.infoHash.equals(previous.infoHash, ignoreCase = true))
        }
        fun best(list: List<Pair<T, SourceTraits>>): T? = list.maxByOrNull { (_, t) -> closeness(previous, t) }?.first
        val label = labelKey(previous.label)
        if (!nextEpisode) {
            if (previous.infoHash.isNotEmpty()) best(all.filter { it.second.infoHash.equals(previous.infoHash, true) })?.let { return it }
            // One address can carry several servers: the name decides between them.
            if (previous.identity.isNotEmpty()) {
                best(all.filter { it.second.identity == previous.identity && labelKey(it.second.label) == label })?.let { return it }
                all.filter { it.second.identity == previous.identity }.singleOrNull()?.let { return it.first }
            }
        }
        // Dubbed stays dubbed, subtitled stays subtitled.
        val fitting = all.filter { (_, t) ->
            (previous.languages.isEmpty() || t.languages.isEmpty() || t.languages.any { it in previous.languages }) &&
                t.quality.equals(previous.quality, ignoreCase = true)
        }
        if (label.isNotEmpty()) best(fitting.filter { labelKey(it.second.label) == label })?.let { return it }
        val source = labelKey(previous.source)
        if (source.isNotEmpty()) {
            best(fitting.filter { labelKey(it.second.source) == source && it.second.type == previous.type })?.let { return it }
        }
        if (previous.only) fitting.singleOrNull()?.takeIf { candidates.size == 1 }?.let { return it.first }
        return null
    }

    private fun closeness(a: SourceTraits, b: SourceTraits): Int =
        (if (labelKey(a.label) == labelKey(b.label)) 8 else 0) + (if (labelKey(a.source) == labelKey(b.source)) 4 else 0) +
            (if (a.languages.toSet() == b.languages.toSet()) 2 else 0) + (if (a.type == b.type) 1 else 0) +
            (if (a.matchedTitle.equals(b.matchedTitle, ignoreCase = true)) 4 else 0) +
            (if (a.size > 0L && a.size == b.size) 16 else 0)

    /**
     * The add-on stream that continues [previous]: for the same episode the same torrent file or video; then the same
     * binge group (the same add-on first); then the same add-on's link of the same name, quality and language.
     */
    fun <T> pickAddon(previous: LastSource, candidates: List<T>, nextEpisode: Boolean, memoryOf: (T) -> LastSource): T? {
        val all = candidates.map { it to memoryOf(it) }
        fun best(list: List<Pair<T, LastSource>>): T? = list.maxByOrNull { closeness(previous.traits, it.second.traits) }?.first
        val own = all.filter { it.second.addon == previous.addon }
        if (!nextEpisode) {
            if (previous.infoHash != null) {
                best(own.filter { it.second.infoHash == previous.infoHash && it.second.fileIdx == previous.fileIdx })?.let { return it }
            }
            if (previous.ytId != null) best(own.filter { it.second.ytId == previous.ytId })?.let { return it }
        }
        if (previous.group.isNotEmpty()) {
            val grouped = all.filter { it.second.group == previous.group }
            best(grouped.filter { it.second.addon == previous.addon }.ifEmpty { grouped })?.let { return it }
        }
        return pick(previous.traits, own, nextEpisode) { it.second.traits }?.first
    }

    private val ADDRESS = Regex("""\S*://\S*""")

    /** [text] without any address in it. */
    fun noAddress(text: String): String = if ("://" in text) text.replace(ADDRESS, " ").trim() else text

    /** How names are kept and compared: no addresses, then [labelKey]. */
    fun normalised(text: String): String = labelKey(noAddress(text))

    /** A binge group as a short hash: it only ever has to be equal or not. */
    fun groupKey(group: String?): String = if (group.isNullOrEmpty()) "" else
        java.security.MessageDigest.getInstance("SHA-256").digest(group.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /**
     * A site's own id of an item: its page address without the scheme and host (mirrors and moves don't matter) and
     * without volatile or secret query parts.
     */
    fun pageKey(url: String): String {
        val clean = stableIdentity(url)
        if (clean.isEmpty()) return ""
        val rest = clean.substringAfter("://")
        val slash = rest.indexOf('/')
        return if (slash < 0) "" else rest.substring(slash).trimEnd('/')
    }

    /** The one host of each site; PeerTube has many, so its host is part of the item's id. */
    private val SITE_HOSTS = mapOf(
        "docs" to "ihavenotv.com", "cartoons" to "www.supercartoons.net", "YouTube" to "www.youtube.com",
        "Dailymotion" to "www.dailymotion.com", "Odysee" to "odysee.com", "Bilibili" to "www.bilibili.com",
        "Mail.ru" to "my.mail.ru", "OK.ru" to "ok.ru", "Internet Archive" to "archive.org", "BitChute" to "www.bitchute.com")

    private val YOUTUBE_ID = Regex("""(?:[?&]v=|youtu\.be/|/shorts/|/live/|/embed/)([A-Za-z0-9_-]{11})""")

    /** Whether the channel list row [row] (maybe "12  Name") is the channel [name]. */
    fun isChannel(row: String, name: String): Boolean =
        name.isNotEmpty() && (noAddress(row) == noAddress(name) || noAddress(row).endsWith("  " + noAddress(name)))

    /** What is kept of [site]'s page [url]. */
    fun pageRef(site: String, url: String): String =
        // A YouTube video is its id, whatever form the address had.
        if (site == "YouTube" && YOUTUBE_ID.containsMatchIn(url)) "/watch?v=" + YOUTUBE_ID.find(url)!!.groupValues[1]
        else if (site in SITE_HOSTS) pageKey(url) else stableIdentity(url).substringAfter("://", "").trimEnd('/')

    /** The page [ref] names, to ask the site again; null without one. */
    fun sitePage(site: String, ref: String): String? =
        if (ref.isEmpty()) null else "https://" + (SITE_HOSTS[site]?.let { it + ref } ?: ref)

    /** Whether the list's add-on row [row] is the choice [last] was. */
    fun sameAddonChoice(last: LastSource, row: LastSource): Boolean {
        if (last.addon != row.addon) return false
        if (last.infoHash != null) return last.infoHash == row.infoHash && last.fileIdx == row.fileIdx
        if (last.ytId != null) return last.ytId == row.ytId
        val a = last.traits
        val b = row.traits
        return a.label == b.label && a.quality == b.quality && a.matchedTitle == b.matchedTitle && a.languages == b.languages
    }

    private val KODI_TAGS = Regex("""\[/?(?:COLOR[^\]]*|B|I|UPPERCASE|LOWERCASE|CR)\]""", RegexOption.IGNORE_CASE)
    private val EPISODE_MARKS = listOf(
        """\bs\d{1,3}\s*[._-]?\s*e\d{1,4}\b""",
        """\b\d{1,2}x\d{1,3}\b""",
        """\b(?:season|sezon|staffel|temporada|saison)\s*\d{1,3}""",
        """\d{1,3}\s*\.?\s*(?:sezon|season|staffel)\b""",
        """\b(?:episode|episodio|episódio|épisode|folge|bölüm|ep)\s*\.?\s*\d{1,4}""",
        """\d{1,4}\s*\.?\s*(?:bölüm|episode)""",
        """\d+(?:[.,]\d+)?\s*(?:gb|mb)\b"""
    ).map { Regex(it, RegexOption.IGNORE_CASE) }
    private val OTHER = Regex("""[^\p{L}\p{N}]+""")

    /** A link's name without colour tags, episode numbers and file sizes: the same server for every episode. */
    fun labelKey(label: String): String {
        var s = label.replace(KODI_TAGS, " ")
        for (r in EPISODE_MARKS) s = s.replace(r, " ")
        return s.lowercase(Locale.ROOT).replace(OTHER, " ").trim()
    }

    private val QUALITY = Regex("""(?i)\b(2160p|1440p|1080p|720p|480p|360p|4k|uhd)\b""")

    /** The resolution a row's text names, or "". */
    fun qualityOf(vararg texts: String): String {
        val q = texts.firstNotNullOfOrNull { QUALITY.find(it)?.value?.lowercase(Locale.ROOT) } ?: return ""
        return if (q == "4k" || q == "uhd") "2160p" else q
    }

    /** Query parameters that are a sign-in, a signature or a moment in time: never kept, never compared. */
    private val SECRET = Regex("""(?i)^(?:.*token|.*sig|.*signature|sign|auth.*|expir.*|.*expires|exp|hmac|hdnts|hdnea|.*key|pass.*|pwd|user|username|sid|sess.*|nonce|rnd|rand|random|cb|_|md5|cookie|jwt|secret)$""")
    private val TIMED = Regex("""(?i)^(?:e|st|t|ts|time|timestamp)$""")
    private val MOMENT = Regex("""\d{9,}""")
    private val JWT = Regex("""eyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}(?:\.[A-Za-z0-9_-]*)?""")
    private val INSIDE = Regex("""(?i)(?:token|signature|expires|password|authorization|cookie)["']?\s*[=:]""")

    /**
     * A plugin:// path or web page address without volatile and secret parts (also inside addresses it carries as
     * parameters). Parameters are sorted, so their order doesn't matter.
     */
    fun stableIdentity(url: String): String = clean(url.substringBefore('|').trim(), 0)

    private fun clean(url: String, depth: Int): String {
        val scheme = url.substringBefore("://", "")
        if (scheme.isEmpty()) return ""
        val rest = url.substringAfter("://").substringBefore('#')
        val beforeQuery = rest.substringBefore('?')
        // user:password@host never stays.
        val authority = beforeQuery.substringBefore('/').substringAfterLast('@')
        val path = beforeQuery.substring(beforeQuery.indexOf('/').takeIf { it >= 0 } ?: beforeQuery.length).replace(JWT, "")
        val params = rest.substringAfter('?', "").split('&').mapNotNull { part ->
            if (part.isEmpty()) return@mapNotNull null
            val name = part.substringBefore('=')
            var value = runCatching { URLDecoder.decode(part.substringAfter('=', ""), "UTF-8") }.getOrNull() ?: return@mapNotNull null
            if (SECRET.matches(name) || (TIMED.matches(name) && MOMENT.containsMatchIn(value))) return@mapNotNull null
            if (value.startsWith("http://", true) || value.startsWith("https://", true)) {
                value = if (depth < 3) clean(value.substringBefore('|'), depth + 1) else ""
            } else if (JWT.containsMatchIn(value) || INSIDE.containsMatchIn(value)) {
                return@mapNotNull null
            }
            "$name=${URLEncoder.encode(value, "UTF-8")}"
        }.sorted()
        return "$scheme://$authority$path" + if (params.isEmpty()) "" else "?" + params.joinToString("&")
    }
}
