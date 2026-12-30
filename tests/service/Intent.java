package android.content;

public final class Intent {
    public static final int FLAG_ACTIVITY_NEW_TASK = 0x10000000;
    public static final int FLAG_ACTIVITY_CLEAR_TOP = 0x04000000;
    public static final String ACTION_APPLICATION_PREFERENCES = "android.intent.action.APPLICATION_PREFERENCES";
    public final Class<?> target;
    public int flags;
    public String action;

    public Intent(Object context, Class<?> target) { this.target = target; }
    public Intent addFlags(int flags) { this.flags |= flags; return this; }
    public Intent setAction(String action) { this.action = action; return this; }
}
