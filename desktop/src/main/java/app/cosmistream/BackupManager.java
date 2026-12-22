package app.cosmistream;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Local portable JSON backup, restore, and rotating auto-backup for CosmiStream Desktop.
 * Sensitive credentials (Trakt / Jellyfin tokens, API keys) are excluded from backups.
 */
final class BackupManager {
  static final String FORMAT = "cosmistream-backup";
  static final int VERSION = 1;
  static final int MAX_AUTO_BACKUPS = 5;

  private static final String[] TOP_FILES = {
      "profiles.txt",
      "playback.properties",
      "library.txt",
      "watched.txt",
      "web_sources.txt",
      "addons.txt"
  };

  private static final DateTimeFormatter FILE_TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm", Locale.ROOT);
  private static final DateTimeFormatter DISPLAY_TS = DateTimeFormatter.ofPattern("MMM d, yyyy HH:mm", Locale.getDefault());

  record Summary(
      String platform,
      String appVersion,
      String createdAt,
      int profilesCount,
      int libraryCount,
      int watchedCount,
      int addonsCount,
      int themesCount
  ) {}

  record AutoBackupEntry(Path file, String label, long sizeBytes, long modifiedMs) {}

  private BackupManager() {}

  static Path backupsDir(Path configDir) {
    return configDir.resolve("backups");
  }

  /** Creates a portable JSON backup of Desktop config/library/profiles/themes (no auth tokens). */
  static String createBackupJson(Path configDir, String activeProfile, String themeId) throws IOException {
    Map<String, Object> root = new LinkedHashMap<>();
    root.put("format", FORMAT);
    root.put("version", VERSION);
    root.put("platform", "desktop");
    root.put("appVersion", AutoUpdateClient.CURRENT_VERSION);
    root.put("createdAt", Instant.now().toString());
    root.put("activeProfile", activeProfile == null ? "" : activeProfile);
    root.put("themeId", themeId == null ? Theme.DEFAULT_ID : themeId);

    List<String> profiles = readNonBlankLines(configDir.resolve("profiles.txt"));
    List<String> library = readNonBlankLines(configDir.resolve("library.txt"));
    List<String> watched = readNonBlankLines(configDir.resolve("watched.txt"));
    List<String> addonUrls = readNonBlankLines(configDir.resolve("addons.txt"));

    root.put("profiles", profiles);
    root.put("library", library);
    root.put("watched", watched);
    root.put("addonUrls", addonUrls);

    Map<String, Object> desktopFiles = new LinkedHashMap<>();
    for (String name : TOP_FILES) {
      Path f = configDir.resolve(name);
      if (Files.isRegularFile(f)) {
        String content = Files.readString(f, StandardCharsets.UTF_8);
        if ("playback.properties".equals(name)) content = stripSensitiveProps(content);
        desktopFiles.put(name, content);
      }
    }
    Path themesDir = configDir.resolve("themes");
    if (Files.isDirectory(themesDir)) {
      try (var stream = Files.list(themesDir)) {
        stream.filter(p -> p.getFileName().toString().endsWith(".properties") && Files.isRegularFile(p))
            .sorted()
            .forEach(p -> {
              try {
                desktopFiles.put("themes/" + p.getFileName(), Files.readString(p, StandardCharsets.UTF_8));
              } catch (IOException ignored) {}
            });
      }
    }
    root.put("desktopFiles", desktopFiles);
    return Json.write(root) + "\n";
  }

  static Path exportToFile(Path configDir, Path dest, String activeProfile, String themeId) throws IOException {
    if (dest.getParent() != null) Files.createDirectories(dest.getParent());
    String payload = createBackupJson(configDir, activeProfile, themeId);
    Files.writeString(dest, payload, StandardCharsets.UTF_8);
    return dest;
  }

  /** Runs a rotating auto-backup into {@code CONFIG_DIR/backups/} if the configured interval has elapsed. */
  static Path runAutoBackupIfDue(Path configDir, Properties prefs, String activeProfile, String themeId) {
    if (!"true".equalsIgnoreCase(prefs.getProperty("backup.auto", "true"))) return null;
    String freq = prefs.getProperty("backup.frequency", "daily").toLowerCase(Locale.ROOT);
    long now = System.currentTimeMillis();
    long last = 0L;
    try { last = Long.parseLong(prefs.getProperty("backup.last_at", "0")); } catch (NumberFormatException ignored) {}
    long intervalMs = switch (freq) {
      case "startup" -> 0L;
      case "weekly" -> 7L * 24 * 60 * 60 * 1000;
      default -> 24L * 60 * 60 * 1000;
    };
    if (intervalMs > 0L && now - last < intervalMs) return null;
    try {
      Path dir = backupsDir(configDir);
      Files.createDirectories(dir);
      String name = "auto-" + LocalDateTime.now().format(FILE_TS) + ".json";
      Path target = dir.resolve(name);
      exportToFile(configDir, target, activeProfile, themeId);
      pruneAutoBackups(dir);
      prefs.setProperty("backup.last_at", String.valueOf(now));
      return target;
    } catch (IOException ex) {
      System.err.println("CosmiStream: auto-backup failed: " + ex.getMessage());
      return null;
    }
  }

  static List<AutoBackupEntry> listAutoBackups(Path configDir) {
    Path dir = backupsDir(configDir);
    if (!Files.isDirectory(dir)) return List.of();
    List<AutoBackupEntry> out = new ArrayList<>();
    try (var stream = Files.list(dir)) {
      stream.filter(p -> p.getFileName().toString().endsWith(".json") && Files.isRegularFile(p))
          .forEach(p -> {
            try {
              long mod = Files.getLastModifiedTime(p).toMillis();
              long sz = Files.size(p);
              String when = LocalDateTime.ofInstant(Instant.ofEpochMilli(mod), ZoneId.systemDefault()).format(DISPLAY_TS);
              String kb = sz >= 1024 ? String.format(Locale.US, "%.1f KB", sz / 1024.0) : (sz + " B");
              out.add(new AutoBackupEntry(p, when + "  (" + kb + ")", sz, mod));
            } catch (IOException ignored) {}
          });
    } catch (IOException ignored) {}
    out.sort(Comparator.comparingLong(AutoBackupEntry::modifiedMs).reversed());
    return out;
  }

  static Summary inspectBackup(Path file) throws IOException {
    Map<String, Object> root = parseBackup(file);
    int profiles = listSize(root.get("profiles"));
    int library = listSize(root.get("library"));
    int watched = listSize(root.get("watched"));
    int addons = listSize(root.get("addonUrls"));
    int themes = 0;
    Map<String, Object> df = Json.obj(root.get("desktopFiles"));
    if (df != null) {
      for (String k : df.keySet()) if (k.startsWith("themes/")) themes++;
    }
    return new Summary(
        nz(Json.str(root, "platform"), "unknown"),
        nz(Json.str(root, "appVersion"), "?"),
        nz(Json.str(root, "createdAt"), ""),
        profiles, library, watched, addons, themes
    );
  }

  /**
   * Restores a Desktop or Android CosmiStream JSON backup into {@code configDir}.
   * Returns the restored theme id (or null if unchanged).
   */
  static String restoreBackup(Path configDir, Path file) throws IOException {
    Map<String, Object> root = parseBackup(file);
    Files.createDirectories(configDir);

    Map<String, Object> desktopFiles = Json.obj(root.get("desktopFiles"));
    if (desktopFiles != null && !desktopFiles.isEmpty()) {
      for (Map.Entry<String, Object> e : desktopFiles.entrySet()) {
        String rel = e.getKey();
        if (!(e.getValue() instanceof String content)) continue;
        if (rel.contains("..") || rel.startsWith("/") || rel.startsWith("\\")) continue;
        if (rel.startsWith("themes/") && rel.endsWith(".properties") && rel.indexOf('/', 7) < 0) {
          Path tDir = configDir.resolve("themes");
          Files.createDirectories(tDir);
          Files.writeString(tDir.resolve(rel.substring(7)), content, StandardCharsets.UTF_8);
        } else if (isAllowedTopFile(rel)) {
          Files.writeString(configDir.resolve(rel), content, StandardCharsets.UTF_8);
        }
      }
    } else {
      // Cross-platform restore (e.g. Android backup restored onto Desktop)
      writeLinesIfPresent(configDir.resolve("profiles.txt"), root.get("profiles"));
      writeLinesIfPresent(configDir.resolve("library.txt"), root.get("library"));
      writeLinesIfPresent(configDir.resolve("watched.txt"), root.get("watched"));
      writeLinesIfPresent(configDir.resolve("addons.txt"), root.get("addonUrls"));
    }

    return Json.str(root, "themeId");
  }

  private static Map<String, Object> parseBackup(Path file) throws IOException {
    String raw = Files.readString(file, StandardCharsets.UTF_8);
    Map<String, Object> root;
    try {
      root = Json.obj(Json.parse(raw, 8 * 1024 * 1024));
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid backup JSON: " + ex.getMessage(), ex);
    }
    if (root == null || !FORMAT.equals(Json.str(root, "format"))) {
      throw new IOException("This file is not a valid CosmiStream backup.");
    }
    return root;
  }

  private static void pruneAutoBackups(Path dir) {
    List<AutoBackupEntry> all = listAutoBackups(dir.getParent());
    int kept = 0;
    for (AutoBackupEntry e : all) {
      if (!e.file().getFileName().toString().startsWith("auto-")) continue;
      kept++;
      if (kept > MAX_AUTO_BACKUPS) {
        try { Files.deleteIfExists(e.file()); } catch (IOException ignored) {}
      }
    }
  }

  private static boolean isAllowedTopFile(String name) {
    for (String f : TOP_FILES) if (f.equals(name)) return true;
    return false;
  }

  private static String stripSensitiveProps(String content) {
    StringBuilder sb = new StringBuilder();
    for (String line : content.split("\\r?\\n")) {
      String lower = line.toLowerCase(Locale.ROOT);
      if (lower.contains("token") || lower.contains("secret") || lower.contains("password") || lower.contains("apikey") || lower.contains("api_key")) {
        continue;
      }
      sb.append(line).append('\n');
    }
    return sb.toString();
  }

  private static List<String> readNonBlankLines(Path file) {
    if (!Files.isRegularFile(file)) return List.of();
    try {
      List<String> out = new ArrayList<>();
      for (String l : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        String s = l.trim();
        if (!s.isEmpty() && !s.startsWith("#")) out.add(s);
      }
      return out;
    } catch (IOException ex) {
      return List.of();
    }
  }

  private static void writeLinesIfPresent(Path dest, Object arrObj) throws IOException {
    List<Object> arr = Json.arr(arrObj);
    if (arr == null || arr.isEmpty()) return;
    List<String> lines = new ArrayList<>();
    for (Object o : arr) if (o instanceof String s && !s.isBlank()) lines.add(s.trim());
    if (!lines.isEmpty()) Files.write(dest, lines, StandardCharsets.UTF_8);
  }

  private static int listSize(Object o) {
    List<Object> arr = Json.arr(o);
    return arr == null ? 0 : arr.size();
  }

  private static String nz(String s, String def) {
    return (s == null || s.isBlank()) ? def : s;
  }
}
