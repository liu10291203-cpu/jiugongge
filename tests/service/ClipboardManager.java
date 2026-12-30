package android.content;

public final class ClipboardManager {
    public interface OnPrimaryClipChangedListener { void onPrimaryClipChanged(); }
    public OnPrimaryClipChangedListener listener;
    public ClipData clip;
    public boolean denied, delayWrite;
    public int reads;
    public void addPrimaryClipChangedListener(OnPrimaryClipChangedListener l) { listener = l; }
    public void removePrimaryClipChangedListener(OnPrimaryClipChangedListener l) {
        if (l != listener) throw new AssertionError("listener mismatch");
        listener = null;
    }
    public ClipData getPrimaryClip() {
        reads++;
        if (denied) throw new SecurityException();
        return clip;
    }
    public void setPrimaryClip(ClipData data) {
        if (denied) throw new SecurityException();
        clip = data;
        if (!delayWrite && listener != null) listener.onPrimaryClipChanged();
    }
    public void copy(CharSequence text, boolean sensitive) {
        clip = new ClipData(text, sensitive);
        if (listener != null) listener.onPrimaryClipChanged();
    }
}
