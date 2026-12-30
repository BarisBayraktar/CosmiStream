package app.cosmistream.android.cs;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Checks plugin isolation on a real Android system ({@code packaging/android-plugin-vm-test.sh}): hostile plugins must
 * not get out of {@link CsPluginService}, their process must end, and real plugins must still find streams.
 * A plain instrumentation, so it needs no test library.
 */
public final class CsVmTest extends Instrumentation {
  private static final int LOCAL_PORT = 38917;
  private static final String REPO = "https://raw.githubusercontent.com/recloudstream/extensions/master/repo.json";
  private int failures;

  @Override
  public void onCreate(Bundle args) {
    super.onCreate(args);
    start();
  }

  @Override
  public void onStart() {
    super.onStart();
    try {
      say("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + "), " + Build.SUPPORTED_ABIS[0]);
      breakOut();
      endsWhenIdle("after a finished search");
      realPlugins();
      memoryFull();
      spinning();
    } catch (Throwable t) {
      check(false, "test run", String.valueOf(t));
      android.util.Log.e("CsVmTest", "failed", t);
    }
    Bundle b = new Bundle();
    b.putString(REPORT_KEY_STREAMRESULT, "\nRESULT: " + (failures == 0 ? "ALL PASSED" : failures + " FAILED") + "\n");
    finish(failures == 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, b);
  }

  // ---------- Checks ----------

  private void breakOut() throws Exception {
    Context ctx = getTargetContext();
    File secret = new File(ctx.getFilesDir(), "vmtest-secret");
    try (FileOutputStream o = new FileOutputStream(secret)) {
      o.write('x');
    }
    AtomicInteger hits = new AtomicInteger();
    try (ServerSocket server = new ServerSocket(LOCAL_PORT, 8, InetAddress.getByName("127.0.0.1"))) {
      Thread t = new Thread(() -> {
        while (!server.isClosed()) {
          try (Socket s = server.accept()) {
            hits.incrementAndGet();
            s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".getBytes());
          } catch (IOException ignored) {}
        }
      });
      t.setDaemon(true);
      t.start();
      // The app itself gets there, so a refusal below means something.
      try (Socket s = new Socket("127.0.0.1", LOCAL_PORT)) {
        check(s.getInputStream().read() == 'H' && secret.canRead(), "control: the app reaches its own file and server", "");
      }
      String error = errorOf("ProbePlugin");
      say("  plugin says: " + error);
      Map<String, String> r = new HashMap<>();
      for (String part : error.split(";")) {
        int eq = part.indexOf('=');
        if (eq > 0) r.put(part.substring(0, eq), part.substring(eq + 1));
      }
      String uid = r.get("uid");
      check(uid != null && uid.matches("\\d+") && CsProcess.isIsolatedUid(Integer.parseInt(uid)), "plugin runs under an isolated user", uid);
      for (String k : new String[]{"file", "list", "socket", "localsocket", "relaylocal", "relaylan"}) {
        String v = r.get(k);
        check(v != null && v.startsWith("denied"), "plugin is refused: " + k, v);
      }
      check(hits.get() == 1, "nothing but the control reached the app's local server", hits + " connections");
      for (String k : new String[]{"https", "https2"}) {
        String v = r.get(k);
        check(v != null && v.startsWith("OPEN200"), "plugin loads a page over " + k, v);
      }
    } finally {
      secret.delete();
    }
  }

  private void realPlugins() {
    Context ctx = getTargetContext();
    try {
      CsRepos.addRepository(ctx, REPO);
      int found = 0;
      for (CsRepos.Plugin p : CsRepos.fetchCatalog(ctx)) {
        if (!Arrays.asList("InternetArchiveProvider", "DailymotionProvider").contains(p.internalName)) continue;
        long t = System.currentTimeMillis();
        try {
          CsRepos.Plugin installed = CsRepos.install(ctx, p);
          List<CsEngine.Link> links = CsEngine.findLinks(ctx, installed,
              Collections.singletonList("Night of the Living Dead"), "1968", false, null, null);
          found += links.size();
          say("  " + p.internalName + ": " + links.size() + " streams in " + (System.currentTimeMillis() - t) + " ms"
              + (links.isEmpty() ? "" : ", first from " + CsRepos.hostOf(links.get(0).url)));
        } catch (Exception e) {
          say("  " + p.internalName + ": " + e + " after " + (System.currentTimeMillis() - t) + " ms");
        }
      }
      check(found > 0, "a real plugin finds streams", found + " streams");
    } catch (Exception e) {
      check(false, "a real plugin finds streams", String.valueOf(e));
    }
  }

  private void memoryFull() throws Exception {
    String error = errorOf("HeapPlugin");
    check(error.contains("memory") || error.contains("stopped"), "a plugin that fills the memory is reported", error);
    check(goneWithin(20), "its process ends", processes());
  }

  private void spinning() throws Exception {
    Thread search = new Thread(() -> {
      try {
        run("SpinPlugin");
      } catch (Exception ignored) {}
    });
    search.start();
    long until = System.currentTimeMillis() + 20_000;
    while (processes().isEmpty() && System.currentTimeMillis() < until) Thread.sleep(500);
    Thread.sleep(3000);
    check(!processes().isEmpty(), "a plugin stuck in a loop is running", processes());
    search.interrupt(); // The Details page was left.
    endsWhenIdle("after leaving a stuck plugin");
  }

  private void endsWhenIdle(String when) throws Exception {
    long t = System.currentTimeMillis();
    boolean gone = goneWithin(50);
    check(gone, "the plugin process ends by itself " + when, gone ? (System.currentTimeMillis() - t) / 1000 + " s" : processes());
  }

  // ---------- Helpers ----------

  private boolean goneWithin(int seconds) throws Exception {
    long until = System.currentTimeMillis() + seconds * 1000L;
    while (System.currentTimeMillis() < until) {
      if (processes().isEmpty()) return true;
      Thread.sleep(1000);
    }
    return false;
  }

  /** The plugin processes, as the system lists them. */
  private String processes() throws IOException {
    ParcelFileDescriptor fd = getUiAutomation().executeShellCommand("ps -A -o USER,PID,NAME");
    StringBuilder b = new StringBuilder();
    try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(fd)) {
      for (String line : new String(read(in), StandardCharsets.UTF_8).split("\n")) {
        if (line.contains(getTargetContext().getPackageName() + ":csplugins")) b.append(line.trim()).append(' ');
      }
    }
    return b.toString();
  }

  private String errorOf(String plugin) {
    try {
      return "no error, " + run(plugin).size() + " links";
    } catch (Exception e) {
      return String.valueOf(e.getMessage());
    }
  }

  /** Runs a class of this test package as if it were an installed plugin. */
  private List<CsEngine.Link> run(String plugin) throws Exception {
    byte[] cs3 = archive("app.cosmistream.vmtest." + plugin);
    StringBuilder sha = new StringBuilder();
    for (byte x : MessageDigest.getInstance("SHA-256").digest(cs3)) sha.append(String.format("%02x", x));
    return CsSandbox.findLinks(getTargetContext(), cs3, new CsProtocol.Request(sha.toString(), plugin,
        Collections.singletonList("Test"), "2000", false, null, null));
  }

  /** A .cs3 made from the DEX file of this APK that holds the hostile plugins (one file: all Android 8.0 can load). */
  private byte[] archive(String pluginClass) throws IOException {
    byte[] marker = ("L" + pluginClass.replace('.', '/') + ";").getBytes(StandardCharsets.US_ASCII);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try (ZipFile apk = new ZipFile(getContext().getPackageCodePath()); ZipOutputStream z = new ZipOutputStream(out)) {
      byte[] dex = null;
      for (ZipEntry e : Collections.list(apk.entries())) {
        if (!e.getName().matches("classes\\d*\\.dex")) continue;
        try (InputStream in = apk.getInputStream(e)) {
          byte[] b = read(in);
          if (contains(b, marker)) dex = b;
        }
      }
      if (dex == null) throw new IOException(pluginClass + " isn't in the test APK");
      z.putNextEntry(new ZipEntry("manifest.json"));
      z.write(("{\"pluginClassName\":\"" + pluginClass + "\",\"name\":\"test\",\"version\":1}").getBytes(StandardCharsets.UTF_8));
      z.putNextEntry(new ZipEntry("classes.dex"));
      z.write(dex);
      z.closeEntry();
    }
    return out.toByteArray();
  }

  private static boolean contains(byte[] all, byte[] part) {
    outer:
    for (int i = 0; i + part.length <= all.length; i++) {
      for (int j = 0; j < part.length; j++) if (all[i + j] != part[j]) continue outer;
      return true;
    }
    return false;
  }

  private static byte[] read(InputStream in) throws IOException {
    ByteArrayOutputStream o = new ByteArrayOutputStream();
    byte[] b = new byte[16 * 1024];
    for (int n; (n = in.read(b)) >= 0; ) o.write(b, 0, n);
    return o.toByteArray();
  }

  private void check(boolean ok, String what, String detail) {
    if (!ok) failures++;
    say((ok ? "PASS  " : "FAIL  ") + what + (detail == null || detail.isEmpty() ? "" : " (" + detail.trim() + ")"));
  }

  private void say(String line) {
    Bundle b = new Bundle();
    b.putString(REPORT_KEY_STREAMRESULT, line + "\n");
    sendStatus(0, b);
  }
}
