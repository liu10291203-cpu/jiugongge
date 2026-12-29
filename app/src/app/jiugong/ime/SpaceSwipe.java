package app.jiugong.ime;

/** Keep the unused distance across motion events. A drag never becomes a tap again. */
final class SpaceSwipe {
    static final String LEFT = "左移", RIGHT = "右移";
    private final int step;
    private final Keyboard.Listener listener;
    private float anchor, downY;
    private boolean active, dragged, composing;

    SpaceSwipe(int step, Keyboard.Listener listener) {
        this.step = step;
        this.listener = listener;
    }

    void start(float x, float y, boolean composing) {
        active = true;
        dragged = false;
        anchor = x;
        downY = y;
        this.composing = composing;
    }

    boolean move(float x, float y) {
        if (!active) return false;
        float dx = x - anchor;
        float dy = Math.abs(y - downY);
        if (!dragged && dy >= step && dy > Math.abs(dx)) {
            cancel();
            return false;
        }
        int steps = (int) (dx / step);
        if (steps != 0) {
            dragged = true;
            anchor += steps * step;
            if (!composing) {
                for (int i = 0; i < Math.abs(steps); ++i)
                    listener.key(steps > 0 ? RIGHT : LEFT);
            }
        }
        return !dragged;
    }

    boolean finish(float x, float y) {
        boolean tap = move(x, y);
        cancel();
        return tap;
    }

    void cancel() { active = false; }
}
