package app.cosmistream.android

import java.text.Normalizer
import java.util.Locale

/**
 * Finds full episodes / films that the rights holders publish on their own (verified) YouTube channels — e.g. most
 * Turkish series upload every episode as "<Dizi> 152. Bölüm". The matching rules are pure functions (tested on the
 * JVM); [find] runs the searches (blocking network IO).
 *
 * Only verified uploaders whose video title names the show and the episode number are shown, so re-uploads by
 * random channels are filtered out.
 */
internal object YouTubeEpisodes {

    data class Query(
        /** Names to try, best first (original title, then the Cinemeta / English one). */
        val titles: List<String>,
        val isMovie: Boolean,
        val season: Int? = null,
        val episode: Int? = null,
        /** Episode number counted across seasons (how Turkish channels number them). */
        val absolute: Int? = null,
        val year: Int = 0,
        /** true / false when the original language is known; null = try both patterns. */
        val turkish: Boolean? = null,
        /** The film's running time in seconds (0 = unknown): a short film's upload is checked by it. */
        val runtimeSec: Long = 0
    ) {
        val isShortFilm: Boolean get() = isMovie && runtimeSec in 1 until MIN_MOVIE_SEC
        val cacheKey: String get() = listOf(titles.joinToString("/"), isMovie, season, episode, absolute, turkish).joinToString("|")
    }

    data class Match(val item: YtItem, val score: Double)

    const val MIN_EPISODE_SEC = 15 * 60L
    const val MIN_MOVIE_SEC = 60 * 60L

    private const val CACHE_MS = 15 * 60_000L
    private val cache = LinkedHashMap<String, Pair<Long, List<Match>>>()

    // region text

    /** Lowercase, Turkish letters folded to ASCII, accents and punctuation removed, single spaces. */
    fun normalize(s: String): String {
        normalized[s]?.let { return it }
        val out = normalizeText(s)
        // Emptied, not LRU: a channel search walks the same list in order, which would evict each entry before its reuse.
        if (normalized.size >= NORMALIZED_MAX) normalized.clear()
        if (s.length <= 200) normalized[s] = out
        return out
    }

    /** Above the longest channel list (5000), so a search over it stays cached between keystrokes. */
    private const val NORMALIZED_MAX = 12_000
    private val normalized = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val MARKS = Regex("\\p{M}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    private fun normalizeText(s: String): String {
        val folded = s.replace('İ', 'i').replace('I', 'i').replace('ı', 'i').lowercase(Locale.ROOT)
            .replace('ş', 's').replace('ğ', 'g').replace('ü', 'u').replace('ö', 'o').replace('ç', 'c')
        // NFD leaves ASCII as it is and it has no marks.
        val noMarks = if (folded.all { it.code < 128 }) folded else Normalizer.normalize(folded, Normalizer.Form.NFD).replace(MARKS, "")
        return noMarks.replace(NOT_WORD, " ").trim()
    }

    private val STOP_WORDS = setOf("the", "a", "an", "of", "and", "ve", "bir", "le", "la", "el", "de")

    private fun tokens(s: String): List<String> = normalize(s).split(' ').filter { it.isNotEmpty() }

    private fun significant(s: String): List<String> = tokens(s).filter { it !in STOP_WORDS }.ifEmpty { tokens(s) }

    /** Every significant word of [title] appears in [videoTitle]. */
    fun titleMatches(videoTitle: String, title: String): Boolean {
        val want = significant(title)
        if (want.isEmpty()) return false
        val have = tokens(videoTitle).toSet()
        return want.all { it in have }
    }

    private val NUM_BEFORE = Regex("\\b(\\d{1,4})\\s*(?:bolum|bolumu|blm|episode|ep|epizod|folge|capitulo|episodio)\\b")
    private val NUM_AFTER = Regex("\\b(?:bolum|episode|ep|e|folge|capitulo|episodio|part)\\s*(\\d{1,4})\\b")
    private val SXXEYY = Regex("\\bs(\\d{1,2})\\s*e(\\d{1,4})\\b")

    /** Episode numbers named in a video title ("152. Bölüm", "Episode 12", "S02E05" -> 5). */
    fun episodeNumbers(videoTitle: String): Set<Int> {
        val n = normalize(videoTitle)
        val out = HashSet<Int>()
        NUM_BEFORE.findAll(n).forEach { out += it.groupValues[1].toInt() }
        // "Bölüm 5" only when there's no "5. Bölüm" (else "152. Bölüm | 5 Şubat" would also read as episode 5).
        if (out.isEmpty()) NUM_AFTER.findAll(n).forEach { out += it.groupValues[1].toInt() }
        SXXEYY.findAll(n).forEach { out += it.groupValues[2].toInt() }
        return out
    }

    private fun seasonNamed(videoTitle: String, season: Int): Boolean {
        val n = normalize(videoTitle)
        return Regex("\\b(?:sezon|season|staffel|temporada)\\s*$season\\b").containsMatchIn(n) ||
            Regex("\\b$season\\s*(?:sezon|season)\\b").containsMatchIn(n) ||
            SXXEYY.findAll(n).any { it.groupValues[1].toInt() == season }
    }

    private val NOT_FULL = listOf("fragman", "trailer", "teaser", "ozet", "recap", "sahne", "scene", "klip", "clip", "kamera arkasi",
        "behind the scenes", "reaction", "tepki", "inceleme", "review", "shorts", "highlights", "en iyi sahneler")

    private fun looksPartial(videoTitle: String): Boolean {
        val n = " " + normalize(videoTitle) + " "
        return NOT_FULL.any { n.contains(" $it ") || n.contains(" ${it}i ") || n.contains(" ${it}si ") }
    }

    /** Word-overlap similarity of the channel name to the show title (0..1). */
    fun channelSimilarity(channel: String, title: String): Double {
        val c = significant(channel).toSet()
        val t = significant(title).toSet()
        if (c.isEmpty() || t.isEmpty()) return 0.0
        val joinedC = c.joinToString("")
        val joinedT = t.joinToString("")
        if (joinedC == joinedT || joinedC.contains(joinedT)) return 1.0
        return c.intersect(t).size.toDouble() / c.union(t).size
    }

    // endregion

    // region matching

    fun accepts(item: YtItem, q: Query): Boolean {
        if (item.kind != YtItem.Kind.VIDEO || item.isShort || item.isLive) return false
        // A verified channel. For a show known not to be Turkish also one named after the show itself (fan
        // productions' own channels, Star Trek Continues', often aren't verified); Turkish series are re-uploaded by
        // unofficial channels named after the show, so there only verified ones count.
        val ownChannel = q.turkish == false && q.titles.any { channelSimilarity(item.uploader, it) >= 1.0 }
        // A short film (fan films, shorts) comes from its makers' small channel: its own title and its running time
        // (within 5%) tell it apart from trailers, reactions and reviews, so the channel needn't be verified.
        val shortMatch = q.isShortFilm && item.durationSec > 0 && kotlin.math.abs(item.durationSec - q.runtimeSec) <= q.runtimeSec * 0.05
        if (!item.verified && !shortMatch && !ownChannel) return false
        val minSec = if (q.isShortFilm) (q.runtimeSec * 0.92).toLong() else if (q.isMovie) MIN_MOVIE_SEC else MIN_EPISODE_SEC
        if (item.durationSec in 0 until minSec) return false
        if (item.durationSec <= 0) return false
        // A short film: about its own length (a trailer, an edit or a making-of runs differently).
        if (q.isShortFilm && kotlin.math.abs(item.durationSec - q.runtimeSec) > q.runtimeSec * 0.08) return false
        if (q.titles.none { titleMatches(item.title, it) }) return false
        if (looksPartial(item.title)) return false
        if (q.isMovie) return true
        val nums = episodeNumbers(item.title)
        if (nums.isEmpty()) return false
        val abs = q.absolute
        val ep = q.episode
        val season = q.season
        return (abs != null && abs in nums) ||
            (ep != null && ep in nums && (season == null || season <= 1 || seasonNamed(item.title, season)))
    }

    fun score(item: YtItem, q: Query): Double {
        val sim = q.titles.maxOf { channelSimilarity(item.uploader, it) }
        var s = sim * 10
        if (item.verified) s += 5
        // Many views = the canonical upload rather than a duplicate.
        if (item.views > 0) s += kotlin.math.log10(item.views.toDouble()).coerceAtMost(8.0) / 4
        return s
    }

    fun rank(items: List<YtItem>, q: Query): List<Match> =
        items.filter { accepts(it, q) }.distinctBy { it.url }.map { Match(it, score(it, q)) }.sortedByDescending { it.score }

    /** Search queries to run, best first (at most a few: each one is a YouTube request). */
    fun queries(q: Query): List<String> {
        val out = ArrayList<String>()
        val primary = q.titles.firstOrNull() ?: return out
        val tr = q.turkish != false
        val en = q.turkish != true
        if (q.isShortFilm) {
            out += if (q.year > 0) "$primary ${q.year}" else primary
            out += "$primary short film"
        } else if (q.isMovie) {
            if (tr) out += "$primary tek parça film"
            if (en) out += "$primary full movie"
            if (q.year > 0) out += "$primary ${q.year}"
        } else {
            val n = q.absolute ?: q.episode
            if (tr && n != null) out += "$primary $n. Bölüm"
            if (en && q.season != null && q.episode != null) out += "$primary season ${q.season} episode ${q.episode}"
            if (en && n != null) out += "$primary episode $n"
        }
        // The English name as a last resort when it differs from the original one.
        q.titles.getOrNull(1)?.takeIf { normalize(it) != normalize(primary) }?.let { alt ->
            val n = q.absolute ?: q.episode
            out += when {
                q.isShortFilm -> alt
                q.isMovie -> "$alt full movie"
                tr && n != null -> "$alt $n. Bölüm"
                n != null -> "$alt episode $n"
                else -> alt
            }
        }
        return out.distinct().take(4)
    }

    /**
     * Runs [queries] until matches are found; cached for a few minutes. Throws [YouTubeException] (with a message for
     * the UI) when YouTube can't be searched.
     */
    fun find(q: Query): List<Match> {
        val key = q.cacheKey
        synchronized(cache) {
            cache[key]?.let { (at, list) -> if (System.currentTimeMillis() - at < CACHE_MS) return list }
        }
        val seen = LinkedHashMap<String, YtItem>()
        var lastError: YouTubeException? = null
        var ok = false
        for (query in queries(q)) {
            try {
                YouTube.search(query, YouTube.FILTER_VIDEOS).items.forEach { seen.putIfAbsent(it.url, it) }
                ok = true
            } catch (e: YouTubeException) {
                lastError = e
            }
            if (rank(seen.values.toList(), q).size >= 3) break
        }
        if (!ok && lastError != null) throw lastError
        val result = rank(seen.values.toList(), q).take(6)
        synchronized(cache) {
            cache[key] = System.currentTimeMillis() to result
            while (cache.size > 64) cache.remove(cache.keys.first())
        }
        return result
    }

    /** Episode number across seasons (specials / season 0 excluded) for (season, episode), from Cinemeta's list. */
    fun absoluteNumber(episodes: List<Pair<Int, Int>>, season: Int, episode: Int): Int? {
        if (season <= 0) return null
        val regular = episodes.filter { it.first > 0 }.distinct().sortedWith(compareBy({ it.first }, { it.second }))
        val idx = regular.indexOf(season to episode)
        return if (idx >= 0) idx + 1 else null
    }

    // endregion
}
