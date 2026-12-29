package app.jiugong.ime;

/** Pixel arithmetic for the two scrollable reading rows. */
final class StripMetrics {
    private StripMetrics() {}

    // Keep natural widths if everything fits. Otherwise expose real text, not just padding.
    static void peek(int viewport, int[] widths, int[] ink, int glyph) {
        int total = 0;
        for (int width : widths) total += width;
        if (total <= viewport || widths.length < 2 || viewport <= 0) return;
        int target = 0, extra = 0;
        int left = widths[0];
        for (int i = 1; i < widths.length; i++) {
            int half = Math.max(1, Math.min(glyph, ink[i]) / 2);
            int padding = (widths[i] - ink[i]) / 2;
            int visible = viewport - left;
            if (visible < padding + half) {
                // An unusually long first word is ellipsized so the next one can still peek out.
                if (i == 1) widths[0] = Math.max(1, viewport - padding - half);
                break;
            }
            if (visible <= widths[i] - padding - half) return;
            target = i;
            extra = visible - widths[i] / 2;
            left += widths[i];
        }
        for (int i = 0; i < target; i++)
            widths[i] += extra * (i + 1) / target - extra * i / target;
    }

    static int end(int content, int viewport) { return Math.max(0, content - viewport); }

    /** Preserve an offset through multiple updates before the next layout pass. */
    static final class Position {
        private int offset;
        private boolean pending, follow;

        void save(boolean same, boolean startAtEnd, int current, int range) {
            if (same && pending) return;
            pending = true;
            offset = same ? current : 0;
            follow = same ? current >= range && (range > 0 || startAtEnd) : startAtEnd;
        }

        int restore(int current, int range) {
            if (!pending) return current;
            pending = false;
            return follow ? range : Math.min(range, Math.max(0, offset));
        }
    }
    static boolean ellipsis(int offset) { return offset > 0; }
    static float progress(int offset, int range) {
        return range <= 0 ? 0 : Math.max(0f, Math.min(1f, offset / (float) range));
    }

    static final class Gesture {
        private float down;
        private boolean moved;
        void start(float x) { down = x; moved = false; }
        void move(float x, int slop) { moved |= Math.abs(x - down) > slop; }
        boolean dragged() { return moved; }
    }
}
