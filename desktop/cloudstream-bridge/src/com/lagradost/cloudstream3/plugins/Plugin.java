package com.lagradost.cloudstream3.plugins;

import android.content.Context;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * Desktop stand-in for the Android app's {@code Plugin} class that every {@code .cs3} entry class
 * extends. Registration itself ({@code registerMainAPI} / {@code registerExtractorAPI}) comes from the
 * CloudStream library's {@link BasePlugin}.
 */
public abstract class Plugin extends BasePlugin {
  private Function1<? super Context, Unit> openSettings;

  public Plugin() {}

  /** Called by CosmiStream after the plugin is instantiated; plugins override this. */
  public void load(Context context) throws Throwable {
    load();
  }

  public Function1<? super Context, Unit> getOpenSettings() { return openSettings; }

  public void setOpenSettings(Function1<? super Context, Unit> value) { openSettings = value; }
}
