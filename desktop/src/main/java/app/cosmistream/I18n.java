package app.cosmistream;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Automatic OS/device language recognition and UI localization for CosmiStream Desktop.
 *
 * Defaults to {@code "auto"} (detects the system locale via {@link Locale#getDefault()}) and also
 * resolves the default BCP-47 metadata language tag (e.g. {@code tr-TR}, {@code de-DE}) so the app
 * matches the user's device language out of the box.
 */
final class I18n {
  static final String PREF_KEY = "ui.language";
  static final String AUTO = "auto";

  record Language(String code, String nativeName, String metadataTag) {}

  static final List<Language> SUPPORTED = List.of(
      new Language("en", "English", "en-US"),
      new Language("tr", "Türkçe", "tr-TR"),
      new Language("de", "Deutsch", "de-DE"),
      new Language("es", "Español", "es-ES"),
      new Language("fr", "Français", "fr-FR"),
      new Language("it", "Italiano", "it-IT"),
      new Language("pt", "Português", "pt-BR"),
      new Language("ru", "Русский", "ru-RU"),
      new Language("nl", "Nederlands", "nl-NL"),
      new Language("pl", "Polski", "pl-PL"),
      new Language("ja", "日本語", "ja-JP"),
      new Language("ko", "한국어", "ko-KR"),
      new Language("zh", "中文", "zh-CN"),
      new Language("ar", "العربية", "ar-SA")
  );

  private static volatile String prefCode = AUTO;
  private static volatile String currentCode = resolveLanguageCode(Locale.getDefault());

  private I18n() {}

  static void init(Properties prefs) {
    String saved = prefs == null ? AUTO : prefs.getProperty(PREF_KEY, AUTO);
    applyPref(saved, Locale.getDefault());
  }

  static void applyPref(String saved, Locale device) {
    prefCode = (saved == null || saved.isBlank()) ? AUTO : saved.trim().toLowerCase(Locale.ROOT);
    currentCode = resolveEffectiveCode(prefCode, device == null ? Locale.getDefault() : device);
  }

  static String currentCode() { return currentCode; }
  static String prefCode() { return prefCode; }

  static String resolveLanguageCode(Locale locale) {
    if (locale == null) return "en";
    String lang = locale.getLanguage().toLowerCase(Locale.ROOT);
    for (Language l : SUPPORTED) if (l.code().equals(lang)) return l.code();
    return "en";
  }

  static String resolveEffectiveCode(String saved, Locale device) {
    String clean = saved == null ? "" : saved.trim().toLowerCase(Locale.ROOT);
    if (clean.isEmpty() || AUTO.equals(clean)) return resolveLanguageCode(device);
    String base = clean.split("[-_]")[0];
    for (Language l : SUPPORTED) if (l.code().equals(base)) return l.code();
    return resolveLanguageCode(device);
  }

  static String defaultMetadataLanguage() {
    return defaultMetadataLanguage(Locale.getDefault());
  }

  static String defaultMetadataLanguage(Locale device) {
    String lang = resolveLanguageCode(device);
    String country = device == null ? "" : device.getCountry().toUpperCase(Locale.ROOT);
    if (country.length() == 2) {
      String exact = lang + "-" + country;
      for (Language l : SUPPORTED) if (l.metadataTag().equals(exact)) return exact;
    }
    for (Language l : SUPPORTED) if (l.code().equals(lang)) return l.metadataTag();
    return "en-US";
  }

  static Language languageByCode(String code) {
    for (Language l : SUPPORTED) if (l.code().equals(code)) return l;
    return SUPPORTED.get(0);
  }

  static String[] languageChoices() {
    String[] out = new String[SUPPORTED.size() + 1];
    Language det = languageByCode(resolveLanguageCode(Locale.getDefault()));
    out[0] = t("System default") + " (" + det.nativeName() + ")";
    for (int i = 0; i < SUPPORTED.size(); i++) out[i + 1] = SUPPORTED.get(i).nativeName();
    return out;
  }

  static String currentChoiceLabel() {
    if (AUTO.equals(prefCode)) {
      Language det = languageByCode(resolveLanguageCode(Locale.getDefault()));
      return t("System default") + " (" + det.nativeName() + ")";
    }
    return languageByCode(currentCode).nativeName();
  }

  static String codeForChoiceLabel(String label) {
    if (label == null || label.startsWith(t("System default"))) return AUTO;
    for (Language l : SUPPORTED) if (l.nativeName().equals(label)) return l.code();
    return AUTO;
  }

  static String t(String english) {
    if (english == null || english.isEmpty() || "en".equals(currentCode)) return english;
    Map<String, String> table = TABLES.get(currentCode);
    if (table == null) return english;
    return table.getOrDefault(english, english);
  }

  private static Map<String, String> mapOf(String... kv) {
    Map<String, String> m = new LinkedHashMap<>();
    for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
    return m;
  }

  private static final Map<String, Map<String, String>> TABLES = buildTables();

  private static Map<String, Map<String, String>> buildTables() {
    Map<String, Map<String, String>> all = new LinkedHashMap<>();
    all.put("tr", mapOf(
        "Home", "Ana Sayfa",
        "Discover", "Keşfet",
        "Live TV", "Canlı TV",
        "YouTube", "YouTube",
        "Library", "Kütüphane",
        "In Library", "Kütüphanede",
        "+ Library", "+ Kütüphane",
        "\u2713 In Library", "\u2713 Kütüphanede",
        "Add-ons", "Eklentiler",
        "Downloads", "İndirmeler",
        "Settings", "Ayarlar",
        "Search", "Ara",
        "Preferences", "Tercihler",
        "Integrations", "Entegrasyonlar",
        "This device", "Bu cihaz",
        "Account", "Hesap",
        "Interface", "Arayüz",
        "Player", "Oynatıcı",
        "Streaming", "Yayın",
        "Subtitles", "Altyazılar",
        "Metadata", "Meta Veriler",
        "Sync & Ratings", "Eşitleme ve Puanlar",
        "Sources & Add-ons", "Kaynaklar ve Eklentiler",
        "Trackers", "Takipçiler",
        "About", "Hakkında",
        "Manage Profiles", "Profilleri Yönet",
        "Themes", "Temalar",
        "Marketplace", "Mağaza",
        "Display", "Görünüm",
        "Streams", "Yayınlar",
        "Sources", "Kaynaklar",
        "Source", "Kaynak",
        "All", "Tümü",
        "Episodes", "Bölümler",
        "Play", "Oynat",
        "Resume", "Devam Et",
        "More info", "Daha fazla bilgi",
        "Update available", "Güncelleme mevcut",
        "Update", "Güncelle",
        "Continue Watching", "İzlemeye Devam Et",
        "Trending Movies", "Trend Filmler",
        "Trending Series", "Trend Diziler",
        "Popular Movies", "Popüler Filmler",
        "Popular Series", "Popüler Diziler",
        "Upcoming Movies", "Yakında Gelecek Filmler",
        "Upcoming Series", "Yakında Gelecek Diziler",
        "Up next on Trakt", "Trakt'ta Sıradaki",
        "Top 10 Today", "Bugün İlk 10",
        "Filter streams by add-on", "Yayınları eklentiye göre filtrele",
        "Layout", "Düzen",
        "Privacy", "Gizlilik",
        "App Language", "Uygulama Dili",
        "System default", "Sistem varsayılanı",
        "Automatically follows your device's language", "Cihazınızın dilini otomatik olarak izler",
        "Search settings", "Ayarlarda ara",
        "Saved on this device", "Bu cihazda kayıtlı",
        "Sync Status", "Eşitleme Durumu",
        "Connected Trackers", "Bağlı Takipçiler",
        "Sync all now", "Tümünü şimdi eşitle",
        "FOSS & Self-Hosted Trackers", "Açık Kaynak ve Kendi Sunucun Takipçileri",
        "Cloud Trackers", "Bulut Takipçileri",
        "Trakt Sync Options", "Trakt Eşitleme Seçenekleri",
        "Use your own Trakt API app", "Kendi Trakt API uygulamanı kullan",
        "Sign in", "Giriş yap",
        "Sign out", "Çıkış yap",
        "Connect", "Bağlan",
        "Disconnect", "Bağlantıyı kes",
        "Configure", "Yapılandır",
        "Play", "Oynat",
        "More info", "Daha fazla bilgi",
        "Cancel", "İptal",
        "Save", "Kaydet",
        "Open", "Aç",
        "Close", "Kapat"
    ));
    all.put("de", mapOf(
        "Home", "Startseite",
        "Discover", "Entdecken",
        "Live TV", "Live-TV",
        "Library", "Mediathek",
        "+ Library", "+ Mediathek",
        "\u2713 In Library", "\u2713 In Mediathek",
        "Add-ons", "Add-ons",
        "Downloads", "Downloads",
        "Settings", "Einstellungen",
        "Search", "Suche",
        "Preferences", "Einstellungen",
        "Integrations", "Integrationen",
        "This device", "Dieses Gerät",
        "Account", "Konto",
        "Interface", "Oberfläche",
        "Player", "Player",
        "Subtitles", "Untertitel",
        "Metadata", "Metadaten",
        "Sync & Ratings", "Sync & Bewertungen",
        "Sources & Add-ons", "Quellen & Add-ons",
        "Trackers", "Tracker",
        "About", "Über",
        "Manage Profiles", "Profile verwalten",
        "Themes", "Designs",
        "Marketplace", "Marktplatz",
        "Display", "Anzeige",
        "Layout", "Layout",
        "Privacy", "Datenschutz",
        "App Language", "App-Sprache",
        "System default", "Systemstandard",
        "Automatically follows your device's language", "Folgt automatisch der Gerätesprache",
        "Search settings", "Einstellungen durchsuchen",
        "Sync Status", "Sync-Status",
        "Sync all now", "Alle synchronisieren",
        "Play", "Abspielen",
        "More info", "Mehr Infos"
    ));
    all.put("es", mapOf(
        "Home", "Inicio",
        "Discover", "Explorar",
        "Live TV", "TV en vivo",
        "Library", "Biblioteca",
        "+ Library", "+ Biblioteca",
        "\u2713 In Library", "\u2713 En biblioteca",
        "Add-ons", "Complementos",
        "Downloads", "Descargas",
        "Settings", "Ajustes",
        "Search", "Buscar",
        "Preferences", "Preferencias",
        "Integrations", "Integraciones",
        "This device", "Este dispositivo",
        "Account", "Cuenta",
        "Interface", "Interfaz",
        "Player", "Reproductor",
        "Subtitles", "Subtítulos",
        "Metadata", "Metadatos",
        "Sync & Ratings", "Sincronización y valoraciones",
        "Sources & Add-ons", "Fuentes y complementos",
        "Trackers", "Rastreadores",
        "About", "Acerca de",
        "Manage Profiles", "Gestionar perfiles",
        "Themes", "Temas",
        "Marketplace", "Tienda",
        "Display", "Pantalla",
        "Layout", "Diseño",
        "Privacy", "Privacidad",
        "App Language", "Idioma de la app",
        "System default", "Predeterminado del sistema",
        "Automatically follows your device's language", "Sigue automáticamente el idioma de tu dispositivo",
        "Search settings", "Buscar ajustes",
        "Play", "Reproducir",
        "More info", "Más info"
    ));
    all.put("fr", mapOf(
        "Home", "Accueil",
        "Discover", "Découvrir",
        "Live TV", "TV en direct",
        "Library", "Bibliothèque",
        "+ Library", "+ Bibliothèque",
        "\u2713 In Library", "\u2713 Dans la bibliothèque",
        "Add-ons", "Extensions",
        "Downloads", "Téléchargements",
        "Settings", "Paramètres",
        "Search", "Rechercher",
        "Preferences", "Préférences",
        "Integrations", "Intégrations",
        "This device", "Cet appareil",
        "Account", "Compte",
        "Interface", "Interface",
        "Player", "Lecteur",
        "Subtitles", "Sous-titres",
        "Metadata", "Métadonnées",
        "Trackers", "Suivi",
        "About", "À propos",
        "Manage Profiles", "Gérer les profils",
        "Themes", "Thèmes",
        "Marketplace", "Boutique",
        "Display", "Affichage",
        "Layout", "Disposition",
        "Privacy", "Confidentialité",
        "App Language", "Langue de l'application",
        "System default", "Langue du système",
        "Automatically follows your device's language", "Suit automatiquement la langue de votre appareil",
        "Search settings", "Rechercher dans les paramètres",
        "Play", "Lire",
        "More info", "Plus d'infos"
    ));
    all.put("it", mapOf(
        "Home", "Home", "Discover", "Scopri", "Live TV", "TV in diretta", "Library", "Libreria",
        "Downloads", "Download", "Settings", "Impostazioni", "Search", "Cerca",
        "Preferences", "Preferenze", "Integrations", "Integrazioni", "This device", "Questo dispositivo",
        "Interface", "Interfaccia", "Player", "Lettore", "Subtitles", "Sottotitoli",
        "Metadata", "Metadati", "Trackers", "Tracker", "About", "Informazioni",
        "Themes", "Temi", "App Language", "Lingua dell'app", "System default", "Predefinita di sistema",
        "Search settings", "Cerca impostazioni", "Play", "Riproduci"
    ));
    all.put("pt", mapOf(
        "Home", "Início", "Discover", "Descobrir", "Live TV", "TV ao vivo", "Library", "Biblioteca",
        "Downloads", "Downloads", "Settings", "Configurações", "Search", "Pesquisar",
        "Preferences", "Preferências", "Integrations", "Integrações", "This device", "Este dispositivo",
        "Interface", "Interface", "Player", "Reprodutor", "Subtitles", "Legendas",
        "Metadata", "Metadados", "Trackers", "Rastreadores", "About", "Sobre",
        "Themes", "Temas", "App Language", "Idioma do aplicativo", "System default", "Padrão do sistema",
        "Search settings", "Pesquisar configurações", "Play", "Reproduzir"
    ));
    all.put("ru", mapOf(
        "Home", "Главная", "Discover", "Обзор", "Live TV", "ТВ онлайн", "Library", "Библиотека",
        "Downloads", "Загрузки", "Settings", "Настройки", "Search", "Поиск",
        "Preferences", "Основные", "Integrations", "Интеграции", "This device", "Это устройство",
        "Interface", "Интерфейс", "Player", "Плеер", "Subtitles", "Субтитры",
        "Metadata", "Метаданные", "Trackers", "Трекеры", "About", "О приложении",
        "Themes", "Темы", "App Language", "Язык приложения", "System default", "Системный",
        "Search settings", "Поиск настроек", "Play", "Смотреть"
    ));
    all.put("nl", mapOf(
        "Home", "Start", "Discover", "Ontdekken", "Live TV", "Live-tv", "Library", "Bibliotheek",
        "Settings", "Instellingen", "Search", "Zoeken", "Trackers", "Trackers",
        "App Language", "App-taal", "System default", "Systeemstandaard"
    ));
    all.put("pl", mapOf(
        "Home", "Główna", "Discover", "Odkrywaj", "Live TV", "TV na żywo", "Library", "Biblioteka",
        "Settings", "Ustawienia", "Search", "Szukaj", "Trackers", "Trackery",
        "App Language", "Język aplikacji", "System default", "Domyślny systemowy"
    ));
    all.put("ja", mapOf(
        "Home", "ホーム", "Discover", "見つける", "Live TV", "ライブTV", "Library", "ライブラリ",
        "Downloads", "ダウンロード", "Settings", "設定", "Search", "検索", "Trackers", "トラッカー",
        "App Language", "アプリの言語", "System default", "システム設定に従う"
    ));
    all.put("ko", mapOf(
        "Home", "홈", "Discover", "탐색", "Live TV", "라이브 TV", "Library", "라이브러리",
        "Downloads", "다운로드", "Settings", "설정", "Search", "검색", "Trackers", "트래커",
        "App Language", "앱 언어", "System default", "시스템 기본값"
    ));
    all.put("zh", mapOf(
        "Home", "首页", "Discover", "发现", "Live TV", "直播电视", "Library", "媒体库",
        "Downloads", "下载", "Settings", "设置", "Search", "搜索", "Trackers", "追踪器",
        "App Language", "应用语言", "System default", "跟随系统"
    ));
    all.put("ar", mapOf(
        "Home", "الرئيسية", "Discover", "استكشاف", "Live TV", "البث المباشر", "Library", "المكتبة",
        "Downloads", "التنزيلات", "Settings", "الإعدادات", "Search", "بحث", "Trackers", "المتتبعات",
        "App Language", "لغة التطبيق", "System default", "لغة النظام"
    ));
    return all;
  }
}
