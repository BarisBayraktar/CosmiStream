package app.cosmistream.update

/** "What's new" for the update dialog, from the release notes on the releases page. */
object ReleaseNotes {
    private const val MAX_LINES = 200
    private val TRAILER = Regex("^(Co-Authored-By|Signed-off-by):.*")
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
