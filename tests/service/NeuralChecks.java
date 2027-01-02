package app.jiugong.ime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Real JNI, personal order and the final visible bar, including deferred input. */
final class NeuralChecks {
    private static final String CODE = "96627426454832654253";
    private static final String WINNER = "我马上就到家了";
    private static final String LONG_CODE = "62543942524649686349688845426332426458";
    private static final String TARGET = "那接下来你有没有推荐的长句";
    private static final String PATH = "na|jie'xia'lai|ni|you|mei'you|tui'jian|de|chang|ju";

    // Controlled post-Rime and post-beam snapshots. The separate JNI replay
    // measures what the real decoder actually recalls for this input.
    static void prefixLookup(String[] primary, Map<String,String> paths) {
        enter(LONG_CODE);
        EngineWorker.primary = primary;
        ExpandedCandidates more = ExpandedCandidates.display(null);
        more.groups.putAll(EngineWorker.request.groups(primary));
        if (EngineWorker.requestedBeam) {
            if (paths == null) {
                // Reproduce incremental typing within the decoder's per-key deadline.
                Composition typed = new Composition(EngineWorker.request);
                typed.clear();
                for (char key : LONG_CODE.toCharArray()) {
                    typed.push(key);
                    ExpandedCandidates step = ExpandedCandidates.display(null);
                    BeamSearch.supplement(typed, step, () -> ime.getAssets().open("beam.bin"));
                    more.beamReadings = step.beamReadings;
                }
            } else more.beamReadings = paths;
        }
        EngineWorker.Result pending = EngineWorker.pending;
        EngineWorker.pending = null;
        pending.show(primary, more);
    }

    private static void longCompetition(WordFrequency data) {
        var prefs = ime.getSharedPreferences("settings", 0);
        // A genuine panel-only winner (third supplementary sentence).
        lookup("546842648633936639264");
        String sentence = "今天过得怎么样";
        check(sentence.equals(Keyboard.shown[0]) && Keyboard.more.beamPanel.indexOf(sentence) == 2
                && "jin'tian'guo'de'zen'me'yang".equals(Keyboard.pronunciation),
                "真实展开整句参加竞争并按胜者切分");
        tap("候选切换");
        check(Keyboard.expandedWords.subList(0,3).equals(Arrays.asList(Keyboard.shown).subList(0,3))
                && Collections.frequency(Keyboard.expandedWords, sentence) == 1, "展开胜者只出现一次且两栏前三一致");
        tap("候选切换");
        int scores = EngineWorker.scores;
        lookup("287445874269436642668");
        check("不识庐山真面目".equals(Keyboard.shown[0]) && EngineWorker.requestedBeam
                && !Keyboard.more.beamOrder.isEmpty() && EngineWorker.scores == scores, "长码有补句时词典精确首选也不参评");

        String[] head = {"吗", "那"};
        prefixLookup(head, null);
        String natural = Keyboard.shown[0];
        String reading = Keyboard.more.beamReadings.get(natural);
        check(reading != null && reading.replace('|', '\'').equals(Keyboard.pronunciation)
                && EngineWorker.request.matchesFull(BeamSearch.spelling(reading))
                && Arrays.asList(Keyboard.shown).contains("吗"), "单字开头配真实 JNI 束，胜者覆盖截图全码且保留吗 "
                        + natural + "，路径数 " + Keyboard.more.beamOrder.size());
        scores = EngineWorker.scores;
        InputSettings.ENGLISH.save(prefs, false);
        Map<String,String> paths = new LinkedHashMap<>();
        paths.put(TARGET, PATH);
        prefixLookup(head, Collections.emptyMap());
        check("吗".equals(Keyboard.shown[0]) && EngineWorker.scores == scores, "没有全拼路径不改前缀首选");
        prefixLookup(head, Collections.singletonMap(TARGET, "na|jie'xia'lai"));
        check("吗".equals(Keyboard.shown[0]) && EngineWorker.scores == scores, "没有覆盖全串的补句不参评");
        InputSettings.NEURAL.save(prefs, false);
        prefixLookup(head, paths);
        String[] off = Keyboard.shown.clone();
        check(Arrays.equals(off, new String[]{"吗", "那", TARGET}), "关闭智能排序仍只补到第三位");
        InputSettings.NEURAL.reset(prefs);
        prefixLookup(new String[]{"吗"}, paths);
        check(Arrays.equals(Keyboard.shown, new String[]{TARGET,"吗"}), "仅有一个单字和一个合格整句也能提升");
        paths.put("吗接下来你有没有推荐的长句", "ma" + PATH.substring(2));
        prefixLookup(head, paths);
        check(TARGET.equals(Keyboard.shown[0]) && "吗".equals(Keyboard.shown[1])
                && PATH.replace('|', '\'').equals(Keyboard.pronunciation)
                && Keyboard.pronunciation.equals(Keyboard.display) && data.size() == 0,
                "单字让位给神经首项，预览从 ma 改为 na，展示不学习");
        tap("置顶/吗");
        scores = EngineWorker.scores;
        prefixLookup(head, paths);
        check("吗".equals(Keyboard.shown[0]) && EngineWorker.scores == scores, "置顶单字阻断整句提升");
        tap("置顶/吗");
        data.add("吗\tma");
        prefixLookup(head, paths);
        check(TARGET.equals(Keyboard.shown[0]) && "吗".equals(Keyboard.shown[1])
                && EngineWorker.scores == scores + 1, "已学单字前缀让位并保留");
        prefixLookup(head, Collections.emptyMap());
        check(Arrays.equals(head, Keyboard.shown), "没有完整路径时保留学习顺序");
        data.add("吗\tma");
        data.add(TARGET + "\t" + LONG_CODE);
        scores = EngineWorker.scores;
        prefixLookup(head, paths);
        check(TARGET.equals(Keyboard.shown[0]) && EngineWorker.scores == scores,
                "已学整句精确首选优先于更高频的前缀");
        data.clear();
        data.add("不\tbu");
        lookup("287445874269436642668");
        check("不识庐山真面目".equals(Keyboard.shown[0]) && EngineWorker.scores == scores,
                "已学单字不能挤走词典精确首选");
        data.clear();
        data.add("吗\tma");
        lookup("62");
        check("吗".equals(Keyboard.shown[0]), "短码学一次单字置前");
        prefixLookup(head, paths);
        tap("置顶/那");
        prefixLookup(head, paths);
        check("那".equals(Keyboard.shown[0]), "精确置顶优先于前缀学习和整句");
        tap("置顶/那");
        NeuralRank.release();
        ime.getAssets().fixtures.put(NeuralRank.ASSET, new byte[1]);
        prefixLookup(head, paths);
        check(Arrays.equals(head, Keyboard.shown) && Keyboard.more.beamPanel.isEmpty(),
                "带学习前缀时模型失败恢复整列原序");
        data.clear();
        prefixLookup(head, paths);
        check(Arrays.equals(off, Keyboard.shown), "空学习时模型错误不会误当作第一个补句胜出");
        ime.getAssets().fixtures.remove(NeuralRank.ASSET);
        EngineWorker.holdScore = true;
        prefixLookup(head, paths);
        tap("空格");
        check(ime.text.length() == 0 && EngineWorker.delayed != null, "前缀让位计算期间延迟空格");
        EngineWorker.delayed.run();
        EngineWorker.holdScore = false;
        EngineWorker.delayed = null;
        settle();
        check(TARGET.contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && data.count(TARGET + "\t" + LONG_CODE) == 1, "空格一次上屏整句并按完整原码学习一次");
        data.clear();
        InputSettings.ENGLISH.reset(prefs);
    }

    private static void learnedSentences(WordFrequency data) {
        data.clear();
        List<String> history = List.of("我\two", "字\tzi", "这\tzhe", "明天\tming tian", "我们\two men",
                "这个\tzhe ge", "视频\tshi pin", "字\tzi");
        for (String item : history) data.add(item);
        List<String> rows;
        try {
            rows = Files.readAllLines(Path.of("tests/iter20.tsv"));
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        for (String line : rows) {
            String[] fields = line.split("\t");
            if (!fields[0].equals("真机")) continue;
            fresh();
            for (char key : fields[2].toCharArray()) {
                tap(String.valueOf(key));
                finishLookup();
            }
            String first = Keyboard.shown[0];
            check(EngineWorker.request.assembled(first, Keyboard.more)
                    && EngineWorker.request.consumptionEnd(first, Keyboard.more) == fields[2].length()
                    && WordFrequency.englishDigits(Keyboard.pronunciation.replace("'", "")).equals(fields[2]),
                    "带学习逐键整句首选和预览消费全码 " + fields[2].length());
            tap("候选切换");
            List<String> prefixes = history.stream().map(row -> row.split("\t"))
                    .filter(row -> row[0].length() == 1 && fields[2].startsWith(WordFrequency.englishDigits(row[1])))
                    .map(row -> row[0]).toList();
            check(!prefixes.isEmpty() && first.equals(Keyboard.expandedWords.get(0))
                    && Keyboard.expandedWords.containsAll(prefixes),
                    "展开同步胜者并保留学习单字 " + fields[2].length());
            tap("候选切换", "空格");
            check(first.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "空格直接提交整句 " + fields[2].length());
        }
        data.clear();
    }

    static void run() {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.onCreate();
        ime.onCreateInputView();
        var prefs = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.clear();
        check(InputSettings.NEURAL.read(prefs), "拼装候选智能排序默认开启");
        lookup(CODE);
        String[] on = Keyboard.shown.clone();
        check(WINNER.equals(on[0]) && "wo'ma'shang'jiu'dao'jia'le".equals(Keyboard.pronunciation)
                && data.size() == 0, "真实推理提升补句，预览跟随首选，展示不学习");
        tap("候选切换");
        check(Keyboard.expandedWords.subList(0, 3).equals(Arrays.asList(on).subList(0, 3))
                && Collections.frequency(Keyboard.expandedWords, WINNER) == 1, "提升后展开前三与折叠一致");
        tap("候选切换");
        InputSettings.NEURAL.save(prefs, false);
        finishLookup();
        String[] off = Keyboard.shown.clone();
        check(!EngineWorker.requestedNeural && "我妈抢救到家了".equals(off[0])
                && WINNER.equals(off[2]) && off[1].equals(on[1]) && off[0].equals(on[2]),
                "关开关恢复原序，开启时前缀槽位固定");
        InputSettings.NEURAL.reset(prefs);
        finishLookup();
        check(Arrays.equals(on, Keyboard.shown), "重开恢复智能排序");
        tap("置顶/" + off[0]);
        int before = EngineWorker.scores;
        lookup(CODE);
        check(off[0].equals(Keyboard.shown[0]) && before == EngineWorker.scores, "置顶首选不参评");
        tap("置顶/" + off[0]);
        tap("词/" + off[0]);
        settle();
        lookup(CODE);
        check(data.count(off[0] + "\t" + CODE) == 1 && off[0].equals(Keyboard.shown[0])
                && EngineWorker.scores == before, "已学首选不参评");
        data.clear();
        lookup("7496");
        check("日我".equals(Keyboard.shown[0]) && "人工智能".equals(Keyboard.shown[4])
                && EngineWorker.scores == before, "次位精确词典词不参与拼装竞争");
        lookup("64");
        check(EngineWorker.scores == before, "词典首选整栏保持");
        lookup("96'" + CODE.substring(2));
        check(!EngineWorker.requestedNeural, "分词阻断重排");
        lookup(CODE);
        tap("音/wo");
        check(!EngineWorker.requestedNeural && EngineWorker.request.lockedCount() == 1, "锁音阻断重排");
        EngineWorker.holdScore = true;
        lookup(CODE);
        tap("空格");
        check(ime.text.length() == 0 && EngineWorker.delayed != null, "等待重排时空格不抢先提交");
        EngineWorker.delayed.run();
        check(WINNER.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "等待中的空格提交重排胜者");
        settle();
        data.clear();
        lookup(CODE);
        Runnable stale = EngineWorker.delayed;
        tap("2");
        stale.run();
        check(Keyboard.raw.equals(CODE + "2") && Keyboard.shown.length == 0, "旧推理不回填新键串");
        EngineWorker.holdScore = false;
        EngineWorker.delayed = null;
        NeuralRank.release();
        ime.getAssets().fixtures.put(NeuralRank.ASSET, new byte[4486280]);
        lookup(CODE);
        check(Arrays.equals(off, Keyboard.shown), "错误摘要的等长权重退回原序");
        ime.getAssets().fixtures.put(NeuralRank.ASSET, new byte[1]);
        lookup(CODE);
        check(Arrays.equals(off, Keyboard.shown), "截断权重退回原序");
        ime.getAssets().fixtures.remove(NeuralRank.ASSET);
        lookup(CODE);
        check(Arrays.equals(on, Keyboard.shown), "模型恢复后可重试");
        data.correct(CODE, "我", true);
        int scored = EngineWorker.scores;
        lookup(CODE);
        check(EngineWorker.scores == scored + 1 && WINNER.equals(Keyboard.shown[0]),
                "降权补位段不阻断神经重排");
        data.clear();
        longCompetition(data);
        learnedSentences(data);
        start(TYPE_CLASS_NUMBER);
        int queries = EngineWorker.queries;
        tap("2", "3");
        check(queries == EngineWorker.queries, "直输框不请求智能排序");
        data.clear();
        NeuralRank.release();
        ime.onDestroy();
    }
}
