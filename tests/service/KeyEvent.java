package android.view;

public final class KeyEvent {
    public static final int ACTION_DOWN = 0, ACTION_UP = 1, META_SHIFT_ON = 1, META_CTRL_ON = 4096;
    public static final int KEYCODE_DPAD_UP = 19, KEYCODE_DPAD_DOWN = 20, KEYCODE_DPAD_LEFT = 21,
            KEYCODE_DPAD_RIGHT = 22, KEYCODE_A = 29, KEYCODE_ENTER = 66, KEYCODE_DEL = 67,
            KEYCODE_MOVE_HOME = 122, KEYCODE_MOVE_END = 123, KEYCODE_NUMPAD_ENTER = 160;
    public final int action, code, meta;
    private final int repeat;
    public int getRepeatCount() { return repeat; }
    public KeyEvent(long downTime, long eventTime, int action, int code, int repeat, int meta) {
        this.action = action;
        this.code = code;
        this.meta = meta;
        this.repeat = repeat;
    }
}
