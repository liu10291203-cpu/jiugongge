package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

final class InputSettings {
    static final String LAYOUT = "keyboard_layout.";
    static final String TOOLBAR = "toolbar_order";
    static final String RESTORE = "restore_pinyin";
    static final String LIMIT = "learning_limit";
    static final Flag UPPER = new Flag("auto_upper", true);
    static final Flag NEURAL = new Flag("neural_rerank", true);
    static final Flag BEAM = new Flag("full_sentence_beam", true);
    static final Flag ENGLISH = new Flag("t9_english", true);
    static final Flag RESTORE_PINYIN = new Flag(RESTORE, true);
    static final Flag DELETE_SWIPE = new Flag("delete_swipe", true);
    static final Flag AUTO_CALCULATE = new Flag("auto_calculate", true);
    static final Flag QUICK_SYMBOLS = new Flag("quick_symbols", true);
    static final Flag SOUND = new Flag("key_sound", false);
    static final Size VIBRATION = new Size("key_vibration", 100, 0, 100);
    static final Size STRONG_AMPLITUDE = new Size("strong_amplitude", 255, 1, 255, false);
    // Device-specific holdout gate and opt-in never travel with a backup.
    static final Flag CALIBRATED = new Flag("cal_enabled", false);
    static final Flag MEMORY = new Flag("commit_memory", true);
    static final Flag LEARNING = new Flag(WordFrequency.ENABLED, true);
    static final Size ROW_HEIGHT = new Size("keyboard_row_height", KeyboardGrid.rowDp(false), 50, 78);
    static final Size CANDIDATE_HEIGHT = new Size("candidate_height", CandidateBox.COLLAPSED_HEIGHT_DP, 40, 80);
    static final Size CANDIDATE_SIZE = new Size("candidate_size", 22, 16, 30);
    static final Size PROMOTIONS = new Size(LIMIT, 5, 0, 50, false);
    static final Size PROMOTE_WORD = new Size("promote_word", 2, 1, 5);
    static final Size THRESHOLD = new Size("learning_threshold", 1, 1, 10);
    static final SymbolColumn CHINESE_SYMBOLS = new SymbolColumn("chinese_symbols", "中文符号", Punctuation.items());
    static final SymbolColumn NUMBER_SYMBOLS = new SymbolColumn("number_symbols", "数字符号", KeyboardGrid.numberSide(false));
    private static final Setting[] ALL = {UPPER, ENGLISH, BEAM, NEURAL, RESTORE_PINYIN, DELETE_SWIPE, AUTO_CALCULATE, QUICK_SYMBOLS, LEARNING, MEMORY,
            ROW_HEIGHT, CANDIDATE_HEIGHT, CANDIDATE_SIZE, VIBRATION, STRONG_AMPLITUDE, SOUND, PROMOTIONS, THRESHOLD, PROMOTE_WORD,
            CHINESE_SYMBOLS, NUMBER_SYMBOLS};

    static Setting find(String key) {
        for (Setting item : ALL) if (item.key.equals(key)) return item;
        return null;
    }

    static boolean resetAll(SharedPreferences settings, boolean confirmed) {
        if (!confirmed) return false;
        SharedPreferences.Editor editor = settings.edit();
        for (Setting setting : ALL) editor.remove(setting.key);
        editor.remove(TOOLBAR).remove("log_detailed").remove("log_detailed_until");
        for (String name : settings.getAll().keySet()) if (name.startsWith(LAYOUT)) editor.remove(name);
        editor.apply();
        return true;
    }

    static final class Tools {
        static final List<String> LIBRARY = Collections.unmodifiableList(Arrays.asList(
                "菜单", "剪贴板", "常用语", "选择", "收起", "键盘调节", "功能速览", "设置", "清除剪贴板历史", "清除最近符号", "标记问题"));
        private final SharedPreferences settings;
        private final List<String> order = new ArrayList<>();
        private final Set<String> hidden = new HashSet<>();

        Tools(SharedPreferences settings) {
            this.settings = settings;
            String value;
            try { value = settings.getString(TOOLBAR, null); }
            catch (ClassCastException invalid) { value = null; }
            if (value != null && value.length() <= 128 && parse(value)) return;
            order.clear();
            hidden.clear();
            order.addAll(LIBRARY.subList(0, 5));
        }

        static boolean required(String name) { return "菜单".equals(name) || "收起".equals(name); }

        // Hidden shortcuts keep their slot; removed ones have no entry.
        private boolean parse(String value) {
            for (String item : value.split(",", -1)) {
                boolean off = item.startsWith("-");
                String name = off ? item.substring(1) : item;
                if (!LIBRARY.contains(name) || order.contains(name) || (off && required(name))) return false;
                order.add(name);
                if (off) hidden.add(name);
            }
            return order.contains("菜单") && order.contains("收起");
        }

        List<String> added() { return Collections.unmodifiableList(order); }
        List<String> visible() {
            List<String> result = new ArrayList<>(order);
            result.removeAll(hidden);
            return result;
        }

        List<String> shortcuts() {
            List<String> items = visible();
            items.removeIf(Tools::required);
            return items;
        }

        void addFirst(String name) {
            if (!LIBRARY.contains(name) || required(name)) return;
            List<String> items = shortcuts();
            if (items.contains(name)) return;
            if (!hidden.remove(name)) order.add(order.indexOf(items.isEmpty() ? "收起" : items.get(0)), name);
            items.add(0, name);
            saveSlots(items);
        }

        void add(String name) {
            if (!LIBRARY.contains(name) || order.contains(name)) return;
            order.add(name);
            save();
        }

        void remove(String name) {
            if (required(name) || !order.remove(name)) return;
            hidden.remove(name);
            save();
        }

        void show(String name, boolean on) {
            if (!order.contains(name) || required(name)) return;
            if (on ? hidden.remove(name) : hidden.add(name)) save();
        }

        void move(String name, String destination, boolean visibleOnly) {
            moveWithin(visibleOnly ? visible() : order, name, destination);
        }

        void moveShortcut(String name, String destination) {
            moveWithin(shortcuts(), name, destination);
        }

        private void moveWithin(List<String> items, String name, String destination) {
            int to = items.indexOf(destination);
            if (to < 0 || to == items.indexOf(name) || !items.remove(name)) return;
            items.add(to, name);
            saveSlots(items);
        }

        private void saveSlots(List<String> items) {
            // Only rewrite the slots in this view; hidden and pinned entries stay put.
            if (items != order) {
                int next = 0;
                for (int i = 0; i < order.size(); i++)
                    if (items.contains(order.get(i))) order.set(i, items.get(next++));
            }
            save();
        }

        static int previewSlot(int i, int from, int to) {
            if (i == from) return to;
            if (i >= to && i < from) return i + 1;
            if (i > from && i <= to) return i - 1;
            return i;
        }

        private void save() {
            StringBuilder value = new StringBuilder();
            for (String name : order) {
                if (value.length() != 0) value.append(',');
                if (hidden.contains(name)) value.append('-');
                value.append(name);
            }
            settings.edit().putString(TOOLBAR, value.toString()).apply();
        }
    }

    abstract static class Setting {
        final String key;

        Setting(String key) { this.key = key; }

        abstract boolean modified(SharedPreferences settings);

        void reset(SharedPreferences settings) {
            settings.edit().remove(key).apply();
        }
    }

    static final class Flag extends Setting {
        private final boolean fallback;

        private Flag(String key, boolean fallback) {
            super(key);
            this.fallback = fallback;
        }

        boolean read(SharedPreferences settings) {
            try {
                return settings.getBoolean(key, fallback);
            } catch (ClassCastException invalid) {
                return fallback;
            }
        }

        void save(SharedPreferences settings, boolean checked) {
            settings.edit().putBoolean(key, checked).apply();
        }

        @Override boolean modified(SharedPreferences settings) { return read(settings) != fallback; }
    }

    static final class Size extends Setting {
        final int fallback, min, max;
        private final boolean clamp;

        private Size(String key, int fallback, int min, int max) {
            this(key, fallback, min, max, true);
        }

        private Size(String key, int fallback, int min, int max, boolean clamp) {
            super(key);
            this.fallback = fallback;
            this.min = min;
            this.max = max;
            this.clamp = clamp;
        }

        int read(SharedPreferences settings) {
            try {
                int value = settings.getInt(key, fallback);
                if (!clamp && (value < min || value > max)) return fallback;
                return Math.max(min, Math.min(max, value));
            } catch (ClassCastException invalid) {
                return fallback;
            }
        }

        boolean save(SharedPreferences settings, String input) {
            int value = digits(input, clamp ? max : max + 1);
            return value >= 0 && save(settings, value);
        }

        boolean save(SharedPreferences settings, int value) {
            if (!clamp && (value < min || value > max)) return false;
            settings.edit().putInt(key, Math.max(min, Math.min(max, value))).apply();
            return true;
        }

        int editHeight(SharedPreferences settings, String input, boolean finished) {
            int value = digits(input, max + 1);
            int current = read(settings);
            if (value < 0 || (!finished && (value < min || value > max))) return current;
            int next = Math.max(min, Math.min(max, value));
            if (next != current) save(settings, next);
            return next;
        }

        @Override boolean modified(SharedPreferences settings) { return read(settings) != fallback; }
    }

    static int rowDp(int portrait, boolean wide) {
        return wide ? Math.round(portrait * (float) KeyboardGrid.rowDp(true) / ROW_HEIGHT.fallback) : portrait;
    }

    static int expandedSp(int candidateSp) {
        return Math.round(candidateSp * 20f / CANDIDATE_SIZE.fallback);
    }

    static int limit(SharedPreferences settings) {
        return PROMOTIONS.read(settings);
    }

    static boolean saveLimit(SharedPreferences settings, String input) {
        return PROMOTIONS.save(settings, input);
    }

    private static int digits(String input, int ceiling) {
        if (input.isEmpty()) return -1;
        int value = 0;
        for (int index = 0; index < input.length(); index++) {
            char digit = input.charAt(index);
            if (digit < '0' || digit > '9') return -1;
            value = Math.min(ceiling, value * 10 + (digit - '0'));
        }
        return value;
    }
}
