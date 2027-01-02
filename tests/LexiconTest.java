package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class LexiconTest {
    private static int passed;

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
        passed++;
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String words(List<Lexicon.Entry> entries) {
        StringJoiner result = new StringJoiner("/");
        for (Lexicon.Entry entry : entries) result.add(entry.word);
        return result.toString();
    }

    private static void assets(Path out) throws IOException {
        Lexicon index;
        try (InputStream dictionary = Files.newInputStream(out.resolve("rime/pinyin_simp.dict.yaml"));
             InputStream idioms = Files.newInputStream(out.resolve("rime/idioms.txt"))) {
            index = Lexicon.read(dictionary, idioms);
        }
        Set<String> expected = new HashSet<>(), extra = new HashSet<>();
        for (String line : Files.readAllLines(Paths.get("engine/data/pinyin_simp.dict.yaml"))) {
            if (line.contains("\t") && !line.startsWith("#")) expected.add(line.split("\t")[0]);
        }
        for (String line : Files.readAllLines(Paths.get("engine/data/idiom-extra.tsv")))
            extra.add(line.split("\t")[0]);
        expected.addAll(extra);
        // 分类页只展示一至四字。apk.py 另逐词核对五至七字长词进入简拼索引。
        check(expected.size() == 72163, "两份原件合计 72163 个不同词，含 33 个长词");
        for (String line : Files.readAllLines(Paths.get("engine/data/phrase-extra.tsv")))
            expected.add(line.split("\t")[0]);
        check(expected.size() == 72309, "40 条长句补词及 106 条领域补词均为新增词");
        expected.removeIf(word -> word.length() > 4);
        int[] sizes = {16472, 34005, 7667, 14127, 7126};
        Set<String> found = new HashSet<>(), subset = new HashSet<>();
        int readings = 0;
        for (Lexicon.Group group : Lexicon.Group.values()) {
            List<Lexicon.Entry> rows = index.group(group);
            check(rows.size() == sizes[group.ordinal()], group.title + " 去重行数 " + rows.size());
            Lexicon.Reading previous = null;
            for (Lexicon.Entry entry : rows) {
                Lexicon.Reading main = entry.readings.get(0);
                if (previous != null && (previous.weight < main.weight || (previous.weight == main.weight
                        && previous.pinyin.compareTo(main.pinyin) > 0))) throw new AssertionError("组内顺序");
                previous = main;
                if (group == Lexicon.Group.IDIOMS) {
                    if (!subset.add(entry.word) || entry.group != Lexicon.Group.FOUR || !entry.idiom)
                        throw new AssertionError("成语归属");
                } else {
                    if (!found.add(entry.word) || entry.word.length() != group.ordinal() + 1 || entry.group != group)
                        throw new AssertionError("词长或互斥");
                    readings += entry.readings.size();
                }
            }
        }
        check(found.size() == 72271 && index.size() == found.size() && found.equals(expected) && readings == 72971,
                "四组互斥、顺序正确，覆盖三份原件所有一至四字词与读音");
        check(subset.equals(extra) && found.containsAll(subset), "成语与补表逐词相同，仅是四字词子集");
        Lexicon.Entry polyphone = index.search("行").get(0);
        check(polyphone.word.equals("行") && polyphone.readings.size() == 2
                && polyphone.readings.get(0).pinyin.equals("xing") && polyphone.readings.get(1).pinyin.equals("hang"),
                "行合并为一行，主读音按权重选取");
        check(index.search("nihao").get(0).readings.get(0).display().equals("ni hao · 64426"), "读音与九键编码");
        check(index.search("阿猫阿狗").get(0).groupLabel().equals("四字词 · 成语补充"), "搜索标注组及成语子集");
    }

    private static void matching() throws IOException {
        Lexicon index = Lexicon.read(stream("你\tni\t1\n你好\tni hao\t2\n想你\txiang ni\t900\n"
                + "拟爱\tni ai\t99\n泥\tni\t7\n泥\tni\t3\n呢\tne\t900\n呢\tni\t6\n"
                + "西安\txi an\t1\n西安人\txi an ren\t2\n洗\txi\t9\n喜爱\txi ai\t40\n"
                + "吓\txia\t3\n吓人\txia ren\t80\n先\txian\t8\n西岸\txi an\t6\n"
                + "北爱\tbei ai\t4\n吧\tba\t3\n爸爸\tba ba\t20\n北爱人\tbei ai ren\t50\n"
                + "坏行\tpinyin\t9\n错\tcuo\t99999999999\n\tcuo\t2\n坏\tbad!\t1\n"
                + "坏\thuai\t9\t多列\n# 注释\n坏\t huai\t9\n好\thao\t-3\n"), stream("坏行\n"));
        check(words(index.search("你")).equals("你/你好/想你"), "词精确、前缀、内部子串按层命中");
        check(words(index.search("NI")).equals("呢/泥/你/拟爱/你好"), "多音取最佳匹配层，全拼精确优先于高权重前缀");
        check(words(index.search("ba")).equals("吧/爸爸/北爱/北爱人"), "全拼精确、全拼前缀、首字母精确、首字母前缀分层");
        check(words(index.search("xa")).equals("喜爱/西岸/西安/西安人"), "全库首字母精确和前缀，层内按权重");
        check(words(index.search("ian")).isEmpty() && words(index.search("angni")).isEmpty(), "不做拼音内部子串匹配");
        check(index.search("泥").get(0).readings.size() == 1 && index.search("泥").get(0).readings.get(0).weight == 7,
                "重复读音只留最高权重");
        check(index.search("坏").isEmpty() && index.search("错").isEmpty() && words(index.search("好")).equals("好/你好"),
                "坏行、溢出、空词和列数错误不影响后续有效行");
        check(Lexicon.read(stream("...\n错\tcuo\t?\n"), stream("")).size() == 0, "无有效词时空状态");
    }

    private static Runnable take(BlockingQueue<Runnable> queue) throws InterruptedException {
        Runnable task = queue.poll(5, TimeUnit.SECONDS);
        if (task == null) throw new AssertionError("任务未交付");
        return task;
    }

    private static void jobs() throws Exception {
        BlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();
        List<String> results = new ArrayList<>();
        Lexicon index = Lexicon.read(stream("你\tni\t1\n他\tta\t2\n"), stream(""));
        Runnable late;
        try (LexiconJobs jobs = new LexiconJobs(queue::add)) {
            jobs.load(name -> { throw new IOException(); }, data -> results.add(data == null ? "空" : "异常"));
            take(queue).run();
            check(results.equals(Collections.singletonList("空")), "资产打不开时交付空状态");
            jobs.search(index, "ni", rows -> results.add(words(rows)));
            Runnable stale = take(queue);
            jobs.search(index, "ta", rows -> results.add(words(rows)));
            stale.run();
            take(queue).run();
            check(results.equals(Arrays.asList("空", "他")), "过期代数不可覆盖新搜索");
            jobs.search(index, "ta", rows -> results.add("已取消"));
            jobs.search(index, "ni", rows -> results.add(words(rows)));
            take(queue).run();
            check(results.equals(Arrays.asList("空", "他", "你")), "连续输入只交付最后的防抖任务");
            jobs.load(name -> stream("你\tni\t1\n"), data -> results.add("迟到"));
            late = take(queue);
        }
        late.run();
        check(results.size() == 3, "离开后不接受迟到的加载回调");

        CountDownLatch started = new CountDownLatch(1), interrupted = new CountDownLatch(1);
        try (LexiconJobs jobs = new LexiconJobs(queue::add)) {
            jobs.load(name -> {
                started.countDown();
                try {
                    Thread.sleep(10000);
                } catch (InterruptedException cancelled) {
                    interrupted.countDown();
                    throw new InterruptedIOException();
                }
                return stream("");
            }, data -> results.add("中断后回调"));
            if (!started.await(5, TimeUnit.SECONDS)) throw new AssertionError("加载未启动");
            jobs.cancel();
            jobs.search(index, "ni", rows -> results.add(words(rows)));
            take(queue).run();
            check(interrupted.getCount() == 0 && results.size() == 4 && results.get(3).equals("你"),
                    "取消运行中的加载会中断旧任务，后续任务可继续工作");
        }
    }

    private static void reset(Path out) throws IOException {
        SharedPreferences store = new SharedPreferences();
        store.edit().putString("words_v1", "你好\tni hao").apply();
        PersonalWords personal = new PersonalWords(store);
        CandidatePins pins = new CandidatePins(store);
        pins.toggle("64426", "你好");
        Map<String, ?> keep = store.getAll();
        personal.hide("64", "你", pins);
        personal.hide("426", "好", pins);
        int writes = store.writes;
        personal.clearHidden();
        check(store.writes == writes + 1 && store.getAll().equals(keep) && personal.hidden().isEmpty()
                && personal.words().size() == 1 && pins.load("64426").contains("你好"), "一次只删 hidden_v1，保留 words_v1 与真实置顶键");
        WordFrequency learned = new WordFrequency(Files.createTempDirectory(out, "learned-").toFile());
        int[] managed = {0};
        learned.onManage(() -> managed[0]++);
        learned.add("你好\tni hao", null);
        personal.hide("64", "你", pins);
        check(learned.size() == 1 && personal.hidden().size() == 1 && Lexicon.restoreDefaults(learned, personal)
                && learned.size() == 0 && personal.hidden().isEmpty() && managed[0] == 1 && store.getAll().equals(keep),
                "恢复默认清空已学和隐藏，不覆盖管理回调");
        writes = store.writes;
        check(!Lexicon.restoreDefaults(learned, personal) && managed[0] == 1 && store.writes == writes,
                "已经是默认状态不执行任何写入");
    }

    public static void main(String[] args) throws Exception {
        Path out = Paths.get(args[0]);
        assets(out);
        matching();
        jobs();
        reset(out);
        System.out.println("LexiconTest passed=" + passed);
    }
}
