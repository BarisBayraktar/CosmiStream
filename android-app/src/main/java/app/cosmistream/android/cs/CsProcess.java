package app.cosmistream.android.cs;

import android.os.Process;

/** Which process this is. */
public final class CsProcess {
  private CsProcess() {}

  /** True in an {@code isolatedProcess} service, where the app must not touch its files or keys. */
  public static boolean isIsolated() {
    return isIsolatedUid(Process.myUid());
  }

  /** Android's isolated (99000–99999) and app-zygote isolated (90000–98999) app ids. */
  static boolean isIsolatedUid(int uid) {
    return uid % 100_000 >= 90_000;
  }
}
