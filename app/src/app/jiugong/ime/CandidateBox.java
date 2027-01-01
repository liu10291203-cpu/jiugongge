package app.jiugong.ime;

/** State and layout arithmetic shared by the keyboard and host tests. */
final class CandidateBox {
    static final int MIN_WORD_DP = 46;
    static final int PINYIN_ROW_DP = 18;
    static final int CANDIDATE_ROW_DP = 32;
    static final int COLLAPSED_HEIGHT_DP = PINYIN_ROW_DP + CANDIDATE_ROW_DP;
    static final int EXPANDED_HEADER_DP = 44;
    static final int EXPANDED_ROW_DP = 44;
    static final int ERASE_WIDTH_DP = 64, ERASE_HEIGHT_DP = 52, ERASE_MARGIN_DP = 6;

    static int pinyinRowDp(int heightDp) {
        return Math.round(heightDp * (float) PINYIN_ROW_DP / COLLAPSED_HEIGHT_DP);
    }

    private boolean expanded, canExpand;
    java.util.Set<String> pairedEnglish = java.util.Collections.emptySet();

    void update(boolean composing, int count) {
        canExpand = composing && count > 0;
        // A lookup temporarily clears candidates. Only ending the composition closes the panel.
        if (!composing) expanded = false;
    }

    void clear() {
        pairedEnglish = java.util.Collections.emptySet();
        update(false, 0);
    }

    void toggle() {
        if (expanded || canExpand) expanded = !expanded;
    }

    boolean expanded() { return expanded; }

    static String abbreviationPreview(String text) {
        String line = text.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ')
                .replace('\u2028', ' ').replace('\u2029', ' ');
        if (line.codePointCount(0, line.length()) <= 32) return line;
        return line.substring(0, line.offsetByCodePoints(0, 32)) + "…";
    }

    static int previewWidth(int viewport, int minimum, int count) {
        return Math.max(minimum, count > 1 ? viewport - minimum : viewport);
    }

    // Use already rounded pixels so different densities cannot cause a one-pixel jump.
    static int expandedBodyHeight(int keyHeight, int padVertical, int collapsed, int header) {
        return 4 * keyHeight + padVertical + collapsed - header;
    }

    static int expandedViewport(int available, int lineHeight) {
        return available / lineHeight * lineHeight;
    }

    static int syllableViewport(int columnHeight, int keyHeight, int keyMargin) {
        return columnHeight - keyHeight - 2 * keyMargin;
    }

    static final class SyllableRows {
        final boolean scrollable;
        private final int height, extra;

        SyllableRows(int available, int count, int minimum) {
            int share = count == 0 ? 0 : available / count;
            scrollable = count > 0 && share < minimum;
            height = scrollable ? minimum : share;
            extra = count == 0 || scrollable ? 0 : available % count;
        }

        int cellHeight(int index) { return height + (index < extra ? 1 : 0); }
    }

    static int hanCount(String text) {
        int count = 0;
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN
                    || (cp >= 0x20000 && cp <= 0x323af)) count++;
            i += Character.charCount(cp);
        }
        return count;
    }

    static boolean single(String word) {
        return word.codePointCount(0, word.length()) == 1 && hanCount(word) == 1;
    }

    enum Kind { SINGLE, FLOW, FULL, PHRASE }

    static Kind kind(String word) {
        if (single(word)) return Kind.SINGLE;
        return hanCount(word) >= 4 ? Kind.FULL : Kind.FLOW;
    }

    static final class Flow {
        static final int COLUMNS = 5;
        private final int available;
        private int used, column, groupRow;
        private boolean grid;
        int left, row, width;
        boolean alternate;

        Flow(int available) { this.available = available; }

        void place(int measured, boolean startsGroup) {
            place(measured, startsGroup, Kind.FLOW);
        }

        void place(int measured, boolean startsGroup, Kind kind) {
            boolean single = kind == Kind.SINGLE;
            boolean full = kind == Kind.FULL || kind == Kind.PHRASE || (!single && measured > available / 2);
            boolean reset = startsGroup || single != grid;
            if (used > 0 && (reset || (single ? column == COLUMNS : full || used + measured > available))) {
                row++;
                used = column = 0;
            }
            if (reset) groupRow = row;
            grid = single;
            alternate = ((row - groupRow) & 1) != 0;
            left = used;
            // Round the boundaries, so the fifth column ends exactly at the right edge.
            used = single ? ++column * available / COLUMNS : full ? available : used + measured;
            width = used - left;
        }
    }
}
