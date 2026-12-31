package app.jiugong.ime;

import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.os.Build;
import android.os.SystemClock;
import android.os.VibrationAttributes;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

final class AndroidFeedback {
    private final Context context;
    private final SharedPreferences settings;
    private final KeyFeedback throttle = new KeyFeedback();

    AndroidFeedback(Context context) {
        this.context = context;
        settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    void press(int effect) {
        if (!throttle.allowPress(SystemClock.uptimeMillis())) return;
        vibrate(context, InputSettings.VIBRATION.read(settings));
        if (InputSettings.SOUND.read(settings)) play(effect);
    }

    @SuppressWarnings("deprecation")
    static void vibrate(Context context, int strength) {
        if (strength <= 0) return;
        try {
            Vibrator vibrator;
            if (Build.VERSION.SDK_INT >= 31) {
                VibratorManager manager = context.getSystemService(VibratorManager.class);
                vibrator = manager == null ? null : manager.getDefaultVibrator();
            } else {
                vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
            }
            if (vibrator == null || !vibrator.hasVibrator()) return;
            if (Build.VERSION.SDK_INT < 26) {
                vibrator.vibrate(KeyFeedback.duration(strength, false));
                return;
            }
            boolean adjustable = vibrator.hasAmplitudeControl();
            VibrationEffect pulse = VibrationEffect.createOneShot(KeyFeedback.duration(strength, adjustable),
                    adjustable ? KeyFeedback.amplitude(strength) : VibrationEffect.DEFAULT_AMPLITUDE);
            if (Build.VERSION.SDK_INT >= 33) {
                vibrator.vibrate(pulse, new VibrationAttributes.Builder().setUsage(VibrationAttributes.USAGE_TOUCH).build());
            } else {
                vibrator.vibrate(pulse);
            }
        } catch (RuntimeException unavailable) {
        }
    }

    private void play(int effect) {
        try {
            AudioManager audio = context.getSystemService(AudioManager.class);
            if (audio == null || muted(audio)) return;
            audio.playSoundEffect(effect, -1.0f);
        } catch (RuntimeException unavailable) {
        }
    }

    private boolean muted(AudioManager audio) {
        try {
            int mode = audio.getRingerMode();
            if (mode == AudioManager.RINGER_MODE_SILENT || mode == AudioManager.RINGER_MODE_VIBRATE) return true;
        } catch (RuntimeException unknown) {
        }
        try {
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            return notifications != null && notifications.getCurrentInterruptionFilter()
                    == NotificationManager.INTERRUPTION_FILTER_NONE;
        } catch (RuntimeException unknown) {
            return false;
        }
    }
}
