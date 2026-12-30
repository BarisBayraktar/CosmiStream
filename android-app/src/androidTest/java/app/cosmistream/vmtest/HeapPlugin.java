package app.cosmistream.vmtest;

import android.content.Context;
import com.lagradost.cloudstream3.plugins.Plugin;
import java.util.ArrayList;
import java.util.List;

/** Fills the memory of its process. */
public final class HeapPlugin extends Plugin {
  static final List<byte[]> KEEP = new ArrayList<>();

  @Override
  public void load(Context ctx) {
    while (true) KEEP.add(new byte[1 << 20]);
  }
}
