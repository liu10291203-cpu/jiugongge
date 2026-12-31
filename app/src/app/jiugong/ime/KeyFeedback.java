package app.jiugong.ime;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.function.IntConsumer;

final class KeyFeedback {
    // 沿用原来 0 到 100 的设置和备份，默认值 25 对应标准档。
    private static final int[] STRENGTHS = {0, 10, 25, 100};
    private final SharedPreferences settings;
    private final IntConsumer play;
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

    static void vibrate(View target, int strength) {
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
