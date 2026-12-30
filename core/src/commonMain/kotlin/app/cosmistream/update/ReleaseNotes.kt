package app.cosmistream.update

/** "What's new" for the update dialog, from the release notes on the releases page. */
object ReleaseNotes {
    private const val MAX_LINES = 200
    private val TRAILER = Regex("^(Co-Authored-By|Signed-off-by):.*|^\\[skip [a-z ]+]\\s*$")
    private val HEADING = Regex("^#{1,6}\\s*")
    private val BULLET = Regex("^(\\s*)[-*+]\\s+")
    private val LINK = Regex("\\[([^\\]]+)]\\([^)]+\\)")

    /**
     * The notes of every release in [releases] (tag to notes, newest first) newer than [current], as plain text,
     * each starting with its version.
     */
    fun since(current: String, releases: List<Pair<String, String>>): String {
        val parts = releases.mapNotNull { (tag, body) ->
            val version = tag.trim().removePrefix("v").removePrefix("V")
            if (body.isBlank() || !ReleaseAssetMatcher.isNewer(current, version)) return@mapNotNull null
            val notes = plain(body).replaceFirst(Regex("^Release (?=\\d)"), "")
            if (notes.startsWith(version)) notes else "$version\n\n$notes"
        }
        val lines = parts.joinToString("\n\n").lines()
        return if (lines.size <= MAX_LINES) lines.joinToString("\n") else lines.take(MAX_LINES).joinToString("\n") + "\n…"
    }

    enum class Kind { VERSION, SUMMARY, SECTION, BULLET, TEXT }

    data class Line(val kind: Kind, val text: String)

    private val VERSION = Regex("^(\\d+(?:\\.\\d+)+)(?::\\s*(.*))?$")

    /** [since]'s text by what each line is, for laying it out. (Desktop: CosmiStream.noteLines.) */
    fun lines(notes: String): List<Line> {
        val all = notes.lines().map { it.trim() }
        val out = ArrayList<Line>()
        all.forEachIndexed { i, l ->
            val version = VERSION.find(l)
            when {
                l.isEmpty() -> Unit
                version != null -> {
                    out += Line(Kind.VERSION, version.groupValues[1])
                    version.groupValues[2].takeIf { it.isNotBlank() }?.let { out += Line(Kind.SUMMARY, it) }
                }
                l.startsWith("•") -> out += Line(Kind.BULLET, l.drop(1).trim())
                l.length <= 40 && all.getOrNull(i + 1)?.startsWith("•") == true -> out += Line(Kind.SECTION, l)
                else -> out += Line(Kind.TEXT, l)
            }
        }
        return out
    }

    /** Markdown markers and commit trailers dropped, bullets as "•", lines wrapped by hand joined again. */
    internal fun plain(markdown: String): String {
        val out = ArrayList<String>()
        for (raw in markdown.replace("\r", "").lines()) {
            if (TRAILER.matches(raw)) continue
            val bullet = BULLET.containsMatchIn(raw)
            val line = raw.trimEnd().replace(HEADING, "").replace(BULLET, "$1• ")
                .replace("**", "").replace("__", "").replace("`", "").replace(LINK, "$1")
            when {
                line.isBlank() -> if (out.isNotEmpty() && out.last().isNotEmpty()) out += ""
                !bullet && line[0].isWhitespace() && out.isNotEmpty() && out.last().isNotEmpty() ->
                    out[out.lastIndex] = out.last() + " " + line.trim()
                else -> out += line
            }
        }
        return out.joinToString("\n").trim()
    }
}
