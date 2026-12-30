package android.os;

public final class PersistableBundle {
    private final java.util.Map<String, Boolean> flags = new java.util.HashMap<>();
    public void putBoolean(String key, boolean value) { flags.put(key, value); }
    public boolean getBoolean(String key, boolean fallback) { return flags.getOrDefault(key, fallback); }
}
