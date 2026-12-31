package app.jiugong.ime;

final class DeleteSwipe {
    static final String DELETE = "上滑删除", UNDO = "下滑撤回";
    interface Area {
        boolean contains(float touchX, float touchY, int margin);
    }
    private enum State { IDLE, PRESS, REPEAT, DRAG, DELETE, UNDO }
    private final int slop, threshold, margin;
    private State state = State.IDLE;
    private float downX, downY;
    private int width, height;
    private Area area;
    private boolean leftKey;
    private String face = "";

    DeleteSwipe(int slop, int minimum, int margin) {
        this.slop = slop;
        threshold = Math.max(minimum, 2 * slop);
        this.margin = margin;
    }

    boolean start(float touchX, float touchY, int width, int height) {
        return start(touchX, touchY, width, height, null);
    }

    boolean start(float touchX, float touchY, int width, int height, Area area) {
        this.width = width;
        this.height = height;
        this.area = area;
        if (!contains(touchX, touchY, 0)) {
            cancel();
            return false;
        }
        face = "";
        downX = touchX;
        downY = touchY;
        leftKey = false;
        state = State.PRESS;
        return true;
    }

    boolean longPress() {
        if (state != State.PRESS) return false;
        if (leftKey) {
            cancel();
            return false;
        }
        state = State.REPEAT;
        return true;
    }

    boolean repeating() { return state == State.REPEAT; }
    boolean tracking() { return state != State.IDLE && !repeating(); }
    String face() { return face; }

    static boolean inBox(float touchX, float touchY, int width, int height, int margin) {
        if (margin == 0) return touchX >= 0 && touchY >= 0 && touchX < width && touchY < height;
        float outsideX = Math.max(0, Math.max(-touchX, touchX - width));
        float outsideY = Math.max(0, Math.max(-touchY, touchY - height));
        return outsideX * outsideX + outsideY * outsideY <= margin * margin;
    }

    private boolean contains(float touchX, float touchY, int tolerance) {
        return area == null ? inBox(touchX, touchY, width, height, tolerance) : area.contains(touchX, touchY, tolerance);
    }

    void move(float touchX, float touchY) {
        if (state == State.IDLE || repeating()) return;
        leftKey |= !contains(touchX, touchY, 0);
        float dx = Math.abs(touchX - downX), dy = Math.abs(touchY - downY);
        if (state == State.PRESS && dx * dx + dy * dy <= slop * slop) return;
        state = State.DRAG;
        if (!contains(touchX, touchY, margin) || dy < 1.5f * dx || dy == 0) face = "×";
        else if (dy < threshold) face = touchY < downY ? "↑" : "↓";
        else if (touchY < downY) {
            state = State.DELETE;
            face = "↑删";
        } else {
            state = State.UNDO;
            face = "↓撤";
        }
    }

    String finish(float touchX, float touchY) {
        move(touchX, touchY);
        String action = null;
        if (contains(touchX, touchY, margin)) {
            if (state == State.PRESS) action = "退格";
            if (state == State.DELETE) action = DELETE;
            if (state == State.UNDO) action = UNDO;
        }
        cancel();
        return action;
    }

    void cancel() {
        state = State.IDLE;
        area = null;
        face = "";
    }
}
