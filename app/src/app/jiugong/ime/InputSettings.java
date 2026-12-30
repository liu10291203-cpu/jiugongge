package app.jiugong.ime;

import android.content.SharedPreferences;

final class InputSettings {
    static final String RESTORE = "restore_pinyin";
    static final String LIMIT = "learning_limit";
    private static final int DEFAULT = 5;
    static final Size ROW_HEIGHT = new Size("keyboard_row_height", KeyboardGrid.rowDp(false), 50, 78);
    static final Size CANDIDATE_SIZE = new Size("candidate_size", 22, 16, 30);

    static final class Size {
        private final String key;
        private final int fallback;
        final int min, max;

        private Size(String key, int fallback, int min, int max) {
            this.key = key;
            this.fallback = fallback;
            this.min = min;
            this.max = max;
        }

        int read(SharedPreferences settings) {
            try {
                return Math.max(min, Math.min(max, settings.getInt(key, fallback)));
            } catch (ClassCastException invalid) {
                return fallback;
            }
        }

        boolean save(SharedPreferences settings, String input) {
            int value = digits(input, max);
            if (value < 0) return false;
            settings.edit().putInt(key, Math.max(min, value)).apply();
            return true;
        }

        void reset(SharedPreferences settings) {
            settings.edit().remove(key).apply();
        }
    }

    static int rowDp(int portrait, boolean wide) {
        return wide ? Math.round(portrait * (float) KeyboardGrid.rowDp(true) / ROW_HEIGHT.fallback) : portrait;
    }

    static int expandedSp(int candidateSp) {
        return Math.round(candidateSp * 20f / CANDIDATE_SIZE.fallback);
    }

    static int limit(SharedPreferences settings) {
        try {
            int n = settings.getInt(LIMIT, DEFAULT);
            return n >= 0 && n <= 50 ? n : DEFAULT;
        } catch (ClassCastException invalid) {
            return DEFAULT;
        }
    }

    static boolean saveLimit(SharedPreferences settings, String input) {
        int value = digits(input, 51);
        if (value < 0 || value > 50) return false;
        settings.edit().putInt(LIMIT, value).apply();
        return true;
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
