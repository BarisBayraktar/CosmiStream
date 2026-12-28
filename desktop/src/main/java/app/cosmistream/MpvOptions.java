package app.cosmistream;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Drops command-line options the installed mpv doesn't know, so playback doesn't fail with
 * "Error parsing option ... (option not found)". mpv built without Lua (like the Flatpak's bundled mpv, or some
 * distro builds) has no {@code osc}, {@code ytdl}, {@code ytdl-format}, {@code load-*} options; without Lua there
 * is no OSC or ytdl hook either, so leaving them out changes nothing.
 */
final class MpvOptions {
  private static final Pattern OPTION_LINE = Pattern.compile("^\\s*--([A-Za-z0-9][A-Za-z0-9-]*)");
  private static volatile Set<String> known; // null: not probed yet; empty: probing failed (keep everything)
  private static volatile Boolean vapourSynthSupported;
  /** Options already reported as missing (once per run; e.g. a Lua-less mpv lacks the same ones every playback). */
  private static final Set<String> REPORTED = java.util.concurrent.ConcurrentHashMap.newKeySet();

  private MpvOptions() {}

  /** True when the installed {@code mpv} binary was compiled with VapourSynth ({@code --vf=vapoursynth}). */
  static boolean hasVapourSynth() {
    Boolean v = vapourSynthSupported;
    if (v != null) return v;
    synchronized (MpvOptions.class) {
      if (vapourSynthSupported != null) return vapourSynthSupported;
      boolean ok = false;
      try {
        Process p = new ProcessBuilder(Platform.exe("mpv"), "--no-config", "--vf=help").redirectErrorStream(true).start();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
          String line;
          while ((line = r.readLine()) != null) {
            if (line.toLowerCase(java.util.Locale.ROOT).contains("vapoursynth")) { ok = true; break; }
          }
        }
        if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
      } catch (Exception ignored) {}
      vapourSynthSupported = ok;
      return ok;
    }
  }

  /** {@code args} without the options this mpv doesn't support; everything after a bare {@code --} is kept. */
  static List<String> filter(List<String> args) {
    String bin = args.isEmpty() ? "mpv" : args.get(0);
    String base = java.nio.file.Paths.get(bin).getFileName().toString().replaceFirst("(?i)\\.exe$", "");
    Set<String> names = "mpv".equals(base) ? knownOptions() : OTHER_ENGINES.computeIfAbsent(bin, MpvOptions::probe);
    if (names.isEmpty()) return args;
    List<String> out = new ArrayList<>(args.size());
    boolean positional = false;
    for (String a : args) {
      if (positional || !a.startsWith("--") || a.equals("--")) {
        positional |= a.equals("--");
        out.add(a);
        continue;
      }
      int eq = a.indexOf('=');
      String name = a.substring(2, eq < 0 ? a.length() : eq);
      if (supported(names, name)) out.add(a);
      else if (REPORTED.add(base + " " + name)) {
        System.err.println("CosmiStream: " + base + " has no --" + name + " option; leaving it out");
      }
    }
    return out;
  }

  static boolean supported(Set<String> names, String name) {
    // Flags also take a no- prefix (--no-osc for --osc).
    return names.contains(name) || (name.startsWith("no-") && names.contains(name.substring(3)));
  }

  /** Option names from {@code mpv --list-options}, probed once per run. */
  private static Set<String> knownOptions() {
    Set<String> k = known;
    if (k != null) return k;
    synchronized (MpvOptions.class) {
      if (known == null) known = probe();
      return known;
    }
  }

  /** Option names of other mpv-compatible engines (UMedia), probed once each. */
  private static final java.util.Map<String, Set<String>> OTHER_ENGINES = new java.util.concurrent.ConcurrentHashMap<>();

  private static Set<String> probe() { return probe("mpv"); }

  private static Set<String> probe(String binary) {
    Set<String> names = new HashSet<>();
    try {
      Process p = new ProcessBuilder(Platform.exe(binary), "--no-config", "--list-options").redirectErrorStream(true).start();
      try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
        names = parse(r.lines().toList());
      }
      if (!p.waitFor(10, TimeUnit.SECONDS)) p.destroyForcibly();
    } catch (Exception ex) {
      return Set.of(); // mpv missing or unusable: callers report that when they start it
    }
    // A sane mpv lists hundreds of options; fewer means the output wasn't what we expect, so don't filter.
    return names.size() >= 50 ? Set.copyOf(names) : Set.of();
  }

  static Set<String> parse(List<String> lines) {
    Set<String> names = new HashSet<>();
    for (String line : lines) {
      Matcher m = OPTION_LINE.matcher(line);
      if (m.find()) names.add(m.group(1));
    }
    return names;
  }
}
