package app.jiugong.ime;

import android.content.SharedPreferences;
import android.os.Handler;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;

final class AutoEvolveTest {
    static final long DAY = 86_400_000L;
    static long now = 20000 * DAY;
    static WordFrequency data;
    static SharedPreferences settings;
    static final String AUTO = "长按\tchang an";
    static final String[] SHI = {"是", "时", "事", "市", "十", "试", "石"};

    static void type(String digits, String... choices) {
        for (char digit : digits.toCharArray()) tap(String.valueOf(digit));
        EngineWorker.deliver(choices);
    }

    // 锁定全拼，避免整词简拼占用半权重用例所需的第 2 至 5 位。
    static void typeLockedShi() {
        tap("7", "4", "4", "音/shi");
        EngineWorker.deliver(SHI);
    }

    static void waitForCommit() {
        now += 4000;
        if (Handler.pending != null) Handler.pending.run();
    }

    static void erase(int length) {
        if (Keyboard.suggestions.length > 0) tap("退格");
        for (int index = 0; index < length; index++) tap("退格");
    }

    static void reset() {
        fresh();
        data.clear();
        InputSettings.LEARNING.save(settings, true);
        InputSettings.RESTORE_PINYIN.save(settings, false);
        InputSettings.THRESHOLD.save(settings, "3");
        InputSettings.PROMOTIONS.save(settings, "5");
        now += DAY;
    }

    static int rank(String word) { return Arrays.asList(Keyboard.shown).indexOf(word) + 1; }

    static void segment() {
        tap("词/长");
        EngineWorker.deliver("按", "安");
        tap("词/按");
        waitForCommit();
    }

    static void compose() {
        fresh();
        type("2426426", "长", "长安");
        segment();
    }

    static void twoStage() throws Exception {
        reset();
        compose();
        compose();
        check(data.count(AUTO) == 1 && data.entries().stream().anyMatch(e -> e.key.equals(AUTO) && e.draft()), "重复分段十分钟内只计一次");
        now += 600_000;
        compose();
        check(data.count(AUTO) == 2, "跨时段草稿累计");
        now += DAY * 14;
        check(data.count(AUTO) == 0 && data.count("长按\t2426426") == 3, "未晋升草稿十四天过期，整句词频仍在");
        data.clear();
        for (int index = 0; index < 3; index++) { now += DAY; compose(); }
        fresh();
        type("2426426", "长", "长安");
        check(rank("长按") == 1 && rank("长") == 2, "整词达标即居首");
        for (int index = 0; index < 5; index++) {
            tap("置顶/长", "词/长按"); // 维持非首位主动命中场景。
            waitForCommit();
            fresh();
            type("2426426", "长", "厂");
            check(rank("长按") == 2, "造词让位置顶 #" + index);
            tap("置顶/长");
            check(rank("长按") == 1, "无须五次主动命中即可首选 #" + index);
        }
        fresh();
        type("2426426", "长安", "长");
        check(rank("长安") == 2 && rank("长按") == 1, "已学造词先于原生整词");
        tap("候选切换");
        check(Keyboard.expandedWords.indexOf("长按") == 0 && Collections.frequency(Keyboard.expandedWords, "长按") == 1,
                "折叠展开共享造词去重");
        InputSettings.LEARNING.save(settings, false);
        check(rank("长按") == 0 && data.count(AUTO) == 8, "总开关关闭立即停用已有造词");
        InputSettings.LEARNING.reset(settings);
        check(rank("长按") == 1, "恢复单项默认立即重排");
        FrequencyChecks.drain();
        WordFrequency disk = new WordFrequency(ime.getNoBackupFilesDir(), () -> now);
        check(disk.count(AUTO) == 8 && disk.entries().stream().anyMatch(e -> e.key.equals(AUTO) && e.hits == 5), "原子快照重启保留晋升和主动命中");
    }

    static void retry(long erasedAfter, int length, long elapsed, String code, String result) {
        fresh();
        type("744", SHI);
        tap("词/是");
        now += erasedAfter;
        erase(length);
        now += elapsed;
        if (code.equals("744")) type(code, SHI);
        else type(code, "你", "米");
        tap("词/" + result);
        waitForCommit();
    }

    static void penalties() {
        reset();
        retry(3501, 1, 0, "744", "时");
        retry(0, 2, 0, "744", "时");
        retry(0, 0, 0, "744", "时");
        retry(0, 1, 5001, "744", "时");
        retry(0, 1, 0, "64", "米");
        retry(0, 1, 0, "744", "是");
        check(data.tier("744", "是") == 0, "迟删、多删、未删、迟输、异码、同词均不降权");
        fresh(); type("64426", "你好", "你"); tap("词/你好"); erase(1);
        type("64426", "你好", "你"); tap("词/你"); waitForCommit();
        check(data.tier("64426", "你好") == 0, "两字只删一个不算误选");
        InputSettings.RESTORE_PINYIN.save(settings, true);
        fresh(); type("746946", "拼音", "拼"); tap("词/拼音", "退格");
        check("746946".equals(Keyboard.raw), "无联想的整词退格恢复原码");
        EngineWorker.deliver("拼音", "拼"); tap("词/拼"); waitForCommit();
        check(data.tier("746946", "拼音") == 0, "恢复拼音后直接改选不等于重敲");
        InputSettings.RESTORE_PINYIN.save(settings, false);
        for (int tier = 1; tier <= 4; tier++) {
            retry(3500, 1, 5000, "744", "时");
            fresh(); type("744", SHI);
            check(rank("是") == 2 * Math.min(tier, 3), "严格四件套边界、三档封顶、不隐藏 #" + tier);
        }
        tap("置顶/是");
        check(rank("是") == 1, "置顶压过负反馈");
        tap("置顶/是", "词/是"); waitForCommit();
        check(data.tier("744", "是") == 2, "手动选回减一档");
        fresh(); type("744", SHI); tap("词/是"); waitForCommit();
        retry(100, 1, 100, "744", "时");
        check(data.tier("744", "是") == 0, "连续选回两次清零并免降权");
        now += 30 * DAY;
        retry(100, 1, 100, "744", "时");
        check(data.tier("744", "是") == 1, "免降权三十天到期");
        now += 30 * DAY;
        check(data.tier("744", "是") == 0, "一档三十天自愈");
        reset();
        data.correct("744", "是", true);
        data.correct("744", "是", false);
        data.correct("744", "时", false);
        data.correct("744", "是", false);
        data.correct("744", "是", true);
        check(data.tier("744", "是") == 1, "隔着同码其他选择不算连续选回");
        fresh(); type("744", SHI); tap("置顶/是", "词/是"); erase(1);
        type("744", SHI); tap("词/时"); waitForCommit();
        check(data.tier("744", "是") == 1, "误选链不处罚置顶词");
        fresh(); type("744", SHI); tap("置顶/是");
    }

    static void pair(String before, String after, int times) {
        for (int index = 0; index < times; index++) {
            data.learn(null, null, 1, false, before, after, 3);
            now += 600_000;
        }
    }

    static void context() {
        reset();
        pair("我", "事", 4);
        check(data.associations("我").isEmpty(), "高频虚词四次不生效");
        pair("我", "事", 1);
        check(data.associations("我").get("事") <= 8, "虚词五次生效且条件概率分数封顶");
        for (String word : SHI) pair("你好", word, 3);
        check(data.associations("你好").size() == 5, "同一前词只保留五个正式搭配");
        int before = data.size();
        pair("A123", "事", 3); pair("你好", "123", 3);
        check(data.size() == before, "字母数字混串和单号不参与搭配");
        reset();
        pair("你好", "市", 3);
        for (int index = 0; index < 4; index++) {
            fresh(); type("64426", "你好", "你"); tap("词/你好");
            if (index == 1) now += 10001;
            if (index == 2) ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
            if (index == 3) fresh();
            type("744", SHI);
            check(index == 0 ? rank("市") == 1 && rank("是") == 2 : rank("是") == 1 && rank("市") > 2,
                    "搭配只用紧邻上下文，停顿、移光标、换框截断 #" + index);
        }
        fresh(); type("64426", "你好", "你"); tap("词/你好", "回车"); type("744", SHI);
        check(rank("市") > 2, "换行清空前词");
        fresh(); type("64426", "你好", "你"); tap("词/你好", "，"); type("744", SHI);
        check(rank("市") > 2, "标点清空前词");
        data.add("你好\tni hao");
        List<WordFrequency.Entry> removed = data.delete("你好\tni hao");
        check(removed.size() == 2 && data.size() == 0, "删词同步删除双向关联搭配");
        data.restore(removed);
        check(data.associations("你好").containsKey("市"), "撤销恢复被级联删除的搭配");
        check(new LearnedPage(data.entries(), "你好", 0).rows.size() == 2, "学习列表可用前词搜索搭配");
        int beforePairDelete = data.count("你好\tni hao");
        data.delete("@你好\t市");
        check(data.size() == 1 && data.count("你好\tni hao") == beforePairDelete, "只删搭配不删词条");
    }

    static void storage() throws Exception {
        reset();
        for (int index = 0; index < 50; index++) data.add("市\tshi");
        check(data.entries().get(0).weight == 10, "次数仍可统计，权重硬上限十");
        now += 60 * DAY;
        check(data.entries().get(0).effective(data.day()) == 5, "按天六十天半衰");
        data.add("时\tshi");
        now += 121 * DAY;
        pair("你好", "市", 3); pair("我", "是", 1);
        data.learn(null, AUTO, 1, true, null, null, 3);
        byte[] bytes = data.serialize(true, 4, 3);
        now += DAY * 100;
        WordFrequency restored = new WordFrequency(Files.createTempDirectory(Path.of("build/test-output/service"), "restore-").toFile(), () -> now);
        WordFrequency.Config config = restored.deserialize(bytes);
        check(config.enabled && config.limit == 4 && config.minimum == 3 && restored.size() == 2
                && restored.count("市\tshi") == 50 && restored.associations("你好").containsKey("市"), "备份平移日期，排除两类草稿和冷休眠");
        check(data.count("时\tshi") == 1 && data.count(AUTO) == 0, "低于零点一保留历史次数和草稿淘汰");
        boolean rejected = false;
        try { restored.deserialize(Arrays.copyOf(bytes, bytes.length - 1)); } catch (IOException expected) { rejected = true; }
        check(rejected && restored.size() == 2, "破损备份不覆盖原数据");
    }

    static void ranking() {
        reset();
        type("64426", "你好", "你");
        Composition query = EngineWorker.request;
        String[] base = {"你好", "你", "米", "拟", "泥", "迷", "妮", "尼"};
        FrequencyRanking empty = new FrequencyRanking(data, query, null, List.of(), base, Set.of(), 5, 3, "天气");
        check(empty.folded() == base && empty.expanded() == null, "空学习库复用原折叠和展开对象");
        for (String word : new String[]{"米好", "拟好", "尼好"}) {
            for (int index = 0; index < 3; index++) {
                data.learn(null, word + "\t" + (word.equals("米好") ? "mi hao" : "ni hao"), 2, true, null, null, 3);
                now += 600_000;
            }
        }
        for (int index = 0; index < 8; index++) data.add("nihao");
        FrequencyRanking mix = new FrequencyRanking(data, query, null, List.of(), base, Set.of(), 5, 3, null);
        List<String> words = Arrays.asList(mix.folded());
        check(words.subList(0, 6).equals(List.of("nihao", "尼好", "拟好", "米好", "你好", "你"))
                && words.size() == base.length + 4, "八次英文先于三个三次造词，原生相对顺序不变");
        fresh(); type("744", SHI);
        query = EngineWorker.request;
        pair("你好", "石", 3); pair("你好", "十", 4); pair("你好", "试", 5);
        for (String word : new String[]{"时", "事", "市"}) for (int index = 0; index < 6; index++) data.add(word + "\tshi");
        FrequencyRanking pooled = new FrequencyRanking(data, query, null, List.of(), SHI, Set.of(), 5, 3, "你好");
        words = Arrays.asList(pooled.folded());
        check(words.equals(List.of("市", "事", "时", "试", "十", "石", "是")),
                "六次单字和五、四、三次搭配共用次数序，全部排在原生前");
        data.correct("744", "时", true); data.correct("744", "时", true); data.correct("744", "时", true);
        FrequencyRanking negative = new FrequencyRanking(data, query, null, List.of(), SHI, Set.of(), 5, 3, "你好");
        check(Arrays.asList(negative.folded()).indexOf("时") >= 5, "负反馈压制历史正权重");
        FrequencyRanking hidden = new FrequencyRanking(data, query, null, List.of("时"), SHI, Set.of("时"), 5, 3, "你好");
        check(!Arrays.asList(hidden.folded()).contains("时"), "隐藏优先于置顶与所有学习信号");
        for (int index = 0; index < 3; index++) data.add("石\tshi");
        FrequencyRanking one = new FrequencyRanking(data, query, null, List.of(), SHI, Set.of(), 1, 3, "你好");
        check(Arrays.asList(one.folded()).equals(List.of("市", "事", "试", "十", "石", "时", "是")), "旧正值不截断，搭配去重且降权不撤销");
    }

    static void safeguards() throws Exception {
        reset();
        typeLockedShi(); tap("词/事");
        FrequencyChecks.drain();
        check(!new File(ime.getNoBackupFilesDir(), "frequency.bin").exists(), "待确认槽不写入聚合文件");
        InputSettings.LEARNING.save(settings, false);
        waitForCommit();
        check(data.size() == 0 && Handler.pending == null, "关总开关取消内存计时器");
        InputSettings.LEARNING.reset(settings);
        fresh(); typeLockedShi();
        check(rank("事") >= 2 && rank("事") <= 5, "提前确认前目标实际位于第二至第五位");
        tap("词/事");
        now += 50;
        tap("6");
        check(data.count("事\tshi") == 1 && data.entries().get(0).weight == 0.5, "下一词第一键提前确认中排半权重");
        fresh(); type("744", SHI);
        check(rank("石") >= 6, "全权重目标实际位于第六位或之后");
        tap("词/石"); waitForCommit();
        check(data.entries().stream().anyMatch(entry -> entry.word.equals("石") && entry.weight == 1), "第六位之后加一权重");
        now += DAY;
        fresh(); type("744", "事", "时", "是"); tap("词/事"); waitForCommit();
        check(data.count("事\tshi") == 2 && data.entries().stream().anyMatch(entry -> entry.word.equals("事")
                && entry.day == data.day() && entry.weight <= 0.6), "点首选计一次，保留低权重增益");
        fresh(); type("744", SHI); tap("词/市"); data.clear(); waitForCommit();
        check(data.size() == 0, "一键全忘不被待确认回调复活");
        for (int index = 0; index < 501; index++) {
            String word = "长" + (char) (0x4e00 + index);
            data.learn(null, word + "\tchang an", 1, true, "上", word, 3);
        }
        check(data.entries().stream().filter(entry -> entry.kind == WordFrequency.Kind.AUTO).count() == 500
                && data.entries().stream().filter(entry -> entry.kind == WordFrequency.Kind.PAIR).count() == 500,
                "两类草稿独立各限五百");
        now += 14 * DAY;
        check(data.size() == 0, "两类草稿均按首次入池日起十四天清除");
    }

    public static void main(String[] args) throws Exception {
        ime = new JiugongService(() -> now);
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        settings = ime.getSharedPreferences("settings", 0);
        // Replay the original Chinese learning sequences with fixed candidate positions.
        InputSettings.ENGLISH.save(settings, false);
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        check(InputSettings.LEARNING.read(settings), "自动进化默认开启");
        type("744", "是", "时", "事");
        tap("词/事");
        check(data.size() == 0 && Handler.pending != null, "成功上屏不立即计数");
        fresh();
        waitForCommit();
        check(data.size() == 0, "切换输入框丢弃内存待确认槽");
        type("744", "是", "时", "事");
        tap("词/事");
        waitForCommit();
        check(data.count("事\tshi") == 1, "四秒无回删计次");
        twoStage();
        penalties();
        context();
        storage();
        ranking();
        safeguards();
        EvolveReplay.run();
        LearningChecks.run();
        GestureReplay.run();
        ime.onDestroy();
        System.out.println("AutoEvolveTest passed=" + count);
    }
}
