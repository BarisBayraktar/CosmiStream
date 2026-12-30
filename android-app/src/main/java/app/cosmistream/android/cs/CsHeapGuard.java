package app.cosmistream.android.cs;

/**
 * Decides when the plugin process's memory is full. A plugin that fills the heap and keeps running leaves the
 * garbage collector working on a CPU core without end, so the process is ended instead (the next search starts a
 * new one). One full reading is normal just before a collection; only several in a row count.
 */
final class CsHeapGuard {
  static final long CHECK_MS = 2_000;
  private static final int CHECKS = 5;

  private int full;

  /** {@code used} and {@code max} heap bytes; true once the heap has stayed over 90% for {@code CHECKS} readings. */
  boolean full(long used, long max) {
    full = used > max - max / 10 ? full + 1 : 0;
    return full >= CHECKS;
  }
}
