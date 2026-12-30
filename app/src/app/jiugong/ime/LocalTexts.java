package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

/** Main-thread models. Each collection owns a separate MODE_PRIVATE preference file. */
final class LocalTexts {
    static final String CLIPS = "clipboard", PHRASES = "phrases";

    private static boolean withinLimit(String text, int limit) {
        return text != null && !text.isEmpty() && text.length() <= 2 * limit
                && text.codePointCount(0, text.length()) <= limit;
    }

    private static boolean validPhrase(String text) {
        if (!withinLimit(text, 500)) return false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (!Character.isWhitespace(c) && !Character.isSpaceChar(c)) return true;
        }
        return false;
    }

    static final class History {
        private static final int LIMIT = 100;
        static final int MAX_CHARS = 10_000;
        static final class Entry {
            final String text;
            final boolean pinned;
            Entry(String text, boolean pinned) {
                this.text = text;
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
                if (withinLimit(text, MAX_CHARS)) items.add(new Entry(text, store.getBoolean("pin" + i, false)));
            }
        }

        int size() { return items.size(); }
        String text(int i) { return items.get(i).text; }
        boolean pinned(int i) { return items.get(i).pinned; }

        Entry entry(int i) { return items.get(i); }
        int indexOf(Entry target) { return items.indexOf(target); }

        // null means success. A listener may have reordered or evicted this entry mid-edit.
        String edit(Entry target, String text) {
            if (text.isEmpty()) return "内容不能为空";
            if (!withinLimit(text, MAX_CHARS)) return "每条最多 1 万字";
            int i = indexOf(target);
            if (i < 0) return "原条目已移除，请取消编辑";
            items.set(i, new Entry(text, target.pinned));
            save();
            return null;
        }

        boolean add(String text) {
            if (!withinLimit(text, MAX_CHARS)) return false;
            for (int i = 0; i < size(); i++) {
                if (text.equals(text(i))) {
                    // Opening the keyboard and then the panel often reads the same clip twice.
                    if (i == 0 || (!pinned(i) && pinned(i - 1))) return true;
                    insert(items.remove(i));
                    return true;
                }
            }
            if (size() == LIMIT) {
                if (pinned(LIMIT - 1)) return false;
                items.remove(LIMIT - 1);
            }
            insert(new Entry(text, false));
            return true;
        }

        private void insert(Entry entry) {
            int i = 0;
            if (!entry.pinned) while (i < size() && pinned(i)) i++;
            items.add(i, entry);
            save();
        }

        void toggle(int i) {
            if (i < 0 || i >= items.size()) return;
            Entry old = items.remove(i);
            insert(new Entry(old.text, !old.pinned));
        }
        void delete(int i) {
            if (i < 0 || i >= items.size()) return;
            items.remove(i);
            save();
        }
        void clear() { items.clear(); save(); }

        private void save() {
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int i = 0; i < size(); i++) {
                Entry e = items.get(i);
                edit.putString("text" + i, e.text).putBoolean("pin" + i, e.pinned);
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
                    if (validPhrase(text)) items.add(text);
                }
            }
        }

        int size() { return items.size(); }
        String text(int i) { return items.get(i); }
        boolean add(String text) {
            if (size() >= LIMIT || !validPhrase(text)) return false;
            items.add(text);
            save();
            return true;
        }
        boolean edit(int i, String text) {
            if (i < 0 || i >= items.size() || !validPhrase(text)) return false;
            items.set(i, text);
            save();
            return true;
        }
        Runnable delete(int index) {
            if (index < 0 || index >= items.size()) return null;
            String removed = items.remove(index);
            save();
            return () -> {
                if (size() >= LIMIT) return;
                items.add(Math.min(index, size()), removed);
                save();
            };
        }

        private void save() {
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int i = 0; i < size(); i++) edit.putString("text" + i, text(i));
            edit.apply();
        }
    }
}
