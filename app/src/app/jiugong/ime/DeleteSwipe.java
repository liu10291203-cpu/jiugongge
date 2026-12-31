package app.jiugong.ime;

final class DeleteSwipe {
    static final String DELETE = "上滑删除", UNDO = "下滑撤回";
    private enum State { IDLE, PRESS, REPEAT, DRAG, DELETE, UNDO }
    private final int slop, threshold, margin;
    private State state = State.IDLE;
    private float downX, downY;
    private int width, height;
    private boolean leftKey;
    private String face = "";

    DeleteSwipe(int slop, int minimum, int margin) {
        this.slop = slop;
        threshold = Math.max(minimum, 2 * slop);
        this.margin = margin;
    }

    boolean start(float touchX, float touchY, int width, int height) {
        cancel();
        if (touchX < 0 || touchY < 0 || touchX >= width || touchY >= height) return false;
        this.width = width;
        this.height = height;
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
    String face() { return face; }

    private boolean near(float touchX, float touchY) {
        float outsideX = Math.max(0, Math.max(-touchX, touchX - width));
        float outsideY = Math.max(0, Math.max(-touchY, touchY - height));
        return outsideX * outsideX + outsideY * outsideY <= margin * margin;
    }

    void move(float touchX, float touchY) {
        if (state == State.IDLE || repeating()) return;
        leftKey |= touchX < 0 || touchY < 0 || touchX >= width || touchY >= height;
        float dx = Math.abs(touchX - downX), dy = Math.abs(touchY - downY);
        if (state == State.PRESS && dx * dx + dy * dy <= slop * slop) return;
        state = State.DRAG;
        if (!near(touchX, touchY) || dy < 1.5f * dx || dy == 0) face = "×";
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
        if (near(touchX, touchY)) {
            if (state == State.PRESS) action = "退格";
            if (state == State.DELETE) action = DELETE;
            if (state == State.UNDO) action = UNDO;
        }
        cancel();
        return action;
    }

    void cancel() {
        state = State.IDLE;
        face = "";
    }
}
