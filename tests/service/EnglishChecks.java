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

    private static void pair(List<String> words, String form, String label) {
        String lower = form.toLowerCase(Locale.ROOT);
        int at = words.indexOf(form);
        check(at >= 0 && words.indexOf(lower) == at + 1 && Collections.frequency(words, form) == 1
                && Collections.frequency(words, lower) == 1
                && words.stream().filter(form::equalsIgnoreCase).count() == 2, label + " " + form);
    }

    private static void spellings(SharedPreferences settings, WordFrequency data) throws Exception {
        InputSettings.UPPER.save(settings, true);
        for (String[] row : new String[][]{{"263","AMD"}, {"278","CPU"}, {"474663","iPhone"},
                {"9434","WiFi"}, {"2345464","Beijing"}, {"666329","Monday"}, {"33377335","DeepSeek"}}) {
            String code = row[0], form = row[1], lower = form.toLowerCase(Locale.ROOT);
            lookup(code);
            pair(bar(), form, "原写法与小写相邻，句首无第三种写法");
            check(WordFrequency.englishDigits(form).equals(code) && bar().indexOf(form) < 5,
                    "九键按小写编码，指定写法前五可见 " + form);
            if (code.equals("263")) {
                check(bar().contains("and") && bar().contains("播放") && !bar().contains("Amd"),
                        "263 保留 and、中文和 AMD 组");
                EnglishIndex table;
                try (InputStream stream = ime.getAssets().open("english.tsv")) {
                    table = new EnglishIndex(stream);
                }
                EnglishIndex.Result hits = table.merge(EngineWorker.request, new String[]{"播放"},
                        Collections.emptyList(), new PersonalWords.Matches());
                check(hits != null && !Arrays.asList(hits.groups).contains("AMD")
                        && Collections.frequency(Arrays.asList(hits.groups), "amd") == 1
                        && "AMD".equals(hits.preferred.get("amd")), "263 混排仅使用一个 amd 名次");
            }
            if (code.equals("278")) check(bar().get(0).equals("出去"), "CPU 不抢同码中文首选");
            if (code.equals("2345464")) check(bar().get(0).equals("北京"), "Beijing 保留北京首选");
            if (code.equals("474663")) check(!bar().contains("IPhone"), "句首保留 iPhone 的小写 i");
            if (code.equals("9434")) check(!bar().contains("Wifi"), "句首保留 WiFi 的大写 F");
            tap("候选切换");
            pair(Keyboard.expandedWords, form, "展开同序无重复");
            tap("展开词/" + code.length() + "/" + form);
            check(form.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "句首展开点选保留指定写法 " + form);
            lookup(code);
            tap("词/" + lower);
            check(lower.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "句首折叠点选保留小写 " + lower);
        }
        check(data.size() == 0, "点选两种写法都不新增学习记录");
        lookup("2");
        check(!hasEnglish(), "一键不召回英文词");
        lookup("26");
        check(bar().contains("and") && !bar().contains("AMD") && !bar().contains("amd"),
                "二键保留旧词前缀，不挤入新增词补全");
        lookup("4746");
        pair(bar(), "iPhone", "新增词长前缀补全");
        lookup("474");
        String samples = "iPhone\t5000\tnew\nGrin\t4000\tnew\nGrip\t3000\tnew\ngrinning\t500\n";
        EnglishIndex partial = new EnglishIndex(new ByteArrayInputStream(samples.getBytes(StandardCharsets.US_ASCII)));
        EnglishIndex.Result limited = partial.merge(EngineWorker.request, new String[]{"试"},
                Collections.emptyList(), new PersonalWords.Matches());
        check(limited.preferred.size() == 1 && limited.preferred.containsKey("grin")
                && !Arrays.asList(limited.groups).contains("iphone")
                && !Arrays.asList(limited.groups).contains("grinning"), "三键最多补两字母，原词和新增词都限长");
        lookup("277");
        List<String> appBar = bar();
        List<String> bundled = new ArrayList<>();
        for (String word : appBar) if (WordFrequency.isEnglish(word)) bundled.add(word);
        check(appBar.indexOf("app") > 0 && appBar.indexOf("app") < 5 && bundled.get(0).equals("app")
                && bundled.size() <= 5 && bundled.stream().allMatch(w -> w.length() <= 5)
                && bundled.stream().map(w -> w.toLowerCase(Locale.ROOT)).distinct().count() <= 5,
                "277 完整 app 在前五，英文至多五个写法，没有跨长前缀");
        tap("候选切换");
        List<String> expanded = new ArrayList<>();
        for (String word : Keyboard.expandedWords) if (WordFrequency.isEnglish(word)) expanded.add(word);
        check(expanded.equals(bundled), "277 展开不重新塞入长补全");
        tap("展开词/3/app");
        check("app".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开 app 只消费三键");
        lookup("27754228466");
        check(bar().contains("application") && bar().get(bar().size()-1).equals("applications"),
                "长词完整输入可用，只差一键的长补全放最后");
        lookup("277");
        String fixture = "applications\t5000\nappropriate\t4000\napp\t20\n";
        EnglishIndex old = new EnglishIndex(new ByteArrayInputStream(fixture.getBytes(StandardCharsets.US_ASCII)));
        EnglishIndex.Result pinned = old.merge(EngineWorker.request, new String[]{"比如说"},
                List.of("applications"), new PersonalWords.Matches());
        check(pinned.groups[0].equals("applications") && Arrays.asList(pinned.groups).contains("app"),
                "旧版长补全置顶仍可见，完整词不受名额影响");
        lookup("9426");
        check(bar().get(0).equals("小") && bar().contains("Xiaomi"), "只有新增词补全时保持中文原首选");
        lookup("263");
        tap("置顶/AMD");
        check(Keyboard.pins.equals(List.of("AMD")) && bar().get(0).equals("AMD")
                && bar().indexOf("amd") > bar().indexOf("and"), "置顶只移动 AMD，amd 保留混排名次");
        lookup("263");
        check(bar().get(0).equals("AMD") && Collections.frequency(bar(), "AMD") == 1, "重查恢复 AMD 置顶且不重复");
        tap("隐藏/AMD");
        check(!bar().contains("AMD") && bar().contains("amd") && bar().contains("and")
                && Keyboard.pins.isEmpty(), "隐藏 AMD 仅撤销自身置顶并保留 amd 和 and");
        lookup("9434");
        tap("置顶/wifi");
        check(Keyboard.pins.equals(List.of("wifi")) && bar().get(0).equals("wifi")
                && bar().get(1).equals("一个") && bar().indexOf("WiFi") > 1, "小写可独立置顶且保留中文纠错");
        tap("隐藏/wifi");
        check(!bar().contains("wifi") && bar().contains("WiFi") && Keyboard.pins.isEmpty(), "隐藏小写保留 WiFi");
        for (int i = 0; i < 3; i++) data.add("cpu");
        lookup("278");
        check(bar().get(0).equals("cpu") && Collections.frequency(bar(), "cpu") == 1
                && Collections.frequency(bar(), "CPU") == 1, "仅已学小写升首位，未学大写保留一份");
        tap("候选切换");
        check(Keyboard.expandedWords.get(0).equals("cpu") && Keyboard.expandedWords.indexOf("CPU") == bar().indexOf("CPU")
                && Collections.frequency(Keyboard.expandedWords, "cpu") == 1
                && Collections.frequency(Keyboard.expandedWords, "CPU") == 1, "学习后展开仍只有两种写法且顺序一致");
        check(new LearnedPage(data.entries(), "CPU", 0).rows.size() == 1 && data.count("cpu") == 3,
                "学到的词仍按小写查找与计数");
        InputSettings.ENGLISH.save(settings, false);
        check(!hasEnglish() && Keyboard.expandedWords.stream().noneMatch(WordFrequency::isEnglish),
                "关闭英文同时撤下大小写与学习候选");
        InputSettings.ENGLISH.reset(settings);
        data.clear();
    }

    private static void ordering() throws Exception {
        // Deliberately unrelated to the real word frequencies. Exact matches and predictions have different priority.
        String rows = "hello\t3000000\nhell\t2000000\nhelp\t1\n";
        EnglishIndex index = new EnglishIndex(new ByteArrayInputStream(rows.getBytes(StandardCharsets.US_ASCII)));
        Composition c = EngineWorker.request;
        String[] result = index.merge(c, new String[]{"好", "我", "你"}, Collections.emptyList(), new PersonalWords.Matches()).groups;
        check(result[0].equals("hell") && Arrays.asList(result).contains("hello")
                && !Arrays.asList(result).contains("help"), "完整英文先于更高频补全，排除异码");
        result = index.merge(c, new String[]{"好", "的"}, Collections.emptyList(), new PersonalWords.Matches()).groups;
        check(result[0].equals("的") && result[1].equals("hell")
                && Arrays.asList(result).contains("hello"), "高频中文保留首选，英文整码排在高频补全前");
        check(c.totalWeight("的") > c.weight("的"), "同一词的多读音词频相加，原中文解码权重保留");
        EnglishIndex low = new EnglishIndex(new ByteArrayInputStream("hello\t1\n".getBytes(StandardCharsets.US_ASCII)));
        result = low.merge(c, new String[]{"的"}, Collections.singletonList("hello"), new PersonalWords.Matches()).groups;
        check(result.length > 0 && "hello".equals(result[0]), "置顶的随包英文即使词频低也应排在中文候选前");
    }

    static void run() throws Exception {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        try {
            spellings(settings, data);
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
        if (n != 1454 || top[1] - top[0] != gained - lost || mixed == 0
                || top[1] < 1324 || five[1] < 1451 || missing[1] != 0 || lost > 1 || changed > 1)
            throw new AssertionError("全拼统计异常或低于 0.1.69 基线");
    }
}
