package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

final class EnglishSegmentChecks {
    static final String CODE = "24944636494826943";

    private static List<String> bar() { return Arrays.asList(Keyboard.shown); }

    private static void choose(String word, int end, boolean expand) {
        if (Keyboard.box.expanded() != expand) tap("候选切换");
        String input = Keyboard.staged.isEmpty() ? Keyboard.raw : "已选 " + Keyboard.staged + "，余码 " + Keyboard.raw;
        if (expand) {
            CandidatePanel.Item item = Keyboard.expandedItems.stream()
                    .filter(e -> e.word.equals(word) && e.end == end).findFirst().orElse(null);
            check(Keyboard.box.expanded() && item != null, input + " 展开可点 " + word + " 消费 " + end);
            tap(item.action());
        } else {
            check(!Keyboard.box.expanded() && bar().contains(word), input + " 折叠可点 " + word);
            tap("词/" + word);
        }
    }

    private static void sentence(WordFrequency data, String code, boolean expanded, String... steps) {
        data.clear();
        lookup(code);
        int before = ime.commitAttempts;
        String text = "", rest = code;
        for (int i = 0; i < steps.length; i += 2) {
            String keys = steps[i], word = steps[i + 1];
            if (!rest.startsWith(keys)) throw new AssertionError(code);
            choose(word, keys.length(), expanded);
            rest = rest.substring(keys.length());
            text += word;
            if (rest.isEmpty()) break;
            check(text.equals(Keyboard.staged) && rest.equals(Keyboard.raw) && ime.commitAttempts == before
                    && ime.text.length() == 0 && data.size() == 0, text + " 暂存，精确保留 " + rest);
            finishLookup();
        }
        check(rest.isEmpty() && text.contentEquals(ime.text) && ime.commitAttempts == before + 1
                && Keyboard.raw.isEmpty() && Keyboard.staged.isEmpty(), text + " 一次上屏");
        settle();
        check(data.size() == 1 && data.count(text + "\t" + code) == 1, text + " 只记同码整句一次");
        lookup(code);
        check(Collections.frequency(bar(), text) == 1,
                text + " 原码只召回一次");
        choose(text, code.length(), true);
        settle();
        check(text.contentEquals(ime.text) && data.count(text + "\t" + code) == 2, text + " 展开点整句消费原码并累计");
    }

    private static void boundaries(WordFrequency data, SharedPreferences settings) {
        data.clear();
        lookup("843");
        check(bar().contains("the") && bar().contains("tie") && !bar().contains("therapists")
                && !bar().contains("theaters"), "843 保留整码短词，不显示长词预测");
        lookup("266");
        check(bar().contains("co"), "补全满额后仍查找已打全的两键英文段");
        lookup(CODE);
        choose("ai", 2, true);
        finishLookup();
        tap("退格");
        finishLookup();
        check(CODE.equals(Keyboard.raw) && Keyboard.staged.isEmpty() && data.size() == 0
                && bar().contains("AI"), "撤销英文段恢复整串和其他写法，不学习");
        if (Keyboard.box.expanded()) tap("候选切换");
        tap("隐藏/Ai");
        check(!bar().contains("Ai") && bar().containsAll(Arrays.asList("AI", "ai")), "单独隐藏分段写法");
        InputSettings.ENGLISH.save(settings, false);
        tap("候选切换");
        check(bar().stream().noneMatch(WordFrequency::isEnglish)
                && Keyboard.expandedWords.stream().noneMatch(WordFrequency::isEnglish), "关闭英文两栏都不补分段");
        InputSettings.ENGLISH.reset(settings);
        lookup("24'64");
        check(!bar().contains("AI"), "手动分词保持原有英文限制");
        lookup("2464");
        tap("音/ai");
        finishLookup();
        check(!bar().contains("AI"), "锁音后不补英文段");
        lookup("4355");
        choose("hello", 4, true);
        settle();
        check("hello".contentEquals(ime.text) && data.size() == 0, "独立英文补全消费全部当前键，仍不计次");
        lookup("2464");
        choose("AI", 2, false);
        finishLookup();
        ime.rejectCommit = true;
        choose("你好", 2, false);
        ime.rejectCommit = false;
        settle();
        check(ime.text.length() == 0 && "AI你好".equals(Keyboard.staged) && data.size() == 0,
                "末段拒收保留混排整句，不计次");
        tap("空格");
        settle();
        check("AI你好".contentEquals(ime.text) && data.count("AI你好\t2464") == 1, "重试成功才按原简拼记整句");
        InputSettings.LEARNING.save(settings, false);
        lookup("24426");
        choose("AI", 2, false);
        finishLookup();
        tap("空格");
        settle();
        check("AI好".contentEquals(ime.text) && data.size() == 1, "关闭学习仍能选英文段、空格选完中文，不写新词");
    }

    static void run() throws Exception {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.onCreate();
        ime.onCreateInputView();
        try {
            WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
            data.clear();
            lookup(CODE);
            int before = ime.commitAttempts;
            boolean folded = Arrays.asList(Keyboard.shown).contains("AI");
            tap("候选切换");
            boolean expanded = Keyboard.expandedItems.stream()
                    .anyMatch(item -> item.word.equals("AI") && item.end == 2);
            check(folded && expanded, CODE + " 第一段 AI 可选，折叠=" + folded + " 展开两键=" + expanded);
            tap("候选切换", "词/AI");
            check("AI".equals(Keyboard.staged) && CODE.substring(2).equals(Keyboard.raw)
                    && ime.commitAttempts == before && data.size() == 0, "点 AI 只消费 24，保留余码");
            finishLookup();
            check(Arrays.asList(Keyboard.shown).contains("智能"), "余码可选智能");
            tap("词/智能");
            check("AI智能".equals(Keyboard.staged) && "94826943".equals(Keyboard.raw)
                    && ime.commitAttempts == before, "选智能后留下转写");
            finishLookup();
            check(Arrays.asList(Keyboard.shown).contains("转"), "余码可选转");
            tap("词/转");
            check("AI智能转".equals(Keyboard.staged) && "943".equals(Keyboard.raw)
                    && ime.commitAttempts == before, "选转后留下写");
            finishLookup();
            check(Arrays.asList(Keyboard.shown).contains("写"), "末段可选写");
            tap("词/写");
            check("AI智能转写".contentEquals(ime.text) && ime.commitAttempts == before + 1
                    && Keyboard.raw.isEmpty() && Keyboard.staged.isEmpty(), "末段选完整句一次上屏");
            settle();
            String key = "AI智能转写\t" + CODE;
            check(data.size() == 1 && data.count(key) == 1, "按原码只学习混排整句");
            FrequencyChecks.drain();
            WordFrequency disk = new WordFrequency(ime.getNoBackupFilesDir());
            check(disk.count(key) == 1 && WordFrequency.Snapshot.decode(disk.serialize(true, 5, 1), false)
                    .records.get(key).count == 1, "混排整句落盘重开和便携分区往返");
            lookup(CODE);
            check(bar().indexOf("AI智能转写") == 0
                    && bar().contains("AI"), "原串召回整句，仍可重新分段");
            SharedPreferences settings = ime.getSharedPreferences("settings", 0);
            InputSettings.ENGLISH.save(settings, false);
            check(!bar().contains("AI智能转写") && !bar().contains("AI"), "关闭英文撤下混排整句和英文段");
            InputSettings.ENGLISH.reset(settings);
            sentence(data, "6424426", true, "64", "你", "24", "Ai", "426", "好");
            sentence(data, "6424", false, "64", "你", "24", "AI");
            sentence(data, "2464", true, "24", "ai", "64", "你好");
            sentence(data, "4355624426", false, "43556", "hello", "24", "AI", "426", "好");
            sentence(data, "2424", true, "24", "AI", "24", "Ai");
            sentence(data, "47466324", false, "474663", "iPhone", "24", "ai");
            boundaries(data, settings);
        } finally {
            ime.onDestroy();
        }
    }
}
