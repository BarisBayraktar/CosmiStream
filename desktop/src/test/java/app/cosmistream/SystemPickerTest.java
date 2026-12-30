package app.cosmistream;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * The system file dialog: what is sent to the portal and read back, and the whole exchange against a stand-in portal
 * on a private bus (skipped where there is no dbus-daemon).
 */
public final class SystemPickerTest {
  private static int failures;

  public static void main(String[] args) throws Exception {
    if (args.length > 0) {
      overTheBus();
    } else {
      pure();
      privateBus();
    }
    if (failures > 0) System.exit(1);
  }

  private static void check(String name, boolean ok) {
    System.out.println((ok ? "PASS " : "FAIL ") + name);
    if (!ok) failures++;
  }

  private static SystemPicker.Ask ask(FilePicker.Mode mode, String name, String... exts) {
    return new SystemPicker.Ask(mode, "Open file", Path.of("/tmp/ü x"), name, "Use this folder", "Video", exts);
  }

  private static void pure() {
    check("request path", SystemPicker.requestPath(":1.42", "t7").equals("/org/freedesktop/portal/desktop/request/1_42/t7"));
    check("glob ignores case", SystemPicker.anyCase("m3u8").equals("*.[mM]3[uU]8"));

    Map<String, DBus.Variant> open = SystemPicker.options(ask(FilePicker.Mode.OPEN_MULTI, null, "mkv", "flac"), "tok");
    check("open options", open.get("multiple").value().equals(true) && open.get("handle_token").value().equals("tok")
        && open.get("filters").sig().equals("a(sa(us))") && ((List<?>) open.get("filters").value()).size() == 2
        && open.get("current_filter").sig().equals("(sa(us))") && !open.containsKey("directory"));
    List<?> folder = (List<?>) open.get("current_folder").value();
    check("folder is bytes ending in NUL", open.get("current_folder").sig().equals("ay")
        && folder.size() == "/tmp/ü x".getBytes(StandardCharsets.UTF_8).length + 1
        && ((Byte) folder.get(folder.size() - 1)) == 0);
    Map<String, DBus.Variant> save = SystemPicker.options(ask(FilePicker.Mode.SAVE_FILE, "b.json", "json"), "t");
    check("save suggests the name", save.get("current_name").value().equals("b.json") && !save.containsKey("multiple"));
    Map<String, DBus.Variant> dir = SystemPicker.options(ask(FilePicker.Mode.CHOOSE_DIR, null), "t");
    check("folder mode", dir.get("directory").value().equals(true) && !dir.containsKey("filters")
        && dir.get("accept_label").value().equals("Use this folder"));

    Map<String, Object> uris = Map.of("uris",
        new DBus.Variant("as", List.of("file:///tmp/a%20b%23%C3%BC.mkv", "https://x/y")));
    check("uris become paths", SystemPicker.chosen(List.of(0L, uris), 5).equals(List.of(Path.of("/tmp/a b#ü.mkv"))));
    check("cancelled", SystemPicker.chosen(List.of(1L, Map.of()), 5).isEmpty());
    check("failed at once: fall back", SystemPicker.chosen(List.of(2L, Map.of()), 5) == null);
    check("ended later: cancelled", SystemPicker.chosen(List.of(2L, Map.of()), 5000).isEmpty());

    check("document portal path", SystemPicker.isDocumentPortal(Path.of("/run/user/1000/doc/ab12/x.json"))
        && !SystemPicker.isDocumentPortal(Path.of("/home/u/doc/x.json")));

    String b64 = Base64.getEncoder().encodeToString("C:\\Users\\Ö's $(x)".getBytes(StandardCharsets.UTF_8));
    List<Path> win = SystemPicker.folderAnswer("noise\r\nOK " + b64 + "\r\n");
    check("windows folder answer", win != null && win.get(0).toString().equals("C:\\Users\\Ö's $(x)"));
    check("windows folder cancel / no dialog", SystemPicker.folderAnswer("CANCEL\r\n").isEmpty()
        && SystemPicker.folderAnswer("") == null);
  }

  private static void privateBus() throws Exception {
    Path dir = Files.createTempDirectory("cosmistream-bus");
    // A bus of its own with no service files: the session config would start the desktop's real portal (and its
    // dialogs) on this one.
    Path config = Files.writeString(dir.resolve("bus.conf"), "<busconfig><type>session</type><listen>unix:path="
        + dir.resolve("bus") + "</listen><auth>EXTERNAL</auth><policy context=\"default\"><allow send_destination=\"*\" "
        + "eavesdrop=\"true\"/><allow eavesdrop=\"true\"/><allow own=\"*\"/></policy></busconfig>");
    Process daemon;
    try {
      daemon = new ProcessBuilder("dbus-daemon", "--config-file=" + config, "--nofork", "--print-address=1")
          .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    } catch (java.io.IOException noDaemon) {
      System.out.println("SKIP bus exchange: no dbus-daemon");
      Files.delete(config);
      Files.delete(dir);
      return;
    }
    try {
      String address = new BufferedReader(new InputStreamReader(daemon.getInputStream())).readLine();
      ProcessBuilder pb = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
          "-Djava.awt.headless=true", "-cp", System.getProperty("java.class.path"), SystemPickerTest.class.getName(), "bus")
          .inheritIO();
      pb.environment().put("DBUS_SESSION_BUS_ADDRESS", address);
      Process child = pb.start();
      check("bus exchange process", child.waitFor(60, TimeUnit.SECONDS) && child.exitValue() == 0);
      child.destroy();
    } finally {
      daemon.destroy();
      daemon.waitFor(5, TimeUnit.SECONDS);
      Files.deleteIfExists(dir.resolve("bus"));
      Files.delete(config);
      Files.delete(dir);
    }
  }

  private static void overTheBus() throws Exception {
    SystemPicker.Ask open = ask(FilePicker.Mode.OPEN_FILE, null, "mkv");
    check("no portal on the bus: fall back", SystemPicker.portalRequest("", open, new CompletableFuture<>()) == null);

    DBus portal = DBus.session();
    portal.call("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus", "RequestName", "su",
        "org.freedesktop.portal.Desktop", 4L).get(5, TimeUnit.SECONDS);
    String[] behaviour = {"pick"};
    CompletableFuture<Object> closed = new CompletableFuture<>();
    Object[][] got = {null};
    portal.export("/org/freedesktop/portal/desktop", m -> {
      if ("Get".equals(m.member())) return new DBus.Reply("v", new DBus.Variant("u", 4L));
      @SuppressWarnings("unchecked") Map<String, DBus.Variant> options = (Map<String, DBus.Variant>) m.arg(2);
      got[0] = new Object[]{m.member(), m.arg(0), m.arg(1), options};
      String handle = SystemPicker.requestPath(m.sender(), (String) options.get("handle_token").value());
      portal.export(handle, c -> {
        closed.complete(c.member());
        return new DBus.Reply("");
      });
      try {
        if (behaviour[0].equals("pick")) { // before the reply: the client has to be listening already
          portal.signal(handle, "org.freedesktop.portal.Request", "Response", "ua{sv}", 0L,
              Map.of("uris", new DBus.Variant("as", List.of("file:///tmp/a%20b.mkv"))));
        }
      } catch (java.io.IOException e) {
        throw new java.io.UncheckedIOException(e);
      }
      return new DBus.Reply("o", handle);
    });

    List<Path> picked = SystemPicker.portalRequest("x11:1a", open, new CompletableFuture<>());
    check("picked over the bus", List.of(Path.of("/tmp/a b.mkv")).equals(picked));
    @SuppressWarnings("unchecked") Map<String, DBus.Variant> sent = (Map<String, DBus.Variant>) got[0][3];
    check("call as sent", "OpenFile".equals(got[0][0]) && "x11:1a".equals(got[0][1]) && "Open file".equals(got[0][2])
        && sent.get("filters").sig().equals("a(sa(us))") && sent.get("current_folder").sig().equals("ay"));

    behaviour[0] = "wait";
    CompletableFuture<Void> cancel = new CompletableFuture<>();
    CompletableFuture<List<Path>> waiting = CompletableFuture.supplyAsync(
        () -> SystemPicker.portalRequest("", ask(FilePicker.Mode.SAVE_FILE, "x.json", "json"), cancel));
    Thread.sleep(800);
    check("waits for the user", !waiting.isDone() && "SaveFile".equals(got[0][0]));
    cancel.complete(null);
    check("cancel closes the request", waiting.get(5, TimeUnit.SECONDS).isEmpty()
        && "Close".equals(closed.get(5, TimeUnit.SECONDS)));

    CompletableFuture<List<Path>> orphan = CompletableFuture.supplyAsync(
        () -> SystemPicker.portalRequest("", open, new CompletableFuture<>()));
    Thread.sleep(800);
    portal.close();
    check("portal quits while open: fall back", orphan.get(5, TimeUnit.SECONDS) == null);
  }
}
