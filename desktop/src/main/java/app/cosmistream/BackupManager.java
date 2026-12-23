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

    // Portable CloudStream repositories & installed plugin metadata
    List<Object> csRepos = new ArrayList<>();
    for (CloudStreamRepos.Repo r : CloudStreamRepos.loadRepos(configDir)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("url", r.url());
      m.put("name", r.name());
      m.put("description", r.description());
      m.put("pluginLists", new ArrayList<Object>(r.pluginLists()));
      m.put("enabled", r.enabled());
      csRepos.add(m);
    }
    if (!csRepos.isEmpty()) root.put("cloudStreamRepos", csRepos);

    List<Object> csPlugins = new ArrayList<>();
    for (CloudStreamRepos.Plugin p : CloudStreamRepos.loadInstalled(configDir)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("internalName", p.internalName());
      m.put("name", p.name());
      m.put("description", p.description());
      m.put("version", p.version());
      m.put("url", p.url());
      m.put("iconUrl", p.iconUrl());
      m.put("language", p.language());
      m.put("tvTypes", new ArrayList<Object>(p.tvTypes()));
      m.put("status", p.status());
      m.put("repoName", p.repoName());
      csPlugins.add(m);
    }
    if (!csPlugins.isEmpty()) root.put("cloudStreamPlugins", csPlugins);

    // Portable Kodi add-ons & repositories (embed ZIP bytes when <= 4 MB so repos & plugins restore offline)
    List<Object> kodiList = new ArrayList<>();
    for (KodiZipAddons.KodiZipAddon kz : KodiZipAddons.loadInstalled(configDir)) {
      Map<String, Object> m = new LinkedHashMap<>();
      m.put("id", kz.id());
      m.put("name", kz.name());
      m.put("version", kz.version());
      m.put("provider", kz.provider());
      m.put("description", kz.description());
      m.put("provides", new ArrayList<Object>(kz.provides()));
      m.put("repoInfoUrl", kz.repoInfoUrl());
      m.put("repoDatadirUrl", kz.repoDatadirUrl());
      m.put("enabled", kz.enabled());
      if (kz.zipPath() != null && !kz.zipPath().isBlank()) {
        Path zp = Path.of(kz.zipPath());
        if (Files.isRegularFile(zp)) {
          try {
            long sz = Files.size(zp);
            if (sz > 0 && sz <= 4L * 1024 * 1024) {
              m.put("zipBase64", java.util.Base64.getEncoder().encodeToString(Files.readAllBytes(zp)));
            }
          } catch (IOException ignored) {}
        }
      }
      kodiList.add(m);
    }
    if (!kodiList.isEmpty()) root.put("kodiAddons", kodiList);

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
    int addons = listSize(root.get("addonUrls")) + listSize(root.get("cloudStreamRepos")) + listSize(root.get("kodiAddons"));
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

    // Restore CloudStream repositories (portable across Desktop & Android)
    List<Object> csReposRaw = Json.arr(root.get("cloudStreamRepos"));
    if (csReposRaw != null && !csReposRaw.isEmpty()) {
      List<CloudStreamRepos.Repo> merged = new ArrayList<>(CloudStreamRepos.loadRepos(configDir));
      for (Object o : csReposRaw) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String u = Json.str(m, "url");
        if (u == null || u.isBlank()) continue;
        List<String> lists = new ArrayList<>();
        List<Object> pl = Json.arr(m.get("pluginLists"));
        if (pl != null) for (Object x : pl) if (x instanceof String s && !s.isBlank()) lists.add(s);
        CloudStreamRepos.Repo r = new CloudStreamRepos.Repo(
            u.trim(), nz(Json.str(m, "name"), u.trim()), nz(Json.str(m, "description"), ""),
            1, lists, !Boolean.FALSE.equals(m.get("enabled")));
        merged.removeIf(cur -> cur.url().equalsIgnoreCase(r.url()));
        merged.add(r);
      }
      CloudStreamRepos.saveRepos(configDir, merged);
    }

    // Restore Kodi add-ons & repositories (including embedded ZIP payloads when present)
    List<Object> kodiRaw = Json.arr(root.get("kodiAddons"));
    if (kodiRaw != null && !kodiRaw.isEmpty()) {
      List<KodiZipAddons.KodiZipAddon> merged = new ArrayList<>(KodiZipAddons.loadInstalled(configDir));
      for (Object o : kodiRaw) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String id = Json.str(m, "id");
        if (!KodiZipAddons.isValidAddonId(id)) continue;
        String b64 = Json.str(m, "zipBase64");
        if (b64 != null && !b64.isBlank()) {
          try {
            byte[] zipBytes = java.util.Base64.getDecoder().decode(b64.trim());
            if (zipBytes.length >= 4 && zipBytes.length <= 4 * 1024 * 1024) {
              Path tmp = Files.createTempFile("cosmi-kodi-restore-", ".zip");
              try {
                Files.write(tmp, zipBytes);
                KodiZipAddons.KodiZipAddon imported = KodiZipAddons.importZip(configDir, tmp);
                merged.removeIf(cur -> cur.id().equalsIgnoreCase(imported.id()));
                merged.add(new KodiZipAddons.KodiZipAddon(
                    imported.id(), imported.name(), imported.version(), imported.provider(),
                    imported.description(), imported.provides(), imported.repoInfoUrl(),
                    imported.repoDatadirUrl(), imported.zipPath(), !Boolean.FALSE.equals(m.get("enabled"))));
              } finally {
                Files.deleteIfExists(tmp);
              }
            }
          } catch (Exception ignored) {}
        } else if (merged.stream().noneMatch(cur -> cur.id().equalsIgnoreCase(id))) {
          List<String> provs = new ArrayList<>();
          List<Object> pa = Json.arr(m.get("provides"));
          if (pa != null) for (Object x : pa) if (x instanceof String s && !s.isBlank()) provs.add(s);
          merged.add(new KodiZipAddons.KodiZipAddon(
              id, nz(Json.str(m, "name"), id), nz(Json.str(m, "version"), ""),
              nz(Json.str(m, "provider"), ""), nz(Json.str(m, "description"), ""),
              provs, nz(Json.str(m, "repoInfoUrl"), ""), nz(Json.str(m, "repoDatadirUrl"), ""),
              "", !Boolean.FALSE.equals(m.get("enabled"))));
        }
      }
      KodiZipAddons.saveInstalled(configDir, merged);
    }

    return Json.str(root, "themeId");
  }

  private static Map<String, Object> parseBackup(Path file) throws IOException {
    String raw = Files.readString(file, StandardCharsets.UTF_8);
    Map<String, Object> root;
    try {
      root = Json.obj(Json.parse(raw, 32 * 1024 * 1024));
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
      int eq = line.indexOf('=');
      String key = (eq > 0 ? line.substring(0, eq) : line).trim().toLowerCase(Locale.ROOT);
      if (key.contains("token") || key.contains("secret") || key.contains("password")
          || key.equals("wt.pass") || key.equals("wt_pass") || key.endsWith(".pass") || key.endsWith("_pass")
          || key.contains("apikey") || key.contains("api_key")) {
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
