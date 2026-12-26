package app.cosmistream.android

/**
 * [Regex.findAll] for large inputs (web pages, RSS, Kodi's addons.xml), with one native matcher for the whole scan.
 *
 * On Android, java.util.regex is ICU in native code, and Kotlin's findAll moves on with matcher.find(from), which
 * resets the matcher and so copies the whole input into native memory again for every match. Over a multi-MB
 * document with thousands of matches that is gigabytes of native allocations, freed only when the garbage
 * collector finalizes the matchers: enough to get the app killed by the low-memory killer on TV boxes. A single
 * Matcher advanced with find() copies the input once. Same results, as snapshots (value, range, groupValues).
 */
internal fun Regex.scan(input: CharSequence): Sequence<MatchResult> = sequence {
    val m = toPattern().matcher(input)
    while (m.find()) yield(ScannedMatch(m.toMatchResult()))
}

private class ScannedMatch(private val r: java.util.regex.MatchResult) : MatchResult {
    override val range: IntRange get() = r.start() until r.end()
    override val value: String get() = r.group() ?: ""
    override val groupValues: List<String> by lazy { (0..r.groupCount()).map { r.group(it) ?: "" } }
    override val groups: MatchGroupCollection by lazy {
        object : MatchGroupCollection, AbstractCollection<MatchGroup?>() {
            override val size: Int get() = r.groupCount() + 1
            override fun iterator(): Iterator<MatchGroup?> = (0 until size).map { get(it) }.iterator()
            override fun get(index: Int): MatchGroup? {
                if (index < 0 || index > r.groupCount()) return null
                val v = r.group(index) ?: return null
                return MatchGroup(v, r.start(index) until r.end(index))
            }
        }
    }
    override fun next(): MatchResult? = null // only used through scan()'s own sequence
}
