package app.cosmistream.android.cs;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.os.RemoteException;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.SocketFactory;

/**
 * The app's end of the isolated plugin process: binds {@link CsPluginService} on demand, answers its network and
 * Cloudflare requests, and unbinds (which kills the process, and any plugin still spinning in it) after
 * {@link #IDLE_MS} without a search.
 */
public final class CsSandbox {
  private static final long IDLE_MS = 30_000;
  /** The service gives up after 120 s itself; the margin covers its start. */
  private static final long ANSWER_MS = 140_000;
  private static final int MAX_CF_SOLVES_PER_MINUTE = 4;

  private static final Object LOCK = new Object();
  private static final AtomicInteger IDS = new AtomicInteger();
  private static final Deque<Long> CF_SOLVES = new ArrayDeque<>();
  private static Session current;
  private static final Handler MAIN = new Handler(Looper.getMainLooper());

  private CsSandbox() {}

  private static final class Died extends IOException {
    Died() {
      super("the plugin process stopped");
    }
  }

  static List<CsEngine.Link> findLinks(Context ctx, byte[] archive, CsProtocol.Request request)
      throws IOException, InterruptedException {
    try {
      return attempt(ctx, archive, request);
    } catch (Died first) {
      // Once more: it may have been a process on its way out, or one another plugin brought down.
      return attempt(ctx, archive, request);
    }
  }

  private static List<CsEngine.Link> attempt(Context ctx, byte[] archive, CsProtocol.Request request)
      throws IOException, InterruptedException {
    Session s = acquire(ctx.getApplicationContext());
    int id = IDS.incrementAndGet();
    CompletableFuture<String> answer = new CompletableFuture<>();
    boolean hung = false;
    try {
      boolean up = s.connected.await(20, TimeUnit.SECONDS);
      if (up && s.dead) throw new Died();
      if (!up || s.service == null) {
        hung = true;
        throw new IOException("the plugin process did not start");
      }
      s.calls.put(id, answer);
      if (s.dead) throw new Died();
      ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
      try {
        s.service.findLinks(id, pipe[0], request.encode(), s.host);
      } catch (RemoteException e) {
        CsRelay.closeQuietly(pipe[1]);
        throw new Died();
      } finally {
        CsRelay.closeQuietly(pipe[0]);
      }
      thread("cs-plugin-send", () -> {
        try (OutputStream o = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
          o.write(archive);
        } catch (IOException ignored) {
          // The process died: the call fails on its own.
        }
      });
      try {
        return CsProtocol.decodeResult(answer.get(ANSWER_MS, TimeUnit.MILLISECONDS));
      } catch (TimeoutException e) {
        hung = true;
        throw new IOException(request.name + " took too long to answer");
      } catch (ExecutionException e) {
        if (e.getCause() instanceof Died) throw new Died();
        throw new IOException(e.getCause() == null ? "the plugin process failed" : e.getCause().getMessage());
      } catch (InterruptedException e) {
        // The Details page was left (or its streams reloaded): the plugin's own search stops too.
        try {
          s.service.cancel(id);
        } catch (RemoteException ignored) {}
        throw e;
      }
    } finally {
      s.calls.remove(id);
      release(s, hung);
    }
  }

  // ---------- Binding ----------

  private static final class Session implements ServiceConnection {
    final Context ctx;
    final CountDownLatch connected = new CountDownLatch(1);
    final Map<Integer, CompletableFuture<String>> calls = new ConcurrentHashMap<>();
    final CsRelay relay = new CsRelay(() -> CsSniBypass.enabled() ? CsSniBypass.socketFactory() : SocketFactory.getDefault());
    boolean tainted;
    int users;
    final Runnable idle = () -> {
      synchronized (LOCK) {
        if (users == 0) closeLocked(this);
      }
    };
    final ICsPluginHost host = new Host(this);
    volatile ICsPluginService service;
    volatile boolean dead;

    Session(Context ctx) {
      this.ctx = ctx;
    }

    @Override
    public void onServiceConnected(ComponentName name, IBinder binder) {
      service = ICsPluginService.Stub.asInterface(binder);
      try {
        binder.linkToDeath(() -> died(this), 0);
      } catch (RemoteException e) {
        died(this);
      }
      connected.countDown();
    }

    @Override
    public void onServiceDisconnected(ComponentName name) {
      died(this);
    }

    @Override
    public void onBindingDied(ComponentName name) {
      died(this);
    }

    @Override
    public void onNullBinding(ComponentName name) {
      died(this);
    }
  }

  private static Session acquire(Context ctx) throws IOException {
    synchronized (LOCK) {
      Session s = current;
      if (s == null || s.dead) {
        if (s != null) closeLocked(s);
        s = new Session(ctx);
        boolean bound;
        try {
          bound = ctx.bindService(new Intent(ctx, CsPluginService.class), s, Context.BIND_AUTO_CREATE);
        } catch (SecurityException e) {
          bound = false;
        }
        if (!bound) {
          closeLocked(s);
          throw new IOException("the plugin process could not be started");
        }
        current = s;
      }
      MAIN.removeCallbacks(s.idle);
      s.users++;
      return s;
    }
  }

  private static void release(Session s, boolean hung) {
    synchronized (LOCK) {
      s.users--;
      if (hung) s.tainted = true;
      if (s.users > 0) return;
      // A process with a stuck plugin in it goes at once; a healthy one stays warm for a moment.
      if (s.tainted || s.dead) closeLocked(s);
      else MAIN.postDelayed(s.idle, IDLE_MS);
    }
  }

  private static void died(Session s) {
    synchronized (LOCK) {
      s.dead = true;
      s.connected.countDown();
      for (CompletableFuture<String> c : s.calls.values()) c.completeExceptionally(new Died());
      closeLocked(s);
    }
  }

  private static void closeLocked(Session s) {
    s.dead = true;
    MAIN.removeCallbacks(s.idle);
    try {
      s.ctx.unbindService(s);
    } catch (IllegalArgumentException ignored) {
      // Already unbound.
    }
    s.relay.close();
    if (current == s) current = null;
  }

  // ---------- What the plugin process may ask for ----------

  private static final class Host extends ICsPluginHost.Stub {
    private final Session session;

    Host(Session session) {
      this.session = session;
    }

    @Override
    public ParcelFileDescriptor connect(String host, int port, int timeoutMs) {
      // Failures travel back as IllegalStateException, one of the few exception types Binder carries.
      if (session.dead || session.calls.isEmpty()) throw new IllegalStateException("No search is running");
      try {
        Socket remote = session.relay.connect(host, port, timeoutMs);
        ParcelFileDescriptor[] pair;
        try {
          pair = ParcelFileDescriptor.createSocketPair();
        } catch (IOException e) {
          CsRelay.closeQuietly(remote);
          throw e;
        }
        ParcelFileDescriptor mine = pair[0];
        InputStream in = new FileInputStream(mine.getFileDescriptor());
        OutputStream out = new FileOutputStream(mine.getFileDescriptor());
        try {
          session.relay.pump(remote, in, out, () -> {
            try {
              Os.shutdown(mine.getFileDescriptor(), OsConstants.SHUT_RDWR); // wakes the blocked read
            } catch (ErrnoException ignored) {}
            mine.close();
          });
        } catch (IOException e) {
          CsRelay.closeQuietly(pair[1]);
          throw e;
        }
        return pair[1];
      } catch (IOException e) {
        throw new IllegalStateException(e.getClass().getSimpleName() + ": " + e.getMessage());
      }
    }

    @Override
    public String solveCloudflare(String url) {
      if (session.dead || session.calls.isEmpty() || url == null || !CsProtocol.safeUrl(url, false)) return null;
      if (!url.regionMatches(true, 0, "https://", 0, 8)) return null;
      try {
        java.net.URL u = new java.net.URL(url);
        for (java.net.InetAddress a : java.net.InetAddress.getAllByName(u.getHost())) {
          if (!CsRelay.isPublic(a)) return null;
        }
        CfWebSolver.Clearance c = CfWebSolver.cached(u.getHost());
        if (c == null && allowSolve()) c = CfWebSolver.solve(url);
        return c == null ? null : CsProtocol.encodeClearance(c.userAgent, c.cookies, c.expiresAt);
      } catch (IOException e) {
        return null;
      }
    }

    @Override
    public void done(int id, ParcelFileDescriptor result) {
      CompletableFuture<String> call = session.calls.get(id);
      if (result == null) return;
      if (call == null) {
        CsRelay.closeQuietly(result);
        return;
      }
      thread("cs-plugin-result", () -> {
        try (InputStream in = new ParcelFileDescriptor.AutoCloseInputStream(result)) {
          call.complete(new String(CsProtocol.readCapped(in, CsProtocol.MAX_RESULT_BYTES), StandardCharsets.UTF_8));
        } catch (IOException e) {
          call.completeExceptionally(e);
        }
      });
    }
  }

  /** Limits how often a plugin can make the app load a page (and possibly show a dialog). */
  private static boolean allowSolve() {
    synchronized (CF_SOLVES) {
      long now = System.currentTimeMillis();
      while (!CF_SOLVES.isEmpty() && now - CF_SOLVES.peekFirst() > 60_000) CF_SOLVES.removeFirst();
      if (CF_SOLVES.size() >= MAX_CF_SOLVES_PER_MINUTE) return false;
      CF_SOLVES.addLast(now);
      return true;
    }
  }

  private static void thread(String name, Runnable r) {
    Thread t = new Thread(r, name);
    t.setDaemon(true);
    t.start();
  }
}
