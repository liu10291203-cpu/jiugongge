package app.jiugong.ime;

import android.content.SharedPreferences;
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
        mapping(0, 0, 0, 0);
        mapping(5, 11, 32, 13);
        mapping(25, 14, 54, 17);
        mapping(100, 24, 255, 32);
        check(KeyFeedback.amplitude(Integer.MAX_VALUE) == 255 && KeyFeedback.amplitude(-5) == 0,
                "异常强度上限钳制，下限关闭");
        KeyFeedback keys = new KeyFeedback();
        check(keys.allowPress(0) && !keys.allowPress(49) && keys.allowPress(50)
                && !keys.allowPress(99) && keys.allowPress(100), "按键共用 50ms 节流，被丢弃的按键不延长间隔");

        KeyFeedback.Preview preview = new KeyFeedback.Preview();
        check(!preview.finish(0) && preview.change(5, 0) && !preview.change(10, 79)
                && preview.change(15, 80) && !preview.change(15, 180) && !preview.finish(180),
                "预览只对新档触发，80ms 边界放行，已预览松手不重播");
        check(preview.change(25, 200) && !preview.change(35, 220) && !preview.change(40, 230)
                && preview.finish(240) && !preview.finish(240), "松手仅补一次被节流的最终档");
        check(!preview.change(45, 319) && preview.change(50, 320) && !preview.finish(320),
                "下一次拖动从上次补震起计满 80ms 才预览");
        check(preview.change(5, 400) && !preview.change(10, 401) && !preview.change(5, 402)
                && !preview.finish(403), "滑回刚预览的档位不补震");
        check(preview.change(50, 600) && !preview.change(45, 601) && !preview.change(0, 602)
                && !preview.finish(603), "松手在关档时丢弃待预览强度");

        SharedPreferences settings = new SharedPreferences();
        InputSettings.Size vibration = InputSettings.VIBRATION;
        InputSettings.Flag sound = InputSettings.SOUND;
        check(vibration.read(settings) == 25 && !sound.read(settings) && settings.writes == 0,
                "按键默认震动 25、声音关，读取不写入");
        sound.save(settings, true);
        vibration.save(settings, 0);
        check(vibration.read(settings) == 0 && vibration.modified(settings) && sound.modified(settings),
                "震动关和声音开相互独立");
        vibration.reset(settings);
        check(vibration.read(settings) == 25 && sound.read(settings), "单项恢复震动不改声音");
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

    private static void mapping(int strength, int duration, int amplitude, int fallback) {
        check(KeyFeedback.duration(strength, true) == duration && KeyFeedback.amplitude(strength) == amplitude
                && KeyFeedback.duration(strength, false) == fallback, "震动时长、振幅及无调幅降级：" + strength);
    }
}
