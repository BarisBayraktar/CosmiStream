package app.cosmistream.android

import java.text.Normalizer
import java.util.Locale

/**
 * A production's (or a franchise's) featurettes: behind-the-scenes pieces, making-ofs, deleted scenes and bloopers.
 * They come from TMDB's video list (its Featurette / Behind the Scenes / Bloopers entries, split off the trailers),
 * a YouTube search, the installed Stremio add-ons' streams that are extras, and, when torrent search is on, the
 * torrent indexes' extras / bonus releases. Mirrors the desktop's Featurettes.java; the matching rules are pure
 * functions (tested on the JVM), the searches block.
 */
internal object Featurettes {

    /** TMDB video types shown as featurettes rather than trailers. */
    private val TMDB_TYPES = setOf("featurette", "behind the scenes", "bloopers")

    fun isFeaturetteType(tmdbType: String?): Boolean = tmdbType != null && tmdbType.trim().lowercase(Locale.ROOT) in TMDB_TYPES

    private val KEY = Regex("""\b(featurettes?|behind the scenes|making of|the making|bts|b roll|on set|on the set|set visit|vfx breakdown|production diary|video diary|production featurette|inside look|a look inside|special look|bonus features?|special features|deleted scenes?|alternate ending|bloopers?|gag reel|outtakes?)\b""")
    private val NOT = Regex("""\b(reaction|reacts|review|reviews|explained|theory|theories|ranking|ranked|fan made|fanmade|fan film|parody|recap|podcast|honest trailer|everything wrong|pitch meeting|analysis|livestream|live stream|watch party|lego|minecraft|roblox|gta|fortnite|video game|game trailer|gameplay|oxm|ign|gamespot)\b""")
    private val TORRENT_KEY = Regex("""\b(extras|featurettes?|special features|bonus (?:features?|disc|discs|dvd|br|bluray|blu ray|content|material)|behind the scenes|making of|deleted scenes|bloopers|gag reel)\b""")
    private val SEQUEL = Regex("""^(part|chapter|ii|iii|iv|v|vi|[2-9]|reloaded|revolutions|resurrections|returns|rises|reborn|origins|resurrection|awakens|again|beyond|covenant|romulus|prometheus)\b""")
    private val NOT_VIDEO = Regex("""(?i)\.(pdf|epub|mobi|azw3|cbr|cbz|mp3|flac|m4a|zip|rar|7z|iso|exe)\b|\b(ebook|audiobook|soundtrack|ost|flac|comics?|tpbs?|graphic novels?|issues|magazines?|games?|pc|ps[2-5]|xbox)\b|^\W*www\.|^\W*[a-z0-9-]+\.(?:org|com|net|to|cc|io|me|info)\b|\(\s*\d{1,3}\s*[-–]\s*\d{1,3}\b|\(digital\)|\b(minutemen|zone-empire|empire-zone|dcp|son of ultron)\b""")
    private val SIZE = Regex("""(?i)(\d+(?:[.,]\d+)?)\s?(KB|KiB|MB|MiB|GB|GiB|TB)\b""")

    /** A release's size in MB from its text ("2.55 GB", "149.94 KB"), or -1 when it names none. */
    fun sizeMb(text: String?): Double {
        val m = SIZE.findAll(text ?: return -1.0).lastOrNull() ?: return -1.0
        val v = m.groupValues[1].replace(',', '.').toDouble()
        val u = m.groupValues[2].uppercase(Locale.ROOT)
        return when { u.startsWith("K") -> v / 1024; u.startsWith("M") -> v; u.startsWith("G") -> v * 1024; else -> v * 1024 * 1024 }
    }
    private val YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")

    /** Not about the production at all: music loops, ads, spots, promos, trivia lists (TMDB lists some as featurettes). */
    private val JUNK = Regex("""\b(lofi|lo fi|\d+ hours?|hour|music video|theme|soundtrack|ost|ad|ads|advert|advertisement|commercial|tv spot|spot|promo|sweepstakes|giveaway|unboxing|now available|available now|own it|on digital|pre order|preorder|asmr|ambience|ambient|sleep|relax|facts|never knew|didnt know|things you|secrets|top \d+|\d+ (?:things|facts|secrets|reasons|moments)|hilarious|insane|shocking|wont believe|crazy|funniest|compilation|tried to|broke|hidden|exposed)\b""")

    fun isJunk(videoTitle: String?): Boolean = JUNK.containsMatchIn(words(videoTitle))

    /** Words that may follow a production's name in its own featurette's title. */
    private val NEXT_OK = setOf("featurette", "featurettes", "behind", "making", "bts", "b", "on", "set", "vfx", "production",
        "video", "inside", "a", "special", "bonus", "deleted", "alternate", "bloopers", "blooper", "gag", "outtakes", "outtake",
        "official", "exclusive", "hd", "4k", "uhd", "imax", "blu", "bluray", "dvd", "digital", "movie", "film", "series",
        "season", "episode", "cast", "crew", "extras", "extra", "remastered", "edition", "collection", "trilogy", "quadrilogy",
        "saga", "complete", "the")

    /**
     * The production's name stands alone in the title: it doesn't run on into another title's ("Star Trek: The Next
     * Generation", "Star Trek Nemesis" are not "Star Trek"). After it: the end, a separator, a year, or a featurette /
     * format word; after a colon only a featurette word.
     */
    fun standsAlone(production: String, title: String?): Boolean {
        val want = words(production)
        if (want.isEmpty() || title == null) return false
        val raw = Normalizer.normalize(title.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
            .replace("'", "").replace("’", "").replace("&", " and ")
        val re = Regex("(?<![\\p{L}\\p{N}])" + want.split(' ').joinToString("[^\\p{L}\\p{N}]+") { Regex.escape(it) } + "(?![\\p{L}\\p{N}])")
        for (m in re.findAll(raw)) {
            val gap = raw.substring(m.range.last + 1).trimStart()
            if (gap.isEmpty()) return true
            val c = gap[0]
            val colon = c == ':'
            if (!colon && !c.isLetterOrDigit()) return true
            val rest = words(if (colon) gap.substring(1) else gap)
            val next = rest.substringBefore(' ')
            if (next.isEmpty() || Regex("(19|20)\\d{2}").matches(next)) return true
            if (if (colon) KEY.find(rest)?.range?.first == 0 else next in NEXT_OK && (next != "the" || rest.startsWith("the making"))) return true
        }
        return false
    }
    private val STOP = setOf("the", "a", "an", "of", "and")

    fun words(s: String?): String {
        val n = Normalizer.normalize((s ?: "").lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "").replace("'", "").replace("’", "").replace("&", " and ")
        return n.replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()
    }

    /** Every significant word of the production's name appears in the text. */
    fun names(production: String, text: String): Boolean {
        val hay = " " + words(text) + " "
        val want = words(production).split(' ').filter { it.isNotEmpty() && it !in STOP }
        return want.isNotEmpty() && want.all { hay.contains(" $it ") }
    }

    fun isFeaturette(production: String, videoTitle: String): Boolean {
        val w = words(videoTitle)
        return names(production, videoTitle) && KEY.containsMatchIn(w) && !NOT.containsMatchIn(w)
    }

    fun isExtrasTorrent(production: String, name: String): Boolean {
        val w = words(name)
        return names(production, name) && TORRENT_KEY.containsMatchIn(w) && !NOT.containsMatchIn(w) && !NOT_VIDEO.containsMatchIn(name)
    }

    /** An add-on stream of the film that is bonus material (the add-on was asked for this very title). */
    fun isExtrasStream(name: String?, title: String?): Boolean {
        val w = words((name ?: "") + " " + (title ?: ""))
        return TORRENT_KEY.containsMatchIn(w) && !NOT.containsMatchIn(w) && !NOT_VIDEO.containsMatchIn(w)
    }

    /** A film's (year > 0) own entry: no other year named, its name not followed by a sequel word. */
    fun ownEntry(production: String, year: Int, text: String): Boolean {
        if (year <= 0) return true
        for (m in YEAR.findAll(text)) {
            val yy = m.groupValues[1].toInt()
            if (kotlin.math.abs(yy - year) > 1 && !Regex("""\b$year\s*[-–]\s*$yy\b""").containsMatchIn(text)) return false
        }
        val w = words(text)
        val want = words(production)
        var at = w.indexOf(want)
        while (at >= 0) {
            if (SEQUEL.containsMatchIn(w.substring(at + want.length).trim())) return false
            at = w.indexOf(want, at + 1)
        }
        return true
    }

    fun typeOf(videoTitle: String): String {
        val w = words(videoTitle)
        return when {
            Regex("""\b(bloopers?|gag reel|outtakes?)\b""").containsMatchIn(w) -> "Bloopers"
            Regex("""\b(deleted scenes?|alternate ending)\b""").containsMatchIn(w) -> "Deleted Scenes"
            Regex("""\b(behind the scenes|making of|the making|bts|b roll|on set|on the set|set visit|vfx breakdown|production diary|video diary)\b""").containsMatchIn(w) -> "Behind the Scenes"
            else -> "Featurette"
        }
    }

    fun queries(title: String, year: Int): List<String> {
        val t = title.trim()
        return listOf((if (year > 0) "$t $year" else t) + " featurette", "$t behind the scenes")
    }

    /** Answers of this session (two YouTube searches each, heavy on a TV box's CPU), the 48 latest titles. */
    private val ytCache = object : LinkedHashMap<String, List<DetailsExtras.TrailerItem>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<DetailsExtras.TrailerItem>>?) = size > 48
    }
    private val torrentCache = object : LinkedHashMap<String, List<TorrentSearch.Result>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<TorrentSearch.Result>>?) = size > 48
    }

    /**
     * YouTube featurettes of [title]: 20 s to 45 min, no shorts or live, at most 16 (blocking; cached). [strict] (a
     * production's page): the name must stand alone ([standsAlone]); a franchise's page takes every title naming it.
     */
    fun youtube(title: String?, year: Int, strict: Boolean = true): List<DetailsExtras.TrailerItem> {
        if (title.isNullOrBlank()) return emptyList()
        val key = words(title) + "|" + year + "|" + strict
        synchronized(ytCache) { ytCache[key] }?.let { return it }
        val found = searchYouTube(title, year, strict)
        synchronized(ytCache) { ytCache[key] = found }
        return found
    }

    private fun searchYouTube(title: String, year: Int, strict: Boolean): List<DetailsExtras.TrailerItem> {
        val out = LinkedHashMap<String, DetailsExtras.TrailerItem>()
        for (q in queries(title, year)) {
            runCatching {
                for (v in YouTube.search(q, YouTube.FILTER_VIDEOS).items) {
                    if (v.kind != YtItem.Kind.VIDEO || v.isLive || v.isShort) continue
                    if (v.durationSec > 0 && (v.durationSec < 20 || v.durationSec > 45 * 60)) continue
                    if (!isFeaturette(title, v.title) || !ownEntry(title, year, v.title) || isJunk(v.title)) continue
                    if (strict && !standsAlone(title, v.title)) continue
                    if (out.values.any { words(it.title) == words(v.title) }) continue
                    val id = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(v.url)?.groupValues?.get(1) ?: continue
                    out.getOrPut(id) { DetailsExtras.TrailerItem(id, v.title, typeOf(v.title), true) }
                }
            }
            if (out.size >= 16) break
        }
        return out.values.take(16)
    }

    /** Torrent-index releases of [title]'s extras (only call when torrent search is on; blocking; cached). */
    fun torrents(title: String?, year: Int, fetch: (String, Int) -> String): List<TorrentSearch.Result> {
        if (title.isNullOrBlank()) return emptyList()
        val key = words(title) + "|" + year
        synchronized(torrentCache) { torrentCache[key] }?.let { return it }
        val found = searchTorrents(title, year, fetch)
        synchronized(torrentCache) { torrentCache[key] = found }
        return found
    }

    private fun searchTorrents(title: String, year: Int, fetch: (String, Int) -> String): List<TorrentSearch.Result> {
        val t = title.replace(Regex("[:'’]"), "").trim()
        val out = LinkedHashMap<String, TorrentSearch.Result>()
        for (q in listOf("$t extras", "$t featurettes")) {
            for (r in runCatching { TorrentSearch.search(q, fetch) }.getOrDefault(emptyList())) {
                if (!isExtrasTorrent(title, r.title) || !ownEntry(title, year, r.title)) continue
                val mb = sizeMb(r.size ?: r.title)
                if (mb >= 0 && mb < 10) continue // a few KB / MB: a text file or pictures, not video extras
                // A film's extras name its year (a pack's span starting there counts), and its name stands alone.
                if (year > 0 && !Regex("""\b$year\b""").containsMatchIn(r.title)) continue
                if (!standsAlone(title, r.title)) continue
                if (out.values.any { words(it.title) == words(r.title) }) continue
                out.getOrPut(r.hash) { r }
            }
        }
        return out.values.take(12)
    }
}
