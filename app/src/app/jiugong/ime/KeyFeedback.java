package app.jiugong.ime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;

final class KeyFeedback {
    // 沿用原来 0 到 100 的设置和备份，默认强档让按下反馈明显可感。
    private static final int[] STRENGTHS = {0, 10, 25, 100};
    // Keep one cached pulse below the 20ms per-press budget.
    private static final int STRONG_DURATION_MS = 18; // 18 <= 20
    private final SharedPreferences settings;
    private final IntConsumer play;
    // A key press stays on the same keyboard Context. Resolve its vibrator once
    // instead of repeating a system-service lookup on every strong press.
    private Context vibratorContext;
    private Vibrator cachedVibrator;
    private long lastSound = -50;

    KeyFeedback(SharedPreferences settings, IntConsumer play) {
        this.settings = settings;
        this.play = play;
    }

    static int level(int strength) {
        if (strength <= 0) return 0;
        if (strength < 20) return 1;
        return strength < 65 ? 2 : 3;
    }

    static int strength(int level) { return STRENGTHS[level]; }

    static void vibrate(View target, int strength, SharedPreferences settings) {
        if (level(strength) == 3 && strong(target, settings)) return;
        standard(target, strength);
    }

    private void vibrate(View target, int strength) {
        if (level(strength) == 3 && strong(cachedVibrator(target), settings)) return;
        standard(target, strength);
    }

    private static void standard(View target, int strength) {
        int preset;
        switch (level(strength)) {
            case 1: preset = HapticFeedbackConstants.CLOCK_TICK; break;
            case 2: preset = Build.VERSION.SDK_INT >= 27 ? HapticFeedbackConstants.KEYBOARD_PRESS
                    : HapticFeedbackConstants.KEYBOARD_TAP; break;
            case 3: preset = HapticFeedbackConstants.VIRTUAL_KEY; break;
            default: return;
        }
        try {
            // 只绕过本控件为避免长按重复反馈设置的开关，保留系统触感设置。
            target.performHapticFeedback(preset, HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
        } catch (RuntimeException unavailable) {
        }
    }

    private static boolean strong(View target, SharedPreferences settings) {
        if (Build.VERSION.SDK_INT < 26) return false;
        try {
            Context context = target.getContext();
            if (context == null) return false;
            return strong(context.getSystemService(Vibrator.class), settings);
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private Vibrator cachedVibrator(View target) {
        try {
            Context context = target.getContext();
            if (context != vibratorContext) {
                vibratorContext = context;
                cachedVibrator = context == null ? null : context.getSystemService(Vibrator.class);
            }
        } catch (RuntimeException unavailable) {
            vibratorContext = null;
            cachedVibrator = null;
        }
        return cachedVibrator;
    }

    private static boolean strong(Vibrator vibrator, SharedPreferences settings) {
        try {
            if (vibrator == null || !vibrator.hasVibrator()) return false;
            int amplitude = vibrator.hasAmplitudeControl() ? InputSettings.STRONG_AMPLITUDE.read(settings)
                    : VibrationEffect.DEFAULT_AMPLITUDE;
            vibrator.vibrate(Pulse.effect(amplitude));
            return true;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    // 仅在 API 26 及以上使用。调节振幅时替换缓存，连续按键复用。
    private static final class Pulse {
        private static int lastAmplitude;
        private static VibrationEffect cached;

        static VibrationEffect effect(int amplitude) {
            if (cached == null || lastAmplitude != amplitude) {
                cached = VibrationEffect.createOneShot(STRONG_DURATION_MS, amplitude);
                lastAmplitude = amplitude;
            }
            return cached;
        }
    }

    void bind(View target, int effect, View.OnTouchListener gesture) {
        bind(target, () -> sound(effect), gesture);
    }

    // 滑选键按下即震动，确认选择后才播放按键声。
    void bindStrip(View target) { bind(target, null, null); }

    @SuppressLint("ClickableViewAccessibility")
    private void bind(View target, Runnable sound, View.OnTouchListener gesture) {
        target.setSoundEffectsEnabled(false);
        target.setHapticFeedbackEnabled(false);
        target.setOnTouchListener((button, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && button.isClickable()) {
                vibrate(button, InputSettings.VIBRATION.read(settings));
                if (sound != null) sound.run();
            }
            return gesture != null && gesture.onTouch(button, event);
        });
    }

    void sound(int effect) {
        if (allowSound(SystemClock.uptimeMillis()) && InputSettings.SOUND.read(settings)) play.accept(effect);
    }

    boolean allowSound(long now) {
        if (now - lastSound < 50) return false;
        lastSound = now;
        return true;
    }

    static final class Preview {
        private long lastTime = -80;
        private int current, played;

        boolean change(int strength, long now) {
            if (current == strength) return false;
            current = strength;
            if (strength == 0 || now - lastTime < 80) return false;
            played = strength;
            lastTime = now;
            return true;
        }

        boolean finish(long now) {
            boolean pending = current > 0 && current != played;
            if (pending) lastTime = now;
            current = played = 0;
            return pending;
        }
    }
}
