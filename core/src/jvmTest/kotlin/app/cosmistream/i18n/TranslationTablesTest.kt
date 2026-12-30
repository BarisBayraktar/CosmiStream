package app.cosmistream.i18n

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Key parity and placeholders of the Android and desktop translation tables: the maps written in AppI18n.kt / I18n.java
 * plus the `i18n` TSV files. It lives in :core because CI runs `:core:jvmTest`, and reads the sources as text.
 *
 * A key is "missing" in a language when another language has it. Keys already missing are listed in
 * `i18n-missing-baseline.tsv`; delete lines there as translations arrive, don't add any.
 */
class TranslationTablesTest {
    private val languages = "tr de es fr it pt ru nl pl ja ko zh ar".split(" ")

    private val root: File = generateSequence(File("").absoluteFile) { it.parentFile }
        .first { File(it, "settings.gradle.kts").isFile }

    private class Table(val name: String, val byLanguage: Map<String, Map<String, String>>)

    private val tables: List<Table> by lazy {
        val android = "android-app/src/main/assets/i18n"
        val desktop = "desktop/src/main/resources/i18n"
        val androidCode = kotlinTables()
        val desktopCode = javaTables()
        listOf(
            // As the apps look them up: the table in the code wins over the TSV file.
            Table("android", languages.associateWith { readTsv("$android/$it.tsv") + androidCode[it].orEmpty() }),
            Table("android-templates", languages.associateWith { readTsv("$android/${it}_templates.tsv") }),
            Table("desktop", languages.associateWith { readTsv("$desktop/$it.tsv") + desktopCode[it].orEmpty() }),
        )
    }

    @Test
    fun noNewMissingKeys() {
        val known = javaClass.getResourceAsStream("/i18n-missing-baseline.tsv")!!.bufferedReader().readLines()
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .flatMap { line ->
                val (table, langs, key) = line.split('\t', limit = 3)
                langs.split(',').map { Triple(table, it, key) }
            }.toSet()
        val added = tables.flatMap { table ->
            val all = table.byLanguage.values.flatMap { it.keys }.toSortedSet()
            all.mapNotNull { key ->
                val escaped = key.replace("\n", "\\n").replace("\t", "\\t")
                val langs = languages.filter { key !in table.byLanguage.getValue(it) && Triple(table.name, it, escaped) !in known }
                if (langs.isEmpty()) null else "${table.name}\t${langs.joinToString(",")}\t$escaped"
            }
        }
        assertTrue(added.isEmpty(), "Untranslated strings (table, languages, English):\n" + added.joinToString("\n"))
    }

    @Test
    fun placeholdersMatchTheEnglish() {
        val wrong = tables.flatMap { table ->
            table.byLanguage.flatMap { (language, entries) ->
                entries.filter { (english, translated) -> placeholders(english) != placeholders(translated) }
                    .map { "${table.name} $language: ${it.key} -> ${it.value}" }
            }
        }
        assertTrue(wrong.isEmpty(), "Placeholder mismatch:\n" + wrong.joinToString("\n"))
    }

    @Test
    fun genreTablesHaveEveryColumn() {
        for (path in listOf("android-app/src/main/assets/i18n/genres.tsv", "desktop/src/main/resources/i18n/genres.tsv")) {
            val lines = File(root, path).readLines().filter { it.isNotBlank() }
            val columns = lines.first().removePrefix("#").split('\t').map { it.trim().substringBefore(' ') }
            assertEquals(languages.toSet(), columns.drop(1).toSet(), "$path header")
            for (line in lines.drop(1).filterNot { it.startsWith("#") }) {
                val cells = line.split('\t')
                assertTrue(cells.size == columns.size && cells.none { it.isBlank() }, "$path: $line")
            }
        }
    }

    /** `{0}` markers, and printf arguments by position (`%2$s` may move an argument, not change or drop it). */
    private fun placeholders(text: String): Set<String> {
        val found = sortedSetOf<String>()
        var next = 0
        for (m in PLACEHOLDER.findAll(text.replace("%%", ""))) {
            found += if (m.value.startsWith("{")) m.value else {
                val position = m.groupValues[1].toIntOrNull() ?: ++next
                "%$position${m.groupValues[2]}"
            }
        }
        return found
    }

    private fun readTsv(path: String): Map<String, String> {
        val entries = LinkedHashMap<String, String>()
        File(root, path).readLines().forEachIndexed { i, line ->
            if (line.isEmpty() || line.startsWith("#")) return@forEachIndexed
            val tab = line.indexOf('\t')
            assertTrue(tab > 0 && tab < line.length - 1, "$path:${i + 1} is not `English<TAB>Translation`")
            entries[unescape(line.substring(0, tab))] = unescape(line.substring(tab + 1))
        }
        return entries
    }

    /** `"tr" to mapOf("English" to "Translation", …)` in AppI18n.kt. */
    private fun kotlinTables(): Map<String, Map<String, String>> {
        val source = File(root, "android-app/src/main/kotlin/app/cosmistream/android/AppI18n.kt").readText()
            .substringAfter("private val TABLES")
        val pair = Regex("$LITERAL\\s+to\\s+$LITERAL")
        return sections(source, Regex("\"([a-z]{2})\" to mapOf\\(")) { body ->
            pair.findAll(body).associate { unescape(it.groupValues[1]) to unescape(it.groupValues[2]) }
        }
    }

    /** `all.put("tr", mapOf("English", "Translation", …));` in I18n.java. */
    private fun javaTables(): Map<String, Map<String, String>> {
        val source = File(root, "desktop/src/main/java/app/cosmistream/I18n.java").readText()
            .substringAfter("buildTables() {").substringBefore("for (Language l : SUPPORTED)")
        val literal = Regex(LITERAL)
        return sections(source, Regex("all\\.put\\(\"([a-z]{2})\", mapOf\\(")) { body ->
            val strings = literal.findAll(body.replace(Regex("(?m)^\\s*//.*$"), "")).map { unescape(it.groupValues[1]) }.toList()
            assertEquals(0, strings.size % 2, "I18n.java: a mapOf has an English string without a translation")
            strings.chunked(2).associate { it[0] to it[1] }
        }
    }

    private fun sections(source: String, start: Regex, read: (String) -> Map<String, String>): Map<String, Map<String, String>> {
        val starts = start.findAll(source).toList()
        assertEquals(languages.toSet(), starts.map { it.groupValues[1] }.toSet(), "languages of the tables in the code")
        return starts.mapIndexed { i, m ->
            val body = source.substring(m.range.last + 1, starts.getOrNull(i + 1)?.range?.first ?: source.length)
            m.groupValues[1] to read(body).also { assertTrue(it.isNotEmpty(), "no strings read for ${m.value}") }
        }.toMap()
    }

    /** `\n`, `\t`, `\uXXXX` and `\x`, as written in the TSV files and in Kotlin / Java literals. */
    private fun unescape(text: String): String = ESCAPE.replace(text) {
        val e = it.groupValues[1]
        when {
            e.length > 1 -> e.substring(1).toInt(16).toChar().toString()
            e == "n" -> "\n"
            e == "t" -> "\t"
            else -> e
        }
    }

    private companion object {
        /** A quoted string; written so that long literals don't recurse in java.util.regex. */
        const val LITERAL = "\"([^\"\\\\]*+(?:\\\\.[^\"\\\\]*+)*+)\""
        val ESCAPE = Regex("""\\(u[0-9a-fA-F]{4}|.)""")
        val PLACEHOLDER = Regex("""\{\d+}|%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([sdf])""")
    }
}
