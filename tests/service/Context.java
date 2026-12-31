package android.content;

public class Context {
    public android.os.Vibrator vibrator;

    public <T> T getSystemService(Class<T> type) {
        return type.cast(vibrator);
    }
}
