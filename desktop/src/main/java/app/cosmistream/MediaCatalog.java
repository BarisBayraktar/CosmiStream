package app.cosmistream;

import java.awt.Color;
import java.util.List;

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

  record CalendarSlot(String dayLabel, String showTitle, String episodeCode, String episodeTitle, String airTime) {}

  record IptvItem(String name, String group, String nowPlaying, String nextPlaying, String streamUrl) {}

  record AddonItem(String id, String name, String version, String description, List<String> caps, boolean enabled) {}

  static final List<MediaCard> CATALOG = List.of(
      new MediaCard(
          "tt1727587", "Sintel", "Series", 2026, "8.9", "4K · DV", "Fantasy", "42m",
          "A lone wanderer crosses frozen realms searching for the dragon she once rescued, uncovering a cosmic mystery behind every gate.",
          "S01E02", "S01E03", "The Obsidian Gate", 0.64,
          new Color(88, 36, 56), new Color(18, 22, 42),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4"
      ),
      new MediaCard(
          "tt2285752", "Tears of Steel", "Movie", 2025, "8.4", "4K · HDR10", "Sci-Fi", "1h 54m",
          "In a neon-drenched Amsterdam under siege by synthetic machines, a group of scientists race to rewrite a crucial memory.",
          null, null, null, 0.38,
          new Color(26, 62, 92), new Color(13, 18, 34),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/TearsOfSteel.mp4"
      ),
      new MediaCard(
          "tt4821368", "Cosmos Laundromat", "Series", 2026, "8.7", "4K · HDR10+", "Sci-Fi", "38m",
          "On a windswept island at the edge of reality, a strange traveler offers a chance to live any life across infinite worlds.",
          "S01E04", "S01E05", "First Cycle", 0.82,
          new Color(45, 42, 102), new Color(16, 20, 40),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
      ),
      new MediaCard(
          "tt9054692", "Spring", "Movie", 2024, "8.6", "4K · HDR10", "Animation", "1h 28m",
          "A shepherdess and her loyal hound confront ancient spirits above the mist to awaken the turning of the seasons.",
          null, null, null, 0.0,
          new Color(32, 78, 72), new Color(15, 24, 34),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
      ),
      new MediaCard(
          "tt2184991", "Charge", "Series", 2026, "8.5", "4K · DV", "Action", "48m",
          "Inside a forgotten orbital power plant, an intruder must outsmart autonomous guardians before the core collapses.",
          "S02E01", "S02E02", "High Voltage", 0.21,
          new Color(98, 62, 26), new Color(19, 21, 36),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
      ),
      new MediaCard(
          "tt0807840", "Elephants Dream", "Movie", 2023, "8.1", "1080p", "Sci-Fi", "1h 42m",
          "Two explorers navigate the impossible gears and surreal corridors of an endless living machine.",
          null, null, null, 0.0,
          new Color(54, 48, 86), new Color(14, 17, 32),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
      ),
      new MediaCard(
          "tt1254207", "Big Buck Bunny", "Movie", 2024, "8.0", "4K · SDR", "Animation", "1h 12m",
          "A peaceful woodland morning turns into an inventive chain of slapstick contraptions across the forest canopy.",
          null, null, null, 0.0,
          new Color(38, 84, 52), new Color(14, 24, 28),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
      ),
      new MediaCard(
          "tt3091421", "Wing It!", "Series", 2025, "8.3", "4K · HDR10", "Comedy", "30m",
          "An ambitious inventor and a chaotic feline co-pilot attempt to launch a handmade rocket from a suburban backyard.",
          "S01E01", "S01E02", "Booster Ignition", 0.0,
          new Color(88, 52, 92), new Color(18, 19, 36),
          "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4"
      )
  );

  static final List<CalendarSlot> CALENDAR = List.of(
      new CalendarSlot("Today", "Sintel", "S01E03", "The Obsidian Gate", "21:00"),
      new CalendarSlot("Today", "Charge", "S02E02", "High Voltage", "22:30"),
      new CalendarSlot("Tomorrow", "Cosmos Laundromat", "S01E05", "First Cycle", "20:00"),
      new CalendarSlot("This Week", "Wing It!", "S01E02", "Booster Ignition", "Fri 19:00")
  );

  static final List<IptvItem> SAMPLE_IPTV = List.of(
      new IptvItem("NASA TV UHD", "Science & Space", "ISS Live Earth Views (4K)", "Deep Space Network Documentary", "https://ntv1.akamaized.net/hls/live/2014075/NASA-NTV1-HLS/master.m3u8"),
      new IptvItem("Blender Open Cinema", "Movies", "Sintel · Director's Cut", "Tears of Steel (4K Remaster)", "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4"),
      new IptvItem("World News 24", "News", "Global Evening Briefing", "Tech & Science Weekly", "")
  );

  static final List<AddonItem> DEFAULT_ADDONS = List.of(
      new AddonItem("core.introdb", "IntroDB Skip Segments", "1.0.0", "Nuvio-style Intro, Recap & Credits timestamps with chapter fallback.", List.of("INTRO_SKIP", "NETWORK"), true),
      new AddonItem("core.stremio", "Stremio HTTP Protocol", "0.1.0", "Data-only catalog, metadata, stream & subtitle add-on bridge.", List.of("CATALOG", "STREAM", "SUBTITLES"), true),
      new AddonItem("core.jellyfin", "Jellyfin Gateway", "0.1.0", "Connect your self-hosted Jellyfin libraries and direct streams.", List.of("JELLYFIN", "LIBRARY"), false),
      new AddonItem("core.kodi", "Kodi JSON-RPC Bridge", "0.1.0", "Read Kodi movie/episode libraries and cast playback.", List.of("KODI", "REMOTE"), false),
      new AddonItem("core.trakt", "Trakt Sync & Calendar", "0.1.0", "PKCE OAuth scrobbling, watchlist, history and release calendar.", List.of("SYNC", "CALENDAR"), false)
  );

  private MediaCatalog() {}
}
