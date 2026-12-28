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
    private val TORRENT_KEY = Regex("""\b(extras|featurettes?|bonus|special features|behind the scenes|making of|deleted scenes|bloopers|gag reel)\b""")
    private val SEQUEL = Regex("""^(part|chapter|ii|iii|iv|v|vi|[2-9]|reloaded|revolutions|resurrections|returns|rises|reborn|origins|resurrection|awakens|again|beyond|covenant|romulus|prometheus)\b""")
    private val NOT_VIDEO = Regex("""(?i)\.(pdf|epub|mobi|azw3|cbr|cbz|mp3|flac|m4a|zip|rar|7z|iso|exe)\b|\b(ebook|audiobook|soundtrack|ost|flac)\b""")
    private val YEAR = Regex("""\b(19\d{2}|20\d{2})\b""")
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
        return TORRENT_KEY.containsMatchIn(w) && !NOT.containsMatchIn(w)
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

    /** YouTube featurettes of [title]: 20 s to 45 min, no shorts or live, at most 16 (blocking). */
    fun youtube(title: String?, year: Int): List<DetailsExtras.TrailerItem> {
        if (title.isNullOrBlank()) return emptyList()
        val out = LinkedHashMap<String, DetailsExtras.TrailerItem>()
        for (q in queries(title, year)) {
            runCatching {
                for (v in YouTube.search(q, YouTube.FILTER_VIDEOS).items) {
                    if (v.kind != YtItem.Kind.VIDEO || v.isLive || v.isShort) continue
                    if (v.durationSec > 0 && (v.durationSec < 20 || v.durationSec > 45 * 60)) continue
                    if (!isFeaturette(title, v.title) || !ownEntry(title, year, v.title)) continue
                    if (out.values.any { words(it.title) == words(v.title) }) continue
                    val id = Regex("""[?&]v=([A-Za-z0-9_-]{11})""").find(v.url)?.groupValues?.get(1) ?: continue
                    out.getOrPut(id) { DetailsExtras.TrailerItem(id, v.title, typeOf(v.title), true) }
                }
            }
            if (out.size >= 16) break
        }
        return out.values.take(16)
    }

    /** Torrent-index releases of [title]'s extras (only call when torrent search is on; blocking). */
    fun torrents(title: String?, year: Int, fetch: (String, Int) -> String): List<TorrentSearch.Result> {
        if (title.isNullOrBlank()) return emptyList()
        val t = title.replace(Regex("[:'’]"), "").trim()
        val out = LinkedHashMap<String, TorrentSearch.Result>()
        for (q in listOf("$t extras", "$t featurettes")) {
            for (r in runCatching { TorrentSearch.search(q, fetch) }.getOrDefault(emptyList())) {
                if (!isExtrasTorrent(title, r.title) || !ownEntry(title, year, r.title)) continue
                if (out.values.any { words(it.title) == words(r.title) }) continue
                out.getOrPut(r.hash) { r }
            }
        }
        return out.values.take(12)
    }
}
