package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Exercise real folded/expanded callbacks and tap only actions actually displayed. */
final class PanelChecks {
    private static int failures;

    private static void expect(boolean ok, String label) {
        if (ok) check(true, label);
        else {
            failures++;
            System.out.println("FAIL " + label);
        }
    }

    private static CandidatePanel.Item find(String word, int end) {
        for (CandidatePanel.Item item : Keyboard.expandedItems)
            if (item.word.equals(word) && item.end == end) return item;
        return null;
    }

    private static void crowded(String code, String target, int end) {
        lookup(code);
        String[] folded = Keyboard.shown.clone();
        Composition c = EngineWorker.request;
        tap("候选切换");
        ExpandedCandidates more = Keyboard.more;
        expect(Arrays.asList(folded).contains(target) && c.consumptionEnd(target, more) == end
                && more.hits().size() > ExpandedCandidates.LIMIT, code + " 折叠目标和补查超限前提成立");
        List<CandidatePanel.Item> panel = Keyboard.expandedItems;
        expect(panel.size() == ExpandedCandidates.LIMIT && folded[0].equals(panel.get(0).word)
                && panel.stream().map(CandidatePanel.Item::action).distinct().count() == panel.size()
                && Arrays.equals(folded, Keyboard.shown), code + " 展开保留上限、首选及折叠原序，动作唯一");
        expect(Arrays.stream(folded).allMatch(w -> find(w, c.consumptionEnd(w, more)) != null),
                code + " 满 200 项仍保留折叠候选的原消费位置");
        expect(Keyboard.expandedWords.containsAll(Arrays.asList(more.corrections)),
                code + " 纠错尾组仍可达");
        CandidatePanel.Item item = find(target, end);
        if (item != null) tap(item.action());
        boolean full = end == code.length();
        expect(item != null && code.substring(end).equals(Keyboard.raw)
                && (full ? target.contentEquals(ime.text) && !Keyboard.box.expanded()
                         : target.equals(Keyboard.staged) && ime.text.length() == 0 && Keyboard.box.expanded()),
                code + " 展开点选" + target + "按原跨度" + (full ? "整词提交" : "暂存并留尾码"));
    }

    private static void mixedPin(WordFrequency data) {
        SharedPreferences store = ime.getSharedPreferences("candidate_pins", 0);
        store.edit().putString(PersonalWords.WORDS, "阿探\ta tan").apply();
        data.add("阿探\ta tan");
        lookup("28");
        String[] folded = Keyboard.shown.clone();
        tap("候选切换");
        expect(Arrays.stream(folded).anyMatch(WordFrequency::isEnglish)
                && !Arrays.asList(folded).contains("阿探") && Keyboard.expandedWords.indexOf("阿探") > 0
                && Keyboard.dispatch.canForget("阿探"), "混排时自定义简拼只在展开可见且允许忘记");
        tap("置顶/阿探");
        expect(Keyboard.pins.contains("阿探") && Keyboard.expandedWords.indexOf("阿探") == 0
                && Collections.frequency(Keyboard.expandedWords, "阿探") == 1,
                "随包英文不挡住展开列表的简拼置顶");
        tap("忘记/阿探");
        expect(!data.hasLearning("阿探") && !Keyboard.dispatch.canForget("阿探") && Keyboard.box.expanded()
                && Keyboard.pins.contains("阿探") && Keyboard.expandedWords.indexOf("阿探") == 0,
                "展开独有候选忘记后立即刷新且仍居首");
        tap("候选切换");
        expect(!Keyboard.box.expanded() && Arrays.equals(folded, Keyboard.shown), "收起仍保持原英文混排，无简拼注入");
        lookup("28");
        tap("候选切换");
        expect(Keyboard.expandedWords.indexOf("阿探") == 0 && Arrays.equals(folded, Keyboard.shown),
                "重查后展开专属置顶仍生效");
        tap("置顶/阿探");
        expect(Keyboard.pins.isEmpty() && Keyboard.expandedWords.indexOf("阿探") > 0
                && Keyboard.expandedWords.subList(0, folded.length).equals(Arrays.asList(folded)),
                "取消置顶恢复英文顺序和简拼尾组");
    }

    static void run() {
        failures = 0;
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        try {
            data.clear();
            InputSettings.LEARNING.save(settings, false);
            crowded("74264226", "镪", 5);
            InputSettings.ENGLISH.save(settings, false);
            crowded("64", "宓", 2);
            InputSettings.ENGLISH.reset(settings);
            InputSettings.LEARNING.save(settings, true);
            mixedPin(data);
        } finally {
            data.clear();
            ime.onDestroy();
        }
        if (failures != 0) throw new AssertionError("选择面板失败 " + failures);
    }
}
