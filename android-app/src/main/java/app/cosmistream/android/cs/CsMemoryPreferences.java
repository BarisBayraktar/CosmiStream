package app.cosmistream.android.cs;

import android.content.SharedPreferences;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** {@link SharedPreferences} for plugins, kept as long as the plugin process lives. */
final class CsMemoryPreferences implements SharedPreferences {
  private final Map<String, Object> values = new HashMap<>();

  @Override public synchronized Map<String, ?> getAll() { return new HashMap<>(values); }
  @Override public String getString(String key, String def) { return (String) get(key, def); }
  @Override @SuppressWarnings("unchecked") public Set<String> getStringSet(String key, Set<String> def) { return (Set<String>) get(key, def); }
  @Override public int getInt(String key, int def) { return (Integer) get(key, def); }
  @Override public long getLong(String key, long def) { return (Long) get(key, def); }
  @Override public float getFloat(String key, float def) { return (Float) get(key, def); }
  @Override public boolean getBoolean(String key, boolean def) { return (Boolean) get(key, def); }
  @Override public synchronized boolean contains(String key) { return values.containsKey(key); }
  @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
  @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

  private synchronized Object get(String key, Object def) {
    Object v = values.get(key);
    return v == null ? def : v;
  }

  @Override
  public Editor edit() {
    Map<String, Object> changes = new HashMap<>(); // null value = remove
    boolean[] clear = {false};
    return new Editor() {
      private Editor put(String key, Object v) {
        changes.put(key, v);
        return this;
      }

      @Override public Editor putString(String key, String v) { return put(key, v); }
      @Override public Editor putStringSet(String key, Set<String> v) { return put(key, v == null ? null : new HashSet<>(v)); }
      @Override public Editor putInt(String key, int v) { return put(key, v); }
      @Override public Editor putLong(String key, long v) { return put(key, v); }
      @Override public Editor putFloat(String key, float v) { return put(key, v); }
      @Override public Editor putBoolean(String key, boolean v) { return put(key, v); }
      @Override public Editor remove(String key) { return put(key, null); }
      @Override public Editor clear() { clear[0] = true; return this; }

      @Override
      public boolean commit() {
        synchronized (CsMemoryPreferences.this) {
          if (clear[0]) values.clear();
          for (Map.Entry<String, Object> e : changes.entrySet()) {
            if (e.getValue() == null) values.remove(e.getKey());
            else values.put(e.getKey(), e.getValue());
          }
        }
        return true;
      }

      @Override public void apply() { commit(); }
    };
  }
}
