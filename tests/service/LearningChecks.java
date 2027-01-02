package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.util.*;
import static android.text.InputType.TYPE_CLASS_TEXT;
import static app.jiugong.ime.AutoEvolveTest.*;
import static app.jiugong.ime.ServiceTest.*;

/** Replay learning across process, editor and ranking boundaries. */
final class LearningChecks {
    private static void restartDraft() throws Exception {
        reset();
        compose();
        FrequencyChecks.drain();
        WordFrequency disk = new WordFrequency(ime.getNoBackupFilesDir(), () -> now);
        // BackupApplication checks size before the first lookup or backup reads the setting.
        check(disk.size() == 2, "冷启动提醒可统计整句和造词草稿");
        WordFrequency.Snapshot snapshot = disk.snapshot(true, 5, 3);
        check(snapshot.records.get(AUTO).draft(), "冷启动查询总量后未满三次仍是草稿");
        WordFrequency.Snapshot exported = WordFrequency.Snapshot.decode(disk.serialize(true, 5, 3), false);
        check(!exported.records.containsKey(AUTO) && exported.counts().get("长按\t2426426") == 1,
                "冷启动后导出保留整句并排除造词草稿");
        check(disk.snapshot(true, 5, 1).records.get(AUTO).counted(), "显式降到一次仍能晋升旧草稿");
        FrequencyChecks.drain();
    }

    private static void editor(boolean restricted, boolean restart) {
        EditorInfo editor = new EditorInfo();
        editor.inputType = TYPE_CLASS_TEXT;
        editor.packageName = "test";
        editor.fieldId = 5;
        if (restricted) editor.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        ime.onStartInput(editor, restart);
        ime.onStartInputView(editor, restart);
        ime.onWindowShown();
    }

    private static void restartEditor() {
        reset();
        editor(true, false);
        type("2426426", "长", "厂");
        tap("词/长");
        EngineWorker.deliver("按", "安");
        editor(false, true);
        tap("词/按");
        waitForCommit();
        check("长按".contentEquals(ime.text) && data.size() == 0, "禁学框已选前段，重启后整句照常上屏但不学习");
        type("744", SHI);
        tap("词/事");
        waitForCommit();
        check(data.count("事\tshi") == 1, "限制解除后同框下一串可正常学习");

        reset();
        InputSettings.THRESHOLD.save(settings, "1");
        data.add("长按\t2426426");
        editor(true, false);
        type("2426426", "长", "厂");
        check(rank("长按") == 0, "禁学框不显示学习词");
        editor(false, true);
        tap("候选切换");
        check(rank("长按") == 0 && !Keyboard.expandedWords.contains("长按"), "禁学框保留未选按键，重启后两栏不补学习词");
        tap("候选切换", "清空");
        type("2426426", "长", "厂");
        check(rank("长按") == 1, "清空后新组合恢复同码学习排序");
        tap("词/长");
        EngineWorker.deliver("按", "安");
        editor(true, true);
        editor(false, true);
        tap("退格");
        EngineWorker.deliver("长", "厂");
        check(rank("长按") == 0, "中途禁学后再重启，撤段仍不恢复学习排序");
        tap("词/长");
        EngineWorker.deliver("按", "安");
        tap("词/按");
        waitForCommit();
        check(data.count("长按\t2426426") == 1, "撤段重选不能把受限组合学回原记录");
    }

    private static void customLead() throws Exception {
        reset();
        InputSettings.THRESHOLD.save(settings, "1");
        compose();
        for (int i = 0; i < 5; i++) {
            fresh();
            type("2426426", "长", "厂");
            tap("词/长按");
            waitForCommit();
        }
        fresh();
        type("2426426", "长", "厂");
        check(rank("长按") == 1, "没有完整词时五次主动选中的造词可居首");
        PersonalWords custom = new PersonalWords(ime.getSharedPreferences("candidate_pins", 0));
        try (InputStream a = ime.getAssets().open("rime/spellings.tsv");
             InputStream b = new ByteArrayInputStream(new byte[0])) {
            PersonalWords.Readings table = new PersonalWords.Readings(a, b);
            check(custom.save(table, -1, "昌岸", "chang an").status == PersonalWords.Status.SAVED,
                    "加入引擎词典外的同码全拼个人词");
        }
        fresh();
        type("2426426", "长", "厂");
        check(rank("昌岸") == 2 && rank("长按") == 1, "折叠已学造词先于未学全拼个人词");
        tap("候选切换");
        check(Keyboard.expandedWords.indexOf("昌岸") == 1 && Keyboard.expandedWords.indexOf("长按") == 0,
                "展开同样由已学造词领头");
        tap("置顶/长按");
        check(rank("长按") == 1 && Keyboard.expandedWords.indexOf("长按") == 0, "显式置顶造词仍优先于全拼个人词");
        tap("置顶/长按", "忘记/长按");
        check(!data.hasLearning("长按"), "取消置顶再忘记删除整句和造词记录");
        check(data.recall("2426426").stream().noneMatch(path -> path.word.equals("长按")), "忘记后组合边不能重建原造词");
        check(rank("长按") == 0, "取消置顶再忘记移除造词候选");
        check(rank("昌岸") == 1, "取消置顶再忘记保留同码个人词首选");
        custom.delete(0);
    }

    private static void countOnly() {
        reset();
        data.correct("744", "是", true);
        typeLockedShi();
        check(rank("是") == 2, "非零名额时误选降权生效");
        InputSettings.PROMOTIONS.save(settings, "0");
        tap("候选切换");
        check(rank("是") == 1 && Keyboard.expandedWords.indexOf("是") == 0, "填零只计数，两栏均不因误选记录改变首选");
        InputSettings.PROMOTIONS.save(settings, "5");
        check(rank("是") == 2 && data.tier("744", "是") == 1, "恢复名额后原误选记录仍生效");
        InputSettings.PROMOTIONS.save(settings, "0");
        tap("候选切换", "词/事");
        waitForCommit();
        check(data.count("事\tshi") == 1, "零名额仍按次记录上屏词");
    }

    static void run() throws Exception {
        restartDraft();
        restartEditor();
        customLead();
        countOnly();
        reset();
    }
}
