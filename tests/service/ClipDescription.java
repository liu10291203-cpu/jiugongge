package android.content;

public final class ClipDescription {
    public static final String EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE";
    final boolean sensitive;
    ClipDescription(boolean sensitive) { this.sensitive = sensitive; }
    public ClipDescription getExtras() { return sensitive ? this : null; }
    public boolean getBoolean(String key, boolean fallback) {
        return EXTRA_IS_SENSITIVE.equals(key) ? sensitive : fallback;
    }
}
