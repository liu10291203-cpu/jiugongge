package app.jiugong.ime;

import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.enter;

/** Independent ranking examples using the fixed readings from RankingChecks. */
final class Frequency075Checks {
    private static int failures;

    private static void expect(boolean ok, String label) {
        if (ok) check(true, "075 " + label);
        else {
            failures++;
            System.out.println("FAIL 075 " + label + " " + Arrays.toString(Keyboard.shown));
        }
    }

    private static boolean both(String... words) {
        if (!Keyboard.box.expanded()) tap("候选切换");
        return Arrays.stream(Keyboard.shown).limit(words.length).toList().equals(List.of(words))
                && Keyboard.expandedWords.stream().limit(words.length).toList().equals(List.of(words));
    }

    private static void type() {
        enter("64");
        EngineWorker.deliver("你", "米", "泥", "拟");
    }

    static void run(WordFrequency data) throws Exception {
        data.clear();
        var settings = ime.getSharedPreferences("settings", 0);
        type();
        tap("词/米");
        settle();
        type();
        expect(data.count("米\tmi") == 1 && both("米", "你"), "一次上屏两栏第一");
        InputSettings.THRESHOLD.save(settings, "2");
        expect(both("你", "米"), "门槛二未达标");
        data.add("米\tmi");
        type();
        expect(both("米", "你"), "满两次立即靠前");
        InputSettings.LEARNING.save(settings, false);
        expect(both("你", "米"), "关学习恢复原序");
        InputSettings.LEARNING.reset(settings);
        InputSettings.THRESHOLD.reset(settings);

        data.clear();
        // Learn in the opposite order to both the decoder and sorted file keys.
        data.add("泥\tni");
        data.add("拟\tni");
        data.learn("米\tmi", null, 1, true, null, null, 1);
        type();
        expect(both("拟", "泥", "米", "你"), "同次数先看权重，再看同日最近使用");
        FrequencyChecks.drain();
        WordFrequency disk = new WordFrequency(ime.getNoBackupFilesDir(), () -> System.currentTimeMillis() + learningOffset);
        String[] base = {"你", "米", "泥", "拟"};
        expect(Arrays.equals(new FrequencyRanking(disk, EngineWorker.request, null, List.of(), base, Set.of(), 1).folded(),
                new String[]{"拟", "泥", "米", "你"}), "重开本机库仍保留同日先后");
        data.learn("米\tmi", null, 1, true, null, null, 1);
        type();
        expect(both("米", "拟", "泥", "你"), "两次低权重胜过一次高权重");
        tap("置顶/你", "置顶/拟");
        expect(both("拟", "你", "米", "泥"), "手动置顶顺序高于次数");
        tap("置顶/你", "置顶/拟");
        data.correct("64", "米", true);
        type();
        expect(both("拟", "泥") && Arrays.asList(Keyboard.shown).indexOf("米") >= 2, "误选后让位给其余已学");

        data.clear();
        enter("64426");
        EngineWorker.deliver("你", "你好", "米", "你号");
        Composition query = EngineWorker.request;
        for (int i = 0; i < 6; i++) {
            learningOffset += 601_000;
            data.add("米号\t64426");
            if (i < 5) data.learn(null, "米好\tmi hao", 2, true, null, null, 1);
            if (i < 4) data.learn(null, null, 1, false, "明天", "你好", 1);
            if (i < 3) data.add("nihao");
            if (i < 2) data.add("米\tmi");
        }
        data.add("你号\tni hao");
        String[] nativeWords = {"你", "你好", "米", "你号", "你高", "你搞"};
        FrequencyRanking mixed = new FrequencyRanking(data, query, null, List.of(), nativeWords, Set.of(), 1, 1, "明天");
        List<String> order = List.of("米号", "米好", "你好", "nihao", "米", "你号", "你", "你高", "你搞");
        expect(Arrays.asList(mixed.folded()).equals(order), "整句、造词、搭配、英文、单字、词按六到一次，旧正值不截断");
        expect(CandidatePanel.project(query, mixed.folded(), mixed.expanded(), List.of()).stream().limit(6)
                .map(item -> item.word).toList().equals(order.subList(0, 6)), "六类共用展开顺序");
        FrequencyRanking high = new FrequencyRanking(data, query, null, List.of(), nativeWords, Set.of(), 5, 5, "明天");
        expect(Arrays.asList(high.folded()).equals(List.of("米号", "米好", "你", "你好", "米", "你号", "你高", "你搞")),
                "门槛同样约束已转正的搭配");
        data.clear();
        data.add("cpu");
        enter("278");
        EngineWorker.deliver("不");
        expect(both("cpu", "出去", "CPU", "不"), "已学小写先于未学大写");
        data.clear();
        if (failures != 0) throw new AssertionError("075 failures=" + failures);
    }
}
