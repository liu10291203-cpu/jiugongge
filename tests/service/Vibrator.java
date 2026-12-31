package android.os;

public class Vibrator {
    public boolean adjustable = true, present = true, denied;
    public VibrationEffect last;
    public int calls;

    public boolean hasVibrator() { return present; }
    public boolean hasAmplitudeControl() { return adjustable; }
    public void vibrate(VibrationEffect effect) {
        if (denied) throw new SecurityException();
        last = effect;
        calls++;
    }
}
