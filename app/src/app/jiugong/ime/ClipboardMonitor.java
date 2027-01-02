package app.jiugong.ime;

import android.content.*;
import android.os.Build;
import android.os.PersistableBundle;

/** Catch up on the current clip and observe changes while the keyboard is visible. */
final class ClipboardMonitor {
    private static final String OWN_COPY = "app.jiugong.ime.HISTORY_COPY";
    private static final String COLLECTED_AT = "clipboard_collected_at";
    private static final String PASSWORD_END = "password_ended_at";
    private static final long PASSWORD_ACTIVE = -1L;
    private final ClipboardManager manager;
    private final LocalTexts.History history;
    private final SharedPreferences guard;
    private final Runnable changed;
    private ClipboardManager.OnPrimaryClipChangedListener listener;

    ClipboardMonitor(ClipboardManager manager, LocalTexts.History history, SharedPreferences guard, Runnable changed) {
        this.manager = manager;
        this.history = history;
        this.guard = guard;
        this.changed = changed;
    }

    void resume() {
        if (manager == null) return;
        if (listener == null) listen();
        collect();
    }

    private void listen() {
        // Ignore callbacks queued before pause(), even after a new listener has started.
        listener = new ClipboardManager.OnPrimaryClipChangedListener() {
            @Override public void onPrimaryClipChanged() {
                if (listener == this) collect(true);
            }
        };
        try {
            manager.addPrimaryClipChangedListener(listener);
        } catch (SecurityException ignored) { listener = null; }
    }

    boolean copy(String text) {
        if (manager == null) return false;
        ClipData clip = ClipData.newPlainText(null, text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(OWN_COPY, true);
        clip.getDescription().setExtras(extras);
        try {
            manager.setPrimaryClip(clip);
            return true;
        } catch (SecurityException ignored) {
            return false;
        }
    }

    void switchInput(boolean password) {
        pause();
        boolean wasPassword = guard.getLong(PASSWORD_END, 0) == PASSWORD_ACTIVE;
        if (password == wasPassword) return;
        // Process death can skip onFinishInput. In that case use the first
        // non-password input after restart as the conservative cutoff.
        long end = password ? PASSWORD_ACTIVE : System.currentTimeMillis();
        guard.edit().putLong(PASSWORD_END, end).commit();
    }

    void collect() { collect(false); }

    private void collect(boolean notified) {
        if (manager == null) return;
        long passwordEndedAt = guard.getLong(PASSWORD_END, 0);
        if (passwordEndedAt == PASSWORD_ACTIVE) return;
        ClipData data;
        try {
            data = manager.getPrimaryClip();
        } catch (SecurityException ignored) {
            return;
        }
        if (data == null) return;
        // Resuming or reopening the panel must not import a clip left by a password field.
        // Without a system timestamp, wait for a change observed by the new listener.
        if (passwordEndedAt != 0) {
            long copiedAt = Build.VERSION.SDK_INT >= 26 ? data.getDescription().getTimestamp() : 0;
            if (copiedAt > 0 ? copiedAt <= passwordEndedAt : !notified) return;
            guard.edit().remove(PASSWORD_END).apply();
        }
        // Inspect the current clip on every callback, including delayed callbacks
        // and resume. The next external clip may arrive immediately with identical text.
        PersistableBundle extras = data.getDescription().getExtras();
        if (extras != null && extras.getBoolean(OWN_COPY, false)) return;
        // Reopening is a catch-up, not a new copy. Never undo a use/edit reorder.
        long stamp = Build.VERSION.SDK_INT >= 26 ? data.getDescription().getTimestamp() : 0;
        if (!notified && history.size() > 0 && stamp > 0 && guard.getLong(COLLECTED_AT, 0) == stamp) return;
        boolean added = false;
        for (int i = data.getItemCount() - 1; i >= 0; i--) {
            // Never coerce a URI/Intent or retain spans from another app.
            CharSequence text = data.getItemAt(i).getText();
            // Up to two UTF-16 units per code point. History checks the exact count.
            if (text != null && text.length() <= 2 * LocalTexts.History.MAX_CHARS)
                added |= history.add(text.toString(), notified || stamp > 0);
        }
        if (added && stamp > 0) guard.edit().putLong(COLLECTED_AT, stamp).apply();
        if (added) changed.run();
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
