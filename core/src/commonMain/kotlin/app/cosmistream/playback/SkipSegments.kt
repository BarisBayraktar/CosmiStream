package app.cosmistream.playback

enum class SkipSegmentType {
    RECAP,
    INTRO,
    CREDITS,
    PREVIEW
}

enum class SkipBehavior {
    PROMPT,
    AUTO_SKIP,
    OFF
}

data class SkipSegment(
    val type: SkipSegmentType,
    val startMs: Long,
    val endMs: Long,
    val source: String
) {
    init {
        require(startMs >= 0L) { "startMs must be non-negative" }
        require(endMs > startMs) { "endMs ($endMs) must be greater than startMs ($startMs)" }
    }

    val durationMs: Long get() = endMs - startMs

    fun contains(positionMs: Long): Boolean = positionMs in startMs until endMs

    fun label(): String = when (type) {
        SkipSegmentType.RECAP -> "Skip Recap"
        SkipSegmentType.INTRO -> "Skip Intro"
        SkipSegmentType.CREDITS -> "Skip Credits"
        SkipSegmentType.PREVIEW -> "Skip Preview"
    }
}

data class SkipPreferences(
    val intro: SkipBehavior = SkipBehavior.PROMPT,
    val recap: SkipBehavior = SkipBehavior.PROMPT,
    val credits: SkipBehavior = SkipBehavior.PROMPT,
    val preview: SkipBehavior = SkipBehavior.OFF
) {
    fun behaviorFor(type: SkipSegmentType): SkipBehavior = when (type) {
        SkipSegmentType.INTRO -> intro
        SkipSegmentType.RECAP -> recap
        SkipSegmentType.CREDITS -> credits
        SkipSegmentType.PREVIEW -> preview
    }
}

data class MediaChapter(
    val title: String,
    val startMs: Long,
    val endMs: Long
)

interface SkipSegmentProvider {
    val id: String
    suspend fun segments(imdbId: String, season: Int, episode: Int): List<SkipSegment>
}

/**
 * Extracts intro/recap/credits/preview segments from embedded media chapters (MKV/MP4),
 * matching common naming conventions used by fansubs and streaming releases.
 */
object ChapterSkipExtractor {
    private val INTRO_PATTERN = Regex("""\b(intro|opening|op|title\s*sequence|main\s*title)\b""", RegexOption.IGNORE_CASE)
    private val RECAP_PATTERN = Regex("""\b(recap|previously(\s+on)?)\b""", RegexOption.IGNORE_CASE)
    private val CREDITS_PATTERN = Regex("""\b(credits|outro|ending|ed|end\s*credits)\b""", RegexOption.IGNORE_CASE)
    private val PREVIEW_PATTERN = Regex("""\b(preview|next\s*episode\s*preview|teaser)\b""", RegexOption.IGNORE_CASE)

    fun fromChapters(chapters: List<MediaChapter>, source: String = "chapters"): List<SkipSegment> =
        chapters.mapNotNull { ch ->
            if (ch.startMs < 0L || ch.endMs <= ch.startMs) return@mapNotNull null
            val title = ch.title.trim()
            val type = when {
                PREVIEW_PATTERN.containsMatchIn(title) -> SkipSegmentType.PREVIEW
                RECAP_PATTERN.containsMatchIn(title) -> SkipSegmentType.RECAP
                INTRO_PATTERN.containsMatchIn(title) -> SkipSegmentType.INTRO
                CREDITS_PATTERN.containsMatchIn(title) -> SkipSegmentType.CREDITS
                else -> null
            } ?: return@mapNotNull null
            SkipSegment(type = type, startMs = ch.startMs, endMs = ch.endMs, source = source)
        }.sortedBy { it.startMs }
}

/**
 * Queries multiple skip providers in priority order; failures are isolated so playback is never blocked.
 */
class CompositeSkipSegmentProvider(
    private val providers: List<SkipSegmentProvider>
) : SkipSegmentProvider {
    override val id: String = "composite"

    override suspend fun segments(imdbId: String, season: Int, episode: Int): List<SkipSegment> {
        val merged = mutableListOf<SkipSegment>()
        for (provider in providers) {
            val found = runCatching { provider.segments(imdbId, season, episode) }.getOrDefault(emptyList())
            for (seg in found) {
                val overlapsSameType = merged.any { existing ->
                    existing.type == seg.type &&
                        existing.startMs < seg.endMs &&
                        seg.startMs < existing.endMs
                }
                if (!overlapsSameType) {
                    merged += seg
                }
            }
        }
        return merged.sortedBy { it.startMs }
    }
}

sealed interface SkipOverlayState {
    data object Hidden : SkipOverlayState
    data class Prompt(val segment: SkipSegment, val label: String) : SkipOverlayState
    data class AutoSkip(val segment: SkipSegment, val targetMs: Long) : SkipOverlayState
}

/**
 * Stateful controller driving Nuvio-style "Skip Intro / Recap / Credits" prompts and auto-skip.
 */
class SkipController(
    private var preferences: SkipPreferences = SkipPreferences()
) {
    private var segments: List<SkipSegment> = emptyList()
    private val handled = mutableSetOf<SkipSegment>()

    fun load(newSegments: List<SkipSegment>) {
        segments = newSegments.sortedBy { it.startMs }
        handled.clear()
    }

    fun updatePreferences(newPreferences: SkipPreferences) {
        preferences = newPreferences
    }

    fun creditsStartMs(): Long? =
        segments.firstOrNull { it.type == SkipSegmentType.CREDITS }?.startMs

    fun dismiss(segment: SkipSegment) {
        handled += segment
    }

    fun markSkipped(segment: SkipSegment) {
        handled += segment
    }

    fun evaluate(positionMs: Long): SkipOverlayState {
        val active = segments.firstOrNull { it.contains(positionMs) && it !in handled }
            ?: return SkipOverlayState.Hidden

        return when (preferences.behaviorFor(active.type)) {
            SkipBehavior.OFF -> SkipOverlayState.Hidden
            SkipBehavior.PROMPT -> SkipOverlayState.Prompt(active, active.label())
            SkipBehavior.AUTO_SKIP -> {
                handled += active
                SkipOverlayState.AutoSkip(active, active.endMs)
            }
        }
    }
}
