package app.cosmistream.android

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import java.util.Locale

/**
 * Automatic device language recognition and UI localization for CosmiStream Android.
 *
 * Defaults to `"auto"` (follows the device's system language) and also maps the device locale
 * to a default BCP-47 metadata language tag (e.g. `tr` -> `tr-TR`, `de` -> `de-DE`) so the app
 * speaks the user's device language out of the box.
 */
internal object AppI18n {
    const val PREF_APP_LANGUAGE = "app_language"
    const val AUTO = "auto"

    data class Language(
        val code: String,
        val nativeName: String,
        val metadataTag: String,
        val rtl: Boolean = false
    )

    val SUPPORTED: List<Language> = listOf(
        Language("en", "English", "en-US"),
        Language("tr", "Türkçe", "tr-TR"),
        Language("de", "Deutsch", "de-DE"),
        Language("es", "Español", "es-ES"),
        Language("fr", "Français", "fr-FR"),
        Language("it", "Italiano", "it-IT"),
        Language("pt", "Português", "pt-BR"),
        Language("ru", "Русский", "ru-RU"),
        Language("nl", "Nederlands", "nl-NL"),
        Language("pl", "Polski", "pl-PL"),
        Language("ja", "日本語", "ja-JP"),
        Language("ko", "한국어", "ko-KR"),
        Language("zh", "中文", "zh-CN"),
        Language("ar", "العربية", "ar-SA", rtl = true)
    )

    val METADATA_LANGUAGE_TAGS: List<String> = SUPPORTED.map { it.metadataTag }

    @Volatile
    var currentCode: String = "en"
        private set

    /** Languages that write decimals with a comma (23,4); the others keep the dot. Digits stay Latin everywhere. */
    private val COMMA_DECIMALS = setOf("tr", "de", "es", "fr", "it", "pt", "ru", "nl", "pl")

    /** [v] with [decimals] digits after the separator of the app's language: 23,4 in Turkish, 23.4 in English. */
    fun num(v: Double, decimals: Int): String {
        val s = String.format(java.util.Locale.US, "%." + decimals + "f", v)
        return if (currentCode in COMMA_DECIMALS) s.replace('.', ',') else s
    }

    private val SIZE_IN_TEXT = Regex("""(?<![\d.,])(\d+)\.(\d+)(\s?(?:GB|MB|KB|GiB|MiB|KiB|TB)\b)""")

    /** [text] with every "47.05 GB" style size written with the app language's separator. */
    fun sizesIn(text: String): String =
        if (currentCode !in COMMA_DECIMALS) text else SIZE_IN_TEXT.replace(text) { "${it.groupValues[1]},${it.groupValues[2]}${it.groupValues[3]}" }

    private val DECIMAL_RE = Regex("""\d+\.\d+""")

    /** A decimal from a source ("7.5", an IMDb rating) with the app language's separator. */
    fun decimal(s: String): String {
        val t = s.trim()
        return if (currentCode in COMMA_DECIMALS && DECIMAL_RE.matches(t)) t.replace('.', ',') else s
    }

    /** Whether [init] has chosen the language; [preload] only reads tables. */
    @Volatile
    private var ready = false

    @Volatile
    var prefCode: String = AUTO
        private set

    fun deviceLocale(ctx: Context? = null): Locale {
        if (ctx != null) {
            val cfg = ctx.resources?.configuration
            if (cfg != null) {
                val loc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    cfg.locales.takeIf { !it.isEmpty }?.get(0)
                } else {
                    @Suppress("DEPRECATION")
                    cfg.locale
                }
                if (loc != null && loc.language.isNotBlank()) return loc
            }
        }
        return Locale.getDefault()
    }

    /** Resolves a device [Locale] to one of [SUPPORTED] language codes, falling back to `"en"`. */
    fun resolveLanguageCode(locale: Locale): String {
        val raw = locale.language.lowercase(Locale.ROOT)
        // Legacy Java ISO codes (iw -> he, in -> id, ji -> yi) and exact supported matches.
        if (SUPPORTED.any { it.code == raw }) return raw
        return "en"
    }

    /** Resolves the saved preference (`"auto"` or explicit code) using the given [device] locale. */
    fun resolveEffectiveCode(savedPref: String?, device: Locale): String {
        val clean = savedPref?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty() || clean == AUTO) return resolveLanguageCode(device)
        val base = clean.substringBefore('-').substringBefore('_')
        return if (SUPPORTED.any { it.code == base }) base else resolveLanguageCode(device)
    }

    /** Maps a [Locale] (or active app language) to the closest BCP-47 metadata tag (e.g. `tr-TR`). */
    fun defaultMetadataLanguage(device: Locale = Locale.getDefault()): String {
        val lang = resolveLanguageCode(device)
        val country = device.country.uppercase(Locale.ROOT)
        val exact = if (country.length == 2) "$lang-$country" else ""
        if (exact in METADATA_LANGUAGE_TAGS) return exact
        return SUPPORTED.firstOrNull { it.code == lang }?.metadataTag ?: "en-US"
    }

    fun init(ctx: Context, prefs: SharedPreferences) {
        val saved = prefs.getString(PREF_APP_LANGUAGE, AUTO) ?: AUTO
        ready = true
        prefCode = saved
        switchTo(resolveEffectiveCode(saved, deviceLocale(ctx)))
        val manager = ctx.applicationContext.assets
        openAsset = { name -> manager.open("i18n/$name") }
        loadGenres()
        loadAssetTables(currentCode)
    }

    /**
     * From a background thread as the process starts: reads the saved language's tables, so [init] finds them loaded
     * (or waits for the rest of this read rather than doing it again). Switches nothing.
     */
    fun preload(ctx: Context, savedPref: String?) {
        val manager = ctx.applicationContext.assets
        openAsset = { name -> manager.open("i18n/$name") }
        loadGenres()
        loadAssetTables(resolveEffectiveCode(savedPref, deviceLocale(ctx)))
    }

    /**
     * Extra translations shipped as assets (too many for one Kotlin map initializer):
     * `assets/i18n/<code>.tsv` holds `English<TAB>Translation` lines and `assets/i18n/<code>_templates.tsv`
     * holds templates with `{0}`, `{1}`… placeholders (`{0} titles in library<TAB>Kütüphanede {0} yapım`),
     * which match strings the code builds at runtime. `\n` and `\t` inside a field are escapes.
     * Only the languages actually used are read and compiled (normally one, none for English).
     */
    @Volatile private var openAsset: ((String) -> java.io.InputStream)? = null
    private val ASSET_TABLES = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()
    private val ASSET_TEMPLATES = java.util.concurrent.ConcurrentHashMap<String, List<AssetTemplate>>()

    /**
     * [markers] are the English template's placeholder numbers in order of their capture groups,
     * [parts] the literal text around them. The regex is only compiled once a string has those
     * pieces: there are hundreds of templates, and regex work is slow on TV boxes.
     */
    private class AssetTemplate(val english: String, val parts: List<String>, val markers: List<String>, val translation: String) {
        val regex: Regex? by lazy {
            val sb = StringBuilder("^")
            parts.forEachIndexed { i, p ->
                if (p.isNotEmpty()) sb.append(Regex.escape(p))
                if (i < parts.size - 1) sb.append("(.+?)")
            }
            sb.append('$')
            runCatching { Regex(sb.toString(), RegexOption.DOT_MATCHES_ALL) }.getOrNull()
        }

        /** False only when [regex] can't match: the pieces in order, each placeholder taking at least one char. */
        fun mayMatch(s: String): Boolean {
            val first = parts.first()
            val last = parts.last()
            if (!s.startsWith(first) || !s.endsWith(last)) return false
            var end = first.length
            for (i in 1 until parts.size - 1) {
                val at = s.indexOf(parts[i], end + 1)
                if (at <= end) return false
                end = at + parts[i].length
            }
            return s.length - last.length > end
        }
    }

    private val MARKER_RE = Regex("""\{(\d+)\}""")

    private fun readAssetLines(name: String): List<String>? = runCatching {
        openAsset?.invoke(name)?.bufferedReader(Charsets.UTF_8)?.use { it.readLines() }
    }.getOrNull()

    private fun readPairs(name: String): List<Pair<String, String>> = readAssetLines(name).orEmpty().mapNotNull { line ->
        val tab = line.indexOf('\t')
        if (tab <= 0 || line.startsWith("#")) null
        else unescapeTsv(line.substring(0, tab)) to unescapeTsv(line.substring(tab + 1))
    }

    /** Reads [code]'s two tables once. Before [init] there are no assets, and nothing is remembered. */
    private fun loadAssetTables(code: String) {
        if (openAsset == null || code == "en" || ASSET_TABLES.containsKey(code)) return
        synchronized(ASSET_TABLES) {
            if (ASSET_TABLES.containsKey(code)) return
            // Most specific first: "{0} profile(s) on this device" before "{0} on this device".
            ASSET_TEMPLATES[code] = readPairs("${code}_templates.tsv")
                .sortedByDescending { (en, _) -> MARKER_RE.replace(en, "").length }
                .mapNotNull { (en, tr) -> template(en, tr) }
            // Last: its presence marks the language as loaded.
            ASSET_TABLES[code] = readPairs("$code.tsv").toMap()
        }
    }

    /** Genre and TMDB department names per language: language -> (lowercase English -> translation). */
    private val GENRES = java.util.concurrent.ConcurrentHashMap<String, Map<String, String>>()

    /** `assets/i18n/genres.tsv`: English, then one column per language in the header's order. */
    private fun loadGenres() = synchronized(GENRES) {
        if (GENRES.isNotEmpty()) return
        val lines = readAssetLines("genres.tsv") ?: return
        val header = lines.firstOrNull()?.removePrefix("#")?.split('\t') ?: return
        val codes = header.drop(1).map { it.trim().substringBefore(' ') }
        val maps = codes.associateWith { HashMap<String, String>() }
        for (line in lines.drop(1)) {
            if (line.isBlank() || line.startsWith("#")) continue
            val cols = line.split('\t')
            val en = cols[0].trim().lowercase(Locale.ROOT)
            codes.forEachIndexed { i, c -> cols.getOrNull(i + 1)?.trim()?.takeIf { it.isNotEmpty() }?.let { maps[c]?.put(en, it) } }
        }
        GENRES.putAll(maps)
    }

    /** A genre or TMDB department ("Drama", "acting", "Sci-Fi & Fantasy") in the app language; as is otherwise. */
    fun genre(name: String): String {
        if (currentCode == "en" || name.isBlank()) return name
        val table = GENRES[currentCode] ?: return name
        val key = name.trim().lowercase(Locale.ROOT)
        table[key]?.let { return it }
        // TMDB's "Science-Fiction" / Trakt's "science-fiction" / "sci fi"
        table[key.replace('-', ' ')]?.let { return it }
        return name
    }

    fun genres(names: List<String>): List<String> = names.map { genre(it) }

    /** The app language's locale (dates, numbers). */
    fun locale(): Locale = if (currentCode == "en") Locale.US else Locale.forLanguageTag(currentCode)

    /** "2009-12-28…" as a medium date in the app language ("28 Ara 1954"); the input when it isn't a date. */
    fun date(iso: String): String {
        if (iso.length < 10) return iso
        return runCatching {
            val utc = java.util.TimeZone.getTimeZone("UTC")
            val d = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = utc }.parse(iso.substring(0, 10))
                ?: return iso
            java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, locale()).apply { timeZone = utc }.format(d)
        }.getOrDefault(iso)
    }

    private val GENERIC_EPISODE_RE = Regex("""^Episode #?\d+(?:\.\d+)?$""", RegexOption.IGNORE_CASE)

    /** True for a placeholder instead of a real episode name: blank, "Episode 3" or IMDb's "Episode #1.3". */
    fun isGenericEpisode(title: String): Boolean = title.isBlank() || GENERIC_EPISODE_RE.matches(title.trim())

    /** "3. Pilot"; an episode without a name of its own is just "Episode 3" in the app language ("Bölüm 3"). */
    fun episodeLabel(number: Int, title: String): String =
        if (isGenericEpisode(title)) t("Episode $number") else "$number. $title"

    private val RUNTIME_UNITS = mapOf(
        "tr" to ("sa" to "dk"), "de" to ("Std." to "Min."), "es" to ("h" to "min"), "fr" to ("h" to "min"),
        "it" to ("h" to "min"), "pt" to ("h" to "min"), "ru" to ("ч" to "мин"), "nl" to ("u" to "min"),
        "pl" to ("godz." to "min"), "ja" to ("時間" to "分"), "ko" to ("시간" to "분"), "zh" to ("小时" to "分钟"),
        "ar" to ("س" to "د"))
    private val RUNTIME_RE = Regex("""^(?:(\d+)\s*h)?\s*(?:(\d+)\s*m(?:in)?)?$""", RegexOption.IGNORE_CASE)

    /** A runtime as "1h 45m" / "45m" / "2h" (also "2h 47min", "167 min"), in the app language ("1 sa 45 dk"). */
    fun runtime(s: String): String {
        val (hu, mu) = RUNTIME_UNITS[currentCode] ?: return s
        val m = RUNTIME_RE.matchEntire(s.trim()) ?: return s
        if (m.groupValues[1].isEmpty() && m.groupValues[2].isEmpty()) return s
        // "167 min" -> 2 h 47 min
        val total = (m.groupValues[1].toIntOrNull() ?: 0) * 60 + (m.groupValues[2].toIntOrNull() ?: 0)
        if (total <= 0) return s
        val h = if (total >= 60) (total / 60).toString() else ""
        val min = if (total % 60 != 0 || total < 60) (total % 60).toString() else ""
        val cjk = currentCode == "ja" || currentCode == "ko" || currentCode == "zh"
        val sep = if (cjk) "" else " "
        return listOfNotNull(h.takeIf { it.isNotEmpty() }?.let { "$it$sep$hu" }, min.takeIf { it.isNotEmpty() }?.let { "$it$sep$mu" })
            .joinToString(" ")
    }

    private fun unescapeTsv(s: String): String = s.replace("\\n", "\n").replace("\\t", "\t")

    /** Capitals by the app's language: Turkish "i" becomes "İ". For text already translated. */
    fun upper(s: String): String = s.uppercase(locale()).replace("COSMİSTREAM", "COSMISTREAM")

    /** "{0} titles in library" → the literal pieces around the placeholders, which are captured in order. */
    private fun template(en: String, tr: String): AssetTemplate? {
        val markers = MARKER_RE.findAll(en).map { it.groupValues[1] }.toList()
        if (markers.isEmpty()) return null
        return AssetTemplate(en, MARKER_RE.split(en), markers, tr)
    }

    private fun translateFromAssets(english: String, langCode: String): String? {
        loadAssetTables(langCode)
        ASSET_TABLES[langCode]?.get(english)?.let { return it }
        for (t in ASSET_TEMPLATES[langCode].orEmpty()) {
            if (!t.mayMatch(english)) continue
            val m = t.regex?.matchEntire(english) ?: continue
            var out = t.translation
            m.groupValues.drop(1).forEachIndexed { i, value ->
                val n = t.markers.getOrNull(i) ?: return@forEachIndexed
                // A placeholder that is itself English UI text ("Movies") gets translated too.
                out = out.replace("{$n}", TABLES[langCode]?.get(value) ?: ASSET_TABLES[langCode]?.get(value) ?: value)
            }
            return out
        }
        return null
    }

    fun applyPref(savedPref: String, device: Locale) {
        prefCode = savedPref.ifBlank { AUTO }
        switchTo(resolveEffectiveCode(prefCode, device))
    }

    private fun switchTo(code: String) {
        if (code == currentCode) return
        currentCode = code
        synchronized(cache) { cache.clear() }
    }

    private const val CACHE_SIZE = 3000
    private const val CACHE_MAX_LENGTH = 400

    /**
     * (language, English) → result for strings that aren't table keys. Misses are kept too (as the
     * English text): most strings on screen are titles and names, asked for again on every redraw.
     */
    private val cache = object : LinkedHashMap<Pair<String, String>, String>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, String>, String>?) = size > CACHE_SIZE
    }

    /** Unit tests have no AssetManager: they hand in the tsv files. Null goes back to none. */
    internal fun useAssetsForTest(open: ((String) -> java.io.InputStream)?) {
        synchronized(ASSET_TABLES) {
            openAsset = open
            ASSET_TABLES.clear()
            ASSET_TEMPLATES.clear()
        }
        synchronized(cache) { cache.clear() }
    }

    fun languageByCode(code: String): Language =
        SUPPORTED.firstOrNull { it.code == code } ?: SUPPORTED.first()

    fun displayLabel(savedPref: String?, device: Locale): String {
        val clean = savedPref?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty() || clean == AUTO) {
            val detected = languageByCode(resolveLanguageCode(device))
            return "${t("System default")} (${detected.nativeName})"
        }
        return languageByCode(resolveEffectiveCode(clean, device)).nativeName
    }

    /** Translates a UI string into the currently active language, falling back to [english]. */
    fun t(english: String): String = translate(english, currentCode)

    /**
     * The template [english] ("New episode: {0}") in the app language, filled with [args] exactly as they are.
     * For words from outside (titles, names), which [t] could mistake for UI text ("Home", "Up").
     */
    fun fill(english: String, vararg args: Any): String {
        val code = currentCode
        if (code != "en") loadAssetTables(code)
        val words = if (code == "en") english
            else ASSET_TEMPLATES[code]?.firstOrNull { it.english == english }?.translation ?: english
        return MARKER_RE.replace(words) { m -> args.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }
    }

    /** Each of [parts] translated on its own, for lines put together from several facts ("Paused · 40%"). */
    fun join(parts: List<String>, separator: String = " · "): String = parts.joinToString(separator) { t(it) }

    /** "5 minutes ago" in the app language, which may differ from the device's. */
    fun ago(atMs: Long): String {
        val min = ((System.currentTimeMillis() - atMs) / 60_000L).coerceAtLeast(0L)
        return runCatching {
            val f = android.icu.text.RelativeDateTimeFormatter.getInstance(locale())
            val (n, unit) = when {
                min < 60 -> min to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MINUTES
                min < 24 * 60 -> min / 60 to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.HOURS
                else -> min / (24 * 60) to android.icu.text.RelativeDateTimeFormatter.RelativeUnit.DAYS
            }
            f.format(n.toDouble(), android.icu.text.RelativeDateTimeFormatter.Direction.LAST, unit)
        }.getOrElse { android.text.format.DateUtils.getRelativeTimeSpanString(atMs).toString() }
    }

    /** For services and workers, which Android may start without any page having called [init]. */
    fun ensure(ctx: Context) {
        if (openAsset == null || !ready) init(ctx, ctx.getSharedPreferences(SplitPrefs.MAIN_FILE, Context.MODE_PRIVATE))
    }

    fun translate(english: String, langCode: String): String {
        if (langCode == "en" || english.isEmpty()) return english
        TABLES[langCode]?.get(english)?.let { return it }
        val key = if (english.length <= CACHE_MAX_LENGTH) langCode to english else null
        if (key != null) synchronized(cache) { cache[key] }?.let { return it }
        val out = (if (langCode == "tr") translateDynamicTr(english) else null)
            ?: translateFromAssets(english, langCode)
            ?: english
        // Before the asset tables are read a miss may only be temporary.
        if (key != null && ASSET_TABLES.containsKey(langCode)) synchronized(cache) { cache[key] = out }
        return out
    }

    private val TR_FEATURED_RE by lazy { Regex("""^FEATURED\s*·\s*(\d+\s*/\s*\d+)$""") }
    private val TR_READY_INSTALL_RE by lazy { Regex("""^CosmiStream v(\S+) is ready to install$""") }
    private val TR_UP_TO_DATE_RE by lazy { Regex("""^CosmiStream v(\S+) is up to date\.$""") }
    private val TR_VER_AVAIL_RE by lazy { Regex("""^v(\S+) available · Backup & Restore$""") }
    private val TR_VER_UPDATES_RE by lazy { Regex("""^v(\S+) · Updates & Backup$""") }
    private val TR_PLAY_EP_RE by lazy { Regex("""^Play S(\d+) E(\d+)$""") }
    private val TR_SEASON_RE by lazy { Regex("""^Season (\d+)$""") }
    private val TR_SEASON_WATCHED_RE by lazy { Regex("""^Season (\d+)\s*·\s*(\d+/\d+) watched$""") }
    private val TR_ALL_COUNT_RE by lazy { Regex("""^All \((\d+)\)$""") }
    private val TR_LOADING_STREAMS_RE by lazy { Regex("""^Loading streams from (\d+) add-on\(s\)…$""") }
    private val TR_NO_STREAMS_FROM_RE by lazy { Regex("""^No streams from (.+) for this title\.$""") }
    private val TR_SEARCHING_RE by lazy { Regex("""^Searching (.+)…$""") }
    private val TR_BROWSE_RE by lazy { Regex("""^Browse (.+)$""") }
    private val TR_CAST_RE by lazy { Regex("""^Cast: (.+)$""") }
    private val TR_METADATA_RE by lazy { Regex("""^Metadata: (.+) · details from Cinemeta$""") }
    private val TR_LATEST_IN_RE by lazy { Regex("""^Latest in (.+)$""") }
    private val TR_FOLLOWED_RE by lazy { Regex("""^Followed titles \((\d+)\)$""") }
    private val TR_ADDON_COUNT_RE by lazy { Regex("""^(\d+) add-on\(s\)( · Refreshing…)?$""") }
    private val TR_CHANNELS_LOADED_RE by lazy { Regex("""^(\d+) channels loaded$""") }
    private val TR_MIN_LEFT_RE by lazy { Regex("""^(\d+)m left$""") }
    private val TR_PCT_WATCHED_RE by lazy { Regex("""^(\d+)% watched$""") }
    private val TR_NEXT_EP_RE by lazy { Regex("""^Next: (.+)$""") }
    private val TR_POPULAR_WEEK_RE by lazy { Regex("""^Popular This Week\s*·\s*(.+)$""") }
    private val TR_TITLES_COUNT_RE by lazy { Regex("""^(\d+) titles$""") }
    private val TR_CHARACTERS_COUNT_RE by lazy { Regex("""^(\d+) characters$""") }
    private val TR_PERFORMANCES_COUNT_RE by lazy { Regex("""^(\d+) performances$""") }
    private val TR_STATIONS_COUNT_RE by lazy { Regex("""^(\d+) stations$""") }

    /** How the TR_* patterns below begin; those not listed here begin with a number. */
    private val TR_PREFIXES = arrayOf(
        "FEATURED", "CosmiStream v", "v", "Play S", "Season ", "All (", "Loading streams from ", "No streams from ",
        "Searching ", "Browse ", "Cast: ", "Metadata: ", "Latest in ", "Followed titles (", "Next: ", "Popular This Week",
    )

    private fun translateDynamicTr(s: String): String? {
        // Ahead of thirty regexes; \d also takes non-ASCII digits on Android, hence isDigit.
        val c = s.first()
        if (!c.isDigit() && !c.isSurrogate() && TR_PREFIXES.none { s.startsWith(it) }) return null
        TR_FEATURED_RE.matchEntire(s)?.let { return "ÖNE ÇIKAN  ·  ${it.groupValues[1]}" }
        TR_READY_INSTALL_RE.matchEntire(s)?.let { return "CosmiStream v${it.groupValues[1]} yüklemeye hazır" }
        TR_UP_TO_DATE_RE.matchEntire(s)?.let { return "CosmiStream v${it.groupValues[1]} güncel." }
        TR_VER_AVAIL_RE.matchEntire(s)?.let { return "v${it.groupValues[1]} mevcut · Yedekle ve Geri Yükle" }
        TR_VER_UPDATES_RE.matchEntire(s)?.let { return "v${it.groupValues[1]} · Güncellemeler ve Yedekleme" }
        TR_PLAY_EP_RE.matchEntire(s)?.let { return "S${it.groupValues[1]} B${it.groupValues[2]} Oynat" }
        TR_SEASON_RE.matchEntire(s)?.let { return "Sezon ${it.groupValues[1]}" }
        TR_SEASON_WATCHED_RE.matchEntire(s)?.let { return "Sezon ${it.groupValues[1]} · ${it.groupValues[2]} izlendi" }
        TR_ALL_COUNT_RE.matchEntire(s)?.let { return "Tümü (${it.groupValues[1]})" }
        TR_LOADING_STREAMS_RE.matchEntire(s)?.let { return "${it.groupValues[1]} eklentiden yayınlar yükleniyor…" }
        TR_NO_STREAMS_FROM_RE.matchEntire(s)?.let { return "Bu yapım için ${it.groupValues[1]} kaynağında yayın bulunamadı." }
        TR_SEARCHING_RE.matchEntire(s)?.let { return "${it.groupValues[1]} aranıyor…" }
        TR_BROWSE_RE.matchEntire(s)?.let { return "${it.groupValues[1]} içeriğine göz at" }
        TR_CAST_RE.matchEntire(s)?.let { return "Oyuncular: ${it.groupValues[1]}" }
        TR_METADATA_RE.matchEntire(s)?.let { return "Meta veri: ${it.groupValues[1]} · Cinemeta detayları" }
        TR_LATEST_IN_RE.matchEntire(s)?.let { return "${it.groupValues[1]} — En Yeniler" }
        TR_FOLLOWED_RE.matchEntire(s)?.let { return "Takip edilen yapımlar (${it.groupValues[1]})" }
        TR_ADDON_COUNT_RE.matchEntire(s)?.let {
            val suf = if (it.groupValues[2].isNotEmpty()) " · Yenileniyor…" else ""
            return "${it.groupValues[1]} eklenti$suf"
        }
        TR_CHANNELS_LOADED_RE.matchEntire(s)?.let { return "${it.groupValues[1]} kanal yüklendi" }
        TR_MIN_LEFT_RE.matchEntire(s)?.let { return "${it.groupValues[1]} dk kaldı" }
        TR_PCT_WATCHED_RE.matchEntire(s)?.let { return "%${it.groupValues[1]} izlendi" }
        TR_NEXT_EP_RE.matchEntire(s)?.let { return "Sonraki: ${it.groupValues[1]}" }
        TR_POPULAR_WEEK_RE.matchEntire(s)?.let { return "Bu Hafta Popüler · ${it.groupValues[1]}" }
        TR_TITLES_COUNT_RE.matchEntire(s)?.let { return "${it.groupValues[1]} yapım" }
        TR_CHARACTERS_COUNT_RE.matchEntire(s)?.let { return "${it.groupValues[1]} karakter" }
        TR_PERFORMANCES_COUNT_RE.matchEntire(s)?.let { return "${it.groupValues[1]} gösteri" }
        TR_STATIONS_COUNT_RE.matchEntire(s)?.let { return "${it.groupValues[1]} istasyon" }
        return null
    }

    private val TABLES: Map<String, Map<String, String>> = mapOf(
        "tr" to mapOf(
            // Navigation & core tabs
            "Home" to "Ana Sayfa",
            "Cast" to "Oyuncular",
            "Trailers" to "Fragmanlar",
            "Trailer" to "Fragman",
            "Teaser" to "Tanıtım",
            "Clip" to "Klip",
            "Featurette" to "Özel Video",
            "Behind the Scenes" to "Kamera Arkası",
            "Opening Credits" to "Açılış Jeneriği",
            "Bloopers" to "Çekim Hataları",
            "Recap" to "Özet",
            "Filmography" to "Filmografi",
            "Biography" to "Biyografi",
            "Born" to "Doğum",
            "Died" to "Vefat",
            "Website" to "Web Sitesi",
            "Show More" to "Daha Fazla",
            "Show Less" to "Daha Az",
            "No biography available." to "Biyografi bulunmuyor.",
            "Loading biography and filmography…" to "Biyografi ve filmografi yükleniyor…",
            "TMDB API Key (Optional)" to "TMDB API Anahtarı (İsteğe Bağlı)",
            "Enrich cast, portraits, trailers & localized bios with TMDB" to "Oyuncuları, portreleri, fragmanları ve biyografileri TMDB ile zenginleştir",
            "Use your MDBList key for Rotten Tomatoes scores (falls back to public lookup)" to "Rotten Tomatoes puanları için MDBList anahtarınızı kullanın (yoksa herkese açık kaynak kullanılır)",
            "Discover" to "Keşfet",
            "Live TV" to "Canlı TV",
            "YouTube" to "YouTube",
            "Library" to "Kütüphane",
            "In Library" to "Kütüphanede",
            "Settings" to "Ayarlar",
            "Search" to "Ara",
            "Downloads" to "İndirmeler",
            "Add-ons" to "Eklentiler",
            "Watch Together" to "Birlikte İzle",
            // Player: PiP, share & cast
            "Share & Cast" to "Paylaş ve Yayınla",
            "Open in Just Player" to "Just Player'da aç",
            "In-app Dolby Vision engine (ExoPlayer)" to "Uygulama içi Dolby Vision motoru (ExoPlayer)",
            "Get Just Player" to "Just Player'ı edin",
            "Dolby Vision & HDR10+ player" to "Dolby Vision ve HDR10+ oynatıcısı",
            "search failed" to "arama başarısız",
            "Running, scheduled, saved" to "Süren, planlanan, kaydedilen",
            "Record…" to "Kaydet…",
            "This programme" to "Bu program",
            "until" to "bitiş",
            "Next" to "Sıradaki",
            "minutes" to "dakika",
            "hour" to "saat",
            "hours" to "saat",
            "Until I stop it (at most 6 hours)" to "Ben durdurana kadar (en fazla 6 saat)",
            "Schedule…" to "Zamanla…",
            "Length" to "Süre",
            "Saved recordings" to "Kaydedilenler",
            "Play" to "Oynat",
            "Nothing recorded yet. In a channel's schedule, use Record… (the programme on now, a length, or Schedule…), or Save on a catch-up programme." to "Henüz kayıt yok. Bir kanalın yayın akışında Kaydet…'i (şu anki program, bir süre ya da Zamanla…) veya geriye dönük bir programda Kaydet'i kullanın.",
            "Titles" to "Yapımlar",
            "Recordings" to "Kayıtlar",
            "Record" to "Kaydet",
            "Record when it starts" to "Başlayınca kaydet",
            "Recording" to "Kaydediliyor",
            "Scheduled" to "Planlandı",
            "Save" to "Kaydet",
            "Saving" to "Kaydediliyor",
            "Recorded" to "Kaydedildi",
            "Recording failed" to "Kayıt başarısız",
            "Will record at" to "Kayıt saati:",
            "Starts at" to "Başlangıç:",
            "Stopped" to "Durduruldu",
            "Saved to" to "Kayıt yeri:",
            "Done" to "Bitti",
            "Failed" to "Başarısız",
            "Nothing recorded yet. In a channel's schedule, use Record on the programme on now or one coming up, or Save on a catch-up programme." to "Henüz kayıt yok. Bir kanalın yayın akışında şu anki ya da sıradaki programda Kaydet'i, geriye dönük bir programda Kaydet'i kullanın.",
            "Stalker portal" to "Stalker portalı",
            "Portal address" to "Portal adresi",
            "MAC address" to "MAC adresi",
            "Couldn't start the channel" to "Kanal başlatılamadı",
            "Enter the portal address and a MAC address like 00:1A:79:12:34:56" to "Portal adresini ve 00:1A:79:12:34:56 gibi bir MAC adresi girin",
            "The portal address and the MAC address your provider registered (00:1A:79:…)." to "Portal adresi ve sağlayıcınızın kaydettiği MAC adresi (00:1A:79:…).",
            "Catch-up" to "Geriye dönük izleme",
            "day" to "gün",
            "days" to "gün",
            "From the start" to "Baştan izle",
            "Coming up" to "Sıradakiler",
            "This channel's catch-up address couldn't be made." to "Bu kanalın geriye dönük izleme adresi oluşturulamadı.",
            "Other servers" to "Diğer sunucular",
            "Switch to this server" to "Bu sunucuya geç",
            "Remove from this device" to "Bu cihazdan kaldır",
            "Switched to" to "Geçildi:",
            "Add another server" to "Başka bir sunucu ekle",
            "Sign in to one more Jellyfin, Emby or Silo server; switch between them here" to "Bir Jellyfin, Emby veya Silo sunucusunda daha oturum açın; aralarında buradan geçiş yapın",
            "TV rendering" to "TV görüntü işleme",
            "Auto (Smooth)" to "Otomatik (Akıcı)",
            "Auto (Quality)" to "Otomatik (Kalite)",
            "Smooth" to "Akıcı",
            "Quality" to "Kalite",
            "Smooth reduces artwork bandwidth and billboard effects; video stays native resolution" to "Akıcı, görsel bant genişliğini ve vitrin efektlerini azaltır; video kendi çözünürlüğünde kalır",
            "Subtitle appearance" to "Altyazı görünümü",
            "Size" to "Boyut",
            "Color" to "Renk",
            "Position" to "Konum",
            "Bold" to "Kalın",
            "Subtitle text size" to "Altyazı metin boyutu",
            "Text color of plain subtitles (SRT, VTT)" to "Düz altyazıların metin rengi (SRT, VTT)",
            "Outline around the letters, or a dark box behind them" to "Harflerin çevresinde kontur veya arkalarında koyu bir kutu",
            "Raise subtitles above burned-in text or the player controls" to "Altyazıları gömülü yazıların veya oynatıcı kontrollerinin üstüne çıkar",
            "Bold subtitle text" to "Kalın altyazı metni",
            "Small" to "Küçük",
            "Normal" to "Normal",
            "Large" to "Büyük",
            "Extra large" to "Çok büyük",
            "White" to "Beyaz",
            "Yellow" to "Sarı",
            "Cyan" to "Camgöbeği",
            "Green" to "Yeşil",
            "Outline" to "Kontur",
            "Shadow box" to "Gölge kutusu",
            "Bottom" to "Alt",
            "Raised" to "Yükseltilmiş",
            "No internet connection" to "İnternet bağlantısı yok",
            "The request timed out" to "İstek zaman aşımına uğradı",
            "Couldn't connect" to "Bağlanılamadı",
            "Unexpected response" to "Beklenmeyen yanıt",
            "Built-in player" to "Yerleşik oynatıcı",
            "For streams named DV / Dolby Vision / HDR10+: ask, always open them in Just Player (Dolby Vision on compatible devices), or keep the engine above" to "DV / Dolby Vision / HDR10+ adlı yayınlar için: sor, her zaman Just Player'da aç (uyumlu cihazlarda Dolby Vision) veya yukarıdaki motoru kullan",
            "Ask each time" to "Her seferinde sor",
            "Remember my choice" to "Seçimimi hatırla",
            "This is a Dolby Vision / HDR10+ stream" to "Bu bir Dolby Vision / HDR10+ yayını",
            "Just Player can play Dolby Vision on compatible devices. Open this stream there?" to "Just Player uyumlu cihazlarda Dolby Vision oynatabilir. Bu yayın orada açılsın mı?",
            "Play here" to "Burada oynat",
            "Dolby Vision on compatible devices · resumes where you stop" to "Uyumlu cihazlarda Dolby Vision · kaldığın yerden devam eder",
            "Just Player isn't installed — opening its page" to "Just Player yüklü değil — sayfası açılıyor",
            "Just Player (external)" to "Just Player (harici)",
            "In-app Dolby Vision engine" to "Uygulama içi Dolby Vision motoru",
            "For streams named DV / Dolby Vision / HDR10+: ask, play them here with the Dolby Vision engine (ExoPlayer, this device's Dolby Vision / HDR decoders), keep the engine above, or open them in Just Player" to "DV / Dolby Vision / HDR10+ adlı yayınlar için: sor, burada Dolby Vision motoruyla oynat (ExoPlayer, bu cihazın Dolby Vision / HDR kod çözücüleri), yukarıdaki motoru kullan veya Just Player'da aç",
            "Play with Dolby Vision engine" to "Dolby Vision motoruyla oynat",
            "Play with mpv" to "mpv ile oynat",
            "The Dolby Vision engine plays it here with this device's Dolby Vision / HDR decoders (HDR10 when the device has no Dolby Vision decoder). mpv plays it as usual." to "Dolby Vision motoru bunu burada bu cihazın Dolby Vision / HDR kod çözücüleriyle oynatır (cihazda Dolby Vision kod çözücüsü yoksa HDR10 olarak). mpv her zamanki gibi oynatır.",
            "libmpv (with automatic VLC fallback), libVLC, or Just Player: good for Dolby Vision on compatible devices (Profile 7 plays as 8.1 without the enhancement layer; depends on the device)" to "libmpv (otomatik VLC yedeğiyle), libVLC veya Just Player: uyumlu cihazlarda Dolby Vision için iyi (Profile 7, iyileştirme katmanı olmadan 8.1 olarak oynatılır; cihaza bağlıdır)",
            "Share, cast or open in another app" to "Paylaş, yayınla veya başka uygulamada aç",
            "PiP" to "PiP",
            "Picture-in-Picture" to "Resim içinde Resim",
            "Keep watching in a floating window" to "Kayan bir pencerede izlemeye devam et",
            "Picture-in-Picture isn't available" to "Resim içinde Resim kullanılamıyor",
            "Picture-in-Picture on Home" to "Ana ekranda Resim içinde Resim",
            "Keep playing in a floating window when you leave the app during playback" to "Oynatma sırasında uygulamadan çıktığınızda kayan pencerede oynatmaya devam et",
            "Cast remote" to "Yayın kumandası",
            "Casting to" to "Yayınlanıyor:",
            "Copy magnet link" to "Magnet bağlantısını kopyala",
            "Paste into a torrent app to download" to "İndirmek için bir torrent uygulamasına yapıştırın",
            "Magnet link copied" to "Magnet bağlantısı kopyalandı",
            "Copy stream link" to "Yayın bağlantısını kopyala",
            "Includes your server access key — share carefully" to "Sunucu erişim anahtarınızı içerir — dikkatli paylaşın",
            "Direct link for downloaders or other apps" to "İndiriciler veya diğer uygulamalar için doğrudan bağlantı",
            "Link copied" to "Bağlantı kopyalandı",
            "Cast to Chromecast…" to "Chromecast'e yayınla…",
            "Google Cast devices and TVs on this Wi‑Fi" to "Bu Wi‑Fi ağındaki Google Cast cihazları ve TV'ler",
            "Cast to FCast…" to "FCast'e yayınla…",
            "FCast receivers on this Wi‑Fi" to "Bu Wi‑Fi ağındaki FCast alıcıları",
            "Open in external player" to "Harici oynatıcıda aç",
            "VLC, MX Player, Just Player…" to "VLC, MX Player, Just Player…",
            "Screen mirroring (Miracast)" to "Ekran yansıtma (Miracast)",
            "Mirror this screen with the system cast menu" to "Bu ekranı sistemin yayın menüsüyle yansıt",
            "Screen mirroring isn't available on this device" to "Bu cihazda ekran yansıtma kullanılamıyor",
            "Enter IP address…" to "IP adresi gir…",
            "Searching for devices…" to "Cihazlar aranıyor…",
            "No devices found" to "Cihaz bulunamadı",
            "Connect" to "Bağlan",
            "Connecting to" to "Bağlanılıyor:",
            "Starting playback on the receiver…" to "Alıcıda oynatma başlatılıyor…",
            "Couldn't start casting" to "Yayın başlatılamadı",
            "Casting finished" to "Yayın bitti",
            "Stop casting" to "Yayını durdur",
            "Paused" to "Duraklatıldı",
            "Playing" to "Oynatılıyor",
            "Pause" to "Duraklat",
            "Play" to "Oynat",
            "Close" to "Kapat",
            "Cancel" to "İptal",
            "Connect to Wi‑Fi to cast" to "Yayın için Wi‑Fi'ye bağlanın",
            "Couldn't open this file for casting" to "Bu dosya yayın için açılamadı",
            "Chromecast may not play MKV files; pick an MP4 source if it fails" to "Chromecast MKV dosyalarını oynatamayabilir; olmazsa MP4 kaynağı seçin",
            "This file can't be shared with other apps" to "Bu dosya diğer uygulamalarla paylaşılamaz",
            "Open with" to "Birlikte aç",
            "No app can open this stream" to "Bu yayını açabilecek uygulama yok",
            // Settings groups
            "Preferences" to "Tercihler",
            "Integrations" to "Entegrasyonlar",
            "This device" to "Bu cihaz",
            "Account" to "Hesap",
            // Settings pages
            "Interface" to "Arayüz",
            "Player" to "Oynatıcı",
            "Streaming" to "Yayın",
            "Subtitles" to "Altyazılar",
            "Metadata" to "Meta Veriler",
            "Sync & Ratings" to "Eşitleme ve Puanlar",
            "Sources & Add-ons" to "Kaynaklar ve Eklentiler",
            "Jellyfin" to "Jellyfin",
            "Jellyfin / Emby / Silo" to "Jellyfin / Emby / Silo",
            "Browse and play media from your own Jellyfin, Emby or Silo server" to "Kendi Jellyfin, Emby veya Silo sunucundaki medyaya göz at ve oynat",
            "Media server" to "Medya sunucusu",
            "Media server user" to "Medya sunucusu kullanıcısı",
            "Server address (http://192.168.1.10:8096 or https://host/emby)" to "Sunucu adresi (http://192.168.1.10:8096 veya https://host/emby)",
            "Enter your username." to "Kullanıcı adını gir.",
            "Trackers" to "Takipçiler",
            "Notifications" to "Bildirimler",
            "About" to "Hakkında",
            "Manage Profiles" to "Profilleri Yönet",
            "Themes" to "Temalar",
            "Marketplace" to "Mağaza",
            "CloudStream" to "CloudStream",
            // Settings subtitles
            "Layout and startup preferences saved on this device" to "Bu cihazda kayıtlı düzen, dil ve başlangıç tercihleri",
            "Playback, skip segments, Up Next, HDR pipeline and GLSL upscaling shaders" to "Oynatma, bölüm atlama, Sıradaki, HDR ve GLSL yükseltme gölgelendiricileri",
            "Local streaming server, torrent cache, peer profile and transcode options" to "Yerel yayın sunucusu, torrent önbelleği, eş profili ve dönüştürme seçenekleri",
            "Preferred languages and online subtitle add-ons" to "Tercih edilen diller ve çevrimiçi altyazı eklentileri",
            "Metadata providers, language and artwork sources" to "Meta veri sağlayıcıları, dil ve görsel kaynakları",
            "External ratings and catalog enrichment" to "Harici puanlar ve katalog zenginleştirme",
            "Stremio add-ons, web sources and Live TV" to "Stremio eklentileri, web kaynakları ve Canlı TV",
            "Browse and play media from your own Jellyfin server" to "Kendi Jellyfin sunucunuzdan medya gezin ve oynatın",
            "Trakt, FOSS self-hosted & cloud watch trackers, Letterboxd and webhooks" to "Trakt, açık kaynaklı ve bulut izleme takipçileri, Letterboxd ve webhook'lar",
            "Verified channel episodes, quality and YouTube page" to "Doğrulanmış kanal bölümleri, kalite ve YouTube sayfası",
            "Synchronized playback over the Syncplay protocol" to "Syncplay protokolü üzerinden senkronize oynatma",
            "Offline downloads, Wi-Fi policy and local files" to "Çevrimdışı indirmeler, Wi-Fi politikası ve yerel dosyalar",
            "Release alerts and self-hosted UnifiedPush notifier" to "Yeni bölüm bildirimleri ve UnifiedPush uyarıcısı",
            "App version, updates, backups and local data" to "Uygulama sürümü, güncellemeler, yedekler ve yerel veriler",
            "Profiles on this device" to "Bu cihazdaki profiller",
            "Built-in dark, OLED and light themes plus custom palettes" to "Yerleşik koyu, OLED ve açık temalar ile özel paletler",
            "Community add-ons from stremio-addons.net and Stremio's official collection" to "stremio-addons.net ve Stremio'nun resmi topluluk eklentileri",
            "CloudStream repositories and .cs3 plugins, run on this device" to "Bu cihazda çalışan CloudStream depoları ve .cs3 eklentileri",
            // Interface & Language settings
            "Layout" to "Düzen",
            "Language" to "Dil",
            "App language" to "Uygulama dili",
            "System default" to "Sistem varsayılanı",
            "Automatically follows your device's language" to "Cihazınızın dilini otomatik olarak izler",
            "Interface layout" to "Arayüz düzeni",
            "Auto" to "Otomatik",
            "TV" to "TV",
            "Mobile" to "Mobil",
            "Startup" to "Başlangıç",
            "Remember last profile" to "Son profili hatırla",
            "Open straight into the last selected profile" to "Doğrudan son seçilen profille aç",
            "Privacy" to "Gizlilik",
            "Clear search history" to "Arama geçmişini temizle",
            "Remove local search queries from this session" to "Bu oturumdaki yerel arama sorgularını sil",
            "Search settings" to "Ayarlarda ara",
            "Search settings…" to "Ayarlarda ara…",
            // Common sections & actions
            "Play" to "Oynat",
            "Resume" to "Devam Et",
            "Watch" to "İzle",
            "More info" to "Daha fazla bilgi",
            "Info" to "Bilgi",
            "Continue Watching" to "İzlemeye Devam Et",
            "Continue watching" to "İzlemeye Devam Et",
            "Continue watching (Jellyfin)" to "İzlemeye Devam Et (Jellyfin)",
            "Trending Movies" to "Trend Filmler",
            "Trending Series" to "Trend Diziler",
            "Popular Movies" to "Popüler Filmler",
            "Popular movies" to "Popüler Filmler",
            "Popular Series" to "Popüler Diziler",
            "Popular series" to "Popüler Diziler",
            "Upcoming" to "Yakında",
            "AUTO / PASSTHROUGH: HDR10, HLG and YouTube HDR play through ExoPlayer and switch the screen to HDR. TONE_MAP / FORCE_SDR: mpv tone-maps them to SDR" to
                "AUTO / PASSTHROUGH: HDR10, HLG ve YouTube HDR ExoPlayer ile oynatılır ve ekran HDR moduna geçer. TONE_MAP / FORCE_SDR: mpv bunları SDR'ye ton eşler",
            "TV picture processing" to "TV görüntü işleme",
            "Play every video through this TV's own decoder so the Sony picture processor (Cognitive Processor XR / X1) handles upscaling, contrast, motion and HDR. GLSL shaders are not used then" to
                "Tüm videolar bu TV'nin kendi kod çözücüsüyle oynatılır; böylece Sony görüntü işlemcisi (Cognitive Processor XR / X1) ölçekleme, kontrast, hareket ve HDR'yi üstlenir. Bu durumda GLSL gölgelendiricileri kullanılmaz",
            "Play every video through this TV's own decoder so its picture processor handles upscaling, contrast, motion and HDR. GLSL shaders are not used then" to
                "Tüm videolar bu TV'nin kendi kod çözücüsüyle oynatılır; böylece TV'nin görüntü işlemcisi ölçekleme, kontrast, hareket ve HDR'yi üstlenir. Bu durumda GLSL gölgelendiricileri kullanılmaz",
            "Match frame rate" to "Kare hızını eşle",
            "Switch the screen to the video's frame rate (23.976 / 24 / 25 / 50 / 60 Hz) for smooth motion without judder. Works with TV picture processing and HDR / Dolby Vision playback" to
                "Takılmasız akıcı hareket için ekranı videonun kare hızına (23.976 / 24 / 25 / 50 / 60 Hz) geçirir. TV görüntü işleme ve HDR / Dolby Vision oynatmada çalışır",
            "PASSTHROUGH: HDR10, HLG and YouTube HDR play through ExoPlayer in HDR. AUTO / TONE_MAP / FORCE_SDR: mpv plays them, tone-mapped to SDR" to
                "PASSTHROUGH: HDR10, HLG ve YouTube HDR ExoPlayer ile HDR olarak oynatılır. AUTO / TONE_MAP / FORCE_SDR: mpv oynatır, SDR'ye ton eşlenir",
            "This screen doesn't report HDR support: HDR streams are tone-mapped to SDR" to
                "Bu ekran HDR desteği bildirmiyor: HDR yayınlar SDR'ye ton eşlenir",
            "On" to "Açık",
            "Upcoming Movies" to "Yakında Gelecek Filmler",
            "Upcoming Series" to "Yakında Gelecek Diziler",
            "Top 10 Today" to "Bugün İlk 10",
            "Sample films" to "Örnek Filmler",
            "Saved on this device" to "Bu Cihazda Kayıtlı",
            "Next up" to "Sıradaki",
            "From your Jellyfin" to "Jellyfin Sunucundan",
            "Jellyfin libraries" to "Jellyfin Kütüphaneleri",
            "Up next on Trakt" to "Trakt'ta Sıradaki",
            "Streams" to "Yayınlar",
            "Sources" to "Kaynaklar",
            "Source" to "Kaynak",
            "Filter streams by source" to "Yayınları kaynağa göre filtrele",
            "All sources" to "Tüm kaynaklar",
            "Direct" to "Doğrudan",
            "Episodes" to "Bölümler",
            "Specials" to "Özel Bölümler",
            "All" to "Tümü",
            "Other" to "Diğer",
            "Movies" to "Filmler",
            "Movie" to "Film",
            "MOVIE" to "FİLM",
            "Series" to "Diziler",
            "SERIES" to "DİZİ",
            "FEATURED" to "ÖNE ÇIKAN",
            "Calendar" to "Takvim",
            "History" to "Geçmiş",
            "Watchlist" to "İzleme Listesi",
            "Recent" to "Son",
            "Popular" to "Popüler",
            "Top Rated" to "En Çok Oy Alanlar",
            "Year" to "Yıl",
            "Title" to "Başlık",
            "Share" to "Paylaş",
            "Follow" to "Takip et",
            "Following" to "Takip ediliyor",
            "Muted" to "Sessiz",
            "Watched" to "İzlendi",
            "Unwatched" to "İzlenmedi",
            "Update available" to "Güncelleme mevcut",
            "Update" to "Güncelle",
            "What's new" to "Yenilikler",
            "Later" to "Sonra",
            "Updating CosmiStream" to "CosmiStream Güncelleniyor",
            "Connecting to CodeFloe Releases…" to "CodeFloe sürümlerine bağlanılıyor…",
            "Selecting matching ABI package" to "Uygun ABI paketi seçiliyor",
            "Dismiss" to "Kapat",
            "Back" to "Geri",
            "Sort" to "Sırala",
            "See all" to "Tümünü gör",
            "View all" to "Tümünü gör",
            "Install" to "Yükle",
            "+ Install" to "+ Yükle",
            "Installed" to "Yüklü",
            "Uninstall" to "Kaldır",
            "Configure" to "Yapılandır",
            "Configure & Install" to "Yapılandır ve Yükle",
            "Refresh" to "Yenile",
            "Retry" to "Tekrar dene",
            "Try again" to "Tekrar dene",
            "Upload ZIP" to "ZIP Yükle",
            "Loading…" to "Yükleniyor…",
            "Loading details…" to "Detaylar yükleniyor…",
            "Loading episodes…" to "Bölümler yükleniyor…",
            "Loading add-on catalog…" to "Eklenti kataloğu yükleniyor…",
            "Nothing to show" to "Gösterilecek bir şey yok",
            "Fetching popular movies and series." to "Popüler filmler ve diziler alınıyor.",
            "No description available." to "Açıklama mevcut değil.",
            "Pick an episode to see its streams." to "Yayınları görmek için bir bölüm seçin.",
            "Your add-ons returned no streams for this title." to "Eklentileriniz bu yapım için yayın döndürmedi.",
            "Install a Stremio-protocol add-on in Settings → Sources & add-ons to see more streams here." to "Burada daha fazla yayın görmek için Ayarlar → Kaynaklar ve Eklentiler'den bir Stremio eklentisi yükleyin.",
            "Add-on streams need an IMDb id, and this title doesn't have one." to "Eklenti yayınları için IMDb kimliği gerekir ve bu yapımda yok.",
            "Preset" to "Hazır",
            "Search add-ons…" to "Eklentilerde ara…",
            "Stream" to "Yayın",
            "Catalog" to "Katalog",
            "Official" to "Resmi",
            "Community" to "Topluluk",
            "Protected" to "Korumalı",
            "Check now" to "Şimdi denetle",
            "Backup now" to "Şimdi yedekle",
            "Restore from file" to "Dosyadan geri yükle",
            "Auto-backup schedule" to "Otomatik yedekleme zamanı",
            "Backup & Restore" to "Yedekle ve Geri Yükle",
            "Feedback" to "Geri bildirim",
            "Project" to "Proje",
            "Bugs, ideas and questions" to "Hatalar, fikirler ve sorular",
            "Copy device info" to "Cihaz bilgisini kopyala",
            "App version, Android version, device and player, to paste into a report" to "Bildirime yapıştırmak için uygulama ve Android sürümü, cihaz ve oynatıcı",
            "Device info copied" to "Cihaz bilgisi kopyalandı",
            "Source Code" to "Kaynak Kodu",
            "Open on CodeFloe" to "CodeFloe'da aç",
            "Report an Issue" to "Sorun bildir",
            "Libre software (GPLv3+), developed on CodeFloe" to "Özgür yazılım (GPLv3+), CodeFloe'da geliştirilir",
            "Local Data" to "Yerel Veriler",
            "Cache size" to "Önbellek boyutu",
            "Clear library" to "Kütüphaneyi temizle",
            "Storage used" to "Kullanılan depolama",
            "Storage" to "Depolama",
            "Network" to "Ağ",
            "Delete finished downloads" to "Tamamlanan indirmeleri sil",
            "Downloads at the same time" to "Eşzamanlı indirme sayısı",
            "Open downloads" to "İndirmeleri aç",
            "Browse Marketplace" to "Mağazaya Göz At",
            "Uploaded Kodi ZIP Add-ons" to "Yüklü Kodi ZIP Eklentileri",
            "Web sources" to "Web kaynakları",
            "Add web source" to "Web kaynağı ekle",
            "CloudStream plugins" to "CloudStream eklentileri",
            "Repositories" to "Depolar",
            "Plugins" to "Eklentiler",
            "Mode" to "Mod",
            "Latest" to "En son",
            "Streaming server" to "Yayın sunucusu",
            "Streaming HTTPS endpoint" to "HTTPS yayın uç noktası",
            "Torrent profile" to "Torrent profili",
            "Transcode profile" to "Dönüştürme profili",
            "Custom max connections" to "Özel maksimum bağlantı",
            "Public torrent-index search" to "Herkese açık torrent dizini araması",
            "Also search Bitsearch and BT4G for torrents of the title (shown as their own sources). Off by default." to
                "Başlığın torrentlerini Bitsearch ve BT4G'de de ara (kendi kaynakları olarak gösterilir). Varsayılan olarak kapalı.",
            "Prepare torrents on hover / focus" to "Üzerine gelince / odaklanınca torrentleri hazırla",
            "Fetch a torrent's info (a few KB from its peers) when you focus it, so playback starts at once. Peers see your IP then." to
                "Bir torrente odaklandığınızda bilgisini (eşlerinden birkaç KB) önceden al, böylece oynatma hemen başlar. Eşler bu sırada IP adresinizi görür.",
            "Video & HDR Pipeline" to "Video ve HDR Hattı",
            "HDR Negotiation Policy" to "HDR Uyum Politikası",
            "Android Backend" to "Android Arka Ucu",
            "UPSCALING & GLSL SHADERS" to "YÜKSELTME VE GLSL GÖLGELENDİRİCİLER",
            "Official free sources" to "Resmi ücretsiz kaynaklar",
            "Favourite channels" to "Favori kanallar",
            "Channels by country" to "Ülkeye göre kanallar",
            "Channels by category" to "Kategoriye göre kanallar",
            "YouTube quality" to "YouTube kalitesi",
            "YouTube page & SponsorBlock" to "YouTube sayfası ve SponsorBlock",
            "Connect to your server" to "Sunucunuza bağlanın",
            "Server options" to "Sunucu seçenekleri",
            "Connected" to "Bağlı",
            "Reconnect" to "Yeniden bağlan",
            "Test connection" to "Bağlantıyı test et",
            "Scrobble while watching" to "İzlerken otomatik kaydet",
            "Sync Trakt now" to "Trakt'ı şimdi eşitle",
            "Watchlist ↔ Library" to "İzleme Listesi ↔ Kütüphane",
            "Up next on Home" to "Ana Sayfada Sıradaki",
            "Trakt isn't set up" to "Trakt kurulu değil",
            "Signed in" to "Oturum açıldı",
            "Signed in as" to "Oturum açan",
            "Sign in on another device" to "Başka cihazda oturum aç",
            "Use your own Trakt API app" to "Kendi Trakt API uygulamanızı kullanın",
            "Release alerts" to "Yeni bölüm uyarıları",
            "Release notifications" to "Yeni bölüm bildirimleri",
            "Push notifier (UnifiedPush)" to "Anlık bildirim (UnifiedPush)",
            "Notifier" to "Bildirimci",
            "Distributor" to "Dağıtıcı",
            "UnifiedPush endpoint" to "UnifiedPush uç noktası",
            "Send test notification" to "Test bildirimi gönder",
            "Notifications are blocked" to "Bildirimler engellendi",
            "Reset metadata overrides" to "Meta veri geçersiz kılmalarını sıfırla",
            "Results per language" to "Dil başına sonuç",
            "Delete custom theme" to "Özel temayı sil",
            "Cloud sync" to "Bulut eşitleme",
            "Profile" to "Profil",
            "Name" to "Ad",
            "Colour" to "Renk",
            "CosmiStream for Android" to "Android için CosmiStream",
            "Profiles, library and settings stay on this device. Nothing is uploaded." to "Profiller, kütüphane ve ayarlar bu cihazda kalır. Hiçbir veri yüklenmez.",
            "Pick background, surface and accent colors" to "Arka plan, yüzey ve vurgu renklerini seçin",
            "Install Stremio & Kodi add-ons from official & community catalogs" to "Resmi ve topluluk kataloglarından Stremio & Kodi eklentileri yükleyin",
            "Channels and M3U playlist" to "Kanallar ve M3U oynatma listesi",
            "Any https:// site you trust" to "Güvendiğiniz herhangi bir https:// sitesi",
            "Photo, name and colour" to "Fotoğraf, ad ve renk",
            "Pick another profile on this device" to "Bu cihazdaki başka bir profili seçin",
            "Open categories & streams inside CosmiStream" to "CosmiStream içinde kategori ve yayınları aç",
            "Open file" to "Dosya aç",
            "Open video file" to "Video dosyası aç",
            "Recent files" to "Son dosyalar",
            "Nothing here yet" to "Henüz burada bir şey yok",
            "No results" to "Sonuç bulunamadı",
            "Cancel" to "İptal",
            "Save" to "Kaydet",
            "Close" to "Kapat",
            "Clear" to "Temizle",
            "Reset" to "Sıfırla",
            "Delete" to "Sil",
            "Remove" to "Kaldır",
            "Add" to "Ekle",
            "Edit" to "Düzenle",
            "Create" to "Oluştur",
            "Done" to "Bitti",
            "Browse" to "Göz at",
            "Connect" to "Bağlan",
            "Disconnect" to "Bağlantıyı kes",
            "Sign in" to "Giriş yap",
            "Sign out" to "Çıkış yap",
            "Sync now" to "Şimdi eşitle",
            "Sync all now" to "Tümünü şimdi eşitle",
            "Sync Status" to "Eşitleme Durumu",
            "FOSS & Self-Hosted Trackers" to "Açık Kaynak ve Kendi Sunucun Takipçileri",
            "Cloud Trackers" to "Bulut Takipçileri",
            "Who's watching?" to "Kim izliyor?",
            "Add profile" to "Profil ekle",
            "Edit profile" to "Profili düzenle",
            "Switch profile" to "Profil değiştir",
            "Manage profiles" to "Profilleri yönet",
            "Choose photo" to "Fotoğraf seç",
            "Add photo" to "Fotoğraf ekle",
            "Change photo" to "Fotoğrafı değiştir",
            "Built-in pictures" to "Yerleşik resimler",
            "Playback" to "Oynatma",
            "Player engine" to "Oynatıcı motoru",
            "Surround sound" to "Surround ses",
            "Hardware-accelerated decoding" to "Donanım hızlandırmalı çözme",
            "Pause playback when minimized" to "Küçültüldüğünde oynatmayı duraklat",
            "Skip Segments" to "Bölüm Atlama",
            "Skip Intro" to "Girişi Atla",
            "Skip Recap" to "Özeti Atla",
            "Skip Credits" to "Jeneriği Atla",
            "Next Episode" to "Sonraki Bölüm",
            "Auto-play Next Episode" to "Sonraki Bölümü Otomatik Oynat",
            "Up Next Countdown" to "Sıradaki Geri Sayımı",
            "Audio track" to "Ses parçası",
            "Video track" to "Video parçası",
            "Playback speed" to "Oynatma hızı",
            "Picture" to "Görüntü",
            "Off" to "Kapalı",
            "Add subtitle file…" to "Altyazı dosyası ekle…",
            "Add subtitle file" to "Altyazı dosyası ekle",
            "Preferred languages" to "Tercih edilen diller",
            "Providers" to "Sağlayıcılar",
            "Presentation" to "Sunum",
            "Artwork" to "Görseller",
            "Sync" to "Eşitleme",
            "Ratings" to "Puanlar",
            "Version & Updates" to "Sürüm ve Güncellemeler",
            "Check for Updates" to "Güncellemeleri Denetle",
            "Theme presets" to "Hazır temalar",
            "Custom" to "Özel",
            "Create custom theme" to "Özel tema oluştur",
            "Upload Kodi ZIP add-on" to "Kodi ZIP eklentisi yükle",
            "Upload M3U" to "M3U yükle",
            "Upload XMLTV" to "XMLTV yükle",
            "Export Backup" to "Yedeği Dışa Aktar",
            "Import subscriptions" to "Abonelikleri içe aktar",
            "Export subscriptions" to "Abonelikleri dışa aktar",
            // File picker
            "Up" to "Yukarı",
            "Folder" to "Klasör",
            "New folder" to "Yeni klasör",
            "New folder name" to "Yeni klasör adı",
            "Filter files…" to "Dosyaları filtrele…",
            "Filtered" to "Filtreli",
            "All files" to "Tüm dosyalar",
            "File name" to "Dosya adı",
            "No files found" to "Dosya bulunamadı",
            "No matching files found here" to "Burada eşleşen dosya bulunamadı",
            "Device Videos" to "Cihaz Videoları",
            "Device Photos" to "Cihaz Fotoğrafları",
            "Device Downloads" to "Cihaz İndirmeleri",
            "App Files" to "Uygulama Dosyaları",
            "Backups" to "Yedekler",
            "Pictures" to "Resimler",
            "Internal Storage" to "Dahili Depolama",
            "USB / SD" to "USB / SD",
            "App Private" to "Uygulama Özel",
            "Can't go higher" to "Daha yukarı çıkılamıyor",
            "Couldn't create folder" to "Klasör oluşturulamadı",
            "Choose a folder first" to "Önce bir klasör seçin",
            "This folder is read-only. Pick App Files or Downloads." to "Bu klasör salt okunur. Uygulama Dosyaları veya İndirmeler seçin.",
            "Cannot read this folder on this Android version. Try App Files, USB storage, or Device Media." to "Bu Android sürümünde bu klasör okunamıyor. Uygulama Dosyaları, USB veya Cihaz Medyası deneyin.",
            "That source didn't play — trying another…" to "Bu kaynak oynatılamadı — başka biri deneniyor…",
            // Theme Studio
            "Theme Studio" to "Tema Stüdyosu",
            "Craft a custom CosmiStream palette with live preview and contrast verification" to "Canlı önizleme ve kontrast doğrulamasıyla özel bir CosmiStream paleti oluşturun",
            "Theme Studio: live preview, starter palettes, contrast check & JSON import" to "Tema Stüdyosu: canlı önizleme, başlangıç paletleri, kontrast denetimi ve JSON içe aktarma",
            "Edit custom theme" to "Özel temayı düzenle",
            "Open a custom theme in the Theme Studio" to "Özel bir temayı Tema Stüdyosu'nda açın",
            "Background" to "Arka plan",
            "Sidebar" to "Kenar çubuğu",
            "Card Surface" to "Kart yüzeyi",
            "Text Color" to "Metin rengi",
            "Muted text" to "Soluk metin",
            "Primary Accent" to "Birincil vurgu",
            "Secondary Accent" to "İkincil vurgu",
            "Main app canvas backdrop" to "Ana uygulama zemini",
            "Navigation rail & side drawers" to "Gezinme çubuğu ve yan çekmeceler",
            "Cards, settings rows & popups" to "Kartlar, ayar satırları ve açılır pencereler",
            "Primary headings & body typography" to "Ana başlıklar ve gövde metni",
            "Captions, metadata & secondary labels" to "Alt yazılar, meta veriler ve ikincil etiketler",
            "Primary buttons, active badges & glow" to "Birincil düğmeler, etkin rozetler ve parıltı",
            "Secondary tags, gradients & highlights" to "İkincil etiketler, geçişler ve vurgular",
            "My Cosmic Theme" to "Kozmik Temam",
            "Theme name (e.g. Sunset Gold)" to "Tema adı (ör. Gün Batımı Altını)",
            "Theme Name" to "Tema Adı",
            "Colours" to "Renkler",
            "Live Preview" to "Canlı Önizleme",
            "Contrast %.1f:1 · %s" to "Kontrast %.1f:1 · %s",
            "Low" to "Düşük",
            "Auto-Fix Text Contrast" to "Metin Kontrastını Otomatik Düzelt",
            "Randomize" to "Rastgele",
            "Starter Palettes" to "Başlangıç Paletleri",
            "Import JSON" to "JSON İçe Aktar",
            "Export JSON" to "JSON Dışa Aktar",
            "Reset to Active" to "Etkin Temaya Sıfırla",
            "Save & Apply Theme" to "Kaydet ve Temayı Uygula",
            "▶  Play" to "▶  Oynat",
            "+ Library" to "+ Kütüphane",
            "Please enter a theme name." to "Lütfen bir tema adı girin.",
            "Invalid hex color" to "Geçersiz hex rengi",
            "Invalid theme JSON" to "Geçersiz tema JSON'u",
            "JSON must include name, backgroundHex, surfaceHex, and accentHex." to "JSON; name, backgroundHex, surfaceHex ve accentHex içermelidir.",
            "Paste JSON" to "JSON yapıştır",
            "Choose JSON file" to "JSON dosyası seç",
            "Could not read file" to "Dosya okunamadı",
            "Theme imported — review and save" to "Tema içe aktarıldı — gözden geçirip kaydedin",
            "Paste theme JSON here" to "Tema JSON'unu buraya yapıştırın",
            "Paste Theme JSON to Import" to "İçe Aktarılacak Tema JSON'unu Yapıştırın",
            "Import" to "İçe aktar",
            "No app can share this" to "Bunu paylaşabilecek uygulama yok",
            "Copy" to "Kopyala",
            "Copied" to "Kopyalandı",
            "Apply" to "Uygula",
            "Hue" to "Ton",
            "Saturation" to "Doygunluk",
            "Brightness" to "Parlaklık",
            "Hex colour" to "Hex renk",
            "Quick picks" to "Hızlı seçimler",
            // Profile Studio
            "Create Profile" to "Profil Oluştur",
            "Personalize a local profile with its own library, watch history and avatar" to "Kendi kütüphanesi, izleme geçmişi ve avatarı olan yerel bir profil oluşturun",
            "Customize your profile identity, avatar picture and accent colour" to "Profil kimliğinizi, avatar resminizi ve vurgu renginizi özelleştirin",
            "New Profile" to "Yeni Profil",
            "Upload Photo…" to "Fotoğraf Yükle…",
            "Remove Photo" to "Fotoğrafı Kaldır",
            "Profile Name" to "Profil Adı",
            "Profile name" to "Profil adı",
            "Built-in Avatars" to "Yerleşik Avatarlar",
            "Cinema" to "Sinema",
            "Cosmic" to "Kozmik",
            "Accent Colour" to "Vurgu Rengi",
            "Used for the avatar ring, your name and the initial when there's no photo" to "Avatar halkası, adınız ve fotoğraf yokken baş harf için kullanılır",
            "Pick any custom colour" to "İstediğiniz özel rengi seçin",
            "Pick Profile Colour" to "Profil Rengi Seç",
            "Save Changes" to "Değişiklikleri Kaydet",
            "Delete profile" to "Profili sil",
            "At least one profile must remain" to "En az bir profil kalmalıdır",
            "Language, TMDB key and overrides" to "Dil, TMDB anahtarı ve geçersiz kılmalar",
            "Metadata language, TMDB key and per-title overrides" to "Meta veri dili, TMDB anahtarı ve yapım bazlı geçersiz kılmalar",
            // Free sites: Documentaries (IHavenoTV) and Cartoons (SuperCartoons)
            "Documentaries" to "Belgeseller",
            "Cartoons" to "Çizgi Filmler",
            "Free documentaries from IHavenoTV · plays in CosmiStream" to "IHavenoTV'den ücretsiz belgeseller · CosmiStream'de oynatılır",
            "Classic cartoons from SuperCartoons · plays in CosmiStream" to "SuperCartoons'tan klasik çizgi filmler · CosmiStream'de oynatılır",
            "Free documentaries from IHavenoTV: science, nature, history…" to "IHavenoTV'den ücretsiz belgeseller: bilim, doğa, tarih…",
            "Classic cartoons from SuperCartoons: Looney Tunes, Popeye, Tom and Jerry…" to "SuperCartoons'tan klasik çizgi filmler: Looney Tunes, Temel Reis, Tom ve Jerry…",
            "Search documentaries" to "Belgesel ara",
            "Search cartoons" to "Çizgi film ara",
            "Recommended" to "Önerilen",
            "Newest" to "En yeniler",
            "Characters" to "Karakterler",
            "Preparing" to "Hazırlanıyor",
            "Couldn't play" to "Oynatılamadı",
            "Load more" to "Daha fazla yükle",
            "Show more streams" to "Daha fazla kaynak göster",
            "App icon changed. The TV's home screen shows the new tile after the TV restarts." to "Uygulama simgesi değişti. TV ana ekranı yeni kutucuğu TV yeniden başladıktan sonra gösterir.",
            "Launcher icon updated. It can take a few seconds; re-add a home-screen shortcut if it disappears." to "Başlatıcı simgesi güncellendi. Birkaç saniye sürebilir; ana ekran kısayolu kaybolursa yeniden ekleyin.",
            "All genres" to "Tüm türler",
            "All types" to "Tüm içerikler",
            "Opening…" to "Açılıyor…",
            "Skipped" to "Atlandı",
            "See all" to "Tümünü gör",
            "Series and films" to "Diziler ve filmler",
            "Animated series and films" to "Animasyon dizileri ve filmleri",
            "Plays, opera & ballet" to "Oyunlar, opera ve bale",
            "No ads · SponsorBlock" to "Reklamsız · SponsorBlock",
            "Loading more…" to "Daha fazlası yükleniyor…",
            "Couldn't load more:" to "Daha fazlası yüklenemedi:",
            "Couldn't load this page:" to "Bu sayfa yüklenemedi:",
            "Nothing here yet." to "Burada henüz bir şey yok.",
            "Nothing found" to "Hiçbir şey bulunamadı",
            "Try other words." to "Başka kelimeler deneyin.",
            "1 title" to "1 yapım",
            "Astronomy" to "Astronomi",
            "Brain" to "Beyin",
            "Creativity" to "Yaratıcılık",
            "Design" to "Tasarım",
            "Economics" to "Ekonomi",
            "Environment" to "Çevre",
            "Health" to "Sağlık",
            "Lifehack" to "Pratik Bilgiler",
            "Math" to "Matematik",
            "Music" to "Müzik",
            "Nature" to "Doğa",
            "People" to "İnsanlar",
            "Physics" to "Fizik",
            "Science" to "Bilim",
            "Technology" to "Teknoloji",
            "Travel" to "Seyahat",
            "Add to Library" to "Kütüphaneye ekle",
            "Remove from Library" to "Kütüphaneden kaldır",
            "Added to Library" to "Kütüphaneye eklendi",
            "Removed from Library" to "Kütüphaneden kaldırıldı",
            "Remove from history" to "Geçmişten kaldır",
            "Open series" to "Seriyi aç",
            "Saved" to "Kaydedildi",
            "More" to "Daha fazla",
            "Details & sources" to "Ayrıntılar ve kaynaklar",
            "Pick another source from Details & sources." to "Ayrıntılar ve kaynaklar bölümünden başka bir kaynak seçin.",
            "Site" to "Site",
            "Play on" to "Şurada oynat:",
            // Theater and video sites (WebVideos)
            "Theater" to "Tiyatro",
            "Original" to "Orijinal",
            "Stage productions" to "Sahne yapımları",
            "Plays on film" to "Filme alınmış oyunlar",
            // Radio
            "Radio" to "Radyo",
            "Live radio stations worldwide · keeps playing in the background" to "Dünyanın dört bir yanından canlı radyo istasyonları · arka planda çalmaya devam eder",
            "Search stations" to "İstasyon ara",
            "Recently played" to "Son çalınanlar",
            "Top" to "En popüler",
            "Country" to "Ülke",
            "LIVE" to "CANLI",
            "PAUSED" to "DURAKLATILDI",
            "Connecting…" to "Bağlanıyor…",
            "Sleep" to "Uyku",
            "Sleep: off" to "Uyku: kapalı",
            "Volume" to "Ses",
            "Add to favourites" to "Favorilere ekle",
            "Remove from favourites" to "Favorilerden kaldır",
            "Added to favourites" to "Favorilere eklendi",
            "Removed from favourites" to "Favorilerden kaldırıldı",
            "Couldn't reach Radio Browser:" to "Radio Browser'a ulaşılamadı:",
            "No stations found." to "İstasyon bulunamadı.",
            "Stations you play show up here." to "Çaldığınız istasyonlar burada görünür.",
            "Long-press a station (or tap ★ in the player) to keep it here." to "Burada tutmak için bir istasyona uzun basın (veya oynatıcıda ★'a dokunun).",
            "The station stopped streaming." to "İstasyon yayını durdu.",
            "Couldn't play this station: " to "Bu istasyon çalınamadı: ",
            "Talk" to "Sohbet",
            "Jazz" to "Caz",
            "Classical" to "Klasik",
            "Dance" to "Dans",
            "Hits" to "Hitler",
            "Electronic" to "Elektronik",
            "Folk" to "Halk müziği",
            "Oldies" to "Eskiler",
            "Sports" to "Spor",
            "Kids" to "Çocuk",
            "Religious" to "Dini",
            "Films of plays by Shakespeare, Chekhov, Ibsen, Miller…" to "Shakespeare, Çehov, İbsen, Miller… oyunlarının filmleri",
            "Saved stage productions" to "Kaydedilmiş sahne yapımları",
            "Full-length uploads" to "Tam uzunlukta yüklemeler",
            "Shakespeare on stage" to "Sahnede Shakespeare",
            "Royal Opera & Ballet" to "Royal Opera ve Bale",
            "Filmed stage productions, plus full plays, musicals, opera & ballet uploads · YouTube, Dailymotion, Odysee" to "Çekilmiş sahne yapımları ve tam oyun, müzikal, opera ve bale yüklemeleri · YouTube, Dailymotion, Odysee",
            "Popular films" to "Popüler filmler",
            "Animated series" to "Animasyon diziler",
            "Animated films" to "Animasyon filmler",
            "Popular documentary series" to "Popüler belgesel dizileri",
            "Popular animated series" to "Popüler animasyon dizileri",
            "Free" to "Ücretsiz",
            "Documentary series and films · every source, including IHavenoTV" to "Belgesel dizileri ve filmleri · IHavenoTV dahil tüm kaynaklar",
            "Animated series and films · every source, including SuperCartoons" to "Animasyon dizileri ve filmleri · SuperCartoons dahil tüm kaynaklar",
            "Checking your Library & history for genres…" to "Kütüphaneniz ve geçmişiniz türlere göre taranıyor…",
            "No documentaries yet. Watch one (any source) or long-press → Add to Library on the Documentaries screen." to "Henüz belgesel yok. Bir tane izleyin (herhangi bir kaynaktan) veya Belgeseller ekranında uzun basıp → Kütüphaneye ekle'yi seçin.",
            "No cartoons yet. Watch one (any source) or long-press → Add to Library on the Cartoons screen." to "Henüz çizgi film yok. Bir tane izleyin (herhangi bir kaynaktan) veya Çizgi Filmler ekranında uzun basıp → Kütüphaneye ekle'yi seçin.",
            "Videos" to "Videolar",
            "Full stage plays, musicals, opera & ballet · YouTube, Dailymotion, Odysee" to "Tam sahne oyunları, müzikaller, opera ve bale · YouTube, Dailymotion, Odysee",
            "Search plays & performances" to "Oyun ve gösteri ara",
            "Searching…" to "Aranıyor…",
            "No full-length performances found for" to "Tam uzunlukta gösteri bulunamadı:",
            "No videos found for" to "Video bulunamadı:",
            "Stage plays" to "Sahne oyunları",
            "Musicals" to "Müzikaller",
            "Opera" to "Opera",
            "Ballet" to "Bale",
            "Comedy" to "Komedi",
            "Kids' theater" to "Çocuk tiyatrosu",
            "Video-site sources" to "Video sitesi kaynakları",
            "Also search Dailymotion, Odysee, Bilibili and Mail.ru for full uploads of the title (shown as their own sources)." to "Yapımın tam yüklemeleri için Dailymotion, Odysee, Bilibili ve Mail.ru'da da ara (ayrı kaynaklar olarak gösterilir).",
            "Type a search, or browse the whole catalog." to "Bir arama yazın veya tüm kataloğa göz atın.",
            "Type a search to find videos on YouTube, Dailymotion, Odysee, Bilibili and Mail.ru." to "YouTube, Dailymotion, Odysee, Bilibili ve Mail.ru'da video bulmak için bir arama yazın.",
            "Plays you play or add with a long press show up here." to "İzlediğiniz veya uzun basarak eklediğiniz oyunlar burada görünür.",
            "Documentaries you play or add with a long press show up here." to "İzlediğiniz veya uzun basarak eklediğiniz belgeseller burada görünür.",
            "Cartoons you play or add with a long press show up here." to "İzlediğiniz veya uzun basarak eklediğiniz çizgi filmler burada görünür."
        ),
        "de" to mapOf(
            "Home" to "Startseite",
            "Discover" to "Entdecken",
            "Live TV" to "Live-TV",
            "Library" to "Mediathek",
            "In Library" to "In Mediathek",
            "Settings" to "Einstellungen",
            "Search" to "Suche",
            "Downloads" to "Downloads",
            "Add-ons" to "Add-ons",
            "Watch Together" to "Zusammen schauen",
            "Preferences" to "Einstellungen",
            "Integrations" to "Integrationen",
            "This device" to "Dieses Gerät",
            "Account" to "Konto",
            "Interface" to "Oberfläche",
            "Player" to "Player",
            "Streaming" to "Streaming",
            "Subtitles" to "Untertitel",
            "Metadata" to "Metadaten",
            "Sync & Ratings" to "Sync & Bewertungen",
            "Sources & Add-ons" to "Quellen & Add-ons",
            "Trackers" to "Tracker",
            "Notifications" to "Benachrichtigungen",
            "About" to "Über",
            "Manage Profiles" to "Profile verwalten",
            "Themes" to "Designs",
            "Marketplace" to "Marktplatz",
            "Layout" to "Layout",
            "Language" to "Sprache",
            "App language" to "App-Sprache",
            "System default" to "Systemstandard",
            "Automatically follows your device's language" to "Folgt automatisch der Gerätesprache",
            "Interface layout" to "Oberflächenlayout",
            "Auto" to "Automatisch",
            "Mobile" to "Mobil",
            "Startup" to "Start",
            "Remember last profile" to "Letztes Profil merken",
            "Privacy" to "Datenschutz",
            "Clear search history" to "Suchverlauf löschen",
            "Search settings" to "Einstellungen durchsuchen",
            "Search settings…" to "Einstellungen durchsuchen…",
            "Play" to "Abspielen",
            "Resume" to "Fortsetzen",
            "Watch" to "Ansehen",
            "More info" to "Mehr Infos",
            "Continue Watching" to "Weiterschauen",
            "Trending Movies" to "Angesagte Filme",
            "Trending Series" to "Angesagte Serien",
            "Popular Movies" to "Beliebte Filme",
            "Popular Series" to "Beliebte Serien",
            "Streams" to "Streams",
            "Episodes" to "Episoden",
            "All" to "Alle",
            "Movies" to "Filme",
            "Series" to "Serien",
            "History" to "Verlauf",
            "Watchlist" to "Merkliste",
            "Recent" to "Zuletzt",
            "Popular" to "Beliebt",
            "Year" to "Jahr",
            "Open file" to "Datei öffnen",
            "Open video file" to "Videodatei öffnen",
            "Recent files" to "Zuletzt geöffnet",
            "Nothing here yet" to "Noch nichts hier",
            "Cancel" to "Abbrechen",
            "Save" to "Speichern",
            "Close" to "Schließen",
            "Clear" to "Leeren",
            "Delete" to "Löschen",
            "Remove" to "Entfernen",
            "Add" to "Hinzufügen",
            "Edit" to "Bearbeiten",
            "Create" to "Erstellen",
            "Done" to "Fertig",
            "Browse" to "Durchsuchen",
            "Connect" to "Verbinden",
            "Disconnect" to "Trennen",
            "Sign in" to "Anmelden",
            "Sign out" to "Abmelden",
            "Sync now" to "Jetzt synchronisieren",
            "Sync all now" to "Alle synchronisieren",
            "Sync Status" to "Sync-Status",
            "FOSS & Self-Hosted Trackers" to "FOSS & Selbstgehostete Tracker",
            "Cloud Trackers" to "Cloud-Tracker",
            "Who's watching?" to "Wer schaut?",
            "Add profile" to "Profil hinzufügen",
            "Edit profile" to "Profil bearbeiten",
            "Switch profile" to "Profil wechseln",
            "Manage profiles" to "Profile verwalten",
            "Choose photo" to "Foto wählen",
            "Playback" to "Wiedergabe",
            "Skip Segments" to "Abschnitte überspringen",
            "Next Episode" to "Nächste Episode",
            "Audio track" to "Audiospur",
            "Video track" to "Videospur",
            "Playback speed" to "Geschwindigkeit",
            "Picture" to "Bild",
            "Off" to "Aus",
            "Add subtitle file…" to "Untertiteldatei hinzufügen…",
            "Add subtitle file" to "Untertiteldatei hinzufügen",
            "Preferred languages" to "Bevorzugte Sprachen",
            "Version & Updates" to "Version & Updates",
            "Check for Updates" to "Nach Updates suchen",
            "Theme presets" to "Design-Vorlagen",
            "Up" to "Hoch",
            "Folder" to "Ordner",
            "New folder" to "Neuer Ordner",
            "Filter files…" to "Dateien filtern…",
            "Filtered" to "Gefiltert",
            "All files" to "Alle Dateien",
            "File name" to "Dateiname",
            "No files found" to "Keine Dateien gefunden",
            "App Files" to "App-Dateien",
            "Backups" to "Sicherungen",
            "Pictures" to "Bilder",
            "Internal Storage" to "Interner Speicher"
        ),
        "es" to mapOf(
            "Home" to "Inicio",
            "Discover" to "Explorar",
            "Live TV" to "TV en vivo",
            "Library" to "Biblioteca",
            "In Library" to "En biblioteca",
            "Settings" to "Ajustes",
            "Search" to "Buscar",
            "Downloads" to "Descargas",
            "Add-ons" to "Complementos",
            "Watch Together" to "Ver juntos",
            "Preferences" to "Preferencias",
            "Integrations" to "Integraciones",
            "This device" to "Este dispositivo",
            "Account" to "Cuenta",
            "Interface" to "Interfaz",
            "Player" to "Reproductor",
            "Streaming" to "Transmisión",
            "Subtitles" to "Subtítulos",
            "Metadata" to "Metadatos",
            "Sync & Ratings" to "Sincronización y valoraciones",
            "Sources & Add-ons" to "Fuentes y complementos",
            "Trackers" to "Rastreadores",
            "Notifications" to "Notificaciones",
            "About" to "Acerca de",
            "Manage Profiles" to "Gestionar perfiles",
            "Themes" to "Temas",
            "Marketplace" to "Tienda",
            "Layout" to "Diseño",
            "Language" to "Idioma",
            "App language" to "Idioma de la app",
            "System default" to "Predeterminado del sistema",
            "Automatically follows your device's language" to "Sigue automáticamente el idioma de tu dispositivo",
            "Interface layout" to "Diseño de interfaz",
            "Auto" to "Automático",
            "Mobile" to "Móvil",
            "Startup" to "Inicio",
            "Remember last profile" to "Recordar último perfil",
            "Privacy" to "Privacidad",
            "Clear search history" to "Borrar historial de búsqueda",
            "Search settings" to "Buscar en los ajustes",
            "Search settings…" to "Buscar en los ajustes…",
            "Play" to "Reproducir",
            "Resume" to "Reanudar",
            "Watch" to "Ver",
            "More info" to "Más info",
            "Continue Watching" to "Seguir viendo",
            "Trending Movies" to "Películas en tendencia",
            "Trending Series" to "Series en tendencia",
            "Popular Movies" to "Películas populares",
            "Popular Series" to "Series populares",
            "Streams" to "Fuentes",
            "Episodes" to "Episodios",
            "All" to "Todo",
            "Movies" to "Películas",
            "Series" to "Series",
            "History" to "Historial",
            "Watchlist" to "Lista de seguimiento",
            "Recent" to "Recientes",
            "Popular" to "Popular",
            "Year" to "Año",
            "Open file" to "Abrir archivo",
            "Open video file" to "Abrir archivo de vídeo",
            "Recent files" to "Archivos recientes",
            "Nothing here yet" to "Nada aquí todavía",
            "Cancel" to "Cancelar",
            "Save" to "Guardar",
            "Close" to "Cerrar",
            "Clear" to "Borrar",
            "Delete" to "Eliminar",
            "Remove" to "Quitar",
            "Add" to "Añadir",
            "Edit" to "Editar",
            "Create" to "Crear",
            "Done" to "Listo",
            "Browse" to "Explorar",
            "Connect" to "Conectar",
            "Disconnect" to "Desconectar",
            "Sign in" to "Iniciar sesión",
            "Sign out" to "Cerrar sesión",
            "Sync now" to "Sincronizar ahora",
            "Sync all now" to "Sincronizar todo",
            "Sync Status" to "Estado de sincronización",
            "Who's watching?" to "¿Quién está viendo?",
            "Add profile" to "Añadir perfil",
            "Edit profile" to "Editar perfil",
            "Switch profile" to "Cambiar perfil",
            "Manage profiles" to "Gestionar perfiles",
            "Choose photo" to "Elegir foto",
            "Playback" to "Reproducción",
            "Audio track" to "Pista de audio",
            "Video track" to "Pista de vídeo",
            "Playback speed" to "Velocidad",
            "Picture" to "Imagen",
            "Off" to "Desactivado",
            "Add subtitle file…" to "Añadir archivo de subtítulos…",
            "Preferred languages" to "Idiomas preferidos",
            "Version & Updates" to "Versión y actualizaciones",
            "Check for Updates" to "Buscar actualizaciones",
            "Up" to "Subir",
            "Folder" to "Carpeta",
            "New folder" to "Nueva carpeta",
            "Filter files…" to "Filtrar archivos…",
            "Filtered" to "Filtrado",
            "All files" to "Todos los archivos",
            "File name" to "Nombre del archivo",
            "No files found" to "No se encontraron archivos",
            "App Files" to "Archivos de la app",
            "Backups" to "Copias de seguridad",
            "Pictures" to "Imágenes",
            "Internal Storage" to "Almacenamiento interno"
        ),
        "fr" to mapOf(
            "Home" to "Accueil",
            "Discover" to "Découvrir",
            "Live TV" to "TV en direct",
            "Library" to "Bibliothèque",
            "In Library" to "Dans la bibliothèque",
            "Settings" to "Paramètres",
            "Search" to "Rechercher",
            "Downloads" to "Téléchargements",
            "Add-ons" to "Extensions",
            "Watch Together" to "Regarder ensemble",
            "Preferences" to "Préférences",
            "Integrations" to "Intégrations",
            "This device" to "Cet appareil",
            "Account" to "Compte",
            "Interface" to "Interface",
            "Player" to "Lecteur",
            "Streaming" to "Streaming",
            "Subtitles" to "Sous-titres",
            "Metadata" to "Métadonnées",
            "Sync & Ratings" to "Sync et notes",
            "Sources & Add-ons" to "Sources et extensions",
            "Trackers" to "Suivi",
            "Notifications" to "Notifications",
            "About" to "À propos",
            "Manage Profiles" to "Gérer les profils",
            "Themes" to "Thèmes",
            "Marketplace" to "Boutique",
            "Layout" to "Disposition",
            "Language" to "Langue",
            "App language" to "Langue de l'application",
            "System default" to "Langue du système",
            "Automatically follows your device's language" to "Suit automatiquement la langue de votre appareil",
            "Auto" to "Auto",
            "Mobile" to "Mobile",
            "Startup" to "Démarrage",
            "Remember last profile" to "Mémoriser le dernier profil",
            "Privacy" to "Confidentialité",
            "Clear search history" to "Effacer l'historique de recherche",
            "Search settings" to "Rechercher dans les paramètres",
            "Search settings…" to "Rechercher dans les paramètres…",
            "Play" to "Lire",
            "Resume" to "Reprendre",
            "Watch" to "Regarder",
            "More info" to "Plus d'infos",
            "Continue Watching" to "Reprendre la lecture",
            "Trending Movies" to "Films tendance",
            "Trending Series" to "Séries tendance",
            "Popular Movies" to "Films populaires",
            "Popular Series" to "Séries populaires",
            "Streams" to "Flux",
            "Episodes" to "Épisodes",
            "All" to "Tout",
            "Movies" to "Films",
            "Series" to "Séries",
            "History" to "Historique",
            "Watchlist" to "Liste à voir",
            "Recent" to "Récent",
            "Popular" to "Populaire",
            "Year" to "Année",
            "Open file" to "Ouvrir un fichier",
            "Open video file" to "Ouvrir une vidéo",
            "Recent files" to "Fichiers récents",
            "Nothing here yet" to "Rien ici pour l'instant",
            "Cancel" to "Annuler",
            "Save" to "Enregistrer",
            "Close" to "Fermer",
            "Clear" to "Effacer",
            "Delete" to "Supprimer",
            "Remove" to "Retirer",
            "Add" to "Ajouter",
            "Edit" to "Modifier",
            "Create" to "Créer",
            "Done" to "Terminé",
            "Browse" to "Parcourir",
            "Connect" to "Connecter",
            "Disconnect" to "Déconnecter",
            "Sign in" to "Se connecter",
            "Sign out" to "Se déconnecter",
            "Sync now" to "Synchroniser",
            "Sync all now" to "Tout synchroniser",
            "Sync Status" to "État de synchronisation",
            "Who's watching?" to "Qui regarde ?",
            "Playback" to "Lecture",
            "Audio track" to "Piste audio",
            "Video track" to "Piste vidéo",
            "Playback speed" to "Vitesse",
            "Picture" to "Image",
            "Off" to "Désactivé",
            "Preferred languages" to "Langues préférées",
            "Version & Updates" to "Version et mises à jour",
            "Check for Updates" to "Vérifier les mises à jour",
            "Up" to "Haut",
            "Folder" to "Dossier",
            "New folder" to "Nouveau dossier",
            "Filter files…" to "Filtrer les fichiers…",
            "Filtered" to "Filtré",
            "All files" to "Tous les fichiers",
            "File name" to "Nom du fichier",
            "No files found" to "Aucun fichier trouvé",
            "App Files" to "Fichiers de l'app",
            "Backups" to "Sauvegardes",
            "Pictures" to "Images",
            "Internal Storage" to "Stockage interne"
        ),
        "it" to mapOf(
            "Home" to "Home",
            "Discover" to "Scopri",
            "Live TV" to "TV in diretta",
            "Library" to "Libreria",
            "In Library" to "In libreria",
            "Settings" to "Impostazioni",
            "Search" to "Cerca",
            "Downloads" to "Download",
            "Add-ons" to "Componenti aggiuntivi",
            "Preferences" to "Preferenze",
            "Integrations" to "Integrazioni",
            "This device" to "Questo dispositivo",
            "Account" to "Account",
            "Interface" to "Interfaccia",
            "Player" to "Lettore",
            "Subtitles" to "Sottotitoli",
            "Metadata" to "Metadati",
            "Trackers" to "Tracker",
            "Notifications" to "Notifiche",
            "About" to "Informazioni",
            "Manage Profiles" to "Gestisci profili",
            "Themes" to "Temi",
            "Language" to "Lingua",
            "App language" to "Lingua dell'app",
            "System default" to "Predefinita di sistema",
            "Automatically follows your device's language" to "Segue automaticamente la lingua del dispositivo",
            "Search settings" to "Cerca nelle impostazioni",
            "Search settings…" to "Cerca nelle impostazioni…",
            "Play" to "Riproduci",
            "Resume" to "Riprendi",
            "More info" to "Altre info",
            "Continue Watching" to "Continua a guardare",
            "Movies" to "Film",
            "Series" to "Serie",
            "All" to "Tutto",
            "History" to "Cronologia",
            "Watchlist" to "Lista",
            "Open file" to "Apri file",
            "Cancel" to "Annulla",
            "Save" to "Salva",
            "Close" to "Chiudi",
            "Delete" to "Elimina",
            "Done" to "Fatto",
            "Connect" to "Connetti",
            "Disconnect" to "Disconnetti",
            "Sign in" to "Accedi",
            "Sign out" to "Esci",
            "Sync all now" to "Sincronizza tutto",
            "Folder" to "Cartella",
            "All files" to "Tutti i file",
            "No files found" to "Nessun file trovato"
        ),
        "pt" to mapOf(
            "Home" to "Início",
            "Discover" to "Descobrir",
            "Live TV" to "TV ao vivo",
            "Library" to "Biblioteca",
            "In Library" to "Na biblioteca",
            "Settings" to "Configurações",
            "Search" to "Pesquisar",
            "Downloads" to "Downloads",
            "Add-ons" to "Extensões",
            "Preferences" to "Preferências",
            "Integrations" to "Integrações",
            "This device" to "Este dispositivo",
            "Account" to "Conta",
            "Interface" to "Interface",
            "Player" to "Reprodutor",
            "Subtitles" to "Legendas",
            "Metadata" to "Metadados",
            "Trackers" to "Rastreadores",
            "Notifications" to "Notificações",
            "About" to "Sobre",
            "Manage Profiles" to "Gerenciar perfis",
            "Themes" to "Temas",
            "Language" to "Idioma",
            "App language" to "Idioma do aplicativo",
            "System default" to "Padrão do sistema",
            "Automatically follows your device's language" to "Segue automaticamente o idioma do dispositivo",
            "Search settings" to "Pesquisar nas configurações",
            "Search settings…" to "Pesquisar nas configurações…",
            "Play" to "Reproduzir",
            "Resume" to "Continuar",
            "More info" to "Mais informações",
            "Continue Watching" to "Continuar assistindo",
            "Movies" to "Filmes",
            "Series" to "Séries",
            "All" to "Tudo",
            "History" to "Histórico",
            "Watchlist" to "Lista",
            "Open file" to "Abrir arquivo",
            "Cancel" to "Cancelar",
            "Save" to "Salvar",
            "Close" to "Fechar",
            "Delete" to "Excluir",
            "Done" to "Concluído",
            "Connect" to "Conectar",
            "Disconnect" to "Desconectar",
            "Sign in" to "Entrar",
            "Sign out" to "Sair",
            "Sync all now" to "Sincronizar tudo",
            "Folder" to "Pasta",
            "All files" to "Todos os arquivos",
            "No files found" to "Nenhum arquivo encontrado"
        ),
        "ru" to mapOf(
            "Home" to "Главная",
            "Discover" to "Обзор",
            "Live TV" to "ТВ онлайн",
            "Library" to "Библиотека",
            "In Library" to "В библиотеке",
            "Settings" to "Настройки",
            "Search" to "Поиск",
            "Downloads" to "Загрузки",
            "Add-ons" to "Дополнения",
            "Preferences" to "Основные",
            "Integrations" to "Интеграции",
            "This device" to "Это устройство",
            "Account" to "Аккаунт",
            "Interface" to "Интерфейс",
            "Player" to "Плеер",
            "Subtitles" to "Субтитры",
            "Metadata" to "Метаданные",
            "Trackers" to "Трекеры",
            "Notifications" to "Уведомления",
            "About" to "О приложении",
            "Manage Profiles" to "Профили",
            "Themes" to "Темы",
            "Language" to "Язык",
            "App language" to "Язык приложения",
            "System default" to "Системный",
            "Automatically follows your device's language" to "Автоматически использует язык устройства",
            "Search settings" to "Поиск по настройкам",
            "Search settings…" to "Поиск по настройкам…",
            "Play" to "Смотреть",
            "Resume" to "Продолжить",
            "More info" to "Подробнее",
            "Continue Watching" to "Продолжить просмотр",
            "Movies" to "Фильмы",
            "Series" to "Сериалы",
            "All" to "Все",
            "History" to "История",
            "Watchlist" to "Список",
            "Open file" to "Открыть файл",
            "Cancel" to "Отмена",
            "Save" to "Сохранить",
            "Close" to "Закрыть",
            "Delete" to "Удалить",
            "Done" to "Готово",
            "Connect" to "Подключить",
            "Disconnect" to "Отключить",
            "Sign in" to "Войти",
            "Sign out" to "Выйти",
            "Sync all now" to "Синхронизировать всё",
            "Folder" to "Папка",
            "All files" to "Все файлы",
            "No files found" to "Файлы не найдены"
        ),
        "nl" to mapOf(
            "Home" to "Start",
            "Discover" to "Ontdekken",
            "Live TV" to "Live-tv",
            "Library" to "Bibliotheek",
            "In Library" to "In bibliotheek",
            "Settings" to "Instellingen",
            "Search" to "Zoeken",
            "Downloads" to "Downloads",
            "Preferences" to "Voorkeuren",
            "Integrations" to "Integraties",
            "This device" to "Dit apparaat",
            "Account" to "Account",
            "Interface" to "Interface",
            "Player" to "Speler",
            "Subtitles" to "Ondertiteling",
            "Metadata" to "Metadata",
            "Trackers" to "Trackers",
            "Notifications" to "Meldingen",
            "About" to "Over",
            "Themes" to "Thema's",
            "Language" to "Taal",
            "App language" to "App-taal",
            "System default" to "Systeemstandaard",
            "Play" to "Afspelen",
            "Resume" to "Hervatten",
            "Movies" to "Films",
            "Series" to "Series",
            "All" to "Alles",
            "Open file" to "Bestand openen",
            "Cancel" to "Annuleren",
            "Save" to "Opslaan",
            "Close" to "Sluiten"
        ),
        "pl" to mapOf(
            "Home" to "Główna",
            "Discover" to "Odkrywaj",
            "Live TV" to "TV na żywo",
            "Library" to "Biblioteka",
            "In Library" to "W bibliotece",
            "Settings" to "Ustawienia",
            "Search" to "Szukaj",
            "Downloads" to "Pobrane",
            "Preferences" to "Preferencje",
            "Integrations" to "Integracje",
            "This device" to "To urządzenie",
            "Account" to "Konto",
            "Interface" to "Interfejs",
            "Player" to "Odtwarzacz",
            "Subtitles" to "Napisy",
            "Metadata" to "Metadane",
            "Trackers" to "Trackery",
            "Notifications" to "Powiadomienia",
            "About" to "O aplikacji",
            "Themes" to "Motywy",
            "Language" to "Język",
            "App language" to "Język aplikacji",
            "System default" to "Domyślny systemowy",
            "Play" to "Odtwórz",
            "Resume" to "Wznów",
            "Movies" to "Filmy",
            "Series" to "Seriale",
            "All" to "Wszystko",
            "Open file" to "Otwórz plik",
            "Cancel" to "Anuluj",
            "Save" to "Zapisz",
            "Close" to "Zamknij"
        ),
        "ja" to mapOf(
            "Home" to "ホーム",
            "Discover" to "見つける",
            "Live TV" to "ライブTV",
            "Library" to "ライブラリ",
            "In Library" to "ライブラリに追加済み",
            "Settings" to "設定",
            "Search" to "検索",
            "Downloads" to "ダウンロード",
            "Preferences" to "環境設定",
            "Integrations" to "連携",
            "This device" to "このデバイス",
            "Account" to "アカウント",
            "Interface" to "インターフェース",
            "Player" to "プレーヤー",
            "Subtitles" to "字幕",
            "Metadata" to "メタデータ",
            "Trackers" to "トラッカー",
            "Notifications" to "通知",
            "About" to "アプリについて",
            "Themes" to "テーマ",
            "Language" to "言語",
            "App language" to "アプリの言語",
            "System default" to "システム設定に従う",
            "Play" to "再生",
            "Resume" to "再開",
            "Movies" to "映画",
            "Series" to "シリーズ",
            "All" to "すべて",
            "Open file" to "ファイルを開く",
            "Cancel" to "キャンセル",
            "Save" to "保存",
            "Close" to "閉じる"
        ),
        "ko" to mapOf(
            "Home" to "홈",
            "Discover" to "탐색",
            "Live TV" to "라이브 TV",
            "Library" to "라이브러리",
            "In Library" to "라이브러리에 있음",
            "Settings" to "설정",
            "Search" to "검색",
            "Downloads" to "다운로드",
            "Preferences" to "환경설정",
            "Integrations" to "연동",
            "This device" to "이 기기",
            "Account" to "계정",
            "Interface" to "인터페이스",
            "Player" to "플레이어",
            "Subtitles" to "자막",
            "Metadata" to "메타데이터",
            "Trackers" to "트래커",
            "Notifications" to "알림",
            "About" to "정보",
            "Themes" to "테마",
            "Language" to "언어",
            "App language" to "앱 언어",
            "System default" to "시스템 기본값",
            "Play" to "재생",
            "Resume" to "이어서 재생",
            "Movies" to "영화",
            "Series" to "시리즈",
            "All" to "전체",
            "Open file" to "파일 열기",
            "Cancel" to "취소",
            "Save" to "저장",
            "Close" to "닫기"
        ),
        "zh" to mapOf(
            "Home" to "首页",
            "Discover" to "发现",
            "Live TV" to "直播电视",
            "Library" to "媒体库",
            "In Library" to "已在媒体库",
            "Settings" to "设置",
            "Search" to "搜索",
            "Downloads" to "下载",
            "Preferences" to "偏好设置",
            "Integrations" to "集成",
            "This device" to "此设备",
            "Account" to "账户",
            "Interface" to "界面",
            "Player" to "播放器",
            "Subtitles" to "字幕",
            "Metadata" to "元数据",
            "Trackers" to "追踪器",
            "Notifications" to "通知",
            "About" to "关于",
            "Themes" to "主题",
            "Language" to "语言",
            "App language" to "应用语言",
            "System default" to "跟随系统",
            "Play" to "播放",
            "Resume" to "继续播放",
            "Movies" to "电影",
            "Series" to "剧集",
            "All" to "全部",
            "Open file" to "打开文件",
            "Cancel" to "取消",
            "Save" to "保存",
            "Close" to "关闭"
        ),
        "ar" to mapOf(
            "Home" to "الرئيسية",
            "Discover" to "استكشاف",
            "Live TV" to "البث المباشر",
            "Library" to "المكتبة",
            "In Library" to "في المكتبة",
            "Settings" to "الإعدادات",
            "Search" to "بحث",
            "Downloads" to "التنزيلات",
            "Preferences" to "التفضيلات",
            "Integrations" to "التكاملات",
            "This device" to "هذا الجهاز",
            "Account" to "الحساب",
            "Interface" to "الواجهة",
            "Player" to "المشغل",
            "Subtitles" to "الترجمة",
            "Metadata" to "البيانات الوصفية",
            "Trackers" to "المتتبعات",
            "Notifications" to "الإشعارات",
            "About" to "حول",
            "Themes" to "السمات",
            "Language" to "اللغة",
            "App language" to "لغة التطبيق",
            "System default" to "لغة النظام",
            "Play" to "تشغيل",
            "Resume" to "استئناف",
            "Movies" to "أفلام",
            "Series" to "مسلسلات",
            "All" to "الكل",
            "Open file" to "فتح ملف",
            "Cancel" to "إلغاء",
            "Save" to "حفظ",
            "Close" to "إغلاق"
        )
    )
}
