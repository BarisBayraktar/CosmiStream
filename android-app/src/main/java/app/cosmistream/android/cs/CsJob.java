package app.cosmistream.android.cs;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** A plugin's search, able to tell whether its thread really ended: a cancelled Future says so at once. */
final class CsJob implements Callable<Void> {
  private final Callable<Void> body;
  private final AtomicBoolean started = new AtomicBoolean();
  private final CountDownLatch ended = new CountDownLatch(1);

  CsJob(Callable<Void> body) {
    this.body = body;
  }

  @Override
  public Void call() throws Exception {
    started.set(true);
    try {
      return body.call();
    } finally {
      ended.countDown();
    }
  }

  /** After cancelling: false if plugin code still runs after {@code ms}, which only ending the process stops. */
  boolean stopsWithin(long ms) throws InterruptedException {
    return !started.get() || ended.await(ms, TimeUnit.MILLISECONDS);
  }
}
