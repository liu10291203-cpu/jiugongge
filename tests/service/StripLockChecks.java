package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.Arrays;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;
import static app.jiugong.ime.Build058Checks.choose;

/** Replay only visible strip choices against the real host decoder. */
final class StripLockChecks {
    private static int failures;

    private static void expect(boolean ok, String label) {
        if (ok) check(true, label);
        else {
            failures++;
            System.out.println("FAIL " + label);
        }
    }

    private static boolean shown(String word) {
        return Arrays.asList(Keyboard.shown).contains(word);
    }

    private static void literals() {
        lookup("649426");
        choose("ni");
        choose("9");
        expect(shown("你好") && "ni'9'hao".equals(Keyboard.display), "数字锁对照保留两侧拼音");
        tap("退格");
        finishLookup();
        choose("W");
        expect("ni'W'426".equals(Keyboard.raw) && "ni'426".equals(EngineWorker.input)
                && shown("你好") && "ni'W'hao".equals(Keyboard.display), "中间大写只占原键，两侧拼音仍能解码");
        tap("候选切换");
        expect(Keyboard.expandedWords.contains("你好"), "中间大写不截断展开候选");
        tap("词/你好");
        expect("你W好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "整词提交时按原位插入一次大写");

        lookup("64'9'426");
        choose("ni");
        choose("W");
        choose("hao");
        tap("词/你");
        expect("你".equals(Keyboard.staged) && "W'hao".equals(Keyboard.raw)
                && Keyboard.locks == 2, "分词后选短候选保留后段大写和音锁");
        if (EngineWorker.pending != null) finishLookup();
        tap("退格");
        finishLookup();
        expect("ni'W'hao".equals(Keyboard.raw) && Keyboard.staged.isEmpty()
                && Keyboard.allLocked && shown("你好"), "撤销分段恢复手动分词两侧的锁及候选");
        tap("词/你");
        if (EngineWorker.pending != null) finishLookup();
        tap("词/好");
        expect("你W好".contentEquals(ime.text), "分段上屏大写跟随第二段且不重复");

        lookup("649");
        choose("ni");
        choose("W");
        expect(shown("你") && "ni'W".equals(Keyboard.display), "末尾大写仍允许选前段汉字");
        tap("词/你");
        expect("你".equals(Keyboard.staged) && "W".equals(Keyboard.raw), "选前段不吞末尾大写");
        tap("回车");
        expect("你W".contentEquals(ime.text), "回车保留单独剩余的大写锁");
    }

    private static void learning(WordFrequency data) {
        for (int i = 0; i < 3; i++) {
            data.add("你\tni");
            data.add("你好\tni hao");
            data.add("ni");
        }
        lookup("64");
        choose("N");
        tap("候选切换");
        expect(!shown("你") && !Keyboard.expandedWords.contains("你"), "大写占去首键后已学单字不能复用该键");
        expect(shown("ni"), "完整键位已学英文仍能跨字母锁匹配");
        tap("词/ni");
        expect("ni".contentEquals(ime.text), "英文整串消费不再插入大写前缀");
        lookup("64");
        choose("6");
        expect(!shown("ni") && !shown("你"), "数字锁仍排除覆盖该位的英文和汉字");
        lookup("64426");
        choose("ni");
        choose("H");
        tap("候选切换");
        expect(!shown("你好") && !Keyboard.expandedWords.contains("你好"), "已学整词不能把大写 H 再作为 hao 的首键");
        expect(shown("你"), "截止在大写之前的前缀仍可选择");
        tap("退格");
        finishLookup();
        expect(shown("你好") && "ni'426".equals(Keyboard.raw), "解除大写后恢复完整键位候选");
    }

    private static void slide() {
        lookup("74");
        choose("S");
        tap("长按/H");
        expect("SH".equals(Keyboard.raw), "滑选另一键的大写保留左列已锁 S");
        tap("回车");
        expect("SH".contentEquals(ime.text), "滑选转换后回车提交可见字母");
        lookup("746");
        choose("P");
        expect("P'ho".equals(Keyboard.display), "锁定 P 后 46 补全为后的 ho 两键");
        tap("长按/R");
        expect("RHO".equals(Keyboard.raw), "同键滑选仍按明确选择覆盖该键，保留可见的 HO");
        lookup("74");
        choose("S");
        tap("长按/4");
        expect("74".equals(Keyboard.raw), "滑选数字仍按原键转换整串");
    }

    static void run() {
        failures = 0;
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        boolean english = InputSettings.ENGLISH.read(settings);
        boolean learning = InputSettings.LEARNING.read(settings);
        data.clear();
        InputSettings.ENGLISH.save(settings, false);
        InputSettings.LEARNING.save(settings, false);
        literals();
        slide();
        InputSettings.ENGLISH.save(settings, true);
        InputSettings.LEARNING.save(settings, true);
        learning(data);
        data.clear();
        InputSettings.LEARNING.save(settings, learning);
        InputSettings.ENGLISH.save(settings, english);
        fresh();
        if (failures != 0) throw new AssertionError("左列锁音失败 " + failures);
    }
}
