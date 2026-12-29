package app.jiugong.ime;

/** State and layout arithmetic shared by the keyboard and host tests. */
final class CandidateBox {
    static final int MIN_WORD_DP = 46;
    static final int PINYIN_ROW_DP = 20;
    static final int CANDIDATE_ROW_DP = 40;
    static final int COLLAPSED_HEIGHT_DP = PINYIN_ROW_DP + CANDIDATE_ROW_DP;
    static final int EXPANDED_HEADER_DP = 44;
    static final int EXPANDED_ROW_DP = 44;
    static final int ERASE_WIDTH_DP = 64, ERASE_HEIGHT_DP = 52, ERASE_MARGIN_DP = 6;

    private boolean expanded, canExpand;

    void update(boolean composing, int count) {
        canExpand = composing && count > 0;
        // A lookup temporarily clears candidates. Only ending the composition closes the panel.
        if (!composing) expanded = false;
    }

    void clear() { update(false, 0); }

    void toggle() {
        if (expanded || canExpand) expanded = !expanded;
    }

    boolean expanded() { return expanded; }

    // Use already rounded pixels so different densities cannot cause a one-pixel jump.
    static int expandedBodyHeight(int keyHeight, int padVertical, int collapsed, int header) {
        return 4 * keyHeight + padVertical + collapsed - header;
    }

    static int expandedViewport(int available, int lineHeight) {
        return available / lineHeight * lineHeight;
    }

    static final class Flow {
        private final int available;
        private int used;
        int left, row;

        Flow(int available) { this.available = available; }

        void place(int width, boolean startsGroup) {
            if (used > 0 && (startsGroup || used + width > available)) {
                row++;
                used = 0;
            }
            left = used;
            used += width;
        }
    }
}
