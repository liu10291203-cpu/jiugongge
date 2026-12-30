package app.jiugong.ime;

import android.content.*;
import android.os.PersistableBundle;

/** Catch up on the current clip and observe changes while the keyboard is visible. */
final class ClipboardMonitor {
    private static final String OWN_COPY = "app.jiugong.ime.HISTORY_COPY";
    private final ClipboardManager manager;
    private final LocalTexts.History history;
    private final Runnable changed;
    private ClipboardManager.OnPrimaryClipChangedListener listener;

    ClipboardMonitor(ClipboardManager manager, LocalTexts.History history, Runnable changed) {
        this.manager = manager;
        this.history = history;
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
                if (listener == this) collect();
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

    void collect() {
        if (manager == null) return;
        ClipData data;
        try {
            data = manager.getPrimaryClip();
        } catch (SecurityException ignored) {
            return;
        }
        if (data == null) return;
        // Inspect the current clip on every callback, including delayed callbacks
        // and resume. The next external clip may arrive immediately with identical text.
        PersistableBundle extras = data.getDescription().getExtras();
        if (extras != null && extras.getBoolean(OWN_COPY, false)) return;
        boolean added = false;
        for (int i = data.getItemCount() - 1; i >= 0; i--) {
            // Never coerce a URI/Intent or retain spans from another app.
            CharSequence text = data.getItemAt(i).getText();
            // Up to two UTF-16 units per code point. History checks the exact count.
            if (text != null && text.length() <= 2 * LocalTexts.History.MAX_CHARS)
                added |= history.add(text.toString());
        }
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
