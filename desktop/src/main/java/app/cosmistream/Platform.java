package app.cosmistream;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Which operating system the desktop app runs on (GNU/Linux, Windows, macOS, the BSDs, GNU/Hurd), and the few things
 * that differ between them: finding helper programs (mpv, yt-dlp, ffmpeg, vlc), opening files and links, private
 * temp folders and the torrent library's native file.
 */
final class Platform {
  private Platform() {}

  enum Os { LINUX, WINDOWS, MAC, FREEBSD, OPENBSD, NETBSD, DRAGONFLY, HURD, OTHER }

  static final Os OS = detect(System.getProperty("os.name", ""));

  static Os detect(String osName) {
    String n = osName.toLowerCase(Locale.ROOT);
    if (n.contains("linux")) return Os.LINUX;
    if (n.startsWith("windows")) return Os.WINDOWS;
    if (n.contains("mac") || n.contains("darwin")) return Os.MAC;
    if (n.contains("freebsd")) return Os.FREEBSD;
    if (n.contains("openbsd")) return Os.OPENBSD;
    if (n.contains("netbsd")) return Os.NETBSD;
    if (n.contains("dragonfly")) return Os.DRAGONFLY;
    // OpenJDK on GNU/Hurd reports "GNU" (uname -s); some builds say "Hurd" or "GNU/Hurd".
    if (n.equals("gnu") || n.contains("hurd")) return Os.HURD;
    return Os.OTHER;
  }

  static boolean isWindows() { return OS == Os.WINDOWS; }
  static boolean isMac() { return OS == Os.MAC; }
  static boolean isBsd() { return OS == Os.FREEBSD || OS == Os.OPENBSD || OS == Os.NETBSD || OS == Os.DRAGONFLY; }
  /** X11-style desktops: GNU/Linux, the BSDs and GNU/Hurd (xdg-open, --wid embedding, Unix sockets). */
  static boolean isUnixDesktop() { return OS == Os.LINUX || isBsd() || OS == Os.HURD || OS == Os.OTHER; }

  /**
   * A folder for temporary files that programs outside the app must open by path (a KWin script, a host browser's
   * DevTools pipes). Inside Flatpak, /tmp is private to the sandbox, so it's the app's runtime folder there, which
   * the host sees at the same path; elsewhere the temp folder.
   */
  static java.nio.file.Path hostVisibleTempBase() {
    String id = System.getenv("FLATPAK_ID"), run = System.getenv("XDG_RUNTIME_DIR");
    if (id != null && !id.isBlank() && run != null && !run.isBlank()) {
      java.nio.file.Path p = java.nio.file.Path.of(run, "app", id);
      if (java.nio.file.Files.isDirectory(p) && java.nio.file.Files.isWritable(p)) return p;
    }
    return java.nio.file.Path.of(System.getProperty("java.io.tmpdir"));
  }

  /** Display name for About / issue reports. */
  static String displayName() {
    return switch (OS) {
      case LINUX -> "GNU/Linux";
      case WINDOWS -> "Windows";
      case MAC -> "macOS";
      case FREEBSD -> "FreeBSD";
      case OPENBSD -> "OpenBSD";
      case NETBSD -> "NetBSD";
      case DRAGONFLY -> "DragonFly BSD";
      case HURD -> "GNU/Hurd";
      case OTHER -> System.getProperty("os.name", "Unknown");
    };
  }

  /** "x86_64", "arm64", "arm", "x86" or the raw os.arch. */
  static String arch() {
    String a = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
    return switch (a) {
      case "amd64", "x86_64", "x64" -> "x86_64";
      case "aarch64", "arm64" -> "arm64";
      case "x86", "i386", "i486", "i586", "i686" -> "x86";
      default -> a.startsWith("arm") ? "arm" : a;
    };
  }

  // ---------- Helper programs ----------

  /**
   * Folders searched after PATH. Apps started from a macOS Dock / Finder get a minimal PATH without Homebrew;
   * the BSDs and Hurd install ports and packages under /usr/local or /usr/pkg.
   */
  private static List<Path> extraDirs() {
    List<Path> dirs = new ArrayList<>();
    String bundled = System.getProperty("cosmistream.bin");
    if (bundled != null && !bundled.isBlank()) dirs.add(Paths.get(bundled));
    Path appBin = appDir() == null ? null : appDir().resolve("bin");
    if (appBin != null) dirs.add(appBin);
    String home = System.getProperty("user.home", "");
    switch (OS) {
      case MAC -> {
        dirs.add(Paths.get("/opt/homebrew/bin"));
        dirs.add(Paths.get("/usr/local/bin"));
        dirs.add(Paths.get("/opt/local/bin"));
        dirs.add(Paths.get("/Applications/mpv.app/Contents/MacOS"));
        dirs.add(Paths.get("/Applications/VLC.app/Contents/MacOS"));
      }
      case WINDOWS -> {
        String local = System.getenv("LOCALAPPDATA");
        if (local != null) {
          dirs.add(Paths.get(local, "CosmiStream", "bin"));
          dirs.add(Paths.get(local, "Microsoft", "WinGet", "Links"));
          dirs.add(Paths.get(local, "Programs", "mpv"));
        }
        dirs.add(Paths.get(home, "scoop", "shims"));
        String pf = System.getenv("ProgramFiles");
        if (pf != null) {
          dirs.add(Paths.get(pf, "mpv"));
          dirs.add(Paths.get(pf, "VideoLAN", "VLC"));
        }
        dirs.add(Paths.get("C:\\ProgramData\\chocolatey\\bin"));
      }
      default -> {
        dirs.add(Paths.get("/usr/local/bin"));
        dirs.add(Paths.get("/usr/pkg/bin"));
        dirs.add(Paths.get(home, ".local", "bin"));
      }
    }
    return dirs;
  }

  /** The installed app folder (holds bundled helpers in bin/ on Windows and macOS), from -Dcosmistream.home. */
  static Path appDir() {
    String h = System.getProperty("cosmistream.home");
    return h == null || h.isBlank() ? null : Paths.get(h);
  }

  /** Full path of {@code name} (PATH, then the folders above; ".exe" added on Windows), or null. */
  static String which(String name) {
    if (name == null || name.isBlank()) return null;
    if (name.contains("/") || name.contains("\\")) {
      Path p = Paths.get(name);
      return Files.isRegularFile(p) && (isWindows() || Files.isExecutable(p)) ? p.toString() : null;
    }
    Set<Path> dirs = new LinkedHashSet<>();
    String path = System.getenv("PATH");
    if (path != null) {
      for (String d : path.split(File.pathSeparator)) {
        if (d.isBlank()) continue;
        try {
          dirs.add(Paths.get(d.replace("\"", "")));
        } catch (java.nio.file.InvalidPathException ignored) {
          // odd PATH entry
        }
      }
    }
    dirs.addAll(extraDirs());
    String[] exts = isWindows() ? new String[]{".exe", ".com", ".bat", ".cmd", ""} : new String[]{""};
    for (Path d : dirs) {
      for (String ext : exts) {
        try {
          Path p = d.resolve(name + ext);
          if (Files.isRegularFile(p) && (isWindows() || Files.isExecutable(p))) return p.toString();
        } catch (java.nio.file.InvalidPathException ignored) {
        }
      }
    }
    return null;
  }

  /** {@link #which} or the bare name (so a missing program still gives the usual "not found" error). */
  static String exe(String name) {
    String w = which(name);
    return w != null ? w : name;
  }

  /** How to install mpv here, for "mpv not found" messages. */
  static String mpvInstallHint() {
    return switch (OS) {
      case WINDOWS -> "Install mpv with \"winget install mpv\" (or scoop / Chocolatey), or put mpv.exe in "
          + "%LOCALAPPDATA%\\CosmiStream\\bin";
      case MAC -> "Install mpv with Homebrew (\"brew install mpv\") or MacPorts (\"sudo port install mpv\")";
      case FREEBSD, DRAGONFLY -> "Install mpv with \"pkg install mpv\"";
      case OPENBSD -> "Install mpv with \"pkg_add mpv\"";
      case NETBSD -> "Install mpv with \"pkgin install mpv\"";
      case HURD -> "Install mpv with \"sudo apt install mpv\"";
      default -> "Install one with your package manager (e.g. \"sudo apt install mpv\", \"sudo dnf install mpv\",\n"
          + "\"sudo pacman -S mpv\", or install \"vlc\")";
    };
  }

  /** A Windows tool by its full path: a bare name is looked for in the current folder before System32. */
  static String system32(String exe) {
    String root = System.getenv("SystemRoot");
    if (root == null || root.isBlank()) root = System.getenv("windir");
    if (root == null || root.isBlank()) root = "C:\\Windows";
    return root + "\\System32\\" + exe;
  }

  // ---------- Opening files and links ----------

  /** Opens a URL, file or folder in the default app; false when nothing could open it. */
  static boolean open(String target) {
    if (target == null || target.isBlank()) return false;
    boolean url = target.matches("^[a-zA-Z][a-zA-Z0-9+.-]*:.*") && !(isWindows() && target.matches("^[a-zA-Z]:\\\\.*"));
    List<List<String>> cmds = new ArrayList<>();
    if (System.getenv("FLATPAK_ID") != null) cmds.add(List.of("xdg-open", target)); // portal-aware inside Flatpak
    switch (OS) {
      case WINDOWS -> cmds.add(List.of(system32("rundll32.exe"), "url.dll,FileProtocolHandler", target));
      case MAC -> cmds.add(List.of("open", target));
      default -> {
        cmds.add(List.of("xdg-open", target));
        cmds.add(List.of("gio", "open", target));
      }
    }
    for (List<String> c : cmds) {
      if (!isWindows() && !isMac() && which(c.get(0)) == null) continue;
      try {
        new ProcessBuilder(c).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        return true;
      } catch (IOException ignored) {
      }
    }
    try {
      if (Desktop.isDesktopSupported()) {
        Desktop d = Desktop.getDesktop();
        if (url && d.isSupported(Desktop.Action.BROWSE)) { d.browse(URI.create(target)); return true; }
        if (!url && d.isSupported(Desktop.Action.OPEN)) { d.open(new File(target)); return true; }
      }
    } catch (Exception ignored) {
    }
    return false;
  }

  // ---------- Files ----------

  /** Where settings live: $XDG_CONFIG_HOME or ~/.config; %APPDATA% on Windows; ~/Library/Application Support on macOS. */
  static Path configBase() {
    String home = System.getProperty("user.home");
    if (isWindows()) {
      String a = System.getenv("APPDATA");
      return a != null && !a.isBlank() ? Paths.get(a) : Paths.get(home, "AppData", "Roaming");
    }
    if (isMac()) return Paths.get(home, "Library", "Application Support");
    String xdg = System.getenv("XDG_CONFIG_HOME");
    return xdg != null && !xdg.isBlank() ? Paths.get(xdg) : Paths.get(home, ".config");
  }

  /** Where caches live: $XDG_CACHE_HOME or ~/.cache; %LOCALAPPDATA% on Windows; ~/Library/Caches on macOS. */
  static Path cacheBase() {
    String home = System.getProperty("user.home");
    if (isWindows()) {
      String a = System.getenv("LOCALAPPDATA");
      return a != null && !a.isBlank() ? Paths.get(a) : Paths.get(home, "AppData", "Local");
    }
    if (isMac()) return Paths.get(home, "Library", "Caches");
    String xdg = System.getenv("XDG_CACHE_HOME");
    return xdg != null && !xdg.isBlank() ? Paths.get(xdg) : Paths.get(home, ".cache");
  }

  /** A new temp folder only this user can read (0700 where POSIX permissions exist). */
  static Path privateTempDir(Path base, String prefix) throws IOException {
    try {
      var perms = java.nio.file.attribute.PosixFilePermissions.asFileAttribute(
          java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
      return Files.createTempDirectory(base, prefix, perms);
    } catch (UnsupportedOperationException e) {
      // Windows: the user's %TEMP% is already private to them.
      return Files.createTempDirectory(base, prefix);
    }
  }

  /** "libtorrent4j.so" / "libtorrent4j.dll" / "libtorrent4j.dylib" (libtorrent4j's own naming on every OS). */
  static String nativeLibName(String base) {
    return switch (OS) {
      case WINDOWS -> "lib" + base + ".dll";
      case MAC -> "lib" + base + ".dylib";
      default -> "lib" + base + ".so";
    };
  }
}
