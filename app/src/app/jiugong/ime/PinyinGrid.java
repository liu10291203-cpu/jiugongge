package app.jiugong.ime;

/** Geometry inside the existing keyboard padding. Round shared edges only at layout time. */
final class PinyinGrid {
    static final int COLUMNS = 5, ROWS = 4;
    private static final int EDGE_DP = 4, GAP_DP = 5, SIDE_DP = 50;
    private static final int BASE_AVAILABLE_DP = 360 - 2 * EDGE_DP - (COLUMNS - 1) * GAP_DP;
    private final float inset, gap, shortWidth;
    private final int pitch, rowGap;
    private float width, sideWidth, digitWidth;

    PinyinGrid(int pitch, float density) {
        this(pitch, density, false);
    }

    PinyinGrid(int pitch, float density, boolean english) {
        this.pitch = pitch;
        // The parent has already rounded its padding. Keep the 4dp outer edge exact.
        inset = EDGE_DP * density - Math.round(KeyboardGrid.PAD_DP * density);
        gap = GAP_DP * density;
        shortWidth = 36 * density;
        rowGap = Math.round((english ? 6 : 2.5f) * density);
    }

    void setWidth(int paddedAreaWidth) {
        width = paddedAreaWidth;
        float available = width - 2 * inset - (COLUMNS - 1) * gap;
        sideWidth = available * SIDE_DP / BASE_AVAILABLE_DP;
        digitWidth = (available - 2 * sideWidth) / (COLUMNS - 2);
    }

    float numberLeft(int col) {
        return left(col, false);
    }

    float numberRight(int col) {
        return right(col, false);
    }

    float left(int col, boolean bottom) {
        if (col == 0) return inset;
        if (col == COLUMNS - 1) return width - inset - sideWidth;
        float start = inset + sideWidth + gap;
        if (!bottom) return start + (col - 1) * (digitWidth + gap);
        if (col == 1) return start;
        if (col == 2) return start + shortWidth + gap;
        return width - inset - sideWidth - shortWidth - gap;
    }

    float right(int col, boolean bottom) {
        if (col == COLUMNS - 1) return width - inset;
        return left(col + 1, bottom) - gap;
    }

    int top(int row) { return row * pitch + rowGap / 2; }
    int keyHeight() { return pitch - rowGap; }
    int sideHeight() { return 3 * pitch - rowGap; }
    // Dividers are overlays inside the scrolling cells and take no extra height.
    int cellHeight(int index) { return KeyboardGrid.sideHeight(sideHeight(), index, 0); }
}
