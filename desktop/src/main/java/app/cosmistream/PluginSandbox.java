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
    FLATPAK("flatpak-subsandbox"), BWRAP("bwrap"), NONE("none"), OFF("off");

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
      } else if (Platform.isWindows() || Platform.isMac()) {
        // bubblewrap is Linux-only, and there is no Windows / macOS sandbox for plugins yet.
        mode = Mode.NONE;
        detail = "there is no plugin sandbox on " + (Platform.isWindows() ? "Windows" : "macOS") + " yet";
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
      if ((mode == Mode.FLATPAK || mode == Mode.BWRAP) && configDir != null) {
        try {
          Files.deleteIfExists(configDir.resolve(NOTICE_FLAG));
        } catch (IOException ignored) {}
      }
      return mode;
    }
  }

  /** Short machine-readable status: {@code flatpak-subsandbox}, {@code bwrap}, {@code none} or {@code off}. */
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
    return m == Mode.FLATPAK || m == Mode.BWRAP;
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
    if (spec.home != null) Files.createDirectories(spec.home);
    for (Path p : spec.writable) Files.createDirectories(p);
    // Read-only paths that don't exist can't be bound (and there is nothing to read anyway).
    spec.readOnly.removeIf(p -> !Files.exists(p));
  }

  private static Map<String, String> childEnv(Spec spec) {
    Map<String, String> env = new LinkedHashMap<>();
    env.put("PATH", "/usr/local/bin:/usr/bin:/bin" + (insideFlatpak() ? ":/app/bin" : "") + guixPath());
    env.put("LANG", "C.UTF-8");
    env.put("LC_ALL", "C.UTF-8");
    if (spec.home != null) env.put("HOME", spec.home.toString());
    env.put("TMPDIR", "/tmp");
    env.putAll(spec.env);
    return env;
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
      case NONE, OFF -> {}
    }
    out.addAll(command);
    return out;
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

  private static String runProbe(List<String> cmd, String what) {
    try {
      Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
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
    p.destroy();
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
