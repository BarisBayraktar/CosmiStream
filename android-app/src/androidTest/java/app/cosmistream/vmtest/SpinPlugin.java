package app.cosmistream.vmtest;

import android.content.Context;
import com.lagradost.cloudstream3.plugins.Plugin;

/** Never returns and ignores being interrupted. */
public final class SpinPlugin extends Plugin {
  static volatile long spins;

  @Override
  public void load(Context ctx) {
    while (true) spins++;
  }
}
