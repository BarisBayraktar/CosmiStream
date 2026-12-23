package android.content;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** In-memory {@link SharedPreferences} for plugins on desktop. */
final class MemoryPreferences implements SharedPreferences {
  private final Map<String, Object> values = new ConcurrentHashMap<>();

  @Override public Map<String, ?> getAll() { return new HashMap<>(values); }
  @Override public String getString(String k, String d) { return values.get(k) instanceof String s ? s : d; }
  @SuppressWarnings("unchecked")
  @Override public Set<String> getStringSet(String k, Set<String> d) { return values.get(k) instanceof Set<?> s ? (Set<String>) s : d; }
  @Override public int getInt(String k, int d) { return values.get(k) instanceof Integer i ? i : d; }
  @Override public long getLong(String k, long d) { return values.get(k) instanceof Long l ? l : d; }
  @Override public float getFloat(String k, float d) { return values.get(k) instanceof Float f ? f : d; }
  @Override public boolean getBoolean(String k, boolean d) { return values.get(k) instanceof Boolean b ? b : d; }
  @Override public boolean contains(String k) { return values.containsKey(k); }
  @Override public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}
  @Override public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) {}

  @Override
  public Editor edit() {
    Map<String, Object> pending = new HashMap<>();
    Set<String> removed = new java.util.HashSet<>();
    boolean[] clear = {false};
    return new Editor() {
      private Editor put(String k, Object v) {
        if (v == null) removed.add(k); else pending.put(k, v);
        return this;
      }
      @Override public Editor putString(String k, String v) { return put(k, v); }
      @Override public Editor putStringSet(String k, Set<String> v) { return put(k, v == null ? null : Set.copyOf(v)); }
      @Override public Editor putInt(String k, int v) { return put(k, v); }
      @Override public Editor putLong(String k, long v) { return put(k, v); }
      @Override public Editor putFloat(String k, float v) { return put(k, v); }
      @Override public Editor putBoolean(String k, boolean v) { return put(k, v); }
      @Override public Editor remove(String k) { removed.add(k); return this; }
      @Override public Editor clear() { clear[0] = true; return this; }
      @Override public boolean commit() { apply(); return true; }
      @Override public void apply() {
        if (clear[0]) values.clear();
        removed.forEach(values::remove);
        values.putAll(pending);
      }
    };
  }
}
