package app.jiugong.ime;

/** Dimensions shared by the keyboard and host geometry checks. */
final class KeyboardGrid {
    static final int PAD_DP = 3, BOTTOM_DP = 4, MARGIN_DP = 3;
    static final int SIDE_ROWS = 3, LABEL_SP = 16;
    private static final String[][] NUMBER_KEYS = {
            {"1", "2", "3", "退格"},
            {"4", "5", "6", "空格"},
            {"7", "8", "9", ":"},
            {"返回", "0", ".", "回车"}
    };
    private static final String[] MATH = {
            "+", "−", "×", "/", "=", "%", "(", ")", "[", "]", "<", ">", ";",
            "±", "≠", "≤", "≥", "√", "^", "÷", "*", "{", "}", "π", "∞"
    };
    private static final String[] PHONE = {"*", "#", "+", "-"};

    static String[] numberSide(boolean phone) {
        return numberSide(phone, MATH);
    }

    static String[] numberSide(boolean phone, String[] symbols) {
        int length = phone ? Math.max(PHONE.length, symbols.length) : symbols.length;
        String[] keys = java.util.Arrays.copyOf(symbols, length);
        if (phone) System.arraycopy(PHONE, 0, keys, 0, PHONE.length);
        return keys;
    }

    static String markAction(String label) { return "−".equals(label) ? "-" : label; }

    private KeyboardGrid() {}

    // Column zero belongs to the scrolling punctuation strip and the symbols key.
    static String numberAction(int row, int col) { return NUMBER_KEYS[row][col - 1]; }

    static int rowDp(boolean wide) { return wide ? 45 : 58; }

    static int toolbarDp(boolean wide, int candidateDp) { return candidateDp + (wide ? 0 : 16); }

    static int hintDp(boolean compact) { return compact ? 12 : 16; }

    static int sideHeight(int viewport, int index, int divider) {
        int available = viewport - 3 * divider;
        int i = index % 4;
        return available * (i + 1) / 4 - available * i / 4;
    }

    static float fit(float size, float textWidth, float textHeight, int width, int height) {
        float scale = Math.min((width - 2) / textWidth, height / textHeight);
        return scale >= 1 ? size : Math.max(1, (float) Math.floor(size * scale));
    }
}
