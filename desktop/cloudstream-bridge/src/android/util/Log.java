package android.util;

/** Desktop stand-in for Android's {@code Log}: prints only with {@code -Dcosmistream.csdebug=true}. */
public final class Log {
  public static final int VERBOSE = 2, DEBUG = 3, INFO = 4, WARN = 5, ERROR = 6, ASSERT = 7;
  private static final boolean DEBUG_ON = Boolean.getBoolean("cosmistream.csdebug");

  private Log() {}

  public static int println(int priority, String tag, String msg) {
    if (DEBUG_ON || priority >= ERROR && Boolean.getBoolean("cosmistream.cserrors")) {
      System.err.println("[cs/" + tag + "] " + msg);
    }
    return 0;
  }

  public static int v(String tag, String msg) { return println(VERBOSE, tag, msg); }
  public static int v(String tag, String msg, Throwable tr) { return println(VERBOSE, tag, msg + '\n' + getStackTraceString(tr)); }
  public static int d(String tag, String msg) { return println(DEBUG, tag, msg); }
  public static int d(String tag, String msg, Throwable tr) { return println(DEBUG, tag, msg + '\n' + getStackTraceString(tr)); }
  public static int i(String tag, String msg) { return println(INFO, tag, msg); }
  public static int i(String tag, String msg, Throwable tr) { return println(INFO, tag, msg + '\n' + getStackTraceString(tr)); }
  public static int w(String tag, String msg) { return println(WARN, tag, msg); }
  public static int w(String tag, String msg, Throwable tr) { return println(WARN, tag, msg + '\n' + getStackTraceString(tr)); }
  public static int w(String tag, Throwable tr) { return println(WARN, tag, getStackTraceString(tr)); }
  public static int e(String tag, String msg) { return println(ERROR, tag, msg); }
  public static int e(String tag, String msg, Throwable tr) { return println(ERROR, tag, msg + '\n' + getStackTraceString(tr)); }
  public static int wtf(String tag, String msg) { return println(ASSERT, tag, msg); }
  public static int wtf(String tag, Throwable tr) { return println(ASSERT, tag, getStackTraceString(tr)); }
  public static int wtf(String tag, String msg, Throwable tr) { return println(ASSERT, tag, msg + '\n' + getStackTraceString(tr)); }
  public static boolean isLoggable(String tag, int level) { return DEBUG_ON; }

  public static String getStackTraceString(Throwable tr) {
    if (tr == null) return "";
    java.io.StringWriter sw = new java.io.StringWriter();
    tr.printStackTrace(new java.io.PrintWriter(sw));
    return sw.toString();
  }
}
