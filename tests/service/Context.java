package android.content;

public class Context {
    public android.os.Vibrator vibrator;
    public int lookups;

    public <T> T getSystemService(Class<T> type) {
        lookups++;
        return type.cast(vibrator);
    }
}
