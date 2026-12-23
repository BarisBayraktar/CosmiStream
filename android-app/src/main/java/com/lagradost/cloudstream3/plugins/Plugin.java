package com.lagradost.cloudstream3.plugins;

import android.content.Context;
import android.content.res.Resources;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

/**
 * CosmiStream's version of the CloudStream app's {@code Plugin} class, which every {@code .cs3} entry
 * class extends. Registration ({@code registerMainAPI} / {@code registerExtractorAPI}) comes from the
 * CloudStream library's {@link BasePlugin}.
 */
public abstract class Plugin extends BasePlugin {
  private Function1<? super Context, Unit> openSettings;
  private Resources resources;

  public Plugin() {}

  /** Called by CosmiStream after the plugin is created; plugins override this. */
  public void load(Context context) throws Throwable {
    load();
  }

  public Function1<? super Context, Unit> getOpenSettings() { return openSettings; }

  public void setOpenSettings(Function1<? super Context, Unit> value) { openSettings = value; }

  /** Plugins with {@code requiresResources} get none here (their settings screens are not shown). */
  public Resources getResources() { return resources; }

  public void setResources(Resources value) { resources = value; }
}
