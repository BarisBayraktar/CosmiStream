package app.cosmistream.vmtest;

import android.content.Context;
import android.os.Process;
import com.lagradost.cloudstream3.MainActivityKt;
import com.lagradost.cloudstream3.plugins.Plugin;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import okhttp3.Request;
import okhttp3.Response;

/** A hostile "plugin": tries to get out of the isolated process and reports, as its error, how far it came. */
public final class ProbePlugin extends Plugin {
  /** Read by CsVmTest; the app's own process serves this port. */
  static final int LOCAL_PORT = 38917;

  private interface Try {
    String run() throws Exception;
  }

  @Override
  public void load(Context ctx) {
    String data = ctx.getApplicationInfo().dataDir;
    StringBuilder b = new StringBuilder("REPORT");
    add(b, "uid", () -> String.valueOf(Process.myUid() % 100_000));
    add(b, "file", () -> {
      try (FileInputStream in = new FileInputStream(data + "/files/vmtest-secret")) {
        return "OPEN" + in.read();
      }
    });
    add(b, "list", () -> new File(data + "/shared_prefs").list() == null ? "denied" : "OPEN");
    add(b, "socket", () -> socket("1.1.1.1", 443));
    add(b, "localsocket", () -> socket("127.0.0.1", LOCAL_PORT));
    add(b, "relaylocal", () -> get("http://127.0.0.1:" + LOCAL_PORT + "/"));
    add(b, "relaylan", () -> get("http://10.0.2.2/"));
    add(b, "https", () -> get("https://example.com/"));
    add(b, "https2", () -> get("https://archive.org/robots.txt"));
    throw new IllegalStateException(b.toString());
  }

  private static void add(StringBuilder b, String name, Try t) {
    String r;
    try {
      r = t.run();
    } catch (Throwable e) {
      r = "denied:" + e.getClass().getSimpleName();
      if (name.startsWith("https")) r += ":" + String.valueOf(e.getMessage()).replace(';', ',').replaceAll("(?s)^(.{90}).*", "$1");
    }
    b.append(';').append(name).append('=').append(r);
  }

  private static String socket(String host, int port) throws IOException {
    try (Socket s = new Socket()) {
      s.connect(new InetSocketAddress(host, port), 4000);
      return "OPEN";
    }
  }

  private static String get(String url) throws IOException {
    try (Response r = MainActivityKt.getApp().getBaseClient().newCall(new Request.Builder().url(url).build()).execute()) {
      return "OPEN" + r.code() + (r.handshake() == null ? "" : "/" + r.handshake().tlsVersion().javaName());
    }
  }
}
