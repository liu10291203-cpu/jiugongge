package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.inputmethod.EditorInfo;
import static app.jiugong.ime.ServiceTest.*;

final class Build060Checks {
    static void run() {
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        InputSettings.Size height = InputSettings.ROW_HEIGHT;
        InputSettings.Size font = InputSettings.CANDIDATE_SIZE;
        check(height.read(settings) == 62 && font.read(settings) == 22, "键盘行高与候选字号默认 62、22");
        for (InputSettings.Size size : new InputSettings.Size[]{height, font}) {
            int lower = size == height ? 50 : 16;
            int upper = size == height ? 78 : 30;
            String label = size == height ? "行高" : "字号";
            for (int value = lower - 1; value <= upper + 1; value++) {
                if (!size.save(settings, String.valueOf(value))
                        || size.read(settings) != Math.min(upper, Math.max(lower, value)))
                    throw new AssertionError(label + "保存后数值不符：" + value);
            }
            check(size.read(settings) == upper, label + "逐档保存重读，包括两端及刚越界的数值");
            check(size.save(settings, "0") && size.read(settings) == lower, label + "低于下限钳到 " + lower);
            check(size.save(settings, "99999999999999999999") && size.read(settings) == upper,
                    label + "超长纯数字仍钳到 " + upper);
            check(size.save(settings, "00" + (upper - 1))
                    && size.read(ime.getSharedPreferences("settings", 0)) == upper - 1, label + "保存后重读且允许前导零");
            int before = settings.writes;
            for (String invalid : new String[]{"", " ", "-2", "1.5", "a", "22 ", "99999999999999x"}) {
                if (size.save(settings, invalid)) throw new AssertionError(label + "接受非法输入");
            }
            check(settings.writes == before && size.read(settings) == upper - 1, label + "非法输入不保存、不覆盖");
        }
        for (int portrait = 50; portrait <= 78; portrait++) {
            if (InputSettings.rowDp(portrait, false) != portrait
                    || InputSettings.rowDp(portrait, true) != (portrait * 45 + 31) / 62)
                throw new AssertionError("横竖屏行高 " + portrait);
        }
        check(InputSettings.rowDp(62, true) == 45, "全部 29 档横竖屏行高按 45/62 四舍五入，默认横屏 45");
        for (int value = 16; value <= 30; value++) {
            if (InputSettings.expandedSp(value) != (value * 20 + 11) / 22)
                throw new AssertionError("展开字号 " + value);
        }
        check(InputSettings.expandedSp(22) == 20, "全部 15 档展开候选字号按 20/22 四舍五入，默认 20");
        fresh();
        check(Keyboard.rowHeight == 77 && Keyboard.candidateSize == 29, "复用输入视图时重读两项自定义尺寸");
        ime.onWindowHidden();
        height.reset(settings);
        ime.onWindowShown();
        check(Keyboard.rowHeight == 62 && Keyboard.candidateSize == 29, "仅重显窗口也生效，恢复行高不影响字号");
        font.reset(settings);
        fresh();
        check(Keyboard.rowHeight == 62 && Keyboard.candidateSize == 22, "分别恢复默认后重开键盘读取原值");
        ime.onFinishInputView(false);
        height.save(settings, "49");
        font.save(settings, "31");
        EditorInfo info = new EditorInfo();
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT;
        ime.onStartInputView(info, false);
        check(Keyboard.rowHeight == 50 && Keyboard.candidateSize == 30,
                "不新建视图、不重启输入会话，只重开键盘即读取两项钳制值");
        font.reset(settings);
        check(height.read(settings) == 50 && font.read(settings) == 22
                && !settings.getAll().containsKey("candidate_size"), "只恢复字号不影响行高，并移除对应偏好");
        settings.edit().putInt("keyboard_row_height", 99).putInt("candidate_size", 3).apply();
        check(height.read(settings) == 78 && font.read(settings) == 16, "尺寸存储越界也按边界读取");
        settings.edit().putString("keyboard_row_height", "bad").putString("candidate_size", "bad").apply();
        check(height.read(settings) == 62 && font.read(settings) == 22, "尺寸存储类型异常回退默认");
        height.reset(settings);
        font.reset(settings);
    }
}
