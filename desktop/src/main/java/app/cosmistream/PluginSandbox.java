package app.cosmistream;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Runs untrusted third-party plugin code (CloudStream {@code .cs3} plugins through the worker JVM, Kodi
 * Python add-ons through {@code python3}) in a separate, sandboxed process with network access but no
 * access to the user's home directory, CosmiStream's config (tokens, debrid keys), or D-Bus.
 *
 * <ul>
 *   <li><b>Flatpak</b> ({@code flatpak-subsandbox}): {@code flatpak-spawn --sandbox}. The sub-sandbox gets no
 *       session bus (so no {@code org.freedesktop.Flatpak} / {@code flatpak-spawn --host}), no display, and no
 *       filesystem besides {@code /app}, the runtime and the paths exposed with
 *       {@code --sandbox-expose-path[-ro]}. Network is inherited from the app.</li>
 *   <li><b>Elsewhere</b> ({@code bwrap}): bubblewrap with every namespace unshared except the network, host
 *       {@code /usr} (and the JRE) read-only, a handful of {@code /etc} files needed for TLS/DNS, a private
 *       {@code /tmp} and fake {@code $HOME}, and only the explicitly listed plugin paths.</li>
 *   <li><b>macOS</b> ({@code sandbox-exec}): a deny-by-default profile ({@link #macProfile}). The process reads the
 *       system, the JRE and the listed plugin paths, writes only its own folders, and reaches the internet, but no
 *       keychain, no other app and nothing else under {@code /Users}.</li>
 *   <li><b>Windows</b> ({@code appcontainer}): an AppContainer per add-on, made by {@code cosmi-sandbox.exe}
 *       (packaging/windows). The internet and Windows itself, plus the listed folders; no other user files, and no
 *       connections from other programs (so an add-on's own local proxy can't be played from).</li>
 *   <li><b>No sandbox available</b> ({@code none}): still a separate process with a cleared environment, and the
 *       user is told once that plugins are not isolated (install bubblewrap).</li>
 * </ul>
 *
 * <p>Debugging: {@code COSMISTREAM_PLUGIN_SANDBOX=off} runs plugin processes without the sandbox wrapper
 * (still out of process, cleared environment); {@code COSMISTREAM_PLUGIN_SANDBOX=inprocess} additionally loads
 * CloudStream plugins inside the app JVM like older versions did. Never use either for normal use.
 */
final class PluginSandbox {
  enum Mode {
    FLATPAK("flatpak-subsandbox"), BWRAP("bwrap"), MACOS("sandbox-exec"), APPCONTAINER("appcontainer"), NONE("none"), OFF("off");

    final String id;

    Mode(String id) { this.id = id; }
  }

  /** What a sandboxed command may see. Paths are bound at the same location inside the sandbox. */
  static final class Spec {
    final Set<Path> readOnly = new LinkedHashSet<>();
    final Set<Path> writable = new LinkedHashSet<>();
    final Map<String, String> env = new LinkedHashMap<>();
    /** Private home directory (writable); also the working directory unless {@link #workDir} is set. */
    Path home;
    Path workDir;

    Spec ro(Path p) {
      if (p != null) readOnly.add(p.toAbsolutePath().normalize());
      return this;
    }

    Spec rw(Path p) {
      if (p != null) writable.add(p.toAbsolutePath().normalize());
      return this;
    }

    Spec env(String k, String v) {
      if (k != null && v != null) env.put(k, v);
      return this;
    }
  }

  private static final Object LOCK = new Object();
  private static volatile Mode mode;
  private static volatile String detail = "";
  private static volatile Consumer<String> notifier = m -> {};
  private static volatile Path configDir;
  private static volatile boolean noticeShown;
  private static final String NOTICE_FLAG = "plugin-sandbox-notice-shown";

  private PluginSandbox() {}

  /** Called once by the app: where the "not sandboxed" notice flag lives and how to show it. */
  static void configure(Path config, Consumer<String> userNotifier) {
    configDir = config;
    if (userNotifier != null) notifier = userNotifier;
  }

  /** {@code COSMISTREAM_PLUGIN_SANDBOX=inprocess}: legacy in-process CloudStream (debugging only). */
  static boolean cloudStreamInProcess() {
    return "inprocess".equalsIgnoreCase(envSetting());
  }

  private static String envSetting() {
    String p = System.getProperty("cosmistream.pluginSandbox");
    if (p != null && !p.isBlank()) return p.trim();
    String e = System.getenv("COSMISTREAM_PLUGIN_SANDBOX");
    return e == null ? "" : e.trim();
  }

  /** The sandbox used for plugin processes (detected once; the bubblewrap / portal probe is cached). */
  static Mode mode() {
    Mode m = mode;
    if (m != null) return m;
    synchronized (LOCK) {
      if (mode != null) return mode;
      String setting = envSetting().toLowerCase(Locale.ROOT);
      if (setting.equals("off") || setting.equals("0") || setting.equals("false") || setting.equals("inprocess")) {
        detail = "disabled with COSMISTREAM_PLUGIN_SANDBOX=" + setting;
        mode = Mode.OFF;
      } else if (insideFlatpak()) {
        String why = probeFlatpak();
        if (why == null) {
          mode = Mode.FLATPAK;
          detail = "";
        } else {
          mode = Mode.NONE;
          detail = why;
        }
      } else if (Platform.isWindows()) {
        String why = probeWindows();
        mode = why == null ? Mode.APPCONTAINER : Mode.NONE;
        detail = why == null ? "" : why;
      } else if (Platform.isMac()) {
        String why = probeMac();
        mode = why == null ? Mode.MACOS : Mode.NONE;
        detail = why == null ? "" : why;
      } else {
        String bwrap = findBwrap();
        String why = bwrap == null ? "bubblewrap (bwrap) is not installed" : probeBwrap(bwrap);
        if (why == null) {
          mode = Mode.BWRAP;
          detail = "";
        } else {
          mode = Mode.NONE;
          detail = why;
        }
      }
      System.err.println("[plugin-sandbox] mode=" + mode.id + (detail.isBlank() ? "" : " (" + detail + ")"));
      // Isolated again: forget the warning, so it shows if the sandbox breaks later (even for the same reason).
      if (mode != Mode.NONE && mode != Mode.OFF && configDir != null) {
        try {
          Files.deleteIfExists(configDir.resolve(NOTICE_FLAG));
        } catch (IOException ignored) {}
      }
      return mode;
    }
  }

  /** Short machine-readable status: {@code flatpak-subsandbox}, {@code bwrap}, {@code sandbox-exec}, {@code appcontainer}, {@code none} or {@code off}. */
  static String status() {
    return mode().id;
  }

  /** One line for Settings. */
  static String describe() {
    return switch (mode()) {
      case FLATPAK -> "Add-ons and CloudStream plugins run in a Flatpak sub-sandbox: network only, no access to "
          + "your files, CosmiStream's tokens or D-Bus.";
      case BWRAP -> "Add-ons and CloudStream plugins run in a bubblewrap sandbox: network only, no access to "
          + "your home folder or CosmiStream's tokens.";
      case MACOS -> "Add-ons and CloudStream plugins run in a macOS sandbox: network only, no access to your files, "
          + "the keychain or CosmiStream's tokens.";
      case APPCONTAINER -> "Add-ons and CloudStream plugins run in a Windows AppContainer: internet only, no access to "
          + "your files or CosmiStream's tokens.";
      case NONE -> "Not sandboxed: add-ons and plugins run with your user's permissions (" + detail
          + "). " + advice();
      case OFF -> "Sandbox disabled (" + detail + "). Add-ons and plugins run with your user's permissions.";
    };
  }

  /** What to do about {@link Mode#NONE}, for the reason the probe found. */
  static String advice() {
    if (Platform.isWindows() || Platform.isMac()) return "Only install add-ons and plugins you trust.";
    if (insideFlatpak()) {
      return "The Flatpak sub-sandbox should always work: update Flatpak and xdg-desktop-portal, then restart "
          + "CosmiStream.";
    }
    if (findBwrap() == null) return "Install bubblewrap (bwrap) to isolate them.";
    return "bubblewrap is installed but can't create a sandbox; unprivileged user namespaces may be turned off "
        + "(e.g. by AppArmor or a sysctl).";
  }

  /** True when plugin processes are actually isolated. */
  static boolean isolated() {
    Mode m = mode();
    return m == Mode.FLATPAK || m == Mode.BWRAP || m == Mode.MACOS || m == Mode.APPCONTAINER;
  }

  /**
   * Warns when an add-on or plugin starts without the sandbox. Shown once per reason (remembered in the config dir),
   * and again once the sandbox has worked in between (see {@link #mode}).
   */
  static void noticeIfUnsandboxed() {
    if (mode() != Mode.NONE || noticeShown) return;
    noticeShown = true;
    Path dir = configDir;
    try {
      if (dir != null) {
        Path flag = dir.resolve(NOTICE_FLAG);
        if (Files.isRegularFile(flag, LinkOption.NOFOLLOW_LINKS) && Files.readString(flag).strip().equals(detail.strip())) {
          return;
        }
        Files.createDirectories(dir);
        Files.writeString(flag, detail + "\n");
      }
    } catch (IOException ignored) {}
    notifier.accept("Kodi add-ons and CloudStream plugins are running without the plugin sandbox, so they have "
        + "your user's access to your files.\n\nReason: " + detail + "\n\n" + advice());
  }

  // ---------- Command construction ----------

  /**
   * Builds a ready-to-start {@link ProcessBuilder} that runs {@code command} under the current sandbox
   * mode with only {@code spec}'s environment and paths. {@code command[0]} must be an absolute path that
   * exists inside the sandbox (host {@code /usr}, the JRE, or {@code /app} in Flatpak).
   */
  static ProcessBuilder builder(Spec spec, List<String> command) throws IOException {
    Mode m = mode();
    prepare(spec);
    List<String> full = wrap(m, spec, command);
    ProcessBuilder pb = new ProcessBuilder(full);
    Map<String, String> env = pb.environment();
    if (m == Mode.FLATPAK) {
      // flatpak-spawn itself needs the app's bus address; the child gets --clear-env + --env=… only.
      Map<String, String> keep = new LinkedHashMap<>();
      for (String k : List.of("DBUS_SESSION_BUS_ADDRESS", "XDG_RUNTIME_DIR", "FLATPAK_ID", "PATH", "HOME")) {
        String v = System.getenv(k);
        if (v != null) keep.put(k, v);
      }
      env.clear();
      env.putAll(keep);
    } else {
      env.clear();
      env.putAll(childEnv(spec));
    }
    Path wd = spec.workDir != null ? spec.workDir : spec.home;
    if (wd != null && m != Mode.FLATPAK) pb.directory(wd.toFile());
    return pb;
  }

  private static void prepare(Spec spec) throws IOException {
    if (spec.home != null) {
      ownDirectory(spec.home);
      if (Platform.isWindows() || Platform.isMac()) ownDirectory(tempDir(spec.home));
    }
    for (Path p : spec.writable) ownDirectory(p);
    // Read-only paths that don't exist can't be bound (and there is nothing to read anyway).
    spec.readOnly.removeIf(p -> !Files.exists(p));
  }

  /**
   * Creates a folder plugin code may write. It could have swapped its empty folder for a link (or a Windows
   * junction) to somewhere private, which the next sandbox would then open: the link is removed, not followed.
   */
  static void ownDirectory(Path p) throws IOException {
    if (Files.exists(p, LinkOption.NOFOLLOW_LINKS)) {
      var a = Files.readAttributes(p, java.nio.file.attribute.BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
      if (a.isSymbolicLink() || a.isDirectory() && a.isOther()) Files.delete(p);
    }
    Files.createDirectories(p);
  }

  private static Map<String, String> childEnv(Spec spec) {
    Map<String, String> env = new LinkedHashMap<>();
    if (Platform.isWindows()) {
      // Windows programs need these to start and to open sockets. Without LOCALAPPDATA Windows starts nothing in an
      // AppContainer (error 203); it hands the program the container's own folder instead.
      for (String k : List.of("SystemRoot", "SystemDrive", "windir", "ComSpec", "PATHEXT", "NUMBER_OF_PROCESSORS",
          "PROCESSOR_ARCHITECTURE", "LOCALAPPDATA")) {
        String v = System.getenv(k);
        if (v != null) env.put(k, v);
      }
      String root = System.getenv("SystemRoot");
      if (root != null) env.put("PATH", root + "\\System32;" + root);
      if (spec.home != null) {
        env.put("USERPROFILE", spec.home.toString());
        env.put("TEMP", tempDir(spec.home).toString());
        env.put("TMP", tempDir(spec.home).toString());
      }
      env.putAll(spec.env);
      return env;
    }
    env.put("PATH", "/usr/local/bin:/usr/bin:/bin" + (insideFlatpak() ? ":/app/bin" : "") + guixPath());
    env.put("LANG", "C.UTF-8");
    env.put("LC_ALL", "C.UTF-8");
    if (spec.home != null) env.put("HOME", spec.home.toString());
    env.put("TMPDIR", tempDir(spec.home).toString());
    env.putAll(spec.env);
    return env;
  }

  /**
   * The temp folder of a plugin process with this home. bubblewrap and Flatpak give it a private {@code /tmp}; Windows
   * and macOS have no such thing, so there it is a folder in the private home ({@link #prepare} creates it).
   */
  static Path tempDir(Path home) {
    return home != null && (Platform.isWindows() || Platform.isMac()) ? home.resolve("tmp") : Path.of("/tmp");
  }

  /** The full command line for {@code mode} (visible for tests). */
  static List<String> wrap(Mode m, Spec spec, List<String> command) {
    List<String> out = new ArrayList<>();
    switch (m) {
      case FLATPAK -> {
        out.add("flatpak-spawn");
        out.add("--sandbox");
        out.add("--watch-bus");
        out.add("--clear-env");
        Path wd = spec.workDir != null ? spec.workDir : spec.home;
        // Always a directory the sub-sandbox has: otherwise it inherits the app's current directory (see probeFlatpak).
        out.add("--directory=" + (wd != null ? wd : "/"));
        if (spec.home != null) out.add("--sandbox-expose-path=" + spec.home);
        for (Path p : spec.writable) out.add("--sandbox-expose-path=" + p);
        for (Path p : spec.readOnly) {
          if (!spec.writable.contains(p)) out.add("--sandbox-expose-path-ro=" + p);
        }
        for (Map.Entry<String, String> e : childEnv(spec).entrySet()) out.add("--env=" + e.getKey() + "=" + e.getValue());
        out.add("--");
      }
      case BWRAP -> {
        out.add(findBwrap());
        out.addAll(bwrapBaseArgs());
        Path java = Path.of(System.getProperty("java.home", "/usr")).toAbsolutePath().normalize();
        if (!java.startsWith("/usr")) {
          out.add("--ro-bind");
          out.add(java.toString());
          out.add(java.toString());
        }
        if (spec.home != null) {
          out.add("--bind");
          out.add(spec.home.toString());
          out.add(spec.home.toString());
        }
        for (Path p : spec.readOnly) {
          if (spec.writable.contains(p)) continue;
          out.add("--ro-bind");
          out.add(p.toString());
          out.add(p.toString());
        }
        for (Path p : spec.writable) {
          out.add("--bind");
          out.add(p.toString());
          out.add(p.toString());
        }
        Path wd = spec.workDir != null ? spec.workDir : spec.home;
        if (wd != null) {
          out.add("--chdir");
          out.add(wd.toString());
        }
        out.add("--");
      }
      case MACOS -> out.addAll(List.of(SANDBOX_EXEC, "-p", macProfile(spec, command.get(0))));
      case APPCONTAINER -> {
        out.add(String.valueOf(windowsLauncher()));
        out.add("--name");
        out.add(containerName(spec));
        // The bundled Java, or the Python installation: a per-user one isn't readable for a container by itself.
        List<Path> read = new ArrayList<>(List.of(Path.of(System.getProperty("java.home")).toAbsolutePath()));
        Path exe = Path.of(command.get(0));
        if (exe.isAbsolute() && !exe.startsWith(read.get(0)) && !exe.startsWith(windowsDir())) read.add(exe.getParent());
        read.addAll(spec.readOnly);
        for (Path p : read) {
          if (spec.writable.contains(p)) continue;
          out.add("--ro");
          out.add(p.toString());
        }
        Set<Path> write = new LinkedHashSet<>(spec.writable);
        if (spec.home != null) write.add(spec.home.toAbsolutePath().normalize());
        for (Path p : write) {
          out.add("--rw");
          out.add(p.toString());
        }
        Path wd = spec.workDir != null ? spec.workDir : spec.home;
        if (wd != null) {
          out.add("--cwd");
          out.add(wd.toString());
        }
        out.add("--");
      }
      case NONE, OFF -> {}
    }
    out.addAll(command);
    return out;
  }

  /** The AppContainer launcher shipped in the app's bin folder (never looked up on PATH), or null. */
  private static Path windowsLauncher() {
    Path app = Platform.appDir();
    Path exe = app == null ? null : app.resolve("bin").resolve("cosmi-sandbox.exe");
    return exe != null && Files.isRegularFile(exe) ? exe : null;
  }

  private static Path windowsDir() {
    String root = System.getenv("SystemRoot");
    return Path.of(root == null || root.isBlank() ? "C:\\Windows" : root);
  }

  /**
   * One container per private home, so per Kodi add-on: folder access is granted to the container and stays on disk,
   * and one add-on must not reach another's data through a shared one.
   */
  static String containerName(Spec spec) {
    try {
      byte[] d = java.security.MessageDigest.getInstance("SHA-256")
          .digest(String.valueOf(spec.home).getBytes(java.nio.charset.StandardCharsets.UTF_8));
      // "2": containers made before may still hold access to other add-ons' folders and the class cache.
      return "CosmiStream.Plugin2." + java.util.HexFormat.of().formatHex(d, 0, 12);
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static final String SANDBOX_EXEC = "/usr/bin/sandbox-exec";

  /**
   * The macOS sandbox profile (SBPL): everything is denied except what is listed. Apart from file names (programs look
   * up their parent folders), nothing under {@code /Users} is visible besides {@code spec}'s paths and the program's own
   * runtime. Unix sockets are left out on purpose (ssh-agent, Docker), except the system's DNS resolver.
   */
  static String macProfile(Spec spec, String program) {
    Set<Path> read = new LinkedHashSet<>(), write = new LinkedHashSet<>();
    for (String s : List.of("/System", "/usr", "/bin", "/sbin", "/Library/Apple", "/Library/Developer/CommandLineTools",
        "/Library/Frameworks", "/Library/Java", "/Applications/Xcode.app", "/opt/homebrew", "/opt/local",
        "/private/etc", "/private/var/db/timezone", "/private/var/db/dyld", "/private/var/select", "/dev")) {
      read.add(Path.of(s));
    }
    addReal(read, Path.of(System.getProperty("java.home", "/usr")));
    // A program outside the system folders (python3 from pyenv, say): its installation is <prefix>/bin/python3.
    Path exe = Path.of(program);
    if (exe.isAbsolute()) {
      try {
        exe = exe.toRealPath();
      } catch (IOException ignored) {}
      Path bin = exe.getParent();
      if (bin != null && bin.endsWith("bin") && bin.getParent() != null && bin.getParent().getNameCount() >= 3) {
        read.add(bin.getParent());
      } else {
        read.add(exe);
      }
    }
    for (Path p : spec.readOnly) addReal(read, p);
    for (Path p : spec.writable) addWritable(write, p);
    if (spec.home != null) addWritable(write, spec.home);
    StringBuilder b = new StringBuilder("(version 1)\n(deny default)\n"
        + "(allow process-fork)\n(allow process-exec)\n(allow signal (target self))\n(allow process-info* (target self))\n"
        + "(allow sysctl-read)\n(allow file-read-metadata)\n(allow file-read* (literal \"/\"))\n"
        + "(allow file-write-data file-ioctl (literal \"/dev/null\") (literal \"/dev/zero\") (literal \"/dev/dtracehelper\"))\n"
        + "(allow system-socket)\n(allow network-outbound (remote ip))\n"
        + "(allow network-outbound (literal \"/private/var/run/mDNSResponder\"))\n"
        + "(allow network-bind (local ip))\n(allow network-inbound (local ip))\n"
        + "(allow ipc-posix-shm-read* (ipc-posix-name \"apple.shm.notification_center\"))\n"
        + "(allow mach-lookup");
    for (String n : List.of("com.apple.system.opendirectoryd.libinfo", "com.apple.system.notification_center",
        "com.apple.system.logger", "com.apple.logd", "com.apple.trustd", "com.apple.trustd.agent",
        "com.apple.dnssd.service", "com.apple.SystemConfiguration.configd",
        "com.apple.SystemConfiguration.DNSConfiguration", "com.apple.networkd")) {
      b.append(" (global-name ").append(sbpl(n)).append(')');
    }
    b.append(")\n(allow file-read*");
    for (Path p : read) b.append(" (subpath ").append(sbpl(p.toString())).append(')');
    b.append(")\n");
    if (!write.isEmpty()) {
      b.append("(allow file-read* file-write*");
      for (Path p : write) b.append(" (subpath ").append(sbpl(p.toString())).append(')');
      b.append(")\n");
    }
    return b.toString();
  }

  /** The sandbox compares resolved paths ({@code /tmp} is {@code /private/tmp}). */
  private static void addReal(Set<Path> to, Path p) {
    try {
      to.add(p.toRealPath());
    } catch (IOException e) {
      to.add(p.toAbsolutePath().normalize());
    }
  }

  /**
   * Like {@link #addReal}, but without following the folder itself: a link left there by the plugin (even after
   * {@link #prepare}) must not make its target writable.
   */
  private static void addWritable(Set<Path> to, Path p) {
    Path abs = p.toAbsolutePath().normalize();
    Path parent = abs.getParent();
    if (parent != null) {
      try {
        abs = parent.toRealPath().resolve(abs.getFileName());
      } catch (IOException ignored) {}
    }
    to.add(abs);
  }

  /** A quoted profile string. */
  private static String sbpl(String s) {
    return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
  }

  /** GNU Guix: programs live in the read-only /gnu/store, reached through profile symlinks. */
  static boolean isGuix() {
    return Files.isDirectory(Path.of("/gnu/store"));
  }

  /** Guix profile bin folders for the sandboxed PATH (empty elsewhere). */
  private static String guixPath() {
    if (!isGuix()) return "";
    StringBuilder sb = new StringBuilder();
    for (Path p : guixProfiles()) sb.append(':').append(p.resolve("bin"));
    return sb.toString();
  }

  /** The user's and the system's Guix profiles: symlinks into /gnu/store. */
  private static List<Path> guixProfiles() {
    List<Path> out = new ArrayList<>();
    String home = System.getProperty("user.home", "");
    for (Path p : List.of(Path.of(home, ".guix-profile"), Path.of(home, ".guix-home", "profile"),
        Path.of("/run/current-system/profile"))) {
      if (Files.exists(p)) out.add(p);
    }
    return out;
  }

  private static List<String> bwrapBaseArgs() {
    List<String> a = new ArrayList<>(List.of(
        "--unshare-all", "--share-net", "--die-with-parent", "--new-session", "--cap-drop", "ALL",
        "--ro-bind-try", "/usr", "/usr"));
    if (isGuix()) {
      // The whole store is world-readable and immutable (no user data): bind it read-only, plus the profile links
      // and /run/current-system, so add-ons find python3, certificates and libraries the Guix way.
      a.addAll(List.of("--ro-bind", "/gnu/store", "/gnu/store",
          "--ro-bind-try", "/run/current-system", "/run/current-system"));
      for (Path p : guixProfiles()) {
        if (p.startsWith("/run/")) continue;
        a.add("--ro-bind-try");
        a.add(p.toString());
        a.add(p.toString());
      }
    }
    // /bin, /lib … are symlinks into /usr on merged-/usr systems, real directories elsewhere.
    for (String d : List.of("/bin", "/sbin", "/lib", "/lib64", "/lib32", "/libx32")) {
      Path p = Path.of(d);
      try {
        if (Files.isSymbolicLink(p)) {
          a.add("--symlink");
          a.add(Files.readSymbolicLink(p).toString());
          a.add(d);
        } else if (Files.isDirectory(p)) {
          a.add("--ro-bind");
          a.add(d);
          a.add(d);
        }
      } catch (IOException ignored) {}
    }
    // Only what TLS, DNS and the dynamic linker need from /etc (no passwd, no machine-id, no user config).
    List<String> etc = new ArrayList<>(List.of(
        "/etc/ssl", "/etc/ca-certificates", "/etc/pki", "/etc/crypto-policies", "/etc/resolv.conf", "/etc/hosts",
        "/etc/host.conf", "/etc/gai.conf", "/etc/nsswitch.conf", "/etc/localtime", "/etc/ld.so.cache",
        "/etc/ld.so.conf", "/etc/ld.so.conf.d", "/etc/alternatives", "/etc/mime.types"));
    try (var list = Files.list(Path.of("/etc"))) {
      list.map(p -> p.getFileName().toString())
          .filter(n -> n.startsWith("java") || n.startsWith("python") || n.equals("fonts"))
          .sorted()
          .forEach(n -> etc.add("/etc/" + n));
    } catch (IOException ignored) {}
    for (String e : etc) {
      a.add("--ro-bind-try");
      a.add(e);
      a.add(e);
    }
    // systemd-resolved stub (resolv.conf → 127.0.0.53 also works without it; nss-resolve uses the socket).
    a.addAll(List.of("--ro-bind-try", "/run/systemd/resolve", "/run/systemd/resolve"));
    a.addAll(List.of("--proc", "/proc", "--dev", "/dev", "--tmpfs", "/tmp"));
    return a;
  }

  // ---------- Detection ----------

  static boolean insideFlatpak() {
    String id = System.getenv("FLATPAK_ID");
    return (id != null && !id.isBlank()) || Files.exists(Path.of("/.flatpak-info"));
  }

  private static String findBwrap() {
    for (String c : List.of("/usr/bin/bwrap", "/usr/local/bin/bwrap", "/bin/bwrap")) {
      if (Files.isExecutable(Path.of(c))) return c;
    }
    return Platform.which("bwrap"); // Guix, Nix and other non-FHS systems: from the user's profile
  }

  /** A "true" program that exists inside the sandbox (FHS path, else the store copy on Guix). */
  private static String trueBinary() {
    if (Files.isExecutable(Path.of("/usr/bin/true"))) return "/usr/bin/true";
    if (Files.isExecutable(Path.of("/bin/true"))) return "/bin/true";
    String t = Platform.which("true");
    if (t != null) {
      try {
        return Path.of(t).toRealPath().toString();
      } catch (IOException ignored) {
      }
    }
    return "/bin/true";
  }

  /** Null when bubblewrap works (unprivileged user namespaces may be disabled, e.g. by AppArmor). */
  private static String probeBwrap(String bwrap) {
    List<String> cmd = new ArrayList<>();
    cmd.add(bwrap);
    cmd.addAll(bwrapBaseArgs());
    cmd.add("--");
    cmd.add(trueBinary());
    return runProbe(cmd, "bubblewrap");
  }

  /** Null when {@code flatpak-spawn --sandbox} with path exposure works (needs portal version 3+). */
  private static String probeFlatpak() {
    Path dir = configDir;
    try {
      Path probe = (dir != null ? dir : Path.of(System.getProperty("java.io.tmpdir"))).resolve("plugin-sandbox-probe");
      Files.createDirectories(probe);
      // --directory=/: without it the sub-sandbox starts in the app's current directory, which it doesn't see when
      // CosmiStream was launched from a folder outside the exposed paths (bwrap: Can't chdir), and plugins ran
      // unsandboxed. Not the probe folder: without a config dir (--cloudstream-test) that is in the app's private
      // /tmp, which the sub-sandbox doesn't have either.
      return runProbe(List.of("flatpak-spawn", "--sandbox", "--watch-bus", "--clear-env",
          "--directory=/", "--sandbox-expose-path-ro=" + probe, "--", "/usr/bin/true"), "flatpak-spawn --sandbox");
    } catch (IOException e) {
      return "flatpak-spawn --sandbox unavailable: " + e.getMessage();
    }
  }

  /** Null when {@code sandbox-exec} works. */
  private static String probeMac() {
    if (!Files.isExecutable(Path.of(SANDBOX_EXEC))) return "sandbox-exec is missing";
    return probeReads(Mode.MACOS, "sandbox-exec", f -> List.of("/bin/cat", f));
  }

  /** Null when the AppContainer launcher works. */
  private static String probeWindows() {
    if (windowsLauncher() == null) return "this build has no cosmi-sandbox.exe";
    String find = windowsDir().resolve("System32").resolve("findstr.exe").toString();
    return probeReads(Mode.APPCONTAINER, "AppContainer", f -> List.of(find, "x", f));
  }

  /**
   * Null when CosmiStream's Java starts inside the sandbox {@code m}, and {@code reader} can read a file in the allowed
   * folder but not the one next to it (a sandbox that lets everything through must not count as one).
   */
  private static String probeReads(Mode m, String what, java.util.function.Function<String, List<String>> reader) {
    try {
      Path dir = (configDir != null ? configDir : Path.of(System.getProperty("java.io.tmpdir")))
          .resolve("plugin-sandbox-probe").toAbsolutePath();
      Spec spec = new Spec();
      spec.home = dir.resolve("home");
      prepare(spec);
      Path inside = Files.writeString(spec.home.resolve("inside"), "x\n");
      Path outside = Files.writeString(dir.resolve("outside"), "x\n");
      String java = Path.of(System.getProperty("java.home"), "bin", Platform.isWindows() ? "java.exe" : "java").toString();
      String why = runProbe(wrap(m, spec, List.of(java, "-Xshare:auto", "-version")), what, spec);
      if (why == null) why = runProbe(wrap(m, spec, reader.apply(inside.toString())), what, spec);
      if (why == null && runProbe(wrap(m, spec, reader.apply(outside.toString())), what, spec) == null) {
        why = what + " doesn't block file access here";
      }
      return why;
    } catch (IOException e) {
      return what + " unavailable: " + e.getMessage();
    }
  }

  private static String runProbe(List<String> cmd, String what) {
    return runProbe(cmd, what, null);
  }

  /** With {@code spec}: started in the same folder and with the same environment as {@link #builder} does. */
  private static String runProbe(List<String> cmd, String what, Spec spec) {
    try {
      ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
      if (spec != null) {
        pb.environment().clear();
        pb.environment().putAll(childEnv(spec));
        pb.directory(spec.home.toFile());
      }
      Process p = pb.start();
      byte[] out;
      boolean done = p.waitFor(20, TimeUnit.SECONDS);
      if (!done) {
        p.destroyForcibly();
        return what + " did not answer";
      }
      out = p.getInputStream().readNBytes(400);
      if (p.exitValue() == 0) return null;
      String msg = new String(out, java.nio.charset.StandardCharsets.UTF_8).replaceAll("\\s+", " ").trim();
      return what + " does not work here" + (msg.isEmpty() ? "" : ": " + msg);
    } catch (IOException e) {
      return what + " could not start: " + e.getMessage();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return what + " probe interrupted";
    }
  }

  // ---------- Process control ----------

  /**
   * Stops a sandboxed process: SIGTERM first (flatpak-spawn forwards it to the sub-sandbox; --watch-bus and
   * bwrap's --die-with-parent cover a hard kill), then SIGKILL for it and its descendants.
   */
  static void kill(Process p) {
    if (p == null || !p.isAlive()) return;
    List<ProcessHandle> kids = p.descendants().toList();
    // Through the handle: Process.destroy() also closes the streams, and closing stdin waits for a blocked writer,
    // which a process ignoring SIGTERM keeps blocked.
    p.toHandle().destroy();
    try {
      if (!p.waitFor(2, TimeUnit.SECONDS)) {
        kids.forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      p.destroyForcibly();
    }
    kids.forEach(h -> { if (h.isAlive()) h.destroyForcibly(); });
  }

  /** Plain dev/test entry: prints the detected mode and an example command line. */
  public static void main(String[] args) {
    Spec s = new Spec().ro(Path.of("/opt/plugins")).rw(Path.of("/var/tmp/cache"));
    s.home = Path.of("/var/tmp/cache/home");
    s.env("COSMI_X", "1");
    System.out.println("mode=" + status() + " · " + describe());
    for (Mode m : Mode.values()) {
      if (m == Mode.BWRAP && findBwrap() == null) continue;
      System.out.println(m.id + ": " + String.join(" ", wrap(m, s, List.of("/usr/bin/python3", "-V"))));
    }
  }
}
