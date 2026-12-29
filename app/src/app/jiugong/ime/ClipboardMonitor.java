package app.jiugong.ime;

import android.content.*;
import android.os.Handler;
import android.os.Looper;

/** Observe changes only. Do not import an existing system clip when the IME starts. */
final class ClipboardMonitor {
    private final ClipboardManager manager;
    private final LocalTexts.History history;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable expire = this::expireOld;
    private ClipboardManager.OnPrimaryClipChangedListener listener;

    ClipboardMonitor(ClipboardManager manager, LocalTexts.History history, Runnable changed) {
        this.manager = manager;
        this.history = history;
        this.changed = changed;
        maintain();
    }

    void resume() {
        if (listener != null || manager == null) return;
        // A delayed callback from a previous session must not import a hidden clip on resume.
        listener = new ClipboardManager.OnPrimaryClipChangedListener() {
            @Override public void onPrimaryClipChanged() {
                if (listener == this) collect();
            }
        };
        try {
            manager.addPrimaryClipChangedListener(listener);
        } catch (SecurityException ignored) { listener = null; }
    }

    private void collect() {
        ClipData data;
        try {
            data = manager.getPrimaryClip();
        } catch (SecurityException ignored) {
            return;
        }
        if (data == null) return;
        ClipDescription description = data.getDescription();
        if (description.getExtras() != null
                && description.getExtras().getBoolean(ClipDescription.EXTRA_IS_SENSITIVE, false)) return;
        boolean added = false;
        long now = System.currentTimeMillis();
        for (int i = data.getItemCount() - 1; i >= 0; i--) {
            // Never coerce a URI/Intent or retain spans from another app.
            CharSequence text = data.getItemAt(i).getText();
            if (text != null && text.length() <= 4000)
                added |= history.add(text.toString(), false, now);
        }
        if (maintain() || added) changed.run();
    }

    private void expireOld() {
        if (maintain()) changed.run();
    }

    boolean maintain() {
        main.removeCallbacks(expire);
        long now = System.currentTimeMillis();
        boolean removed = history.purge(now);
        long next = history.nextExpiry();
        if (next != Long.MAX_VALUE) main.postDelayed(expire, Math.max(1, next - now));
        return removed;
    }

    void stop() {
        main.removeCallbacks(expire);
        pause();
    }

    void pause() {
        if (listener != null) {
            ClipboardManager.OnPrimaryClipChangedListener old = listener;
            listener = null;
            try {
                manager.removePrimaryClipChangedListener(old);
            } catch (SecurityException ignored) { }
        }
    }
}
