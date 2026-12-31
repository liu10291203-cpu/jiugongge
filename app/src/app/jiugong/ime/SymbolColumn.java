package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

final class SymbolColumn extends InputSettings.Setting {
    static final int LIMIT = 40;
    private final String title;
    private final String[] defaults;
    private final Map<String, List<String>> library = new LinkedHashMap<>();
    private final Set<String> allowed = new HashSet<>();

    SymbolColumn(String key, String title, String[] defaults) {
        super(key);
        this.title = title;
        this.defaults = defaults;
        addCategory("默认", SymbolLayout.grid("默认"));
        for (String name : SymbolLayout.categories()) addCategory(name, SymbolLayout.grid(name));
        addCategory("原列", Arrays.asList(defaults));
    }

    private void addCategory(String name, List<String> grid) {
        Set<String> symbols = new LinkedHashSet<>(grid);
        symbols.remove("删除");
        symbols.remove("");
        if (symbols.isEmpty()) return;
        library.put(name, Collections.unmodifiableList(new ArrayList<>(symbols)));
        allowed.addAll(symbols);
    }

    boolean valid(String stored) {
        String[] values = stored.split("\n", -1);
        Set<String> unique = new HashSet<>(Arrays.asList(values));
        return values.length <= LIMIT && unique.size() == values.length && allowed.containsAll(unique);
    }

    String[] read(SharedPreferences settings) {
        String stored;
        try {
            stored = settings.getString(key, null);
        } catch (ClassCastException invalid) {
            return defaults.clone();
        }
        if (stored == null || stored.isEmpty()) return defaults.clone();
        Set<String> result = new LinkedHashSet<>();
        int start = 0;
        while (result.size() < LIMIT) {
            int end = stored.indexOf('\n', start);
            String symbol = end < 0 ? stored.substring(start) : stored.substring(start, end);
            if (!allowed.contains(symbol)) return defaults.clone();
            result.add(symbol);
            if (end < 0) break;
            start = end + 1;
        }
        return result.toArray(new String[0]);
    }

    String title() { return title; }

    @Override boolean modified(SharedPreferences settings) {
        return !Arrays.equals(defaults, read(settings));
    }

    Editor edit(SharedPreferences settings) { return new Editor(settings); }

    private static final class Deleted {
        final String value, previous, next;

        Deleted(List<String> items, int index) {
            value = items.get(index);
            previous = index > 0 ? items.get(index - 1) : null;
            next = index + 1 < items.size() ? items.get(index + 1) : null;
        }
    }

    final class Editor {
        private final SharedPreferences settings;
        private final List<String> values = new ArrayList<>();
        private final List<Deleted> deleted = new ArrayList<>();
        final List<String> items = Collections.unmodifiableList(values);

        private Editor(SharedPreferences settings) {
            this.settings = settings;
            Collections.addAll(values, read(settings));
        }

        Set<String> categories() { return Collections.unmodifiableSet(library.keySet()); }

        List<String> grid(String category) { return library.get(category); }

        boolean move(int from, int to) {
            if (from < 0 || from >= values.size() || to < 0 || to >= values.size() || from == to)
                return false;
            String value = values.remove(from);
            values.add(to, value);
            save();
            return true;
        }

        String deleteAt(int index) {
            if (index < 0 || index >= values.size()) return "请先选择符号";
            if (values.size() == 1) return "至少保留一个符号";
            deleted.add(new Deleted(values, index));
            values.remove(index);
            save();
            return null;
        }

        int pendingDeletes() { return deleted.size(); }

        void clearUndo() { deleted.clear(); }

        int undoDeletes() {
            int restored = 0;
            for (int index = deleted.size() - 1; index >= 0; index--) {
                Deleted entry = deleted.get(index);
                if (!values.remove(entry.value) && values.size() >= LIMIT) continue;
                int next = values.indexOf(entry.next);
                int previous = values.indexOf(entry.previous);
                values.add(next >= 0 ? next : previous >= 0 ? previous + 1 : values.size(), entry.value);
                restored++;
            }
            clearUndo();
            if (restored > 0) save();
            return restored;
        }

        String add(String symbol) {
            if (!allowed.contains(symbol)) return "无效符号";
            if (values.contains(symbol)) return "已有此符号";
            if (values.size() >= LIMIT) return "已满 " + LIMIT + " 个，请先删一个";
            values.add(symbol);
            save();
            return null;
        }

        void reset() {
            SymbolColumn.this.reset(settings);
            values.clear();
            Collections.addAll(values, defaults);
            clearUndo();
        }

        private void save() {
            StringBuilder stored = new StringBuilder();
            for (String symbol : values) {
                if (stored.length() > 0) stored.append('\n');
                stored.append(symbol);
            }
            settings.edit().putString(key, stored.toString()).apply();
        }
    }
}
