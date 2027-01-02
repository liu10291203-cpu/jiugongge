package app.jiugong.ime;

import android.content.*;
import android.os.Build;
import android.os.PersistableBundle;

/** Catch up on the current clip and observe changes while the keyboard is visible. */
final class ClipboardMonitor {
    private static final String OWN_COPY = "app.jiugong.ime.HISTORY_COPY";
    private static final String COLLECTED_AT = "clipboard_collected_at";
    // Keep the existing key so a pending restriction survives upgrades.
    private static final String RESTRICTED_END = "password_ended_at";
    private static final long RESTRICTED_ACTIVE = -1L;
    // Export only this numeric status. No clip metadata or text in diagnostics.
    static final int NONE=0, SAVED=1, RESTRICTED=2, UNAVAILABLE=3, DENIED=4, EMPTY=5,
            CUTOFF=6, OWN=7, CLEARED=8, SEEN=9, NON_TEXT=10, TOO_LONG=11;
    int result = NONE;
    private final ClipboardManager manager;
    private final LocalTexts.History history;
    private final SharedPreferences guard;
    private final Runnable changed;
    private ClipboardManager.OnPrimaryClipChangedListener listener;
    private long lastStamp, lastTextId;

    ClipboardMonitor(ClipboardManager manager, LocalTexts.History history, SharedPreferences guard, Runnable changed) {
        this.manager = manager;
        this.history = history;
        this.guard = guard;
        this.changed = changed;
    }

    void resume() {
        if (manager == null) { result = UNAVAILABLE; return; }
        if (listener == null) listen();
        collect();
    }

    void historyCleared() {
        lastStamp = lastTextId = 0;
        // Retire callbacks queued for the previous history, even without a clip timestamp.
        // Do not use resume(): clearing must never trigger a clipboard read.
        if (listener != null) {
            pause();
            listen();
        }
        changed.run();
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

    void switchInput(boolean restricted) {
        pause();
        if (restricted) result = RESTRICTED;
        boolean wasRestricted = guard.getLong(RESTRICTED_END, 0) == RESTRICTED_ACTIVE;
        if (restricted == wasRestricted) return;
        // Process death can skip onFinishInput. In that case use the first
        // unrestricted input after restart as the conservative cutoff.
        long end = restricted ? RESTRICTED_ACTIVE : System.currentTimeMillis();
        guard.edit().putLong(RESTRICTED_END, end).commit();
    }

    void collect() { collect(false); }

    // Some providers issue two different clips in a single millisecond.
    // Keep a bounded, in-memory comparison only, never the clip or its spans.
    private static long textId(ClipData data) {
        long id = data.getItemCount();
        for (int i=0; i<data.getItemCount(); i++) {
            CharSequence text = data.getItemAt(i).getText();
            int size = text == null ? 0 : text.length();
            id = id * 65537 + size;
            if (size <= 2 * LocalTexts.History.MAX_CHARS)
                for (int j=0; j<size; j++) id = id * 65537 + text.charAt(j);
        }
        return id;
    }

    private void collect(boolean notified) {
        if (manager == null) { result = UNAVAILABLE; return; }
        long restrictedEndedAt = guard.getLong(RESTRICTED_END, 0);
        if (restrictedEndedAt == RESTRICTED_ACTIVE) { result = RESTRICTED; return; }
        ClipData data;
        try {
            data = manager.getPrimaryClip();
        } catch (RuntimeException ignored) {
            result = DENIED;
            return;
        }
        if (data == null) { result = EMPTY; return; }
        // Resuming or reopening the panel must not import a clip left by a restricted field.
        // Without a system timestamp, wait for a change observed by the new listener.
        if (restrictedEndedAt != 0) {
            long copiedAt = Build.VERSION.SDK_INT >= 26 ? data.getDescription().getTimestamp() : 0;
            if (copiedAt > 0 ? copiedAt <= restrictedEndedAt : !notified) { result = CUTOFF; return; }
            guard.edit().remove(RESTRICTED_END).apply();
        }
        // Inspect the current clip on every callback, including delayed callbacks
        // and resume. The next external clip may arrive immediately with identical text.
        PersistableBundle extras = data.getDescription().getExtras();
        if (extras != null && extras.getBoolean(OWN_COPY, false)) { result = OWN; return; }
        // Reopening is a catch-up, not a new copy. Never undo a use/edit reorder.
        long stamp = Build.VERSION.SDK_INT >= 26 ? data.getDescription().getTimestamp() : 0;
        long cleared = history.clearedAt();
        if (cleared != 0 && (stamp > 0 ? stamp < cleared || stamp == cleared && !notified : !notified)) { result = CLEARED; return; }
        long id = stamp > 0 ? textId(data) : 0;
        if (!notified && history.size() > 0 && stamp > 0 && guard.getLong(COLLECTED_AT, 0) == stamp
                && (stamp != lastStamp || id == lastTextId)) { result = SEEN; return; }
        boolean added = false;
        result = NON_TEXT;
        for (int i = data.getItemCount() - 1; i >= 0; i--) {
            // Never coerce a URI/Intent or retain spans from another app.
            CharSequence text = data.getItemAt(i).getText();
            // Up to two UTF-16 units per code point. History checks the exact count.
            if (text == null) continue;
            if (text.length() == 0) { result = EMPTY; continue; }
            if (text.length() > 2 * LocalTexts.History.MAX_CHARS
                    || !history.add(text.toString(), notified || stamp > 0)) result = TOO_LONG;
            else added = true;
        }
        if (added && stamp > 0) {
            lastStamp = stamp;
            lastTextId = id;
            guard.edit().putLong(COLLECTED_AT, stamp).apply();
        }
        if (added) { result = SAVED; changed.run(); }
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
