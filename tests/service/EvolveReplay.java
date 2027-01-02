package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;
import static android.text.InputType.*;
import static app.jiugong.ime.AutoEvolveTest.*;
import static app.jiugong.ime.ServiceTest.*;

final class EvolveReplay {
    private static int[] replay(boolean enabled) {
        int[] scores = new int[8];
        reset();
        InputSettings.LEARNING.save(settings, enabled);
        for (int event = 0; event < 8; event++) {
            fresh();
            type("2426426", "长", "长安");
            if (data.count(AUTO) >= 3 && rank("长按") > 0 && rank("长按") <= 5) scores[0]++;
            segment();
            if (event == 0) {
                for (int burst = 0; burst < 6; burst++) {
                    fresh(); type("2426426", "长", "长安");
                    if (data.count(AUTO) >= 3) scores[1]++;
                    if (enabled && burst >= 2 && rank("长按") <= 0)
                        throw new AssertionError("达到门槛的同码词频应独立召回");
                    segment();
                }
            }
            now += DAY;
        }
        data.clear();
        for (int event = 0; event < 6; event++) {
            fresh(); type("744", SHI);
            if (rank("时") == 1) scores[2]++;
            tap("词/是"); erase(1); now += 300; type("744", SHI); tap("词/时"); waitForCommit();
            fresh(); type("64", "你", "米");
            if (rank("你") != 1) scores[3]++;
            tap("词/你"); erase(1); type("744", SHI); tap("词/时"); waitForCommit();
            now += DAY;
        }
        data.clear();
        for (int event = 0; event < 9; event++) {
            fresh(); typeLockedShi();
            if (event == 0) check(rank("市") == 4, "回放初始第四位按半权重计次：" + enabled);
            if (event >= 3 && event < 6 && rank("市") == 1) scores[4]++;
            if (event >= 6 && rank("市") == 1) scores[5]++;
            if (event < 6) { tap("词/市"); waitForCommit(); }
            else { tap("词/是"); waitForCommit(); }
            now += event == 5 ? 300 * DAY : DAY;
        }
        fresh(); typeLockedShi();
        check(rank("是") == 1 && (!enabled || data.count("是\tshi") == 3 && rank("市") == 2),
                "回放：新词满三次后领先过期历史：" + enabled);
        data.clear();
        InputSettings.THRESHOLD.save(settings, "10");
        for (int event = 0; event < 8; event++) {
            fresh(); type("64426", "你好", "你"); tap("词/你好"); type("744", SHI);
            if (rank("市") == 1 && rank("是") == 2) scores[6]++;
            tap("词/市"); waitForCommit();
            fresh(); type("744", SHI);
            if (rank("市") == 1) scores[7]++;
            tap("词/是"); waitForCommit();
            now += DAY;
        }
        int saved = data.size();
        for (int type : new int[]{TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT}) {
            EditorInfo info = new EditorInfo();
            info.inputType = type;
            if (type == TYPE_CLASS_TEXT) info.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            ime.onStartInput(info, false); ime.onStartInputView(info, false);
            if (type == TYPE_CLASS_TEXT) { type("744", SHI); tap("词/市"); }
            else tap("7", "4", "4");
            waitForCommit();
        }
        check(data.size() == saved && data.count("市\tshi") == (enabled ? 8 : 0), "回放受限输入无污染：" + enabled);
        System.out.println("REPLAY " + (enabled ? "ON " : "OFF ") + java.util.Arrays.toString(scores));
        return scores;
    }

    static void run() {
        int[] off = replay(false), on = replay(true);
        check(off[0] == 0 && on[0] == 5 && off[1] == 0 && on[1] == 0, "回放：造词前五与突发误晋升");
        check(off[2] == 0 && on[2] == 5 && off[3] == 0 && on[3] == 0, "回放：纠错首选与异码误罚");
        check(off[4] == 0 && on[4] == 3 && off[5] == 0 && on[5] == 3, "回放：近期提升，过期历史领先未满三次的新词");
        check(off[6] == 0 && on[6] == 0 && off[7] == 0 && on[7] == 0, "回放：八次相邻搭配未达十次门槛，同框和跨框均不提");
    }
}
