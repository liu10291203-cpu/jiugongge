package android.view.inputmethod;

public class EditorInfo {
    public String packageName;
    public int fieldId;
    public int inputType;
    public int initialSelStart = -1, initialSelEnd = -1;
    public int imeOptions;
    public String privateImeOptions;
    public static final int IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000;
    public static final int IME_MASK_ACTION = 0xff;
    public static final int IME_ACTION_NONE = 1;
    public static final int IME_ACTION_GO = 2;
    public static final int IME_ACTION_SEARCH = 3;
    public static final int IME_ACTION_SEND = 4;
    public static final int IME_ACTION_NEXT = 5;
    public static final int IME_ACTION_DONE = 6;
    public static final int IME_ACTION_PREVIOUS = 7;
    public static final int IME_FLAG_NO_ENTER_ACTION = 0x40000000;
}
