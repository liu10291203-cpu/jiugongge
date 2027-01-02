package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

/** Main-thread models. Each collection owns a separate MODE_PRIVATE preference file. */
final class LocalTexts {
    static final String CLIPS = "clipboard", PHRASES = "phrases";

    static boolean withinLimit(String text, int limit) {
        return text != null && !text.isEmpty() && text.length() <= 2 * limit
                && text.codePointCount(0, text.length()) <= limit;
    }

    private static boolean space(char value) {
        return Character.isWhitespace(value) || Character.isSpaceChar(value);
    }

    static boolean validPhrase(String text) {
        if (!withinLimit(text, 500)) return false;
        for (int i = 0; i < text.length(); i++) {
            if (!space(text.charAt(i))) return true;
        }
        return false;
    }

    static final class History {
        static final int LIMIT = 100;
        static final int MAX_CHARS = 10_000;
        static final class Entry {
            final String text;
            Entry(String text) { this.text = text; }
        }
        private final SharedPreferences store;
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
            reload();
        }

        void reload() {
            items.clear();
            int n = Math.min(LIMIT, store.getInt("count", 0));
            for (int i = 0; i < n; i++) {
                String text = store.getString("text" + i, null);
                if (withinLimit(text, MAX_CHARS)) items.add(new Entry(text));
            }
            SharedPreferences.Editor migration = null;
            for (String key : store.getAll().keySet()) {
                if (!key.matches("pin[0-9]+")) continue;
                if (migration == null) migration = store.edit();
                migration.remove(key);
            }
            if (migration != null) migration.apply();
        }

        int size() { return items.size(); }
        String text(int i) { return items.get(i).text; }

        Entry entry(int i) { return items.get(i); }
        int indexOf(Entry target) { return items.indexOf(target); }

        // null means success. A listener may have reordered or evicted this entry mid-edit.
        String edit(Entry target, String text) {
            if (text.isEmpty()) return "内容不能为空";
            if (!withinLimit(text, MAX_CHARS)) return "每条最多 1 万字";
            int i = indexOf(target);
            if (i < 0) return "原条目已移除，请取消编辑";
            items.remove(i);
            insert(new Entry(text));
            return null;
        }

        boolean add(String text) { return add(text, true); }

        boolean add(String text, boolean promote) {
            if (!withinLimit(text, MAX_CHARS)) return false;
            for (int i = 0; i < size(); i++) {
                if (text.equals(text(i))) {
                    if (promote) used(entry(i));
                    return true;
                }
            }
            if (size() == LIMIT) items.remove(LIMIT - 1);
            insert(new Entry(text));
            return true;
        }

        private void insert(Entry entry) {
            items.add(0, entry);
            save();
        }

        void used(Entry target) {
            int index = indexOf(target);
            if (index > 0) insert(items.remove(index));
        }

        void delete(int i) {
            if (i < 0 || i >= items.size()) return;
            items.remove(i);
            save();
        }
        // Both clear entry points must also prevent catch-up of the old system clip.
        long clearedAt() { return store.getLong("cleared_at", 0); }
        private Runnable onClear;
        void onClear(Runnable listener) { onClear = listener; }

        void clear() {
            items.clear();
            store.edit().clear().putInt("count", 0).putLong("cleared_at", System.currentTimeMillis()).apply();
            if (onClear != null) onClear.run();
        }

        private void save() {
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int i = 0; i < size(); i++) {
                Entry e = items.get(i);
                edit.putString("text" + i, e.text);
            }
            edit.apply();
        }
    }

    static final class Phrases {
        static final int LIMIT = 100;
        private static final String[] DEFAULTS = {"谢谢", "好的", "收到"};
        static final String INVALID = "请输入 2–8 个拼音字母，或留空";
        static final class Entry {
            final String text, abbr;

            Entry(String text, String abbr) {
                this.text = text;
                this.abbr = abbr;
            }
        }

        private final SharedPreferences store;
        private final List<Entry> items = new ArrayList<>();
        private final Map<String, List<Entry>> byKeys = new HashMap<>();

        Phrases(SharedPreferences store) {
            this.store = store;
            reload();
        }

        static boolean modified(SharedPreferences store) {
            int count = store.getInt("count", -1);
            if (count < 0) return false;
            if (count != DEFAULTS.length) return true;
            Map<String, ?> stored = store.getAll();
            for (int index = 0; index < count; index++) {
                if (!DEFAULTS[index].equals(stored.get("text" + index))
                        || !storedAbbreviation(stored.get("abbr" + index)).isEmpty()) return true;
            }
            return false;
        }

        void reload() {
            items.clear();
            int n = Math.min(LIMIT, store.getInt("count", -1));
            if (n < 0) {
                for (String text : DEFAULTS) items.add(new Entry(text, ""));
                save();
            } else {
                Map<String, ?> stored = store.getAll();
                for (int i = 0; i < n; i++) {
                    String text = store.getString("text" + i, null);
                    if (!validPhrase(text)) continue;
                    items.add(new Entry(text, storedAbbreviation(stored.get("abbr" + i))));
                }
                reindex();
            }
        }

        static String storedAbbreviation(Object raw) {
            String abbreviation = raw instanceof String ? normalize((String) raw) : "";
            return abbreviation == null ? "" : abbreviation;
        }

        static String normalize(String raw) {
            int start = 0, end = raw.length();
            while (start < end && space(raw.charAt(start))) start++;
            while (end > start && space(raw.charAt(end - 1))) end--;
            if (start == end) return "";
            if (end - start < 2 || end - start > 8) return null;
            // Check before lowercasing: the Kelvin sign (U+212A) also becomes 'k'.
            for (int index = start; index < end; index++) {
                char letter = raw.charAt(index);
                if ((letter < 'a' || letter > 'z') && (letter < 'A' || letter > 'Z')) return null;
            }
            return raw.substring(start, end).toLowerCase(Locale.ROOT);
        }

        private static String keys(String abbr) {
            StringBuilder digits = new StringBuilder();
            for (int index = 0; index < abbr.length(); index++) digits.append(InitialFallback.keyOf(abbr.charAt(index)));
            return digits.toString();
        }

        private void reindex() {
            byKeys.clear();
            for (Entry item : items) {
                if (!item.abbr.isEmpty()) byKeys.computeIfAbsent(keys(item.abbr), code -> new ArrayList<>()).add(item);
            }
            byKeys.replaceAll((code, entries) -> Collections.unmodifiableList(entries));
        }

        boolean hasAbbreviations() { return !byKeys.isEmpty(); }
        List<Entry> matches(String digits) { return byKeys.getOrDefault(digits, Collections.emptyList()); }

        String hint(String raw, int editing) {
            String abbr = normalize(raw);
            if (abbr == null) return INVALID;
            if (abbr.isEmpty()) return "";
            String digits = keys(abbr);
            int duplicates = 0;
            boolean sameKeys = false;
            for (Entry item : matches(digits)) {
                if (editing >= 0 && item == items.get(editing)) continue;
                if (item.abbr.equals(abbr)) duplicates++;
                else sameKeys = true;
            }
            String result = abbr + " · " + digits;
            if (duplicates > 0) result += "\n已有 " + duplicates + " 条同缩写";
            if (sameKeys) result += "\n按键相同，打字时会同时出现";
            return result;
        }

        int size() { return items.size(); }
        Entry entry(int index) { return items.get(index); }
        String text(int index) { return items.get(index).text; }
        String abbr(int index) { return items.get(index).abbr; }
        boolean add(String text) { return add(text, ""); }
        boolean add(String text, String raw) {
            String abbr = normalize(raw);
            if (size() >= LIMIT || !validPhrase(text) || abbr == null) return false;
            items.add(new Entry(text, abbr));
            save();
            return true;
        }
        boolean edit(int index, String text) {
            return index >= 0 && index < size() && edit(index, text, abbr(index));
        }
        boolean edit(int index, String text, String raw) {
            String abbr = normalize(raw);
            if (index < 0 || index >= size() || !validPhrase(text) || abbr == null) return false;
            items.set(index, new Entry(text, abbr));
            save();
            return true;
        }
        int move(Entry target, int delta) {
            int from = items.indexOf(target), to = from + delta;
            if (from < 0 || (delta != -1 && delta != 1) || to < 0 || to >= size()) return from;
            Collections.swap(items, from, to);
            save();
            return to;
        }

        Runnable delete(int index) {
            if (index < 0 || index >= items.size()) return null;
            Entry removed = items.remove(index);
            save();
            return () -> {
                if (size() >= LIMIT) return;
                items.add(Math.min(index, size()), removed);
                save();
            };
        }

        private void save() {
            reindex();
            SharedPreferences.Editor edit = store.edit().clear().putInt("count", size());
            for (int index = 0; index < size(); index++) {
                edit.putString("text" + index, text(index));
                if (!abbr(index).isEmpty()) edit.putString("abbr" + index, abbr(index));
            }
            edit.apply();
        }
    }
}
