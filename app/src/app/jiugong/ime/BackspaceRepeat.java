package app.jiugong.ime;

import java.util.function.Consumer;

/** Shared touch timer. Only the first deletion is a discrete keystroke. */
final class BackspaceRepeat implements Runnable {
    static final String TICK = "自动退格";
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
        send(action);
    }

    void stop() {
        touching = null;
        active = false;
        cancel.accept(this);
    }

    private void send(String action) {
        keys.key(action);
        if (active) schedule.post(this, 72);
    }

    @Override public void run() {
        if (active) send(tick);
    }
}
