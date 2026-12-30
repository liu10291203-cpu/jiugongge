package app.jiugong.ime;

import android.content.SharedPreferences;

final class InputSettings {
    static final String RESTORE = "restore_pinyin";
    static final String LIMIT = "learning_limit";
    private static final int DEFAULT = 5;

    static int limit(SharedPreferences settings) {
        try {
            int n = settings.getInt(LIMIT, DEFAULT);
            return n >= 0 && n <= 50 ? n : DEFAULT;
        } catch (ClassCastException invalid) {
            return DEFAULT;
        }
    }

    static boolean saveLimit(SharedPreferences settings, String input) {
        if (input.isEmpty()) return false;
        int n = 0;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch < '0' || ch > '9') return false;
            n = n * 10 + (ch - '0');
            if (n > 50) return false;
        }
        settings.edit().putInt(LIMIT, n).apply();
        return true;
    }
}
