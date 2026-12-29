package app.jiugong.ime;

/** English keys and horizontal edges in half-pitches. The four rows share PinyinGrid's vertical geometry. */
final class EnglishGrid {
    private static final String[] LETTERS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[][] HOLDS = {
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"-", "/", ":", ";", "(", ")", "~", "'", "\""},
            {"@", "-", "#", "&", "?", "!", "…"}
    };

    static int letterCount(int row) { return LETTERS[row].length(); }

    static String letter(int row, int index, boolean upper) {
        char c = LETTERS[row].charAt(index);
        return String.valueOf(upper ? Character.toUpperCase(c) : c);
    }

    static String hold(int row, int index) { return HOLDS[row][index]; }

    private static final int[][] EDGES = {
            {0, 2, 4, 6, 8, 10, 12, 14, 16, 18, 20},
            {1, 3, 5, 7, 9, 11, 13, 15, 17, 19},
            {0, 3, 5, 7, 9, 11, 13, 15, 17, 20},
            {0, 3, 5, 7, 13, 15, 17, 20}
    };
    private final float inset, gap;
    private float halfPitch;

    EnglishGrid(float density) {
        inset = 4 * density - Math.round(KeyboardGrid.PAD_DP * density);
        gap = 5 * density;
    }

    void setWidth(int paddedAreaWidth) {
        // Include the last virtual gap. At 360dp one step is 17.85dp, so
        // spans of 2, 3 and 6 steps minus one gap give 30.7, 48.55 and 102.1.
        halfPitch = (paddedAreaWidth - 2 * inset + gap) / 20;
    }

    static int columns(int row) { return EDGES[row].length - 1; }

    float left(int row, int col) { return inset + EDGES[row][col] * halfPitch; }

    float right(int row, int col) { return left(row, col + 1) - gap; }
}
