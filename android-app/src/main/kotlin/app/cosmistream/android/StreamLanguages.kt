package app.cosmistream.android

/**
 * Languages of a details-screen stream row, from its quality / title / details text (port of Desktop's
 * CosmiStream.languagesOf): flag emoji, language words and release tags (the short tags only in capitals), the
 * script of the text, "Multi audio" for multi / dual releases, and "X (dubbed)" / "X (subtitles)" where the release
 * says which (Turkish dublaj / altyazı, Portuguese dublado / legendado, VOSTFR…). Empty when nothing says. Pure.
 */
internal object StreamLanguages {
    /** Flag emoji country -> language. */
    private val FLAG_LANG = mapOf(
        "TR" to "Turkish", "GB" to "English", "US" to "English", "AU" to "English", "CA" to "English", "IT" to "Italian",
        "ES" to "Spanish", "MX" to "Spanish", "AR" to "Spanish", "FR" to "French", "DE" to "German", "AT" to "German",
        "RU" to "Russian", "UA" to "Ukrainian", "PT" to "Portuguese", "BR" to "Portuguese", "JP" to "Japanese",
        "KR" to "Korean", "CN" to "Chinese", "TW" to "Chinese", "HK" to "Chinese", "IN" to "Hindi", "SA" to "Arabic",
        "AE" to "Arabic", "EG" to "Arabic", "PL" to "Polish", "NL" to "Dutch", "SE" to "Swedish", "NO" to "Norwegian",
        "DK" to "Danish", "FI" to "Finnish", "GR" to "Greek", "HU" to "Hungarian", "CZ" to "Czech", "RO" to "Romanian",
        "BG" to "Bulgarian", "IL" to "Hebrew", "IR" to "Persian", "TH" to "Thai", "VN" to "Vietnamese", "ID" to "Indonesian",
        "RS" to "Serbian", "HR" to "Croatian", "SK" to "Slovak", "LT" to "Lithuanian", "LV" to "Latvian", "EE" to "Estonian",
        "MY" to "Malay", "PH" to "Filipino"
    )

    /** Words and release tags -> language (whole words; the short tags only in capitals). */
    private val LANG_WORDS = listOf(
        "Turkish" to """(?i)\b(turkish|türkçe|turkce|dublaj|altyaz[ıi]|tr ?dub)\b|\b(TR|TUR)\b""",
        "English" to """(?i)\b(english)\b|\b(ENG|EN)\b""",
        "Italian" to """(?i)\b(italian|italiano)\b|\b(ITA)\b""",
        "Spanish" to """(?i)\b(spanish|español|espanol|latino|castellano)\b|\b(SPA|ESP|LAT)\b""",
        "French" to """(?i)\b(french|français|truefrench|vostfr|vff|vf2)\b|\b(FRE|FRA|VF)\b""",
        "German" to """(?i)\b(german|deutsch)\b|\b(GER|DEU)\b""",
        "Russian" to """(?i)\b(russian)\b|\b(RUS)\b""",
        "Ukrainian" to """(?i)\b(ukrainian)\b|\b(UKR)\b""",
        "Portuguese" to """(?i)\b(portuguese|português|dublado|legendado)\b|\b(POR|PT-BR)\b""",
        "Hindi" to """(?i)\b(hindi)\b|\b(HIN)\b""",
        "Japanese" to """(?i)\b(japanese)\b|\b(JPN|JAP)\b""",
        "Korean" to """(?i)\b(korean)\b|\b(KOR)\b""",
        "Chinese" to """(?i)\b(chinese|mandarin|cantonese)\b|\b(CHI|CHS|CHT)\b""",
        "Arabic" to """(?i)\b(arabic)\b|\b(ARA)\b""",
        "Polish" to """(?i)\b(polish|polski|lektor)\b|\b(PL|POL)\b""",
        "Dutch" to """(?i)\b(dutch|nederlands)\b|\b(NLD|DUT)\b""",
        "Hungarian" to """(?i)\b(hungarian)\b|\b(HUN)\b""",
        "Czech" to """(?i)\b(czech)\b|\b(CZE|CZ)\b""",
        "Greek" to """(?i)\b(greek)\b|\b(GRE)\b""",
        "Hebrew" to """(?i)\b(hebrew)\b|\b(HEB)\b""",
        "Persian" to """(?i)\b(persian|farsi)\b|\b(PER)\b""",
        "Swedish" to """(?i)\b(swedish)\b|\b(SWE)\b""",
        "Vietnamese" to """(?i)\b(vietnamese)\b|\b(VIE)\b""",
        "Thai" to """(?i)\b(thai)\b|\b(THA)\b""",
        "Indonesian" to """(?i)\b(indonesian)\b|\b(IND)\b"""
    )

    /**
     * "(?i)WORDS|TAGS" -> "(?i:WORDS)|TAGS": the words match in any case, the short release tags only in capitals.
     * Android's regex engine is Unicode-aware by default (\b, \w), like Desktop's UNICODE_CHARACTER_CLASS.
     */
    private fun scoped(p: String): String {
        val body = p.removePrefix("(?i)")
        val cut = body.indexOf(")\\b|\\b(")
        return if (cut < 0) "(?i:$body)" else "(?i:" + body.substring(0, cut + 3) + ")" + body.substring(cut + 3)
    }

    private val LANG_PATTERNS = LANG_WORDS.map { (lang, p) -> Triple(lang, p, Regex(scoped(p))) }
    private val MULTI_AUDIO = Regex("""(?i)\b(multi|multi-?audio|dual[ .-]?audio|dual)\b""")

    /** (language, dub|sub, words that say it): dubbed audio vs. subtitles in a language's own terms. */
    private val DUB_SUB = listOf(
        Triple("Turkish", "dub", """(?i)\b(dublaj|dublajl[ıi]|tr[ ._-]?dub|türkçe[ ._-]?dub\w*|turkce[ ._-]?dub\w*)\b"""),
        Triple("Turkish", "sub", """(?i)\b(altyaz[ıi]|altyaz[ıi]l[ıi]|tr[ ._-]?sub\w*|türkçe[ ._-]?altyaz\w*|turkce[ ._-]?altyaz\w*)\b"""),
        Triple("Portuguese", "dub", """(?i)\b(dublado|dual[ ._-]?áudio)\b"""),
        Triple("Portuguese", "sub", """(?i)\b(legendado)\b"""),
        Triple("Spanish", "dub", """(?i)\b(doblado|doblaje|audio[ ._-]?latino)\b"""),
        Triple("Spanish", "sub", """(?i)\b(subtitulado|subtitulos|subtítulos)\b"""),
        Triple("French", "sub", """(?i)\b(vostfr|vost)\b"""),
        Triple("French", "dub", """(?i)\b(vff|vf2|truefrench)\b"""),
        Triple("Polish", "dub", """(?i)\b(lektor|dubbing[ ._-]?pl)\b"""),
        Triple("Polish", "sub", """(?i)\b(napisy)\b"""),
        Triple("Italian", "sub", """(?i)\b(sub[ ._-]?ita)\b"""),
        Triple("Russian", "dub", """(?i)\b(дубляж|dub[ ._-]?rus)\b"""),
        Triple("Russian", "sub", """(?i)\b(субтитры)\b""")
    ).map { (lang, kind, p) -> Triple(lang, kind, Regex(p)) }

    /** Generic "<lang> dub" / "<lang> subs" patterns per language (built once). */
    private val GENERIC = LANG_PATTERNS.map { (lang, p, _) ->
        val tag = "(?:" + p.replace("(?i)", "") + ")"
        Triple(
            lang,
            Regex("""(?i)$tag[\s._-]*(dub|dubbed|dublaj|dubbing|audio)\b|\bdubbed (in )?$tag"""),
            // "<lang> subs", but not "ENG Sub Ita", where the language after "Sub" is the subtitle one.
            Regex("""(?i)$tag[\s._-]*(sub|subs|subbed|subtitles?|altyaz[ıi]l?[ıi]?)\b(?![\s._-]*[A-Za-z]{2,3}\b)|\b(sub|subs|subtitles?)[\s._:-]*$tag""")
        )
    }

    fun of(vararg parts: String?): Set<String> {
        val t = parts.filterNotNull().joinToString(" ")
        val out = LinkedHashSet<String>()
        // Flag emoji: two regional-indicator symbols.
        val cps = ArrayList<Int>()
        var k = 0
        while (k < t.length) {
            val cp = Character.codePointAt(t, k)
            cps += cp
            k += Character.charCount(cp)
        }
        var i = 0
        while (i + 1 < cps.size) {
            val a = cps[i]
            val b = cps[i + 1]
            if (a in 0x1F1E6..0x1F1FF && b in 0x1F1E6..0x1F1FF) {
                val cc = "" + ('A' + (a - 0x1F1E6)) + ('A' + (b - 0x1F1E6))
                FLAG_LANG[cc]?.let { out += it }
                i += 2
            } else i++
        }
        for ((lang, _, re) in LANG_PATTERNS) if (re.containsMatchIn(t)) out += lang
        // The script of the text itself.
        var cyr = false; var arab = false; var heb = false; var greek = false
        var thai = false; var hangul = false; var kana = false; var han = false
        for (cp in cps) {
            val sc = try { Character.UnicodeScript.of(cp) } catch (_: IllegalArgumentException) { continue }
            when (sc) {
                Character.UnicodeScript.CYRILLIC -> cyr = true
                Character.UnicodeScript.ARABIC -> arab = true
                Character.UnicodeScript.HEBREW -> heb = true
                Character.UnicodeScript.GREEK -> greek = true
                Character.UnicodeScript.THAI -> thai = true
                Character.UnicodeScript.HANGUL -> hangul = true
                Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA -> kana = true
                Character.UnicodeScript.HAN -> han = true
                else -> {}
            }
        }
        if (cyr && "Ukrainian" !in out) out += "Russian"
        if (arab && "Persian" !in out) out += "Arabic"
        if (heb) out += "Hebrew"
        if (greek) out += "Greek"
        if (thai) out += "Thai"
        if (hangul) out += "Korean"
        if (kana) out += "Japanese" else if (han) out += "Chinese"
        val multi = MULTI_AUDIO.containsMatchIn(t)
        if (multi || out.size >= 3) out += "Multi audio"
        // Dubbed audio vs. subtitles, where the release says which.
        for ((lang, kind, re) in DUB_SUB) {
            if (!re.containsMatchIn(t)) continue
            out += lang
            out += lang + if (kind == "dub") " (dubbed)" else " (subtitles)"
        }
        for ((lang, dub, sub) in GENERIC) {
            if (lang !in out) continue
            if (dub.containsMatchIn(t)) out += "$lang (dubbed)"
            if (sub.containsMatchIn(t)) out += "$lang (subtitles)"
        }
        // An explicit dual / multi-audio release carries its non-English languages as audio ("TR-ENG Dual Audio").
        if (multi) {
            for (l in out.toList()) {
                if (l.contains("(") || l == "English" || l == "Multi audio" || "$l (subtitles)" in out) continue
                out += "$l (dubbed)"
            }
        }
        return out
    }

    // ---- the add-on's / plugin's own language, for rows whose text names none ----

    /**
     * Provider (lower case) -> language: CloudStream plugins say so, Kodi add-ons in their addon.xml, otherwise
     * their name ("seyirTURK"). Filled when the details screen asks them; English is never stored.
     */
    private val providerLanguage = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun rememberProvider(provider: String?, langCodeOrName: String?, fallbackText: String?) {
        if (provider.isNullOrBlank()) return
        var name = languageName(langCodeOrName)
        if ((name == null || name == "English") && fallbackText != null) {
            val t = fallbackText.lowercase(java.util.Locale.ROOT)
            if (t.contains("turk") || t.contains("türk")) name = "Turkish"
        }
        if (name != null && name != "English") providerLanguage[provider.lowercase(java.util.Locale.ROOT)] = name
    }

    /** [of] for a stream row of [provider]: when its text names no language, the provider's own one. */
    fun ofRow(provider: String?, vararg parts: String?): Set<String> {
        val out = LinkedHashSet(of(*parts))
        val any = out.any { !it.contains("(") && it != "Multi audio" }
        if (!any && provider != null) providerLanguage[provider.lowercase(java.util.Locale.ROOT)]?.let { out += it }
        return out
    }

    private val CODE = Regex("[A-Za-z]{2,3}")
    private val FIRST_SPLIT = Regex("""[\s(_,/-]+""")

    /**
     * A language code (tr, tur, pt-BR) or native / English name (Türkçe, Español, "Turkish (forced)") -> its English
     * name ("Turkish"), or null.
     */
    fun languageName(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim()
        // Cached: the lookup below asks ICU (native) for the names of every available locale, and a details screen
        // asks for each subtitle track of each CloudStream link; that was 40% of a TV box's main thread there.
        NAME_CACHE[t]?.let { return it.ifEmpty { null } }
        return computeLanguageName(t).also { NAME_CACHE[t] = it.orEmpty() }
    }

    /** Input (trimmed) -> English language name, "" when it isn't a language. */
    private val NAME_CACHE = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val CODE_CACHE = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun computeLanguageName(t: String): String? {
        val first = t.split(FIRST_SPLIT).firstOrNull().orEmpty()
        if (CODE.matches(first)) {
            val n = java.util.Locale.forLanguageTag(first.lowercase(java.util.Locale.ROOT)).getDisplayLanguage(java.util.Locale.ENGLISH)
            if (!n.isNullOrBlank() && !n.equals(first, ignoreCase = true)) return n
        }
        val low = t.lowercase(java.util.Locale.ROOT)
        for ((prefix, english) in NAME_INDEX) if (low.startsWith(prefix)) return english
        return null
    }

    /**
     * Every available locale's language name, in its own language and in English (lower case) -> the English name,
     * in the order Locale.getAvailableLocales() gives (own name before English for each, as the per-call loop did).
     * Built once: asking ICU for these names on every lookup was what kept a TV box's main thread busy.
     */
    private val NAME_INDEX: List<Pair<String, String>> by lazy {
        val out = ArrayList<Pair<String, String>>()
        for (l in java.util.Locale.getAvailableLocales()) {
            val en = l.getDisplayLanguage(java.util.Locale.ENGLISH)
            val own = l.getDisplayLanguage(l)
            if (own.isNotBlank() && en.isNotBlank()) out += own.lowercase(java.util.Locale.ROOT) to en
            if (en.isNotBlank()) out += en.lowercase(java.util.Locale.ROOT) to en
        }
        out
    }

    /** "Turkish" / "tr" / "tur" / "Türkçe" -> "tr"; null when it isn't a language. */
    fun languageCode(nameOrCode: String?): String? {
        if (nameOrCode.isNullOrBlank() || nameOrCode == "All" || nameOrCode == "Unspecified") return null
        val english = languageName(base(nameOrCode)) ?: return null
        CODE_CACHE[english]?.let { return it.ifEmpty { null } }
        val code = java.util.Locale.getAvailableLocales()
            .firstOrNull { english == it.getDisplayLanguage(java.util.Locale.ENGLISH) && it.language.isNotBlank() }?.language
        CODE_CACHE[english] = code.orEmpty()
        return code
    }

    /** Time zone -> the language people there most likely speak (a hint for local-title searches). */
    private val TZ_LANGUAGE = mapOf(
        "Europe/Istanbul" to "tr", "Asia/Istanbul" to "tr", "Turkey" to "tr",
        "Europe/Berlin" to "de", "Europe/Vienna" to "de", "Europe/Zurich" to "de",
        "Europe/Paris" to "fr", "Europe/Madrid" to "es", "America/Mexico_City" to "es",
        "America/Argentina/Buenos_Aires" to "es", "Europe/Rome" to "it", "Europe/Lisbon" to "pt",
        "America/Sao_Paulo" to "pt", "Europe/Moscow" to "ru", "Europe/Warsaw" to "pl",
        "Europe/Amsterdam" to "nl", "Europe/Kiev" to "uk", "Europe/Kyiv" to "uk",
        "Europe/Athens" to "el", "Europe/Bucharest" to "ro", "Europe/Budapest" to "hu",
        "Europe/Prague" to "cs", "Asia/Tokyo" to "ja", "Asia/Seoul" to "ko",
        "Asia/Shanghai" to "zh", "Asia/Tehran" to "fa", "Asia/Riyadh" to "ar",
        "Africa/Cairo" to "ar", "Asia/Baku" to "az"
    )

    /**
     * The languages a user may want local titles in (ISO 639-1, English dropped): [candidates] (UI, metadata, device,
     * subtitle and stream-filter languages, as names or codes) plus the time-zone hint.
     */
    fun userLanguages(candidates: List<String?>): List<String> {
        val out = LinkedHashSet<String>()
        for (c in candidates) {
            if (c.isNullOrBlank()) continue
            val code = MultiLangTitles.normalizeLang(c).ifEmpty { null } ?: languageCode(c)
            if (code != null) out += code
        }
        TZ_LANGUAGE[java.util.TimeZone.getDefault().id]?.let { out += it }
        out.remove("en")
        return out.toList()
    }

    /** `<language>tr</language>` of an installed Kodi add-on's addon.xml (its first non-English one), or null. */
    fun kodiAddonLanguage(addonXml: java.io.File): String? {
        val stamp = "${addonXml.path}|${addonXml.lastModified()}|${addonXml.length()}"
        kodiLanguages[stamp]?.let { return it.ifEmpty { null } }
        val found = runCatching {
            if (!addonXml.isFile) null
            else LANGUAGE_TAG.findAll(addonXml.readText())
                .flatMap { it.groupValues[1].trim().split(SPACES).asSequence() }
                .firstOrNull { it.isNotBlank() && !it.lowercase(java.util.Locale.ROOT).startsWith("en") }
        }.getOrNull()
        kodiLanguages[stamp] = found.orEmpty()
        return found
    }

    private val kodiLanguages = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val LANGUAGE_TAG = Regex("<language>([^<]+)</language>")
    private val SPACES = Regex("""\s+""")

    private val QUALIFIED = Regex("""^(.+) \((dubbed|subtitles)\)$""")

    /** The plain language of "Turkish (dubbed)". */
    fun base(key: String): String = QUALIFIED.matchEntire(key)?.groupValues?.get(1) ?: key

    /** "Turkish (dubbed)" -> "Turkish · dubbed" (Turkish UI: "Türkçe · dublaj"). */
    fun label(key: String): String {
        val m = QUALIFIED.matchEntire(key) ?: return AppI18n.t(key)
        return AppI18n.t(m.groupValues[1]) + " · " + AppI18n.t(m.groupValues[2])
    }

    /**
     * The Sources language dropdown's order: languages alphabetically by their shown (translated) name, with a
     * Collator for the UI language at PRIMARY strength (Turkish "Türkçe" among the T's); each language's "· dubbed"
     * and "· subtitles" entries right after it; then Multi audio, then Unspecified.
     */
    fun sortAlphabetically(keys: Collection<String>): List<String> {
        val collator = java.text.Collator.getInstance(java.util.Locale.forLanguageTag(AppI18n.currentCode)).apply {
            strength = java.text.Collator.PRIMARY
        }
        val bases = keys.filter { it != "Multi audio" && it != "Unspecified" }.map { base(it) }.distinct()
            .sortedWith(Comparator { a, b -> collator.compare(AppI18n.t(a), AppI18n.t(b)) })
        val out = ArrayList<String>()
        for (b in bases) {
            if (b in keys) out += b
            if ("$b (dubbed)" in keys) out += "$b (dubbed)"
            if ("$b (subtitles)" in keys) out += "$b (subtitles)"
        }
        if ("Multi audio" in keys) out += "Multi audio"
        if ("Unspecified" in keys) out += "Unspecified"
        return out
    }

    /** Dropdown order: by stream count, "X (dubbed)" / "X (subtitles)" right after X, Unspecified last. */
    fun sortKeys(counts: Map<String, Int>): List<String> {
        val baseCount = HashMap<String, Int>()
        for ((k, v) in counts) {
            val b = base(k)
            baseCount[b] = maxOf(baseCount[b] ?: 0, if (k == b) v else 0)
        }
        return counts.keys.sortedWith(Comparator { a, b ->
            when {
                a == "Unspecified" -> 1
                b == "Unspecified" -> -1
                else -> {
                    val ba = base(a)
                    val bb = base(b)
                    if (ba != bb) {
                        val c = (baseCount[bb] ?: 0).compareTo(baseCount[ba] ?: 0)
                        if (c != 0) c else ba.compareTo(bb)
                    } else a.length - b.length
                }
            }
        })
    }
}
