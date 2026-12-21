package app.cosmistream;

import java.awt.Color;
import java.util.List;
import java.util.Map;

/**
 * Curated open-cinema catalog data and stream/episode metadata for the CosmiStream shell.
 * Real user catalogs populate from Stremio add-ons, Jellyfin, Kodi, and Trakt.
 */
final class MediaCatalog {

  record MediaCard(
      String id,
      String title,
      String type,         // "Series" or "Movie"
      int year,
      String rating,
      String quality,
      String genre,
      String duration,
      String synopsis,
      String episodeCode,  // e.g. "S01E02" for series, null for movies
      String nextEpisodeCode,
      String nextEpisodeTitle,
      double progress,     // 0.0..1.0 for Continue Watching
      Color artTop,
      Color artBottom,
      String sampleStreamUrl
  ) {}

  record CalendarSlot(int dayOffset, String dayLabel, String showTitle, String episodeCode, String episodeTitle, String airTime, Color accent) {}

  record EpisodeItem(int season, int episode, String title, String duration, String airDate, String overview, boolean watched) {
    String code() {
      return String.format("S%02dE%02d", season, episode);
    }
  }

  record StreamSource(String provider, String quality, String title, String details, String size, int seeders, String url) {}

  record IptvItem(String name, String group, String nowPlaying, String nextPlaying, String streamUrl) {}

  record WebSourceItem(String id, String name, String url, String category, String description, boolean builtIn) {}

  record AddonItem(String id, String name, String version, String description, List<String> caps, String category, boolean installed, boolean enabled) {}

  static final String[] METADATA_PROVIDERS = {
      "TMDB", "Cinemeta", "TheTVDB", "AniList", "AIO / Add-on Native"
  };

  static final String[] METADATA_LANGUAGES = {
      "en-US", "tr-TR", "de-DE", "es-ES", "fr-FR", "it-IT", "ja-JP", "pt-BR"
  };

  static final String[] ARTWORK_PROVIDERS = {
      "Match Primary", "TMDB", "RPDB", "Fanart.tv"
  };

  static final List<WebSourceItem> DEFAULT_WEB_SOURCES = List.of(
      new WebSourceItem(
          "open.ihavenotv", "IHavenoTV", "https://ihavenotv.com/", "Documentaries",
          "Curated free online documentaries covering science, history, nature, and culture.", true
      ),
      new WebSourceItem(
          "open.famelack", "Famelack", "https://famelack.com/", "Live TV & Webcams",
          "Free global live television streams, news broadcasts, radio, and public webcams.", true
      ),
      new WebSourceItem(
          "open.uflix", "uflix.cc", "https://uflix.cc/", "Movies & Series",
          "Free ad-supported movies and TV series with multi-language support.", true
      ),
      new WebSourceItem(
          "open.dizilla", "dizilla.so", "https://dizilla.so/", "Movies & Series",
          "Free ad-supported movies and TV series with multi-language support.", true
      ),
      new WebSourceItem(
          "open.supercartoons", "supercartoons.net", "https://supercartoons.net/", "Cartoons & Kids",
          "Free ad-supported cartoons and kids' content with multi-language support.", true
      )
  );

  // ---- live catalog (Cinemeta) ------------------------------------------------

  /** Titles shown on Home/Discover. Filled from Cinemeta at startup (EDT writes; offline fallback: SAMPLES). */
  static final List<MediaCard> CATALOG = new java.util.concurrent.CopyOnWriteArrayList<>();
  /** Every title seen so far (catalog, search, library lookups), by IMDb id. */
  static final Map<String, MediaCard> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();
  static final Map<String, String> POSTERS = new java.util.concurrent.ConcurrentHashMap<>();
  static final Map<String, String> BACKGROUNDS = new java.util.concurrent.ConcurrentHashMap<>();
  /** Full metadata fetched for the Details page, by IMDb id. */
  static final Map<String, Cinemeta.Meta> META = new java.util.concurrent.ConcurrentHashMap<>();

  static boolean isSample(MediaCard card) {
    for (MediaCard s : SAMPLES) if (s.id().equals(card.id())) return true;
    return false;
  }

  static MediaCard byId(String id) {
    MediaCard c = KNOWN.get(id);
    if (c != null) return c;
    for (MediaCard s : SAMPLES) if (s.id().equals(id)) return s;
    return null;
  }

  /** Season numbers available for a series (real ones from Cinemeta, 1..3 for offline samples). */
  static List<Integer> seasonsFor(MediaCard card) {
    Cinemeta.Meta meta = META.get(card.id());
    if (meta != null) {
      List<Integer> out = new java.util.ArrayList<>();
      for (EpisodeItem e : meta.episodes()) if (!out.contains(e.season())) out.add(e.season());
      return out;
    }
    return isSample(card) && "Series".equalsIgnoreCase(card.type()) ? List.of(1, 2, 3) : List.of();
  }

  static List<EpisodeItem> episodesFor(MediaCard card, int season) {
    if (!"Series".equalsIgnoreCase(card.type())) return List.of();
    Cinemeta.Meta meta = META.get(card.id());
    if (meta != null) {
      List<EpisodeItem> out = new java.util.ArrayList<>();
      for (EpisodeItem e : meta.episodes()) if (e.season() == season) out.add(e);
      return out;
    }
    if (!isSample(card)) return List.of(); // real series: episodes arrive with its metadata
    return List.of(
        new EpisodeItem(season, 1, "Pilot: Beyond the Horizon", "44m", "Oct 04",
            "An unexpected signal pulls the crew into uncharted territory.", true),
        new EpisodeItem(season, 2, card.nextEpisodeTitle() != null ? "Echoes of the Gate" : "Second Crossing", "42m", "Oct 11",
            card.synopsis(), true),
        new EpisodeItem(season, 3, card.nextEpisodeTitle() != null ? card.nextEpisodeTitle() : "The Fracture", "46m", "Oct 18",
            "New alliances form as the countdown accelerates toward the core.", false),
        new EpisodeItem(season, 4, "Orbital Silence", "41m", "Oct 25",
            "Trapped between two worlds, every choice carries an irreversible cost.", false),
        new EpisodeItem(season, 5, "First Light", "52m", "Nov 01",
            "The season finale converges on the truth hidden since the beginning.", false)
    );
  }

  /**
   * Streams for a title. Only real, playable sources are listed: the sample stream attached to the
   * item. (Add-on / torrent providers are not wired on desktop yet, so none are faked here.)
   */
  static List<StreamSource> streamsFor(MediaCard card, String epLabel) {
    String url = card.sampleStreamUrl();
    if (url == null || url.isBlank()) return List.of();
    String label = epLabel != null ? card.title() + " " + epLabel : card.title() + " (" + card.year() + ")";
    boolean hls = url.toLowerCase().contains(".m3u8");
    String host = url.replaceFirst("^https?://", "").replaceFirst("/.*$", "");
    return List.of(
        new StreamSource("Direct", hls ? "Adaptive" : "MP4", label + " \u00B7 Sample stream",
            "Direct HTTPS \u00B7 " + host, hls ? "HLS" : "MP4", 0, url)
    );
  }

  static List<String> castFor(MediaCard card) {
    Cinemeta.Meta meta = META.get(card.id());
    if (meta != null) return meta.cast();
    if (!isSample(card)) return List.of();
    return switch (card.id()) {
      case "tt1727587" -> List.of("Halina Reijn", "Thom Hoffman", "Colin Levy", "Ton Roosendaal");
      case "tt2285752" -> List.of("Derek de Lint", "Sergio Hasselbaink", "Rogier Schippers", "Ian Hubert");
      case "tt4821368" -> List.of("Pierre Bokma", "Reinout Scholten", "Mathieu Auvray");
      case "tt2184991" -> List.of("Hjalti Hjalmarsson", "Andy Goralczyk", "Julien Kaspar");
      default -> List.of("Blender Studio Ensemble", "Open Cinema Cast", "Guest Director");
    };
  }

  /** Offline fallback when Cinemeta is unreachable: Blender open movies with real, free streams. */
  static final List<MediaCard> SAMPLES = List.of(
      new MediaCard(
          "tt1727587", "Sintel", "Series", 2026, "8.9", "4K · DV", "Fantasy", "42m",
          "A lone wanderer crosses frozen realms searching for the dragon she once rescued, uncovering a cosmic mystery behind every gate.",
          "S01E02", "S01E03", "The Obsidian Gate", 0.64,
          new Color(88, 36, 56), new Color(18, 22, 42),
          "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4"
      ),
      new MediaCard(
          "tt2285752", "Tears of Steel", "Movie", 2025, "8.4", "4K · HDR10", "Sci-Fi", "1h 54m",
          "In a neon-drenched Amsterdam under siege by synthetic machines, a group of scientists race to rewrite a crucial memory.",
          null, null, null, 0.38,
          new Color(26, 62, 92), new Color(13, 18, 34),
          "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8"
      ),
      new MediaCard(
          "tt4821368", "Cosmos Laundromat", "Series", 2026, "8.7", "4K · HDR10+", "Sci-Fi", "38m",
          "On a windswept island at the edge of reality, a strange traveler offers a chance to live any life across infinite worlds.",
          "S01E04", "S01E05", "First Cycle", 0.82,
          new Color(45, 42, 102), new Color(16, 20, 40),
          "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
      ),
      new MediaCard(
          "tt9054692", "Spring", "Movie", 2024, "8.6", "4K · HDR10", "Animation", "1h 28m",
          "A shepherdess and her loyal hound confront ancient spirits above the mist to awaken the turning of the seasons.",
          null, null, null, 0.0,
          new Color(32, 78, 72), new Color(15, 24, 34),
          "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
      ),
      new MediaCard(
          "tt2184991", "Charge", "Series", 2026, "8.5", "4K · DV", "Action", "48m",
          "Inside a forgotten orbital power plant, an intruder must outsmart autonomous guardians before the core collapses.",
          "S02E01", "S02E02", "High Voltage", 0.21,
          new Color(98, 62, 26), new Color(19, 21, 36),
          "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
      ),
      new MediaCard(
          "tt0807840", "Elephants Dream", "Movie", 2023, "8.1", "1080p", "Sci-Fi", "1h 42m",
          "Two explorers navigate the impossible gears and surreal corridors of an endless living machine.",
          null, null, null, 0.0,
          new Color(54, 48, 86), new Color(14, 17, 32),
          "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
      ),
      new MediaCard(
          "tt1254207", "Big Buck Bunny", "Movie", 2024, "8.0", "4K · SDR", "Animation", "1h 12m",
          "A peaceful woodland morning turns into an inventive chain of slapstick contraptions across the forest canopy.",
          null, null, null, 0.0,
          new Color(38, 84, 52), new Color(14, 24, 28),
          "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
      ),
      new MediaCard(
          "tt3091421", "Wing It!", "Series", 2025, "8.3", "4K · HDR10", "Comedy", "30m",
          "An ambitious inventor and a chaotic feline co-pilot attempt to launch a handmade rocket from a suburban backyard.",
          "S01E01", "S01E02", "Booster Ignition", 0.0,
          new Color(88, 52, 92), new Color(18, 19, 36),
          "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8"
      )
  );

  static final List<CalendarSlot> CALENDAR = List.of(
      new CalendarSlot(0, "Today", "Sintel", "S01E03", "The Obsidian Gate", "21:00", new Color(140, 56, 86)),
      new CalendarSlot(0, "Today", "Charge", "S02E02", "High Voltage", "22:30", new Color(156, 100, 44)),
      new CalendarSlot(1, "Tomorrow", "Cosmos Laundromat", "S01E05", "First Cycle", "20:00", new Color(78, 72, 168)),
      new CalendarSlot(3, "In 3 Days", "Wing It!", "S01E02", "Booster Ignition", "19:00", new Color(138, 78, 146)),
      new CalendarSlot(5, "This Week", "Sintel", "S01E04", "Orbital Silence", "21:00", new Color(140, 56, 86)),
      new CalendarSlot(8, "Next Week", "Charge", "S02E03", "Core Overload", "22:00", new Color(156, 100, 44))
  );

  static final List<IptvItem> SAMPLE_IPTV = List.of(
      new IptvItem("Live HLS Test", "Test Streams", "Unified Streaming live demo channel", "", "https://demo.unified-streaming.com/k8s/live/stable/live.isml/.m3u8"),
      new IptvItem("Blender Open Cinema", "Movies", "Sintel trailer (loop)", "", "https://download.blender.org/durian/trailer/sintel_trailer-480p.mp4")
  );

  static final List<AddonItem> DEFAULT_ADDONS = List.of(
      new AddonItem("core.introdb", "IntroDB Skip Segments", "1.0.0", "Intro, recap & credits timestamps with chapter fallback.", List.of("INTRO_SKIP", "NETWORK"), "Installed", true, true),
      new AddonItem("core.stremio", "Stremio HTTP Protocol", "0.1.0", "Data-only catalog, metadata, stream & subtitle add-on bridge.", List.of("CATALOG", "STREAM", "SUBTITLES"), "Installed", true, true),
      new AddonItem("core.jellyfin", "Jellyfin Gateway", "0.1.0", "Connect your self-hosted Jellyfin libraries and direct streams.", List.of("JELLYFIN", "LIBRARY"), "Installed", true, false),
      new AddonItem("core.kodi", "Kodi JSON-RPC Bridge", "0.1.0", "Read Kodi movie/episode libraries and cast playback.", List.of("KODI", "REMOTE"), "Installed", true, false),
      new AddonItem("core.trakt", "Trakt Sync & Calendar", "0.1.0", "PKCE OAuth scrobbling, watchlist, history and release calendar.", List.of("SYNC", "CALENDAR"), "Installed", true, false),
      new AddonItem("community.cinemeta", "Cinemeta Catalog", "3.0.14", "Official metadata provider for movie and series catalogs.", List.of("CATALOG", "META"), "Stremio Addons", false, false),
      new AddonItem("community.opensubs", "OpenSubtitles v3", "0.24.0", "Multi-language subtitle discovery across movies and TV shows.", List.of("SUBTITLES"), "Community", false, false),
      new AddonItem("community.watchhub", "WatchHub Links", "1.15.0", "Find official streaming availability across supported services.", List.of("STREAM"), "Community", false, false)
  );

  private MediaCatalog() {}
}
