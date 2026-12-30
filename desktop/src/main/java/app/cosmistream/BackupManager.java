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
import java.util.Set;

/**
 * Local portable JSON backup, restore, and rotating auto-backup for CosmiStream Desktop.
 * Sensitive credentials (Trakt / Jellyfin tokens, API keys) are excluded from backups; IPTV / EPG addresses, which can
 * carry passwords, only go into password-encrypted ones. Installed add-ons
 * (Stremio URLs, CloudStream plugins, Kodi ZIPs) are included; add-on URLs can carry configuration keys
 * (debrid tokens), so backup files are written owner-only (0600).
 *
 * <p>On restore, nothing that runs commands or loads scripts is taken from the file (external player
 * commands, VapourSynth scripts, folder paths; this device keeps its own), and the caller chooses which add-ons to
 * reinstall.
 */
final class BackupManager {
  static final String FORMAT = "cosmistream-backup";
  static final int VERSION = 1;
  static final int MAX_AUTO_BACKUPS = 5;
  static final String PREF_PASSWORD = "backup.password";

  private static final String[] TOP_FILES = {
      "profiles.txt",
      "playback.properties",
      "library.txt",
      "watched.txt",
      "web_sources.txt",
      "addons.txt",
      "local_media.json",         // Local files history & resume points
      "livetv_favourites.tsv",    // Live TV favourites
      "livetv_custom.txt"         // Live TV "Add stream URL" entries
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

  enum AddonKind { CLOUDSTREAM_REPO, CLOUDSTREAM_PLUGIN, KODI_ZIP, KODI_METADATA }

  /**
   * One add-on found in a backup, shown to the user before restore. {@code key} identifies it in the selection
   * passed to {@link #restoreBackup}. {@code restorable} is false when it can't be restored
   * safely (e.g. a non-HTTPS download URL).
   */
  record AddonItem(AddonKind kind, String key, String name, String repo, String host, boolean restorable) {}

  private BackupManager() {}

  static Path backupsDir(Path configDir) {
    return configDir.resolve("backups");
  }

  /** Creates a portable JSON backup of Desktop config/library/profiles/themes (no auth tokens). */
  static String createBackupJson(Path configDir, String activeProfile, String themeId) throws IOException {
    return createBackupJson(configDir, activeProfile, themeId, false);
  }

  /** {@code encrypted}: the result goes under a password, so it may hold addresses that carry passwords. */
  private static String createBackupJson(Path configDir, String activeProfile, String themeId, boolean encrypted)
      throws IOException {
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
        String content = SecretStore.readString(f);
        if ("playback.properties".equals(name)) content = stripSensitiveProps(SecretStore.openSettingsText(content), encrypted);
        desktopFiles.put(name, content);
      }
    }
    // Per-profile Library / watch history (library-<profile>.txt, watched-<profile>.txt).
    try (var stream = Files.list(configDir)) {
      for (Path f : stream.sorted().toList()) {
        String n = f.getFileName().toString();
        if (PROFILE_DATA.matcher(n).matches() && Files.isRegularFile(f)) {
          desktopFiles.put(n, Files.readString(f, StandardCharsets.UTF_8));
        }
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
    // Profile photos (avatars/<name>-<hash>.png), base64 so the backup stays one JSON file.
    Path avatarsDir = configDir.resolve("avatars");
    if (Files.isDirectory(avatarsDir)) {
      Map<String, Object> avatars = new LinkedHashMap<>();
      try (var stream = Files.list(avatarsDir)) {
        for (Path p : stream.sorted().toList()) {
          String n = p.getFileName().toString();
          if (!AVATAR_NAME.matcher(n).matches() || !Files.isRegularFile(p) || Files.size(p) > MAX_AVATAR_BYTES) continue;
          avatars.put(n, java.util.Base64.getEncoder().encodeToString(Files.readAllBytes(p)));
        }
      }
      if (!avatars.isEmpty()) root.put("avatars", avatars);
    }
    return Json.write(root) + "\n";
  }

  /** {@code password} null or empty = not encrypted. */
  static Path exportToFile(Path configDir, Path dest, String activeProfile, String themeId, String password) throws IOException {
    if (dest.getParent() != null) Files.createDirectories(dest.getParent());
    boolean encrypted = password != null && !password.isEmpty();
    String payload = createBackupJson(configDir, activeProfile, themeId, encrypted);
    if (encrypted) payload = BackupCrypto.encrypt(payload, password);
    SecureFiles.writeString(dest, payload); // contains add-on URLs (may embed debrid / API keys): 0600
    return dest;
  }

  /** Runs a rotating auto-backup into {@code CONFIG_DIR/backups/} if the configured interval has elapsed. */
  static Path runAutoBackupIfDue(Path configDir, Properties prefs, String activeProfile, String themeId) {
    if (!"true".equalsIgnoreCase(prefs.getProperty("backup.auto", "true"))) return null;
    // The backup password is unreadable while locked: this would write an unencrypted, incomplete snapshot.
    if (SecretStore.state() == SecretStore.State.LOCKED) return null;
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
      SecureFiles.ownerOnlyDir(dir);
      String name = "auto-" + LocalDateTime.now().format(FILE_TS) + ".json";
      Path target = dir.resolve(name);
      exportToFile(configDir, target, activeProfile, themeId, prefs.getProperty(PREF_PASSWORD, ""));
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
              String kb = sz >= 1024 ? I18n.num(sz / 1024.0, 1) + " KB" : (sz + " B");
              out.add(new AutoBackupEntry(p, when + "  (" + kb + ")", sz, mod));
            } catch (IOException ignored) {}
          });
    } catch (IOException ignored) {}
    out.sort(Comparator.comparingLong(AutoBackupEntry::modifiedMs).reversed());
    return out;
  }

  static Summary inspectBackup(Map<String, Object> root) throws IOException {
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
  /** Lists the add-ons in a backup (CloudStream repos & plugins, Kodi add-ons) for the restore consent dialog. */
  static List<AddonItem> listAddons(Map<String, Object> root) throws IOException {
    List<AddonItem> out = new ArrayList<>();
    List<Object> repos = Json.arr(root.get("cloudStreamRepos"));
    if (repos != null) for (Object o : repos) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String u = nz(Json.str(m, "url"), "").trim();
      if (u.isEmpty()) continue;
      boolean ok = isHttps(u);
      List<Object> pl = Json.arr(m.get("pluginLists"));
      if (pl != null) for (Object x : pl) if (x instanceof String ls && !isHttps(ls)) ok = false;
      out.add(new AddonItem(AddonKind.CLOUDSTREAM_REPO, "csrepo:" + u.toLowerCase(Locale.ROOT),
          nz(Json.str(m, "name"), u), u, hostOf(u), ok));
    }
    List<Object> plugins = Json.arr(root.get("cloudStreamPlugins"));
    if (plugins != null) for (Object o : plugins) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String internal = nz(Json.str(m, "internalName"), "").trim();
      if (internal.isEmpty()) continue;
      String u = nz(Json.str(m, "url"), "").trim();
      out.add(new AddonItem(AddonKind.CLOUDSTREAM_PLUGIN, "csplugin:" + internal.toLowerCase(Locale.ROOT),
          nz(Json.str(m, "name"), internal), nz(Json.str(m, "repoName"), ""), hostOf(u), isHttps(u)));
    }
    List<Object> kodi = Json.arr(root.get("kodiAddons"));
    if (kodi != null) for (Object o : kodi) {
      Map<String, Object> m = Json.obj(o);
      if (m == null) continue;
      String id = Json.str(m, "id");
      if (!KodiZipAddons.isValidAddonId(id)) continue;
      String b64 = Json.str(m, "zipBase64");
      boolean embedded = b64 != null && !b64.isBlank();
      String repoUrl = nz(Json.str(m, "repoInfoUrl"), nz(Json.str(m, "repoDatadirUrl"), ""));
      boolean ok = repoUrl.isEmpty() || isHttps(repoUrl);
      out.add(new AddonItem(embedded ? AddonKind.KODI_ZIP : AddonKind.KODI_METADATA,
          "kodi:" + id.toLowerCase(Locale.ROOT), nz(Json.str(m, "name"), id),
          nz(Json.str(m, "provider"), ""), embedded ? "embedded ZIP in backup" : hostOf(repoUrl), ok));
    }
    return out;
  }

  /** Restores everything, including all add-ons (only for callers that already obtained consent). */
  /**
   * Restores a backup; only add-ons whose {@link AddonItem#key()} is in {@code selectedAddons} are restored.
   * Selected CloudStream plugins are recorded as installed-but-not-downloaded; the caller re-downloads them
   * (HTTPS only) via {@link CloudStreamRepos#downloadPlugin}.
   */
  static String restoreBackup(Path configDir, Map<String, Object> root, Set<String> selectedAddons) throws IOException {
    SecureFiles.ownerOnlyDir(configDir);
    Set<String> selected = selectedAddons == null ? Set.of() : selectedAddons;

    restoreAvatars(configDir, root);
    Map<String, Object> desktopFiles = Json.obj(root.get("desktopFiles"));
    if (desktopFiles != null && !desktopFiles.isEmpty()) {
      for (Map.Entry<String, Object> e : desktopFiles.entrySet()) {
        String rel = e.getKey();
        if (!(e.getValue() instanceof String content)) continue;
        if (rel.contains("..") || rel.startsWith("/") || rel.startsWith("\\")) continue;
        if (rel.startsWith("themes/") && rel.endsWith(".properties") && rel.indexOf('/', 7) < 0
            && rel.substring(7).matches("[A-Za-z0-9._-]+")) {
          Path tDir = configDir.resolve("themes");
          Files.createDirectories(tDir);
          SecureFiles.writeString(tDir.resolve(rel.substring(7)), content);
        } else if (isAllowedTopFile(rel)) {
          if ("playback.properties".equals(rel)) content = sanitizeRestoredProps(stripSensitiveProps(content, true));
          if ("playback.properties".equals(rel)) content = keepOwnSettings(configDir.resolve(rel), content);
          SecretStore.writeConfig(configDir.resolve(rel), content);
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
      List<CloudStreamRepos.Repo> restored = new ArrayList<>();
      for (Object o : csReposRaw) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String u = Json.str(m, "url");
        if (u == null || u.isBlank() || !isHttps(u.trim())) continue;
        if (!selected.contains("csrepo:" + u.trim().toLowerCase(Locale.ROOT))) continue;
        List<String> lists = new ArrayList<>();
        List<Object> pl = Json.arr(m.get("pluginLists"));
        if (pl != null) for (Object x : pl) if (x instanceof String s && !s.isBlank() && isHttps(s.trim())) lists.add(s.trim());
        if (lists.isEmpty()) continue;
        CloudStreamRepos.Repo r = new CloudStreamRepos.Repo(
            u.trim(), nz(Json.str(m, "name"), u.trim()), nz(Json.str(m, "description"), ""),
            1, lists, !Boolean.FALSE.equals(m.get("enabled")));
        restored.add(r);
      }
      // Merged in one step, so a repository added meanwhile isn't overwritten.
      CloudStreamRepos.update(configDir, merged -> {
        for (CloudStreamRepos.Repo r : restored) {
          merged.removeIf(cur -> cur.url().equalsIgnoreCase(r.url()));
          merged.add(r);
        }
        return merged;
      });
    }

    // Restore the selected CloudStream plugins as "to download": the caller fetches the .cs3 over HTTPS.
    List<Object> csPluginsRaw = Json.arr(root.get("cloudStreamPlugins"));
    if (csPluginsRaw != null && !csPluginsRaw.isEmpty()) {
      List<CloudStreamRepos.Plugin> installed = new ArrayList<>(CloudStreamRepos.loadInstalled(configDir));
      boolean changed = false;
      for (Object o : csPluginsRaw) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String internal = nz(Json.str(m, "internalName"), "").trim();
        String u = nz(Json.str(m, "url"), "").trim();
        if (internal.isEmpty() || !isHttps(u)) continue;
        if (!selected.contains("csplugin:" + internal.toLowerCase(Locale.ROOT))) continue;
        if (installed.stream().anyMatch(p -> p.internalName().equalsIgnoreCase(internal) && p.isInstalled())) continue;
        installed.removeIf(p -> p.internalName().equalsIgnoreCase(internal));
        List<String> tv = new ArrayList<>();
        List<Object> ta = Json.arr(m.get("tvTypes"));
        if (ta != null) for (Object x : ta) if (x instanceof String t && !t.isBlank()) tv.add(t);
        Long ver = Json.num(m, "version");
        Long st = Json.num(m, "status");
        installed.add(new CloudStreamRepos.Plugin(internal, nz(Json.str(m, "name"), internal),
            nz(Json.str(m, "description"), ""), ver == null ? 1 : ver.intValue(), 1, u,
            nz(Json.str(m, "iconUrl"), ""), nz(Json.str(m, "language"), ""), List.of(), tv,
            st == null ? 1 : st.intValue(), nz(Json.str(m, "repoName"), ""), ""));
        changed = true;
      }
      if (changed) CloudStreamRepos.saveInstalled(configDir, installed);
    }

    // Restore Kodi add-ons & repositories (including embedded ZIP payloads when present)
    List<Object> kodiRaw = Json.arr(root.get("kodiAddons"));
    if (kodiRaw != null && !kodiRaw.isEmpty()) {
      // Collected first and merged in one step, so an install running meanwhile isn't overwritten.
      List<KodiZipAddons.KodiZipAddon> restored = new ArrayList<>(), listedOnly = new ArrayList<>();
      for (Object o : kodiRaw) {
        Map<String, Object> m = Json.obj(o);
        if (m == null) continue;
        String id = Json.str(m, "id");
        if (!KodiZipAddons.isValidAddonId(id)) continue;
        if (!selected.contains("kodi:" + id.toLowerCase(Locale.ROOT))) continue;
        String repoUrl = nz(Json.str(m, "repoInfoUrl"), nz(Json.str(m, "repoDatadirUrl"), ""));
        if (!repoUrl.isEmpty() && !isHttps(repoUrl)) continue;
        String b64 = Json.str(m, "zipBase64");
        if (b64 != null && !b64.isBlank()) {
          try {
            byte[] zipBytes = java.util.Base64.getDecoder().decode(b64.trim());
            if (zipBytes.length >= 4 && zipBytes.length <= 4 * 1024 * 1024) {
              Path tmp = Files.createTempFile("cosmi-kodi-restore-", ".zip");
              try {
                Files.write(tmp, zipBytes);
                KodiZipAddons.KodiZipAddon imported = KodiZipAddons.importZip(configDir, tmp);
                restored.add(new KodiZipAddons.KodiZipAddon(
                    imported.id(), imported.name(), imported.version(), imported.provider(),
                    imported.description(), imported.provides(), imported.repoInfoUrl(),
                    imported.repoDatadirUrl(), imported.zipPath(), !Boolean.FALSE.equals(m.get("enabled"))));
              } finally {
                Files.deleteIfExists(tmp);
              }
            }
          } catch (Exception ignored) {}
        } else {
          List<String> provs = new ArrayList<>();
          List<Object> pa = Json.arr(m.get("provides"));
          if (pa != null) for (Object x : pa) if (x instanceof String s && !s.isBlank()) provs.add(s);
          listedOnly.add(new KodiZipAddons.KodiZipAddon(
              id, nz(Json.str(m, "name"), id), nz(Json.str(m, "version"), ""),
              nz(Json.str(m, "provider"), ""), nz(Json.str(m, "description"), ""),
              provs, nz(Json.str(m, "repoInfoUrl"), ""), nz(Json.str(m, "repoDatadirUrl"), ""),
              "", !Boolean.FALSE.equals(m.get("enabled"))));
        }
      }
      KodiZipAddons.update(configDir, all -> {
        for (KodiZipAddons.KodiZipAddon r : restored) {
          all.removeIf(cur -> cur.id().equalsIgnoreCase(r.id()));
          all.add(r);
        }
        for (KodiZipAddons.KodiZipAddon l : listedOnly) {
          if (all.stream().noneMatch(cur -> cur.id().equalsIgnoreCase(l.id()))) all.add(l);
        }
        return all;
      });
    }

    return Json.str(root, "themeId");
  }

  /** Asked for when {@link #read} meets an encrypted backup. */
  static final class PasswordNeededException extends IOException {
    PasswordNeededException() { super("This backup is encrypted"); }
  }

  /** Reads a backup file, encrypted ones with {@code password} (null = none given: {@link PasswordNeededException}). */
  static Map<String, Object> read(Path file, String password) throws IOException {
    if (Files.size(file) > 64L * 1024 * 1024) throw new IOException("This file is not a valid CosmiStream backup.");
    String raw = Files.readString(file, StandardCharsets.UTF_8);
    try {
      Map<String, Object> root = Json.obj(Json.parse(raw, 64 * 1024 * 1024));
      if (root != null && BackupCrypto.FORMAT.equals(Json.str(root, "format"))) {
        if (password == null || password.isEmpty()) throw new PasswordNeededException();
        root = Json.obj(Json.parse(BackupCrypto.decrypt(root, password), 48 * 1024 * 1024));
      }
      if (root == null || !FORMAT.equals(Json.str(root, "format"))) {
        throw new IOException("This file is not a valid CosmiStream backup.");
      }
      return root;
    } catch (Json.ParseException ex) {
      throw new IOException("Invalid backup JSON: " + ex.getMessage(), ex);
    }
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

  /** Avatar files as CosmiStream writes them: sanitized lowercase name, '-', hex hash, ".png". */
  private static final java.util.regex.Pattern AVATAR_NAME = java.util.regex.Pattern.compile("[a-z0-9._-]{1,40}-[0-9a-f]{1,8}\\.png");
  private static final long MAX_AVATAR_BYTES = 2L * 1024 * 1024;

  /** Writes the backup's avatars: only well-formed names, real PNGs (signature checked) and at most 2 MB each. */
  private static void restoreAvatars(Path configDir, Map<String, Object> root) throws IOException {
    Map<String, Object> avatars = Json.obj(root.get("avatars"));
    if (avatars == null || avatars.isEmpty()) return;
    Path dir = configDir.resolve("avatars");
    for (Map.Entry<String, Object> e : avatars.entrySet()) {
      String n = e.getKey();
      if (!AVATAR_NAME.matcher(n).matches() || n.startsWith(".") || !(e.getValue() instanceof String b64)) continue;
      byte[] png;
      try {
        png = java.util.Base64.getDecoder().decode(b64);
      } catch (IllegalArgumentException ex) {
        continue;
      }
      boolean isPng = png.length > 8 && (png[0] & 0xff) == 0x89 && png[1] == 'P' && png[2] == 'N' && png[3] == 'G';
      if (!isPng || png.length > MAX_AVATAR_BYTES) continue;
      Files.createDirectories(dir);
      Files.write(dir.resolve(n), png);
    }
  }

  private static final java.util.regex.Pattern PROFILE_DATA =
      java.util.regex.Pattern.compile("(library|watched)-[A-Za-z0-9_-]{1,40}-[0-9a-f]{8}\\.txt");

  private static boolean isAllowedTopFile(String name) {
    for (String f : TOP_FILES) if (f.equals(name)) return true;
    return PROFILE_DATA.matcher(name).matches();
  }

  /** This device's own settings that a backup doesn't carry: TV app server, commands, folders, passwords and keys. */
  private static String keepOwnSettings(Path current, String restored) throws IOException {
    Properties out = new Properties();
    out.load(new java.io.StringReader(restored));
    if (Files.isRegularFile(current)) {
      Properties own = new Properties();
      try (var in = Files.newInputStream(current)) {
        own.load(in);
      }
      for (String k : own.stringPropertyNames()) {
        if (k.startsWith("tvserver.") || isDangerousRestoreKey(k)
            || SecretStore.isSecretSetting(k) && out.getProperty(k) == null) {
          out.setProperty(k, own.getProperty(k));
        }
      }
      // A "Custom command" player was dropped from the backup along with its command: keep this device's choice.
      String player = own.getProperty("player.external");
      if (player != null && !SAFE_EXTERNAL_PLAYERS.contains(player) && out.getProperty("player.external") == null) {
        out.setProperty("player.external", player);
        if ("external".equals(own.getProperty("player.engine")) && out.getProperty("player.engine") == null) {
          out.setProperty("player.engine", "external");
        }
      }
    }
    // Stored as bytes: non-Latin text is escaped, which is how the settings file is read back.
    java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream();
    out.store(o, "CosmiStream settings (restored)");
    return o.toString(StandardCharsets.ISO_8859_1);
  }

  /** Option values that are fine to restore: everything else under these keys is dropped. */
  private static final Set<String> SAFE_EXTERNAL_PLAYERS = Set.of("mpv", "UMedia", "VLC", "Celluloid", "Haruna");

  /**
   * Drops playback settings that would run a command or load a script / file chosen by whoever made the backup:
   * external player command lines, VapourSynth scripts, custom mpv/VLC options and config paths, folder paths,
   * native library paths. {@code player.engine=external} without a safe built-in external player falls back to
   * the default engine.
   */
  static String sanitizeRestoredProps(String content) {
    Properties in = new Properties();
    try {
      in.load(new java.io.StringReader(content));
    } catch (IOException | IllegalArgumentException ex) {
      return "";
    }
    Properties out = new Properties();
    for (String key : in.stringPropertyNames()) {
      if (isDangerousRestoreKey(key)) continue;
      out.setProperty(key, in.getProperty(key));
    }
    String ext = out.getProperty("player.external");
    if (ext != null && !SAFE_EXTERNAL_PLAYERS.contains(ext)) {
      // "Custom command" (or unknown): its command line is never restored, so fall back to the default engine.
      out.remove("player.external");
      if ("external".equalsIgnoreCase(out.getProperty("player.engine", ""))) out.remove("player.engine");
    }
    String eng = out.getProperty("player.engine");
    if (eng != null && !eng.equals("mpv") && !eng.equals("vlc") && !eng.equals("external")) out.remove("player.engine");
    java.io.StringWriter w = new java.io.StringWriter();
    try {
      out.store(w, "CosmiStream settings (restored)");
    } catch (IOException ex) {
      return "";
    }
    return w.toString();
  }

  static boolean isDangerousRestoreKey(String rawKey) {
    String k = rawKey.trim().toLowerCase(Locale.ROOT);
    return k.startsWith("tvserver.") || k.endsWith("cmd") || k.contains("command") || k.contains("script") || k.contains("vapoursynth")
        || k.endsWith(".conf") || k.contains("config") || k.contains("args") || k.contains("options")
        || k.endsWith("path") || k.endsWith("dir") || k.endsWith("folder") || k.contains("exec")
        || k.contains("binary") || k.startsWith("mpv.") || k.startsWith("vlc.") || k.startsWith("libtorrent4j")
        || k.equals("player.shaders") || k.contains("glsl") || k.contains("hook");
  }

  private static boolean isHttps(String url) {
    if (url == null) return false;
    try {
      java.net.URI u = new java.net.URI(url.trim());
      return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isBlank();
    } catch (java.net.URISyntaxException ex) {
      return false;
    }
  }

  private static String hostOf(String url) {
    if (url == null || url.isBlank()) return "";
    try {
      String h = new java.net.URI(url.trim()).getHost();
      return h == null ? "" : h;
    } catch (java.net.URISyntaxException ex) {
      return "";
    }
  }

  private static String stripSensitiveProps(String content, boolean keepAddresses) {
    StringBuilder sb = new StringBuilder();
    for (String line : content.split("\\r?\\n")) {
      int eq = line.indexOf('=');
      String key = (eq > 0 ? line.substring(0, eq) : line).trim().toLowerCase(Locale.ROOT);
      if (key.startsWith("tvserver.") || key.contains("token") || key.contains("secret") || key.contains("password")
          || key.equals("wt.pass") || key.equals("wt_pass") || key.endsWith(".pass") || key.endsWith("_pass")
          || key.contains("apikey") || key.contains("api_key")
          || !keepAddresses && SecretStore.isSecretSetting(key)) {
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
      for (String l : SecretStore.readLines(file)) {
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
    if (!lines.isEmpty()) SecretStore.writeConfig(dest, String.join("\n", lines) + "\n");
  }

  private static int listSize(Object o) {
    List<Object> arr = Json.arr(o);
    return arr == null ? 0 : arr.size();
  }

  private static String nz(String s, String def) {
    return (s == null || s.isBlank()) ? def : s;
  }
}
