package android.os;

public final class Handler {
    public static Runnable pending;
    public Handler(Looper looper) {}
    public void removeCallbacks(Runnable task) {
        if (task == pending) pending = null;
    }
    public boolean postDelayed(Runnable task, long delay) {
        if (delay <= 0 || pending != null) throw new AssertionError("expiry schedule");
        pending = task;
        return true;
    }
}
