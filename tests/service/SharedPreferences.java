package android.content;

import java.util.*;

// In-memory stand-in for the private, per-name Android store.
public final class SharedPreferences {
    public interface OnSharedPreferenceChangeListener {
        void onSharedPreferenceChanged(SharedPreferences preferences, String key);
    }
    private final Set<OnSharedPreferenceChangeListener> listeners = new HashSet<>();
    public void registerOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { listeners.add(l); }
    public void unregisterOnSharedPreferenceChangeListener(OnSharedPreferenceChangeListener l) { listeners.remove(l); }
    private final Map<String,Object> data = new HashMap<>();
    public SharedPreferences snapshot() {
        SharedPreferences copy = new SharedPreferences();
        copy.data.putAll(data);
        return copy;
    }
    public int writes;
    public boolean failNextCommit;
    public Map<String,?> getAll() { return new HashMap<>(data); }
    public int getInt(String key, int def) { return (Integer) data.getOrDefault(key, def); }
    public long getLong(String key, long def) { return (Long) data.getOrDefault(key, def); }
    public String getString(String key, String def) { return (String) data.getOrDefault(key, def); }
    public boolean getBoolean(String key, boolean def) { return (Boolean) data.getOrDefault(key, def); }
    public Editor edit() { return new Editor(); }
    public final class Editor {
        private final Map<String,Object> changes = new HashMap<>();
        private final Set<String> removed = new HashSet<>();
        public Editor remove(String k) { removed.add(k); return this; }
        private boolean clear;
        public Editor clear() { clear = true; return this; }
        public Editor putInt(String k, int v) { changes.put(k,v); return this; }
        public Editor putLong(String k, long v) { changes.put(k,v); return this; }
        public Editor putString(String k, String v) { changes.put(k,v); return this; }
        public Editor putBoolean(String k, boolean v) { changes.put(k,v); return this; }
        public boolean commit() {
            apply();
            boolean success = !failNextCommit;
            failNextCommit = false;
            return success;
        }
        public void apply() {
            writes++;
            if (clear) data.clear();
            removed.retainAll(data.keySet());
            data.keySet().removeAll(removed);
            data.putAll(changes);
            for (OnSharedPreferenceChangeListener listener : listeners) {
                for (String key : removed) listener.onSharedPreferenceChanged(SharedPreferences.this, key);
                for (String key : changes.keySet()) listener.onSharedPreferenceChanged(SharedPreferences.this, key);
            }
        }
    }
}
