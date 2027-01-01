package app.jiugong.ime;

import java.util.Locale;

/** Hit testing and drawing share the same pixel edges in keyboard coordinates. */
final class SelectionStrip {
    static String nine(char digit) {
        String letters = InitialFallback.letters(digit);
        return letters.toUpperCase(Locale.ROOT) + digit + letters;
    }

    static String english(String letter, String hint) {
        return letter.toUpperCase(Locale.ROOT) + hint + letter.toLowerCase(Locale.ROOT);
    }

    final String labels;
    final int left, top, width, height;
    private final float startX;
    private final int slop, minY, maxY, hysteresis;
    private boolean tracking, finished;
    private int selected;

    SelectionStrip(String labels, int keyboardWidth, int center, int bottom, int cell, int height,
                   float startX, int slop, int keyBottom, int cancelMargin, int hysteresis) {
        this.labels = labels;
        this.startX = startX;
        this.slop = slop;
        this.hysteresis = hysteresis;
        width = Math.min(keyboardWidth, Math.min(7, labels.length()) * cell);
        this.height = Math.min(height, bottom);
        left = Math.max(0, Math.min(keyboardWidth - width, center - width / 2));
        top = bottom - this.height;
        minY = top - cancelMargin;
        maxY = keyBottom + cancelMargin;
        selected = labels.length() / 2;
    }

    int edge(int i) { return left + width * i / labels.length(); }
    int selected() { return selected; }

    void move(float x, float y) {
        if (finished) return;
        if (y < minY || y > maxY) {
            tracking = false;
            selected = -1;
            return;
        }
        // The default may be far from the finger on a shifted edge strip.
        if (!tracking && Math.abs(x - startX) <= slop) {
            selected = labels.length() / 2;
            return;
        }
        // First movement maps directly. Subsequent moves must clear the
        // previous cell's edge, including on the final ACTION_UP.
        if (tracking && x >= edge(selected) - hysteresis && x < edge(selected + 1) + hysteresis) return;
        tracking = true;
        selected = 0;
        while (selected + 1 < labels.length() && x >= edge(selected + 1)) selected++;
    }

    String finish(float x, float y) {
        if (finished) return null;
        move(x, y);
        finished = true;
        if (selected < 0) return null;
        return (labels.length() == 3 ? "英文长按/" : "长按/") + labels.charAt(selected);
    }
}
