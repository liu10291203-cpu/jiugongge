package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Exercise the packaged table through the same callbacks as a normal key and its supplement. */
final class EnglishChecks {
    private static List<String> bar() { return Arrays.asList(Keyboard.shown); }

    private static boolean hasEnglish() { return bar().stream().anyMatch(WordFrequency::isEnglish); }

    private static void ordering() throws Exception {
        // Deliberately unrelated to the real word frequencies. No first-place or per-language quota.
        String rows = "hello\t3000000\nhell\t2000000\nhelp\t1\n";
        EnglishIndex index = new EnglishIndex(new ByteArrayInputStream(rows.getBytes(StandardCharsets.US_ASCII)));
        Composition c = EngineWorker.request;
        String[] result = index.merge(c, new String[]{"好", "我", "你"}, Collections.emptyList(), new PersonalWords.Matches());
        check(Arrays.equals(result, new String[]{"hello", "hell", "我", "你", "好"}),
                "高频英文可连续占据前两位，中英文按词频总量混排，排除异码");
        result = index.merge(c, new String[]{"好", "的"}, Collections.emptyList(), new PersonalWords.Matches());
        check(Arrays.equals(result, new String[]{"的", "hello", "hell", "好"}), "高频中文与英文按同一比较规则排序");
        check(c.totalWeight("的") > c.weight("的"), "同一词的多读音词频相加，原中文解码权重保留");
        EnglishIndex low = new EnglishIndex(new ByteArrayInputStream("hello\t1\n".getBytes(StandardCharsets.US_ASCII)));
        result = low.merge(c, new String[]{"的"}, Collections.singletonList("hello"), new PersonalWords.Matches());
        check(result.length > 0 && "hello".equals(result[0]), "置顶的随包英文即使词频低也应排在中文候选前");
    }

    static void run() throws Exception {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        try {
            lookup("4355");
            check(!settings.getAll().containsKey(InputSettings.ENGLISH.key)
                    && InputSettings.ENGLISH.read(settings) && bar().indexOf("hello") >= 0 && bar().indexOf("hello") < 5, "九键英文默认开启，四键前缀补全 hello");
            ordering();
            tap("候选切换");
            check(Collections.frequency(Keyboard.expandedWords, "hello") == 1
                    && Keyboard.expandedWords.indexOf("hello") == bar().indexOf("hello"), "展开与折叠英文同序且不重复");
            tap("展开词/4/hello");
            check("hello".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.suggestions.length == 0,
                    "展开点补全词消费全部按键，不触发中文联想");
            lookup("6455");
            check(bar().contains("milk") && "你看看".equals(bar().get(0)), "九键全码包含 milk，保留更高频的混拼首选");
            tap("词/milk");
            check("milk".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.size() == 0,
                    "折叠点英文上屏无余码，不产生学习记录");
            lookup("8378");
            check("test".equals(bar().get(0)) && bar().indexOf("特区") > 0
                    && EngineWorker.request.fullWord("特区"), "真实同码 test 词频高于特区，英文排首选");
            tap("候选切换");
            check("test".equals(Keyboard.expandedWords.get(0)), "真实混排英文首选在展开栏同步");
            tap("候选切换", "空格");
            check("test".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.size() == 0,
                    "真实英文首选空格上屏且不计学习");
            lookup("43556");
            check(bar().contains("hello"), "完整键码保留同一个英文词");
            lookup("4355");
            tap("隐藏/hello");
            check(!bar().contains("hello"), "隐藏前缀命中的英文后即时退出");
            lookup("43556");
            check(bar().contains("hello"), "按编码隐藏不影响另一码");
            for (int i = 0; i < 3; ++i) data.add("hello");
            lookup("43556");
            check(Collections.frequency(bar(), "hello") == 1, "已学英文与随包英文同文去重");
            tap("候选切换");
            InputSettings.ENGLISH.save(settings, false);
            check(!hasEnglish() && Keyboard.expandedWords.stream().noneMatch(WordFrequency::isEnglish)
                    && data.count("hello") == 3, "关闭即时撤下词库和已学英文，两栏均无英文，保留记录");
            for (String code : new String[]{"4355", "6455", "43556"}) {
                lookup(code);
                check(!hasEnglish(), "关闭后重新查询无英文 " + code);
            }
            lookup("8378");
            check(!hasEnglish() && "特区".equals(bar().get(0)), "关闭后同码恢复中文首选");
            enter("6455");
            InputSettings.ENGLISH.reset(settings);
            finishLookup();
            check(bar().contains("milk"), "查询途中恢复默认按最新设置召回");
            InputSettings.LEARNING.save(settings, false);
            check(bar().contains("milk"), "关闭学习不影响随包英文");
            enter("43556");
            // A synthetic low-frequency native result isolates the service commit path.
            EngineWorker.deliver("鼥");
            String first = Keyboard.shown[0];
            check(WordFrequency.isEnglish(first), "英文可实际成为服务的首选");
            tap("空格");
            check(first.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "空格上屏英文首选并清空余码");
            lookup("43'55");
            check(!hasEnglish(), "手动分词不跨边界补全英文");
            enter("6455");
            tap("音/mi");
            finishLookup();
            check(Keyboard.locks > 0 && !hasEnglish(), "锁定音节后不注入无关英文补全");
        } finally {
            ime.onDestroy();
        }
    }

    /** Paired evaluation with real service ranking, keeping only aggregate results. */
    public static void main(String[] args) throws Exception {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        if (!Rime.open(args[0], true)) throw new AssertionError("Rime 初始化失败");
        int n = 0, changed = 0, lost = 0, gained = 0, englishFirst = 0, mixed = 0;
        int[] top = new int[2], five = new int[2], missing = new int[2];
        try {
            for (String line : Files.readAllLines(Paths.get("tests/accuracy-expanded.tsv"))) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] row = line.split("\t");
                lookup(row[0]);
                String enabled = Keyboard.shown[0];
                if (hasEnglish()) mixed++;
                if (WordFrequency.isEnglish(enabled)) englishFirst++;
                for (int mode = 1; mode >= 0; mode--) {
                    if (mode == 0) InputSettings.ENGLISH.save(settings, false);
                    if (mode == 0 && hasEnglish()) throw new AssertionError("关闭后出现英文");
                    int position = bar().indexOf(row[1]);
                    if (position == 0) top[mode]++;
                    if (position < 0) missing[mode]++;
                    else if (position < 5) five[mode]++;
                }
                if (!enabled.equals(Keyboard.shown[0])) {
                    changed++;
                    if (row[1].equals(enabled)) gained++;
                    if (row[1].equals(Keyboard.shown[0])) lost++;
                }
                InputSettings.ENGLISH.reset(settings);
                n++;
            }
        } finally {
            Rime.closeSession();
            ime.onDestroy();
        }
        for (int i = 0; i <= 1; i++)
            System.out.printf(Locale.ROOT, "english=%s n=%d top1=%d (%.2f%%) top5=%d (%.2f%%) missing=%d%n",
                    i == 1 ? "on" : "off", n, top[i], top[i] * 100.0 / n, five[i], five[i] * 100.0 / n, missing[i]);
        System.out.printf("mixed=%d english_first=%d changed=%d gained=%d lost=%d%n",
                mixed, englishFirst, changed, gained, lost);
        if (n != 1454 || top[1] - top[0] != gained - lost || mixed == 0) throw new AssertionError("全拼统计异常");
    }
}
