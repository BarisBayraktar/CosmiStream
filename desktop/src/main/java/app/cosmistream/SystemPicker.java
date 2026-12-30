package app.cosmistream;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The system's own file dialog: the XDG desktop portal on Linux and the BSDs (the only one that works properly inside
 * Flatpak), the native panel through {@link FileDialog} on macOS and Windows, and the Windows folder dialog through
 * PowerShell (AWT has none). Called on the event thread; it stays responsive while the dialog is up.
 * {@link FilePicker} is the fallback.
 */
final class SystemPicker {
  private SystemPicker() {}

  private static final String PORTAL = "org.freedesktop.portal.Desktop";
  private static final String PORTAL_PATH = "/org/freedesktop/portal/desktop";
  private static final String FILE_CHOOSER = "org.freedesktop.portal.FileChooser";
  private static final String REQUEST = "org.freedesktop.portal.Request";

  /** What a caller wants picked. {@code exts} may be empty; {@code folder} is where the dialog starts. */
  record Ask(FilePicker.Mode mode, String title, Path folder, String name, String acceptLabel, String filterLabel,
             String[] exts) {
    Ask withName(String n) { return new Ask(mode, title, folder, n, acceptLabel, filterLabel, exts); }
  }

  /** The chosen absolute paths (empty: cancelled), or null when there is no system dialog to show. */
  static List<Path> pick(Component parent, Ask ask) {
    if (GraphicsEnvironment.isHeadless()) return null;
    List<Path> picked = show(parent, ask);
    if (picked == null || picked.isEmpty() || ask.mode() != FilePicker.Mode.SAVE_FILE || ask.exts().length == 0) {
      return picked;
    }
    Path chosen = picked.get(0);
    String name = chosen.getFileName().toString();
    String wanted = FilePicker.withExtension(name, ask.exts());
    if (wanted.equals(name)) return picked;
    Path fixed = chosen.resolveSibling(wanted);
    // The dialog only confirmed replacing the name it was given, and a sandbox only grants that one:
    // with another name it has to be asked again.
    if (!isDocumentPortal(chosen) && !Files.exists(fixed)) return List.of(fixed);
    return show(parent, new Ask(ask.mode(), ask.title(), chosen.getParent(), wanted, ask.acceptLabel(),
        ask.filterLabel(), ask.exts()));
  }

  /** A file the Flatpak sandbox was handed through the document portal (/run/user/1000/doc/...). */
  static boolean isDocumentPortal(Path p) {
    return p.startsWith("/run/user") && p.getNameCount() > 4 && p.getName(3).toString().equals("doc");
  }

  private static List<Path> show(Component parent, Ask ask) {
    Window owner = parent instanceof Window w ? w : parent == null ? null : SwingUtilities.getWindowAncestor(parent);
    try {
      if (Platform.isMac()) return nativeDialog(owner, ask);
      if (Platform.isWindows()) {
        return ask.mode() == FilePicker.Mode.CHOOSE_DIR ? windowsFolder(owner, ask) : nativeDialog(owner, ask);
      }
      return portal(owner, ask);
    } catch (RuntimeException e) {
      System.err.println("CosmiStream: system file dialog failed: " + e);
      return null;
    }
  }

  // ---- macOS and Windows ---------------------------------------------------------------------------------------

  private static List<Path> nativeDialog(Window owner, Ask ask) {
    int mode = ask.mode() == FilePicker.Mode.SAVE_FILE ? FileDialog.SAVE : FileDialog.LOAD;
    String title = I18n.t(ask.title());
    FileDialog d = owner instanceof Dialog dialog ? new FileDialog(dialog, title, mode)
        : new FileDialog(owner instanceof Frame frame ? frame : null, title, mode);
    boolean folders = ask.mode() == FilePicker.Mode.CHOOSE_DIR;
    if (ask.folder() != null) d.setDirectory(ask.folder().toString());
    d.setMultipleMode(ask.mode() == FilePicker.Mode.OPEN_MULTI);
    if (ask.mode() == FilePicker.Mode.SAVE_FILE) {
      d.setFile(ask.name());
    } else if (!folders && ask.exts().length > 0) {
      if (Platform.isWindows()) d.setFile("*." + String.join(";*.", ask.exts())); // its way of filtering
      else d.setFilenameFilter((dir, name) -> FilePicker.matchesExt(name, ask.exts()));
    }
    if (folders) System.setProperty("apple.awt.fileDialogForDirectories", "true");
    try {
      d.setVisible(true); // modal; AWT keeps the event thread going
    } finally {
      if (folders) System.setProperty("apple.awt.fileDialogForDirectories", "false");
    }
    List<Path> out = new ArrayList<>();
    for (File f : d.getFiles()) out.add(f.toPath().toAbsolutePath().normalize());
    d.dispose();
    return out;
  }

  /** Constant: the title and the start folder arrive in environment variables, never in the script's text. */
  private static final String FOLDER_SCRIPT = String.join(";",
      "Add-Type -AssemblyName System.Windows.Forms",
      "$o = New-Object System.Windows.Forms.Form -Property @{TopMost=$true; ShowInTaskbar=$false}",
      "$d = New-Object System.Windows.Forms.FolderBrowserDialog",
      "$d.Description = $env:COSMI_TITLE",
      "if ($env:COSMI_FOLDER) { $d.SelectedPath = $env:COSMI_FOLDER }",
      "if ($d.ShowDialog($o) -eq 'OK') "
          + "{ 'OK ' + [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($d.SelectedPath)) } else { 'CANCEL' }");

  private static List<Path> windowsFolder(Window owner, Ask ask) {
    Process[] running = {null};
    return waiting(owner, () -> {
      try {
        ProcessBuilder pb = new ProcessBuilder(AutoUpdateClient.windowsPowerShell(), "-NoProfile", "-NonInteractive",
            "-STA", "-WindowStyle", "Hidden", "-Command", FOLDER_SCRIPT);
        pb.environment().put("COSMI_TITLE", I18n.t(ask.title()));
        pb.environment().put("COSMI_FOLDER", ask.folder() == null ? "" : ask.folder().toString());
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        synchronized (running) {
          running[0] = pb.start();
        }
        String out = new String(running[0].getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        return folderAnswer(out);
      } catch (IOException e) {
        System.err.println("CosmiStream: folder dialog: " + e.getMessage());
        return null;
      }
    }, () -> {
      synchronized (running) {
        if (running[0] != null) running[0].destroy();
      }
    });
  }

  /** The script's last line; null when it showed no dialog. */
  static List<Path> folderAnswer(String output) {
    String[] lines = output.strip().split("\\R");
    String last = lines[lines.length - 1].strip();
    if (last.equals("CANCEL")) return List.of();
    if (!last.startsWith("OK ")) return null;
    return List.of(Paths.get(new String(Base64.getDecoder().decode(last.substring(3)), StandardCharsets.UTF_8)));
  }

  // ---- XDG desktop portal --------------------------------------------------------------------------------------

  private static List<Path> portal(Window owner, Ask ask) {
    Long xid = owner == null ? null : EmbeddedMpv.x11TopLevelWindowId(owner);
    String parentId = xid == null ? "" : "x11:" + Long.toHexString(xid);
    CompletableFuture<Void> cancelled = new CompletableFuture<>();
    return waiting(owner, () -> portalRequest(parentId, ask, cancelled), () -> cancelled.complete(null));
  }

  /** One request on its own connection (leaving the bus also closes the dialog). Null: no usable portal. */
  static List<Path> portalRequest(String parentId, Ask ask, CompletableFuture<Void> cancelled) {
    try (DBus bus = DBus.session()) {
      Object version = bus.call(PORTAL, PORTAL_PATH, "org.freedesktop.DBus.Properties", "Get", "ss",
          FILE_CHOOSER, "version").get(10, TimeUnit.SECONDS).arg(0);
      boolean folders = ask.mode() == FilePicker.Mode.CHOOSE_DIR;
      if (folders && ((Number) ((DBus.Variant) version).value()).longValue() < 3) return null;

      String token = "cosmistream" + Long.toHexString(new java.security.SecureRandom().nextLong() >>> 1);
      String expected = requestPath(bus.uniqueName, token);
      // Listening before the call: the answer may be quicker than the reply to it.
      Map<String, CompletableFuture<DBus.Message>> answers = new ConcurrentHashMap<>();
      CompletableFuture<DBus.Message> gone = new CompletableFuture<>();
      bus.onSignal(m -> {
        if (REQUEST.equals(m.iface()) && "Response".equals(m.member())) {
          answers.computeIfAbsent(m.path(), k -> new CompletableFuture<>()).complete(m);
        } else if ("NameOwnerChanged".equals(m.member()) && PORTAL.equals(m.arg(0)) && "".equals(m.arg(2))) {
          gone.complete(m);
        }
      });
      addMatch(bus, "type='signal',interface='" + REQUEST + "',member='Response',path='" + expected + "'");
      addMatch(bus, "type='signal',sender='org.freedesktop.DBus',member='NameOwnerChanged',arg0='" + PORTAL + "'");

      boolean save = ask.mode() == FilePicker.Mode.SAVE_FILE;
      String handle = (String) bus.call(PORTAL, PORTAL_PATH, FILE_CHOOSER, save ? "SaveFile" : "OpenFile", "ssa{sv}",
          parentId, I18n.t(ask.title()), options(ask, token)).get(25, TimeUnit.SECONDS).arg(0);
      if (!handle.equals(expected)) { // portals older than 0.9 choose the path themselves
        addMatch(bus, "type='signal',interface='" + REQUEST + "',member='Response',path='" + handle + "'");
      }
      long asked = System.nanoTime();
      CompletableFuture<DBus.Message> answer = answers.computeIfAbsent(handle, k -> new CompletableFuture<>());
      while (true) { // for as long as the user takes
        try {
          CompletableFuture.anyOf(answer, cancelled, gone).get(500, TimeUnit.MILLISECONDS);
        } catch (TimeoutException stillOpen) {
          if (!bus.isOpen()) return null;
          continue;
        }
        if (cancelled.isDone()) {
          bus.call(PORTAL, handle, REQUEST, "Close", "").get(2, TimeUnit.SECONDS);
          return List.of();
        }
        if (!answer.isDone()) return null; // the portal quit
        return chosen(answer.join().body(), (System.nanoTime() - asked) / 1_000_000);
      }
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return List.of();
    } catch (IOException | ExecutionException | TimeoutException | RuntimeException e) {
      System.err.println("CosmiStream: file chooser portal not used: " + e.getMessage());
      return null;
    }
  }

  private static void addMatch(DBus bus, String rule)
      throws InterruptedException, ExecutionException, TimeoutException {
    bus.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "AddMatch", "s", rule)
        .get(5, TimeUnit.SECONDS);
  }

  /** Where the portal puts the request for a caller's {@code handle_token}. */
  static String requestPath(String uniqueName, String token) {
    return PORTAL_PATH + "/request/" + uniqueName.substring(1).replace('.', '_') + "/" + token;
  }

  /** The {@code a{sv}} of OpenFile / SaveFile. */
  static Map<String, DBus.Variant> options(Ask ask, String token) {
    Map<String, DBus.Variant> o = new LinkedHashMap<>();
    o.put("handle_token", new DBus.Variant("s", token));
    o.put("modal", new DBus.Variant("b", true));
    if (ask.mode() == FilePicker.Mode.OPEN_MULTI) o.put("multiple", new DBus.Variant("b", true));
    if (ask.mode() == FilePicker.Mode.CHOOSE_DIR) {
      o.put("directory", new DBus.Variant("b", true));
      o.put("accept_label", new DBus.Variant("s", I18n.t(ask.acceptLabel())));
    } else if (ask.exts().length > 0) {
      List<Object[]> globs = new ArrayList<>();
      for (String ext : ask.exts()) globs.add(new Object[]{0L, anyCase(ext)});
      Object[] wanted = {I18n.t(ask.filterLabel()), globs};
      List<Object[]> everything = new ArrayList<>();
      everything.add(new Object[]{0L, "*"});
      o.put("filters", new DBus.Variant("a(sa(us))", List.of(wanted, new Object[]{I18n.t("All files"), everything})));
      o.put("current_filter", new DBus.Variant("(sa(us))", wanted));
    }
    if (ask.mode() == FilePicker.Mode.SAVE_FILE) o.put("current_name", new DBus.Variant("s", ask.name()));
    if (ask.folder() != null) {
      List<Byte> folder = new ArrayList<>();
      for (byte b : ask.folder().toString().getBytes(StandardCharsets.UTF_8)) folder.add(b);
      folder.add((byte) 0);
      o.put("current_folder", new DBus.Variant("ay", folder));
    }
    return o;
  }

  /** {@code mkv} as {@code *.[mM][kK][vV]}: the portal's globs are case sensitive. */
  static String anyCase(String ext) {
    StringBuilder b = new StringBuilder("*.");
    for (char c : ext.toCharArray()) {
      if (Character.isLetter(c)) b.append('[').append(Character.toLowerCase(c)).append(Character.toUpperCase(c)).append(']');
      else b.append(c);
    }
    return b.toString();
  }

  /**
   * The paths in a Response signal's (response code, results): empty when cancelled, null when the dialog failed.
   * Code 2 is both "the window was closed" and "the backend couldn't show one"; only the second is immediate.
   */
  static List<Path> chosen(List<Object> body, long afterMillis) {
    long code = ((Number) body.get(0)).longValue();
    if (code == 1) return List.of();
    if (code != 0) return afterMillis < 1000 ? null : List.of();
    Object uris = body.get(1) instanceof Map<?, ?> results ? results.get("uris") : null;
    List<Path> out = new ArrayList<>();
    if (uris instanceof DBus.Variant v && v.value() instanceof List<?> list) {
      for (Object uri : list) {
        try {
          out.add(Paths.get(URI.create(String.valueOf(uri))));
        } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException e) {
          System.err.println("CosmiStream: not a local file: " + uri);
        }
      }
    }
    return out;
  }

  // ---- waiting on the event thread -----------------------------------------------------------------------------

  private static boolean open;

  /**
   * Runs {@code dialog} off the event thread while events keep being handled here, with the app's windows deaf to
   * mouse and keys like behind a modal dialog. Closing the owner window runs {@code cancel}.
   */
  private static List<Path> waiting(Window owner, java.util.function.Supplier<List<Path>> dialog, Runnable cancel) {
    if (!SwingUtilities.isEventDispatchThread()) return dialog.get();
    if (open) return List.of(); // one at a time
    open = true;
    List<Runnable> restore = new ArrayList<>();
    KeyEventDispatcher noKeys = e -> true;
    KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(noKeys);
    for (Window w : Window.getWindows()) {
      if (!w.isShowing() || !(w instanceof RootPaneContainer c)) continue;
      Component before = c.getGlassPane();
      JPanel shield = new JPanel();
      shield.setOpaque(false);
      MouseAdapter swallow = new MouseAdapter() {};
      shield.addMouseListener(swallow);
      shield.addMouseMotionListener(swallow);
      shield.addMouseWheelListener(swallow);
      c.setGlassPane(shield);
      shield.setVisible(true);
      restore.add(() -> {
        shield.setVisible(false);
        c.setGlassPane(before);
      });
    }
    WindowAdapter closing = new WindowAdapter() {
      @Override public void windowClosing(WindowEvent e) { cancel.run(); }
      @Override public void windowClosed(WindowEvent e) { cancel.run(); }
    };
    if (owner != null) owner.addWindowListener(closing);
    AtomicReference<List<Path>> result = new AtomicReference<>();
    try {
      SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
      Thread t = new Thread(() -> {
        try {
          result.set(dialog.get());
        } finally {
          SwingUtilities.invokeLater(loop::exit); // queued, so it runs inside the loop, never before it
        }
      }, "cosmistream-file-dialog");
      t.setDaemon(true);
      t.start();
      loop.enter();
    } finally {
      if (owner != null) owner.removeWindowListener(closing);
      restore.forEach(Runnable::run);
      KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(noKeys);
      open = false;
    }
    return result.get();
  }
}
