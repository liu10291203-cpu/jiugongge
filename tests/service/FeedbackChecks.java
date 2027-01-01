package app.jiugong.ime;

import android.content.SharedPreferences;
import android.os.Build;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.io.File;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import static app.jiugong.ime.ServiceTest.check;

final class FeedbackChecks {
    public static void main(String[] args) throws Exception {
        run();
        System.out.println("FeedbackTest passed=" + ServiceTest.count);
    }

    static void run() throws Exception {
        pressFeedback();
        strongFeedback();
        KeyFeedback keys = new KeyFeedback(new SharedPreferences(), effect -> {});
        check(keys.allowSound(0) && !keys.allowSound(49) && keys.allowSound(50)
                && !keys.allowSound(99) && keys.allowSound(100), "仅声音共用 50ms 节流，被丢弃的声音不延长间隔");

        KeyFeedback.Preview preview = new KeyFeedback.Preview();
        check(!preview.finish(0) && preview.change(10, 0) && !preview.change(25, 79)
                && preview.change(100, 80) && !preview.change(100, 180) && !preview.finish(180),
                "预览只对新档触发，80ms 边界放行，已预览松手不重播");
        check(preview.change(10, 200) && !preview.change(25, 220) && !preview.change(100, 230)
                && preview.finish(240) && !preview.finish(240), "松手仅补一次被节流的最终档");
        check(!preview.change(25, 319) && preview.change(10, 320) && !preview.finish(320),
                "下一次拖动从上次补震起计满 80ms 才预览");
        check(preview.change(10, 400) && !preview.change(25, 401) && !preview.change(10, 402)
                && !preview.finish(403), "滑回刚预览的档位不补震");
        check(preview.change(100, 600) && !preview.change(25, 601) && !preview.change(0, 602)
                && !preview.finish(603), "松手在关档时丢弃待预览强度");

        SharedPreferences settings = new SharedPreferences();
        InputSettings.Size vibration = InputSettings.VIBRATION;
        InputSettings.Flag sound = InputSettings.SOUND;
        require(vibration.read(settings) == 100 && !sound.read(settings) && settings.writes == 0,
                "按键默认增强强档、声音关，读取不写入");
        sound.save(settings, true);
        vibration.save(settings, 0);
        check(vibration.read(settings) == 0 && vibration.modified(settings) && sound.modified(settings),
                "震动关和声音开相互独立");
        vibration.reset(settings);
        require(vibration.read(settings) == 100 && sound.read(settings), "单项恢复增强震动不改声音");
        vibration.save(settings, 100);
        sound.reset(settings);
        check(!sound.read(settings) && vibration.read(settings) == 100, "单项恢复声音不改震动");
        sound.save(settings, true);
        check(!InputSettings.resetAll(settings, false) && sound.read(settings) && vibration.read(settings) == 100
                && InputSettings.resetAll(settings, true) && settings.getAll().isEmpty(), "全局恢复经确认移除两项按键设置");

        Element manifest = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new File("app/AndroidManifest.xml")).getDocumentElement();
        NodeList nodes = manifest.getElementsByTagName("*");
        int permissions = 0;
        for (int index = 0; index < nodes.getLength(); index++) {
            Element node = (Element) nodes.item(index);
            if (node.getTagName().startsWith("uses-permission")) {
                permissions++;
                check("android.permission.VIBRATE".equals(node.getAttribute("android:name")), "清单仅允许震动权限");
            }
        }
        check(permissions == 1 && manifest.getElementsByTagName("uses-feature").getLength() == 0,
                "只声明一个权限，不要求设备具有马达");
    }

    private static void strongFeedback() {
        SharedPreferences settings = new SharedPreferences();
        InputSettings.Size amplitude = InputSettings.STRONG_AMPLITUDE;
        View key = new View();
        key.context = new android.content.Context();
        android.os.Vibrator motor = new android.os.Vibrator();
        key.context.vibrator = motor;
        new KeyFeedback(settings, effect -> {}).bindStrip(key);
        key.touch(MotionEvent.ACTION_DOWN);
        android.os.VibrationEffect initial = motor.last;
        check(initial.amplitude == 255 && initial.duration == 18 && key.calls == 0, "默认强档按下时发出 18ms 最大振幅脉冲");
        key.touch(MotionEvent.ACTION_UP);
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.calls == 2 && motor.last == initial, "相同振幅复用强档脉冲且抬手不补震");
        check(key.context.lookups == 1, "连续按键复用震动服务句柄");
        check(amplitude.save(settings, "87") && !amplitude.save(settings, "0") && !amplitude.save(settings, "256")
                && !amplitude.save(settings, "1.5") && amplitude.read(settings) == 87, "振幅只接收 1 至 255 的整数");
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.last != initial && motor.last.amplitude == 87 && motor.last.duration == 18, "自定义振幅下次按下生效");
        amplitude.save(settings, "1");
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.last.amplitude == 1, "最小正振幅可用");
        motor.adjustable = false;
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.last.amplitude == android.os.VibrationEffect.DEFAULT_AMPLITUDE, "不支持调幅时使用设备默认振幅");
        motor.adjustable = true;
        motor.denied = true;
        key.touch(MotionEvent.ACTION_DOWN);
        check(key.calls == 1 && key.preset == HapticFeedbackConstants.VIRTUAL_KEY, "强震动被拒绝时回退按键预设");
        motor.denied = false;
        motor.present = false;
        key.touch(MotionEvent.ACTION_DOWN);
        check(key.calls == 2, "无马达时安全回退");
        motor.present = true;
        InputSettings.VIBRATION.save(settings, 25);
        int count = motor.calls;
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.calls == count && key.calls == 3, "标准档不受自定义振幅影响");
        amplitude.reset(settings);
        check(amplitude.read(settings) == 255 && InputSettings.VIBRATION.read(settings) == 25, "振幅可单独恢复默认");
        amplitude.save(settings, 123);
        InputSettings.resetAll(settings, true);
        key.touch(MotionEvent.ACTION_DOWN);
        check(motor.last.amplitude == 255 && settings.getAll().isEmpty(), "恢复全部默认包含强档振幅");
    }

    private static void pressFeedback() {
        SharedPreferences settings = new SharedPreferences();
        int[] heard = {0};
        KeyFeedback keys = new KeyFeedback(settings, effect -> heard[0] += effect);
        View key = new View();
        keys.bind(key, 7, (v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                check(key.calls == 1, "按下事件交给手势前已同步调用系统震动");
            return true;
        });
        check(key.touch(MotionEvent.ACTION_DOWN) && key.preset == HapticFeedbackConstants.VIRTUAL_KEY
                && !key.audio && !key.haptics && heard[0] == 0, "默认按下即用键盘预设，保留手势消费结果，禁用自动反馈");
        key.touch(MotionEvent.ACTION_MOVE);
        key.touch(MotionEvent.ACTION_UP);
        check(key.calls == 1, "移动和松手不补震");

        InputSettings.SOUND.save(settings, true);
        keys = new KeyFeedback(settings, effect -> heard[0] += effect);
        keys.bindStrip(key);
        check(!key.touch(MotionEvent.ACTION_DOWN) && key.calls == 2 && heard[0] == 0,
                "滑选键重新绑定后快速按下仍当场震动，声音等确认");
        key.touch(MotionEvent.ACTION_UP);
        keys.sound(7);
        check(key.calls == 2 && heard[0] == 7, "滑选确认只播声音");
        key.touch(MotionEvent.ACTION_DOWN);
        key.touch(MotionEvent.ACTION_CANCEL);
        check(key.calls == 3 && heard[0] == 7, "声音节流期间再次按下也立即震动，取消不补响");
        key.clickable = false;
        key.touch(MotionEvent.ACTION_DOWN);
        check(key.calls == 3, "不可点击不震动");
        key.clickable = true;
        keys.bind(key, 7, null);
        int sdk = Build.VERSION.SDK_INT;
        try {
            InputSettings.SOUND.save(settings, false);
            for (int api : new int[]{24, 27, 35}) {
                Build.VERSION.SDK_INT = api;
                int[] presets = {-1, HapticFeedbackConstants.CLOCK_TICK,
                        api < 27 ? HapticFeedbackConstants.KEYBOARD_TAP : HapticFeedbackConstants.KEYBOARD_PRESS,
                        HapticFeedbackConstants.VIRTUAL_KEY};
                for (int level = 0; level < presets.length; level++) {
                    int stored = KeyFeedback.strength(level);
                    InputSettings.VIBRATION.save(settings, stored);
                    int before = key.calls;
                    key.touch(MotionEvent.ACTION_DOWN);
                    key.touch(MotionEvent.ACTION_CANCEL);
                    check(KeyFeedback.level(stored) == level && key.calls == before + (level == 0 ? 0 : 1)
                            && (level == 0 || key.preset == presets[level]), "系统按键预设 " + api + " 档 " + level);
                }
            }
        } finally {
            Build.VERSION.SDK_INT = sdk;
        }
        check(KeyFeedback.level(5) == 1 && KeyFeedback.level(25) == 2 && KeyFeedback.level(95) == 3,
                "旧设置按强度分档，保留原默认值");
        KeyFeedback soundOnly = new KeyFeedback(settings, effect -> heard[0] += effect);
        InputSettings.SOUND.save(settings, true);
        InputSettings.VIBRATION.save(settings, 0);
        soundOnly.bind(key, 3, null);
        int before = key.calls;
        key.touch(MotionEvent.ACTION_DOWN);
        check(key.calls == before && heard[0] == 10, "关档不震动，按键声音仍可独立播放");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
