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
    private final float startX, startY;
    private final int slop;
    private boolean entered;
    private int selected;

    SelectionStrip(String labels, int keyboardWidth, int center, int bottom, int cell, int height,
                   float startX, float startY, int slop) {
        this.labels = labels;
        this.startX = startX;
        this.startY = startY;
        this.slop = slop;
        width = Math.min(keyboardWidth, Math.min(7, labels.length()) * cell);
        this.height = Math.min(height, bottom);
        left = Math.max(0, Math.min(keyboardWidth - width, center - width / 2));
        top = bottom - this.height;
        selected = labels.length() / 2;
    }

    int edge(int i) { return left + width * i / labels.length(); }
    int selected() { return selected; }

    void move(float x, float y) {
        // A stationary release (also on a clamped edge key) selects the default.
        // Once the finger enters the strip only its actual vertical span is active.
        if (y >= top && y < top + height) entered = true;
        else if (entered || Math.abs(y - startY) > slop) {
            selected = -1;
            return;
        }
        selected = labels.length() / 2;
        if (!entered && Math.abs(x - startX) <= slop) return;
        selected = 0;
        while (selected + 1 < labels.length() && x >= edge(selected + 1)) selected++;
    }

    String finish(float x, float y) {
        move(x, y);
        if (selected < 0) return null;
        return (labels.length() == 3 ? "英文长按/" : "长按/") + labels.charAt(selected);
    }
}
