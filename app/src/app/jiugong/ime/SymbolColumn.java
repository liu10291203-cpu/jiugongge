package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

final class SymbolColumn extends InputSettings.Setting {
    static final int LIMIT = 25;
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

    @Override boolean modified(SharedPreferences settings) {
        return !Arrays.equals(defaults, read(settings));
    }

    Editor edit(SharedPreferences settings) { return new Editor(settings); }

    final class Editor {
        private final SharedPreferences settings;
        private final List<String> values = new ArrayList<>();
        final List<String> items = Collections.unmodifiableList(values);
        int selected = -1;

        private Editor(SharedPreferences settings) {
            this.settings = settings;
            Collections.addAll(values, read(settings));
        }

        String heading() { return title + " " + values.size() + "/" + LIMIT; }

        Set<String> categories() { return Collections.unmodifiableSet(library.keySet()); }

        List<String> grid(String category) { return library.get(category); }

        void select(int index) {
            if (index >= 0 && index < values.size()) selected = index;
        }

        boolean canMove(int delta) {
            return selected >= 0 && selected + delta >= 0 && selected + delta < values.size();
        }

        void move(int delta) {
            if (!canMove(delta)) return;
            Collections.swap(values, selected, selected + delta);
            selected += delta;
            save();
        }

        String delete() {
            if (selected < 0) return "请先选择符号";
            if (values.size() == 1) return "至少保留一个符号";
            values.remove(selected);
            selected = -1;
            save();
            return null;
        }

        String add(String symbol) {
            if (!allowed.contains(symbol)) return "无效符号";
            if (values.contains(symbol)) return "已有此符号";
            if (values.size() >= LIMIT) return "已满 " + LIMIT + " 个，请先删一个";
            values.add(symbol);
            selected = values.size() - 1;
            save();
            return null;
        }

        void reset() {
            SymbolColumn.this.reset(settings);
            values.clear();
            Collections.addAll(values, defaults);
            selected = -1;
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
