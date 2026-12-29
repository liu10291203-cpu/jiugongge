package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

/** Main-thread models. Each collection owns a separate MODE_PRIVATE preference file. */
final class LocalTexts {
    static final String CLIPS = "clipboard", PHRASES = "phrases";

    private static boolean valid(String text, int limit) {
        if (text == null || text.length() > 2 * limit || text.codePointCount(0, text.length()) > limit)
            return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) return true;
        }
        return false;
    }

    static final class History {
        private static final int LIMIT = 20;
        private static final long DAY = 24 * 60 * 60 * 1000L;
        private static final class Entry {
            final String text;
            final long time;
            final boolean pinned;
            Entry(String text, long time, boolean pinned) {
                this.text = text;
                this.time = time;
                this.pinned = pinned;
            }
        }
        private final SharedPreferences store;
        // Pinned first, then recent. The last unpinned item is the eviction target.
        private final List<Entry> items = new ArrayList<>();

        // Both main-thread entry points must clear the live cache as well as the file.
        private static java.lang.ref.WeakReference<History> active = new java.lang.ref.WeakReference<>(null);
        static History shared(SharedPreferences store) {
            History history = active.get();
            if (history == null || history.store != store) {
                history = new History(store);
                active = new java.lang.ref.WeakReference<>(history);
            }
            return history;
        }

        History(SharedPreferences store) {
            this.store = store;
            int n = Math.min(LIMIT, store.getInt("count", 0));
            for (int i = 0; i < n; i++) {
                String text = store.getString("text" + i, null);
                if (valid(text, 2000)) items.add(new Entry(text, store.getLong("time" + i, 0),
                        store.getBoolean("pin" + i, false)));
            }
        }

        int size() { return items.size(); }
        String text(int i) { return items.get(i).text; }
        boolean pinned(int i) { return items.get(i).pinned; }

        boolean add(String text, boolean sensitive, long now) {
            if (sensitive || !valid(text, 2000)) return false;
            purge(now);
            boolean pin = false;
            for (int i = 0; i < size(); i++) {
                if (text.equals(text(i))) {
                    pin = items.remove(i).pinned;
                    break;
                }
            }
            if (size() == LIMIT) {
                if (pinned(LIMIT - 1)) return false;
                items.remove(LIMIT - 1);
            }
            insert(new Entry(text, now, pin));
            return true;
        }

        private void insert(Entry entry) {
            int i = 0;
            if (!entry.pinned) while (i < size() && pinned(i)) i++;
            items.add(i, entry);
            save();
        }

        void toggle(int i, long now) {
            Entry old = items.remove(i);
            insert(new Entry(old.text, now, !old.pinned));
        }
        void delete(int i) { items.remove(i); save(); }
        void clear() { items.clear(); save(); }

        long nextExpiry() {
            long next = Long.MAX_VALUE;
            for (Entry e : items) if (!e.pinned) next = Math.min(next, e.time + DAY);
            return next;
        }

        boolean purge(long now) {
            boolean changed = items.removeIf(e -> !e.pinned && now >= e.time + DAY);
            if (changed) save();
            return changed;
        }

        private void save() {
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int i = 0; i < size(); i++) {
                Entry e = items.get(i);
                edit.putString("text" + i, e.text).putLong("time" + i, e.time).putBoolean("pin" + i, e.pinned);
            }
            edit.apply();
        }
    }

    static final class Phrases {
        static final int LIMIT = 100;
        private final SharedPreferences store;
        private final List<String> items = new ArrayList<>();

        Phrases(SharedPreferences store) {
            this.store = store;
            int n = Math.min(LIMIT, store.getInt("count", -1));
            if (n < 0) {
                Collections.addAll(items, "谢谢", "好的", "收到");
                save();
            } else {
                for (int i = 0; i < n; i++) {
                    String text = store.getString("text" + i, null);
                    if (valid(text, 500)) items.add(text);
                }
            }
        }

        int size() { return items.size(); }
        String text(int i) { return items.get(i); }
        boolean add(String text) {
            if (size() >= LIMIT || !valid(text, 500)) return false;
            items.add(text);
            save();
            return true;
        }
        boolean edit(int i, String text) {
            if (!valid(text, 500)) return false;
            items.set(i, text);
            save();
            return true;
        }
        void delete(int i) { items.remove(i); save(); }

        private void save() {
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int i = 0; i < size(); i++) edit.putString("text" + i, text(i));
            edit.apply();
        }
    }
}
