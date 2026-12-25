package app.cosmistream;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Language codes and names that work in the bundled runtime. The AppImage's trimmed JRE has no
 * {@code jdk.localedata}, so {@link Locale#getAvailableLocales()} lists only a handful of locales and languages
 * show as raw codes ("TUR"). The ISO code table and English names are in {@code java.base}; native names
 * ("Türkçe") come from a small table instead.
 */
final class LanguageNames {
  private LanguageNames() {}

  private static volatile Locale[] iso;

  /** One locale per ISO 639-1 language (all of them, whatever locale data the runtime has). */
  static Locale[] isoLocales() {
    Locale[] l = iso;
    if (l == null) {
      String[] codes = Locale.getISOLanguages();
      l = new Locale[codes.length];
      for (int i = 0; i < codes.length; i++) l[i] = new Locale(codes[i]);
      iso = l;
    }
    return l;
  }

  /** What languages call themselves (native name → English name). */
  static final Map<String, String> NATIVE = new LinkedHashMap<>();
  static {
    String[][] n = {
        {"türkçe", "Turkish"}, {"turkce", "Turkish"}, {"english", "English"}, {"deutsch", "German"}, {"français", "French"},
        {"francais", "French"}, {"español", "Spanish"}, {"espanol", "Spanish"}, {"castellano", "Spanish"}, {"latino", "Spanish"},
        {"italiano", "Italian"}, {"português", "Portuguese"}, {"portugues", "Portuguese"}, {"русский", "Russian"},
        {"українська", "Ukrainian"}, {"polski", "Polish"}, {"nederlands", "Dutch"}, {"svenska", "Swedish"}, {"norsk", "Norwegian"},
        {"dansk", "Danish"}, {"suomi", "Finnish"}, {"ελληνικά", "Greek"}, {"magyar", "Hungarian"}, {"čeština", "Czech"},
        {"română", "Romanian"}, {"български", "Bulgarian"}, {"српски", "Serbian"}, {"hrvatski", "Croatian"}, {"עברית", "Hebrew"},
        {"العربية", "Arabic"}, {"فارسی", "Persian"}, {"हिन्दी", "Hindi"}, {"日本語", "Japanese"}, {"한국어", "Korean"},
        {"中文", "Chinese"}, {"ไทย", "Thai"}, {"tiếng việt", "Vietnamese"}, {"bahasa indonesia", "Indonesian"},
        {"azərbaycan", "Azerbaijani"}, {"қазақ", "Kazakh"}, {"o'zbek", "Uzbek"}, {"kurdî", "Kurdish"},
    };
    for (String[] e : n) NATIVE.put(e[0], e[1]);
  }

  /** "tr" / "tur" / "Turkish" / "Türkçe" / "Turkish (forced)" → "Turkish"; null when it isn't a language. */
  static String english(String raw) {
    if (raw == null || raw.isBlank()) return null;
    String t = raw.trim();
    String low = t.toLowerCase(Locale.ROOT);
    String first = t.split("[\\s(_,/-]+")[0].toLowerCase(Locale.ROOT);
    if (first.matches("[a-z]{2}")) {
      String n = new Locale(first).getDisplayLanguage(Locale.ENGLISH);
      if (!n.isBlank() && !n.equalsIgnoreCase(first)) return n;
    }
    if (first.matches("[a-z]{3}")) {
      for (Locale l : isoLocales()) {
        try {
          if (l.getISO3Language().equals(first)) return l.getDisplayLanguage(Locale.ENGLISH);
        } catch (java.util.MissingResourceException ignored) {
        }
      }
      if ("fre".equals(first)) return "French";
      if ("ger".equals(first)) return "German";
      if ("dut".equals(first)) return "Dutch";
      if ("chi".equals(first)) return "Chinese";
      if ("gre".equals(first)) return "Greek";
      if ("per".equals(first)) return "Persian";
      if ("cze".equals(first)) return "Czech";
      if ("rum".equals(first)) return "Romanian";
    }
    for (Map.Entry<String, String> e : NATIVE.entrySet()) if (low.startsWith(e.getKey())) return e.getValue();
    for (Locale l : isoLocales()) {
      String en = l.getDisplayLanguage(Locale.ENGLISH);
      if (!en.isBlank() && low.startsWith(en.toLowerCase(Locale.ROOT))) return en;
    }
    return null;
  }

  /** "Turkish" / "tur" / "Türkçe" → "tr"; null when it isn't a language. */
  static String code(String raw) {
    String en = english(raw);
    if (en == null) return null;
    for (Locale l : isoLocales()) if (en.equals(l.getDisplayLanguage(Locale.ENGLISH))) return l.getLanguage();
    return null;
  }

  /** "tur" → "tr" (null if unknown). */
  static String twoLetter(String iso3) {
    if (iso3 == null) return null;
    for (Locale l : isoLocales()) {
      try {
        if (l.getISO3Language().equalsIgnoreCase(iso3)) return l.getLanguage();
      } catch (java.util.MissingResourceException ignored) {
      }
    }
    return null;
  }
}
