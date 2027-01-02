package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.enter;

/** Replay fixed decoder replies through both real candidate projections. */
final class RankingChecks {
    private static int failures;

    private static void expect(boolean ok, String name) {
        if (ok) check(true, name);
        else {
            failures++;
            System.out.println("FAIL " + name + " folded=" + Arrays.toString(Keyboard.shown)
                    + " expanded=" + Keyboard.expandedWords);
        }
    }

    private static List<String> bar() { return Arrays.asList(Keyboard.shown); }

    private static boolean absent(String word) {
        return !bar().contains(word) && !Keyboard.expandedWords.contains(word);
    }

    private static void open(String... words) {
        EngineWorker.deliver(words);
        tap("候选切换");
        if (!Keyboard.box.expanded()) throw new AssertionError("未打开候选面板");
    }

    private static void locks(WordFrequency data) {
        enter("434");
        EngineWorker.deliver("黑", "给");
        tap("词/给");
        settle();
        enter("434");
        tap("音/hei");
        open("黑", "给");
        expect(data.count("给\tgei") == 1 && Keyboard.locks == 1 && "hei".equals(Keyboard.display)
                && bar().equals(List.of("给", "黑")) && Keyboard.expandedWords.equals(bar()),
                "保留既有单字同键补入规则，锁 hei 后已学给仍排第一且不改变锁音");
        data.add("给你\tgei ni");
        enter("43464");
        tap("音/hei");
        open("黑");
        expect(absent("给你") && bar().equals(List.of("给", "黑")), "锁 hei 后两栏均不补入异音整词给你");
        enter("43464");
        tap("音/gei", "音/ni");
        open("给你");
        expect(Keyboard.locks == 2 && bar().equals(List.of("给你", "给"))
                && Keyboard.expandedItems.stream().anyMatch(i -> i.word.equals("给") && i.end == 3),
                "已学短前缀只校验其消费范围内的锁，余下锁不阻止补入");
        tap("展开词/3/给");
        expect("给".equals(Keyboard.staged) && "ni".equals(Keyboard.raw), "展开选短前缀保留后续锁音");

        data.clear();
        data.add("你好\tni hao");
        fresh();
        tap("6", "4", "长按/g", "2", "6");
        open("你");
        expect(Keyboard.locks == 1 && absent("你好"), "未锁开头时后段明确选 g 不补入同键 h 的你好");
        fresh();
        tap("6", "4", "长按/h", "2", "6");
        open("你");
        expect(bar().contains("你好"), "后段选择匹配的 h 允许召回你好");
        enter("64'4'26");
        tap("音/ni");
        open("你");
        expect(bar().contains("你好"), "同音锁后仍可跨手动分词召回整词");
    }

    private static void english(WordFrequency data) {
        data.clear();
        data.add("mi");
        data.add("ni");
        enter("64");
        tap("音/ni");
        open("你");
        expect(Keyboard.locks == 1 && bar().equals(List.of("ni", "mi", "你")) && Keyboard.expandedWords.equals(bar()),
                "按完整键位学习的英文跨锁音匹配，最近学习优先");
        enter("6'4");
        open("你");
        expect(bar().containsAll(List.of("ni", "mi")), "无锁的分词仍按完整键位召回英文");
        data.clear();
        data.add("cpu");
        enter("278");
        open("出去");
        expect(bar().equals(List.of("cpu", "出去", "CPU")) && Keyboard.expandedWords.equals(bar()),
                "已学小写单独靠前，未学英文仍跟随原生，大小写在两栏各出现一次");
    }

    private static void fallback(WordFrequency data) {
        data.clear();
        enter("555555");
        EngineWorker.finishEmptyLookup();
        String word = Keyboard.shown[0];
        tap("词/" + word);
        settle();
        enter("555555");
        EngineWorker.finishEmptyLookup();
        tap("置顶/" + word, "音/k", "候选切换");
        expect(word.startsWith("啦") && data.count(word + "\t555555") == 1
                && Keyboard.display.startsWith("k'") && bar().get(0).startsWith("看") && absent(word),
                "兜底改选 k 后已学且置顶的 l 整句不能抢回首选");
        tap("音/l");
        expect(word.equals(bar().get(0)) && word.equals(Keyboard.expandedWords.get(0)),
                "兜底改回 l 后符合首字母的置顶整句仍在两栏首位");
    }

    private static void competition(WordFrequency data, SharedPreferences settings) {
        data.clear();
        InputSettings.saveLimit(settings, "1");
        for (String word : List.of("你好", "美好")) {
            enter("64");
            EngineWorker.deliver("你", "米");
            tap("词/" + word);
            settle();
        }
        enter("64");
        open("你", "米");
        expect(data.count("你好\t64") == 1 && data.count("美好\t64") == 1
                && bar().equals(List.of("美好", "你好", "你", "米")), "同码简拼各学一次，最近学习在前，旧正值不截断");
        expect(Collections.frequency(Keyboard.expandedWords, "美好") == 1
                && Keyboard.expandedWords.subList(0, 2).equals(bar().subList(0, 2)),
                "同码已学简拼仍在展开栏出现一次");
        tap("展开词/2/美好");
        expect("美好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开点击已学的简拼仍消费完整编码");
        InputSettings.PROMOTIONS.reset(settings);
    }

    private static void openReadings() {
        enter("64");
        EngineWorker.deliver("你", "米", "嗯");
        EngineWorker.deliverMore(code -> code.equals("ng") || code.equals("n'4")
                ? new String[]{"嗯"} : Associations.EMPTY);
        tap("候选切换");
    }

    private static boolean bothReadings() {
        return Keyboard.expandedItems.stream().filter(i -> i.word.equals("嗯") && i.end == 1).count() == 1
                && Keyboard.expandedItems.stream().filter(i -> i.word.equals("嗯") && i.end == 2).count() == 1;
    }

    private static void spans(WordFrequency data, SharedPreferences settings) {
        data.clear();
        openReadings();
        expect(bothReadings(), "未学习时展开保留嗯的 n 和 ng 两种消费跨度");
        for (int i = 0; i < 3; i++) data.add("嗯\tn");
        openReadings();
        expect(bothReadings(), "学过一键嗯后展开仍可选两键嗯，同文同跨度去重");
        tap("展开词/2/嗯");
        expect("嗯".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "选择两键嗯不沿用一键的消费位置");
        settle();
        data.clear();
        for (int i = 0; i < 3; i++) data.add("嗯\tn");
        data.add("嗯\t64");
        enter("64");
        open("你", "米", "嗯");
        tap("词/嗯");
        expect("嗯".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "同文完整按键记录不被更高频的一键前缀截短");
        fresh();
        data.add("泥\tni");
        data.add("泥\tni");
        InputSettings.saveLimit(settings, "1");
        enter("64");
        open("你", "米", "嗯", "泥");
        expect(bar().get(0).equals("泥") && Keyboard.expandedWords.get(0).equals("泥"),
                "一键前缀三次不借给两键整码一次，泥的两次居首");
        InputSettings.PROMOTIONS.reset(settings);
    }

    private static void signals(WordFrequency data) {
        data.clear();
        enter("64425");
        EngineWorker.deliver("你", "米");
        EngineWorker.deliverMore(code -> code.equals("64426") ? new String[]{"你好"} : Associations.EMPTY);
        expect(bar().equals(List.of("你", "你好", "米")), "近键纠错只进第二位，保留原生首选和相对顺序");
        tap("词/你好");
        settle();
        expect(data.count("你好\t64425") == 1 && data.count("你好\tni hao") == 0,
                "纠错按实际输入学习一次，不污染正确全拼");
        enter("64425");
        open("你", "米");
        expect(bar().equals(List.of("你好", "你", "米")) && Keyboard.expandedWords.equals(bar()),
                "下次同码补查未到时两栏已可召回纠错整句");
        data.clear();
        String auto = "米好\tmi hao";
        data.add("米好\t64426");
        data.learn(null, auto, 2, true, null, null, 1);
        for (int i = 0; i < 5; i++) data.learnSelection(auto, null, 2, true, null, null, 1);
        for (int i = 0; i < 3; i++) {
            learningOffset += 601_000;
            data.learn(null, null, 2, true, "明天", "你好", 1);
        }
        enter("64426");
        open("你", "米");
        expect(bar().equals(List.of("米好", "你", "米")) && Keyboard.expandedWords.equals(bar()),
                "无原生整词时五次主动命中的造词可首选，整句同文不重复");
        FrequencyRanking ranked = new FrequencyRanking(data, EngineWorker.request, null, List.of(),
                new String[]{"你", "米", "你好"}, Set.of(), 5, 1, "明天");
        expect(Arrays.asList(ranked.folded()).equals(List.of("米好", "你好", "你", "米")),
                "六次造词先于三次搭配，同文整句只占一席");
    }

    static void run() throws Exception {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        Map<String, byte[]> assets = ime.getAssets().fixtures;
        assets.put("rime/spellings.tsv", ("434\tgei\n434\thei\n64\tni\n64\tmi\n426\thao\n"
                + "634\tmei\n52\tla\n526\tkan\n6\tn\n64\tng\n248\tchu\n78\tqu\n").getBytes(UTF_8));
        assets.put("rime/pinyin_simp.dict.yaml", ("给\tgei\t191937\n黑\thei\t14316\n给你\tgei ni\t31117\n"
                + "你\tni\t973526\n米\tmi\t15995\n好\thao\t5000\n你好\tni hao\t20728\n美好\tmei hao\t5001\n"
                + "啦啦啦\tla la la\t604\n看看\tkan kan\t57939\n嗯\tn\t31982\n嗯\tng\t31982\n"
                + "出去\tchu qu\t26649\n").getBytes(UTF_8));
        byte[] common = new byte[(0xa000 - 0x4e00) / 8];
        Arrays.fill(common, (byte) 0xff);
        assets.put("rime/common-han.bin", common);
        assets.put("initials.tsv", "64\t你好\t美好\n".getBytes(UTF_8));
        assets.put("english.tsv", "CPU\t12000\tnew\n".getBytes(UTF_8));
        ime.onCreate();
        ime.onCreateInputView();
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        try {
            Frequency075Checks.run(data);
            locks(data);
            english(data);
            fallback(data);
            SharedPreferences settings = ime.getSharedPreferences("settings", 0);
            competition(data, settings);
            spans(data, settings);
            signals(data);
        } finally {
            ime.onDestroy();
        }
        if (failures > 0) throw new AssertionError("RankingChecks failures=" + failures);
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("RankingChecks passed=" + count);
    }
}
