package app.jiugong.ime;

/** Geometry inside the existing keyboard padding. Round shared edges only at layout time. */
final class PinyinGrid {
    static final int COLUMNS = 5, ROWS = 4;
    private static final int SIDE_DP = 48, DIGIT_DP = 71;
    private final float inset, gap, shortWidth;
    private final int pitch, rowGap;
    private float width, sideWidth, digitWidth, numberWidth;

    PinyinGrid(int pitch, float density) {
        this.pitch = pitch;
        // The parent has already rounded its padding. Keep the 4dp outer edge exact.
        inset = 4 * density - Math.round(KeyboardGrid.PAD_DP * density);
        gap = 5 * density;
        shortWidth = 44 * density;
        rowGap = Math.round(6 * density);
    }

    void setWidth(int paddedAreaWidth) {
        width = paddedAreaWidth;
        // At 360dp the keys share 332dp. Scale the 48:71 columns together on other screens.
        float available = width - 2 * inset - (COLUMNS - 1) * gap;
        float scale = available / (SIDE_DP + 4 * DIGIT_DP);
        sideWidth = SIDE_DP * scale;
        digitWidth = DIGIT_DP * scale;
        // The number page uses the same 48:71 columns, with four 71dp cells at 360dp.
        numberWidth = digitWidth;
    }

    float numberLeft(int col) {
        return col == 0 ? inset : inset + sideWidth + gap + (col - 1) * (numberWidth + gap);
    }

    float numberRight(int col) {
        return numberLeft(col) + (col == 0 ? sideWidth : numberWidth);
    }

    float left(int col, boolean bottom) {
        if (col == 0) return inset;
        if (col == COLUMNS - 1) return width - inset - digitWidth;
        float start = inset + sideWidth + gap;
        if (!bottom) return start + (col - 1) * (digitWidth + gap);
        if (col == 1) return start;
        if (col == 2) return start + shortWidth + gap;
        return width - inset - digitWidth - shortWidth - gap;
    }

    float right(int col, boolean bottom) {
        if (col == 0) return inset + sideWidth;
        if (col == COLUMNS - 1) return width - inset;
        float left = left(col, bottom);
        if (!bottom) return left + digitWidth;
        if (col == 1 || col == 3) return left + shortWidth;
        return left + bottomSpaceWidth();
    }

    private float bottomSpaceWidth() {
        float available = width - 2 * inset - (COLUMNS - 1) * gap;
        return available - sideWidth - digitWidth - 2 * shortWidth;
    }

    int top(int row) { return row * pitch + rowGap / 2; }
    int keyHeight() { return pitch - rowGap; }
    int sideHeight() { return 3 * pitch - rowGap; }
    // Dividers are overlays inside the scrolling cells and take no extra height.
    int cellHeight(int index) { return KeyboardGrid.sideHeight(sideHeight(), index, 0); }
}
