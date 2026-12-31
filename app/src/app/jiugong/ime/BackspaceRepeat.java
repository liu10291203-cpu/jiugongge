package app.jiugong.ime;

import java.util.function.Consumer;

/** Shared touch timer. Each scheduled deletion is one backspace. */
final class BackspaceRepeat implements Runnable {
    static final String TICK = "自动退格";
    static final String FIRST = "连删开始", END = "连删结束";
    interface Schedule { void post(Runnable task, long delayMillis); }
    private final Keyboard.Listener keys;
    private final Schedule schedule;
    private final Consumer<Runnable> cancel;
    private boolean active;
    private Object touching;
    private String tick;

    BackspaceRepeat(Keyboard.Listener keys, Schedule schedule, Consumer<Runnable> cancel) {
        this.keys = keys;
        this.schedule = schedule;
        this.cancel = cancel;
    }

    void down(Object key) {
        stop();
        touching = key;
    }

    boolean move(Object key, float x, float y, int width, int height) {
        if (key != touching) return false;
        if (x >= 0 && x < width && y >= 0 && y < height) return true;
        stop();
        return false;
    }

    void longPress(Object key) {
        longPress(key, "退格");
    }

    void longPress(Object key, String action) {
        if (key != touching || key == null) {
            stop();
            keys.key(action);
            return;
        }
        if (active) return;
        active = true;
        tick = "退格".equals(action) ? TICK : action;
        send(TICK.equals(tick) ? FIRST : action);
    }

    void stop() {
        boolean ending = active && TICK.equals(tick);
        touching = null;
        active = false;
        cancel.accept(this);
        if (ending) keys.key(END);
    }

    private void send(String action) {
        keys.key(action);
        if (active) schedule.post(this, 72);
    }

    @Override public void run() {
        if (active) send(tick);
    }
}
