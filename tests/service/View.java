package android.view;

public class View {
    public interface OnTouchListener { boolean onTouch(View target, MotionEvent event); }

    public int calls, preset = -1;
    public boolean clickable = true, haptics = true, audio = true;
    public android.content.Context context;
    private OnTouchListener listener;

    public android.content.Context getContext() { return context; }

    public boolean isClickable() { return clickable; }
    public void setOnTouchListener(OnTouchListener listener) { this.listener = listener; }
    public void setSoundEffectsEnabled(boolean enabled) { audio = enabled; }
    public void setHapticFeedbackEnabled(boolean enabled) { haptics = enabled; }
    public boolean performHapticFeedback(int effect, int flags) {
        if (!haptics && (flags & HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING) == 0) return false;
        calls++;
        preset = effect;
        return true;
    }
    public boolean touch(int action) { return listener.onTouch(this, new MotionEvent(action)); }
}
