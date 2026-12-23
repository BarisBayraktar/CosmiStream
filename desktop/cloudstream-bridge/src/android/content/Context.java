package android.content;

import java.io.File;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Desktop stand-in for Android's {@code Context}. CloudStream plugins receive one in
 * {@code Plugin.load(Context)}; the few calls plugins commonly make (preferences, package name,
 * app directories) work, everything Android-UI related is simply absent.
 */
public class Context {
  public static final int MODE_PRIVATE = 0;
  private static final Map<String, SharedPreferences> PREFS = new ConcurrentHashMap<>();

  public Context() {}

  public Context getApplicationContext() { return this; }

  public String getPackageName() { return "app.cosmistream"; }

  /** In-memory preferences per name (plugin settings are not persisted on desktop). */
  public SharedPreferences getSharedPreferences(String name, int mode) {
    return PREFS.computeIfAbsent(name == null ? "" : name, n -> new MemoryPreferences());
  }

  public File getFilesDir() { return dir("files"); }

  public File getCacheDir() { return dir("cache"); }

  public File getDir(String name, int mode) { return dir(name); }

  public Object getSystemService(String name) { return null; }

  public String getString(int resId) { return ""; }

  public ClassLoader getClassLoader() { return Context.class.getClassLoader(); }

  private static File dir(String name) {
    File d = new File(System.getProperty("java.io.tmpdir"), "cosmistream-cloudstream/" + name);
    //noinspection ResultOfMethodCallIgnored
    d.mkdirs();
    return d;
  }
}
