package app.cosmistream.android.cs;

import android.app.Service;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import java.io.FileDescriptor;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/**
 * Where CloudStream plugins run: an {@code isolatedProcess} service. Android gives it a throwaway user id with no
 * permissions, so it cannot read the app's files or keys, reach its local servers or open any network socket.
 * Everything it needs comes from the app ({@link CsSandbox}): the plugin's bytes, connections, Cloudflare checks.
 * Nothing in here is trusted by the app, as the plugin can do whatever this code can.
 */
public final class CsPluginService extends Service {
  private final ExecutorService calls =
      Executors.newCachedThreadPool(app.cosmistream.android.BgThreads.factory("cs-plugin-call"));
  private final Map<Integer, Future<?>> running = new ConcurrentHashMap<>();
  private static volatile ICsPluginHost host;
  private final Map<Integer, ICsPluginHost> waiting = new ConcurrentHashMap<>();
  private Context pluginContext;
  /** Honest parallel fetches wait here; the app refuses any beyond this number. */
  private static final Semaphore CONNECTING = new Semaphore(CsRelay.MAX_CONNECTING, true);

  @Override
  public void onCreate() {
    super.onCreate();
    // Never serve plugins from a process that shares the app's user id.
    if (!CsProcess.isIsolated()) return;
    pluginContext = new PluginContext(getApplicationContext());
    // OkHttp normally gets its context from a startup provider, which isolated processes do not run.
    okhttp3.OkHttp.INSTANCE.initialize(getApplicationContext());
    CfWebSolver.useRemote(url -> {
      try {
        return CsProtocol.decodeClearance(host.solveCloudflare(url));
      } catch (RemoteException | RuntimeException e) {
        return null;
      }
    });
    CsRunner.configureNetwork(CsPluginService::connect);
    watchHeap();
  }

  private void watchHeap() {
    Thread t = new Thread(() -> {
      CsHeapGuard guard = new CsHeapGuard();
      Runtime r = Runtime.getRuntime();
      while (!guard.full(r.totalMemory() - r.freeMemory(), r.maxMemory())) {
        try {
          Thread.sleep(CsHeapGuard.CHECK_MS);
        } catch (InterruptedException e) {
          return;
        }
      }
      endOutOfMemory();
    }, "cs-plugin-heap");
    t.setDaemon(true);
    t.start();
  }

  /** Tells the searches still waiting why, then ends the process: its memory cannot be taken back otherwise. */
  private void endOutOfMemory() {
    try {
      byte[] answer = CsProtocol.encodeResult(null, "the plugin ran out of memory");
      for (Map.Entry<Integer, ICsPluginHost> c : waiting.entrySet()) reply(c.getKey(), answer, c.getValue());
    } finally {
      Process.killProcess(Process.myPid());
    }
  }

  private static CsRemoteSocket.Channel connect(String name, int port, int timeoutMs) throws IOException {
    try {
      CONNECTING.acquire();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new InterruptedIOException("Interrupted");
    }
    try {
      ParcelFileDescriptor fd = host.connect(name, port, timeoutMs);
      if (fd == null) throw new SocketException("No connection to " + name);
      return new FdChannel(fd);
    } catch (RemoteException | RuntimeException e) {
      throw CsProtocol.remoteFailure(e.getMessage());
    } finally {
      CONNECTING.release();
    }
  }

  @Override
  public IBinder onBind(Intent intent) {
    if (pluginContext == null) return null;
    return new ICsPluginService.Stub() {
      @Override
      public void findLinks(int id, ParcelFileDescriptor plugin, String request, ICsPluginHost from) {
        host = from;
        waiting.put(id, from);
        running.put(id, calls.submit(() -> run(id, plugin, request, from)));
      }

      @Override
      public void cancel(int id) {
        waiting.remove(id);
        Future<?> f = running.remove(id);
        if (f != null) f.cancel(true);
      }
    };
  }

  private void run(int id, ParcelFileDescriptor plugin, String request, ICsPluginHost from) {
    byte[] answer;
    try {
      byte[] archive;
      try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(plugin)) {
        archive = CsProtocol.readCapped(in, CsProtocol.MAX_PLUGIN_BYTES);
      }
      List<CsEngine.Link> links = CsRunner.findLinks(pluginContext, archive, CsProtocol.Request.decode(request));
      answer = CsProtocol.encodeResult(links, null);
    } catch (InterruptedException e) {
      endIfStuck();
      return;
    } catch (Throwable t) {
      if (CsRunner.outOfMemory(t)) {
        endOutOfMemory();
        return;
      }
      String m = t.getMessage();
      answer = CsProtocol.encodeResult(null, m == null || m.isEmpty() ? t.getClass().getSimpleName() : m);
    } finally {
      running.remove(id);
    }
    reply(id, answer, from);
    endIfStuck();
  }

  /**
   * A thread that ignores cancel may hold the plugin loading lock and starve every later search, so the process
   * ends. Searches still waiting are retried by the app in a fresh one.
   */
  private void endIfStuck() {
    if (!CsRunner.stuck) return;
    try {
      Thread.sleep(2000); // the answer just sent must reach the app before the death notice does
    } catch (InterruptedException ignored) {}
    Process.killProcess(Process.myPid());
  }

  private void reply(int id, byte[] answer, ICsPluginHost from) {
    if (waiting.remove(id) == null) return; // Cancelled, or already answered.
    try {
      ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
      try {
        from.done(id, pipe[0]);
      } finally {
        pipe[0].close();
      }
      try (OutputStream o = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
        o.write(answer);
      }
    } catch (IOException | RemoteException ignored) {
      // The app is gone.
    }
  }

  /** The app unbinds when idle: end the process, with whatever a plugin left running in it. */
  @Override
  public void onDestroy() {
    super.onDestroy();
    Process.killProcess(Process.myPid());
  }

  /** The plugin's end of a socket pair the app relays. */
  private static final class FdChannel implements CsRemoteSocket.Channel {
    private final ParcelFileDescriptor pfd;
    private volatile boolean closed;

    FdChannel(ParcelFileDescriptor pfd) {
      this.pfd = pfd;
    }

    private FileDescriptor fd() throws SocketException {
      if (closed) throw new SocketException("Socket closed");
      return pfd.getFileDescriptor();
    }

    @Override
    public int read(byte[] b, int off, int len, int timeoutMs) throws IOException {
      try {
        StructPollfd p = new StructPollfd();
        p.fd = fd();
        p.events = (short) OsConstants.POLLIN;
        if (Os.poll(new StructPollfd[]{p}, timeoutMs > 0 ? timeoutMs : -1) == 0) {
          throw new SocketTimeoutException("timeout");
        }
        int n = Os.read(fd(), b, off, len);
        if (closed) throw new SocketException("Socket closed");
        return n <= 0 ? -1 : n;
      } catch (ErrnoException e) {
        throw new SocketException(e.getMessage());
      }
    }

    @Override
    public void write(byte[] b, int off, int len) throws IOException {
      try {
        while (len > 0) {
          int n = Os.write(fd(), b, off, len);
          off += n;
          len -= n;
        }
      } catch (ErrnoException e) {
        throw new SocketException(e.getMessage());
      } catch (InterruptedIOException e) {
        throw new SocketException("Interrupted");
      }
    }

    @Override
    public void shutdownInput() throws IOException {
      shutdown(OsConstants.SHUT_RD);
    }

    @Override
    public void shutdownOutput() throws IOException {
      shutdown(OsConstants.SHUT_WR);
    }

    private void shutdown(int how) throws IOException {
      try {
        Os.shutdown(fd(), how);
      } catch (ErrnoException e) {
        throw new SocketException(e.getMessage());
      }
    }

    @Override
    public synchronized void close() throws IOException {
      if (closed) return;
      closed = true;
      try {
        Os.shutdown(pfd.getFileDescriptor(), OsConstants.SHUT_RDWR); // wakes a blocked read
      } catch (ErrnoException ignored) {}
      pfd.close();
    }
  }

  /** What plugins get as their {@code Context}: preferences live in memory, as there is nowhere to store them. */
  private static final class PluginContext extends ContextWrapper {
    private final Map<String, SharedPreferences> prefs = new ConcurrentHashMap<>();

    PluginContext(Context base) {
      super(base);
    }

    @Override
    public Context getApplicationContext() {
      return this;
    }

    @Override
    public SharedPreferences getSharedPreferences(String name, int mode) {
      return prefs.computeIfAbsent(name == null ? "" : name, n -> new CsMemoryPreferences());
    }
  }
}
