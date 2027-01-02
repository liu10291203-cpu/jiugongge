package app.jiugong.ime;

import java.nio.file.*;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;

/** Actual Rime results, with the two service callbacks delivered in worker order. */
final class CorrectionServiceChecks {
    static void enter(String code) {
        fresh();
        for (char d : code.toCharArray()) tap(d == '\'' ? "分词" : String.valueOf(d));
    }

    static void lookup(String code) {
        enter(code);
        finishLookup();
    }

    static void finishLookup() {
        String[] raw = Rime.lookup(EngineWorker.input);
        Composition request = EngineWorker.request;
        String[] primary = request.filterCandidates(raw);
        boolean waitForRank = EngineWorker.requestedNeural && primary.length > 1 && request.neuralEligible()
                && request.assembled(primary[0], null);
        if (EngineWorker.requestedBeam || waitForRank || CandidatePins.needsSupplement(request, primary, EngineWorker.requestedPins)) {
            EngineWorker.primary = primary;
            EngineWorker.Result pending = EngineWorker.pending;
            EngineWorker.pending = null;
            ExpandedCandidates ready = ExpandedCandidates.supplement(request, primary, Rime::lookup);
            if (EngineWorker.requestedBeam)
                BeamSearch.supplement(request, ready, () -> ime.getAssets().open("beam.bin"));
            pending.show(primary, ready);
        } else {
            EngineWorker.deliver(raw);
            EngineWorker.deliverMore(Rime::lookup);
        }
    }

    private static void frozenCandidates(String mode) throws Exception {
        int cases = 0;
        // 同一组历史输入。词库快照独立冻结首选和候选顺序，保留旧评测答案。
        List<String> frozen = Files.readAllLines(Path.of("tests/candidates-0.1.59.tsv"));
        // Only changed candidate orders have new fingerprints. All first words
        // and the remaining rows must still match the original dictionary run.
        Map<String, String> changed = new HashMap<>();
        for (String delta : Files.readAllLines(Path.of("tests/candidates-0.1.64-abbrev.tsv"))) {
            String[] row = delta.split("\t");
            if (changed.put(row[0], row[1]) != null) throw new AssertionError("重复的候选快照");
        }
        // Removing the automatic hm alias changes completions and the correction tail.
        // Retain the exact old fingerprint too, so the original fixture stays independently checked.
        Map<String, String[]> updates = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("tests/candidates-iter9.tsv"))) {
            String[] row = line.split("\t");
            if (row.length != 3 || row[1].equals(row[2]) || updates.put(row[0], row) != null)
                throw new AssertionError("第九轮快照差异格式或重复");
        }
        // Eleven four-character boundary hits and three dictionary additions.
        Map<String, String[]> edges = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("tests/candidates-iter13.tsv"))) {
            String[] row = line.split("\t");
            if (row.length != 3 || row[1].equals(row[2]) || edges.put(row[0], row) != null)
                throw new AssertionError("第十三轮快照差异格式或重复");
        }
        Map<String, String[]> terms = new HashMap<>();
        for (String line : Files.readAllLines(Path.of("tests/candidates-iter19.tsv"))) {
            String[] row = line.split("\t");
            if (row.length != 3 || row[1].equals(row[2]) || terms.put(row[0], row) != null)
                throw new AssertionError("第十九轮快照差异格式或重复");
        }
        int differences = 0, updated = 0, edgeCount = 0, termCount = 0;
        java.security.MessageDigest baseline = java.security.MessageDigest.getInstance("SHA-256");
        for (String line : Files.readAllLines(Path.of("tests/accuracy-0.1.34.tsv"))) {
            String[] fields = frozen.get(cases).split("\t");
            if (fields.length != 3 || !fields[0].equals(line.split("\t")[0]))
                throw new AssertionError("候选快照与历史输入不一致 #" + (cases + 1));
            lookup(fields[0]);
            if (!fields[1].equals(Keyboard.shown[0])) throw new AssertionError(fields[0]);
            // An unchanged folded bar deliberately skips redrawing after the supplement.
            String folded = String.join("\n", Keyboard.shown);
            tap("候选切换");
            List<String> legacy = new ArrayList<>();
            for (List<String> group : CandidatePins.groups(Keyboard.more.groups, Keyboard.pins)) legacy.addAll(group);
            String fingerprint = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(
                    (folded + "\n" + Keyboard.more.groups + "\n" + String.join("\n", legacy))
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
            if (!fingerprint.equals(fields[2])) differences++;
            String expected = changed.getOrDefault(fields[0], fields[2]);
            String[] update = updates.get(fields[0]);
            if (update != null) {
                if (!expected.equals(update[1])) throw new AssertionError("历史指纹变化 " + fields[0]);
                expected = update[2];
                updated++;
            }
            String[] edge = edges.get(fields[0]);
            if (edge != null) {
                if (!expected.equals(edge[1])) throw new AssertionError("第十三轮之前的指纹变化 " + fields[0]);
                expected = edge[2];
                edgeCount++;
            }
            String[] term = terms.get(fields[0]);
            if (term != null) {
                if (!expected.equals(term[1])) throw new AssertionError("第十九轮之前的指纹变化 " + fields[0]);
                expected = term[2];
                termCount++;
            }
            check(fingerprint.equals(expected) && Keyboard.expandedWords.size() <= 200
                    && Keyboard.expandedWords.get(0).equals(Keyboard.shown[0])
                    && Keyboard.expandedItems.stream().map(CandidatePanel.Item::action).distinct().count()
                    == Keyboard.expandedItems.size(),
                    mode + "逐条对照简混拼与数字别名修订后的折叠和原分组，展开首选、限量与消费去重 #" + (cases + 1));
            baseline.update((folded + "\n" + Keyboard.more.groups + "\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            tap("候选切换");
            tap("空格");
            if (!fields[1].contentEquals(ime.text)) throw new AssertionError(fields[0]);
            cases++;
        }
        check(cases == 254 && frozen.size() == cases, mode + "全 254 条历史输入的真实首选与空格上屏逐条符合 0.1.59 快照");
        check(changed.size() == 54 && updates.size() == 16 && updated == 16
                && edges.size() == 14 && edgeCount == 14
                && terms.size() == 13 && termCount == 13 && differences == 87 && HexFormat.of().formatHex(baseline.digest())
                .equals("ec05e54c096dc1f190ff3f467c55c17e97451cc5e5420e3b993c3885985eab26"),
                mode + "全 254 条折叠及展开候选核对，本轮补词改变 13 条，167 条与最初快照一致");
    }

    private static void previewChecks() {
        for (String row : new String[]{
                "757 全简拼 quan'jian'pin q'j'p", "75746 全简拼 quan'jian'pin q'j'pin",
                "782657 全简拼 quan'jian'pin quan'j'p", "78265426746 全简拼 quan'jian'pin quan'jian'pin",
                "9655 我看看 wo'kan'kan wo'k'k", "6499 你想想 ni'xiang'xiang ni'x'x",
                "776946 拼音 pin'yin q'po'xin", "7469946 亲 qin'w'xin qin'w'xin",
                "9464264 银行 yin'hang yin'hang", "74845426 睡觉 shui'jiao shui'jiao"}) {
            String[] f = row.split(" ");
            lookup(f[0]);
            check(f[1].equals(Keyboard.shown[0]) && f[2].equals(Keyboard.pronunciation)
                    && f[3].equals(Keyboard.display), f[0] + " 服务首选读音及原键段独立核对");
            tap("回车");
            check(f[3].replace("'", "").contentEquals(ime.text) && Keyboard.raw.isEmpty(),
                    f[0] + " 回车仍提交原键段且清空组合");
        }
        lookup("75746");
        tap("改音/2");
        check(Keyboard.locks == 2 && "q'j'746".equals(Keyboard.raw)
                && Keyboard.display.startsWith("q'j'"), "末字改音只锁前两个实际首字母");
        lookup("75746");
        tap("词/全简拼");
        check("全简拼".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "点选混拼一次消费五键");
        lookup("65897956");
        check("你今天晚上有空吗".equals(Keyboard.shown[0])
                && "ni'jin'tian'wan'shang'you'kong'ma".equals(Keyboard.pronunciation),
                "长简拼首选整句与八音节一致");
        tap("空格");
        check("你今天晚上有空吗".contentEquals(ime.text) && Keyboard.raw.isEmpty(),
                "长简拼空格消费全部首字母");
    }

    // A staged phrase may be learned under its physical digits even though
    // there is no whole-word row in the bundled mixed-code index.
    private static void learnedPreview() {
        var settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        InputSettings.LEARNING.save(settings, true);
        try {
            for (String[] parts : new String[][]{
                    {"9699", "我", "现在", "wo'xian'zai"},
                    {"9659", "我", "可以", "wo'ke'yi"},
                    {"64773", "你", "输入法", "ni'shu'ru'fa"}}) {
                data.clear();
                String code = parts[0], word = parts[1] + parts[2];
                for (int i = 0; i < 3; i++) {
                    lookup(code);
                    tap("词/" + parts[1]);
                    finishLookup();
                    tap("词/" + parts[2]);
                    settle();
                }
                lookup(code);
                check(data.count(word + "\t" + code) == 3 && word.equals(Keyboard.shown[0])
                        && parts[3].equals(Keyboard.pronunciation), code + " 分段实选学成的混拼首选与可见读音");
                tap("候选切换");
                check(word.equals(Keyboard.expandedWords.get(0)) && parts[3].equals(Keyboard.pronunciation)
                        && Collections.frequency(Keyboard.expandedWords, word) == 1,
                        code + " 展开已学混拼首选唯一且预览同步");
                tap("候选切换", "空格");
                check(word.contentEquals(ime.text) && Keyboard.raw.isEmpty(), code + " 已学混拼空格整串消费");
            }
        } finally {
            data.clear();
            InputSettings.LEARNING.save(settings, false);
        }
    }

    static void run(String root) throws Exception {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        // The frozen word lists and the learned-only English tests predate english.tsv.
        // EnglishChecks below creates a separate service with the full asset set.
        ime.getAssets().withoutEnglishDictionary = true;
        ime.onCreate();
        ime.onCreateInputView();
        if (!Rime.open(root, true)) throw new AssertionError("真实服务测试引擎启动失败");
        frozenCandidates("默认开启空学习库");
        InputSettings.LEARNING.save(ime.getSharedPreferences("settings", 0), false);
        frozenCandidates("关闭学习");
        previewChecks();
        learnedPreview();

        for (String row : new String[]{
                "746946 拼音 拼音", "64426 你好 你好", "9426924 现在 现在",
                "776946 拼音 拼音", "65426 嗯叫 你好",
                "74646 器皿 拼音", "6446 迷宫 你好", "942692 闲杂 现在",
                "7469946 亲 拼音", "644226 你哈按 你好", "94269224 闲杂比 现在",
                "746496 请我 拼音", "64462 你 你好", "9426294 下蚂蚁 现在",
                "746646 贫民 拼音", "746'646 贫民 拼音"
        }) {
            String[] fields = row.split(" ");
            String code = fields[0], first = fields[1], target = fields[2];
            lookup(code);
            tap("空格");
            check(Keyboard.raw.isEmpty() ? first.contentEquals(ime.text)
                    : first.equals(Keyboard.staged) && ime.text.length() == 0,
                    code + " 服务空格选择原首选或无精确时的救援词，余码未空时暂存");
            if (first.equals(target)) continue;
            lookup(code);
            boolean visible = Arrays.asList(Keyboard.shown).contains(target);
            if (visible) {
                check(target.equals(Keyboard.shown[1]), code + " 补查回调刷新折叠第 2 位");
            } else {
                tap("词/" + target);
                check(ime.text.length() == 0 && code.equals(Keyboard.raw), code + " 折叠不可点击隐藏项");
            }
            tap("候选切换");
            check(Collections.frequency(Keyboard.expandedWords, target) == 1,
                    code + " 展开容错目标正好一次");
            if (visible) tap("候选切换");
            tap("词/" + target);
            check(target.contentEquals(ime.text) && Keyboard.raw.isEmpty(), code + " 点选后整串消费");
            tap("退格");
            if ("拼音".equals(target)) {
                check(ime.text.length() == 0 && code.equals(Keyboard.raw), code + " 无关联字时退格恢复误触原码和分词符");
            } else {
                check(target.contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.suggestions.length == 0,
                        code + " 容错词有关联字时退格只收起");
            }
        }

        lookup("65426");
        String[] natural = Keyboard.shown.clone();
        tap("置顶/" + natural[0]);
        check(Keyboard.pins.size() == 1 && !Arrays.asList(Keyboard.shown).contains(natural[1]),
                "加置顶后撤去第二位容错");
        lookup("65426");
        check(!Arrays.asList(Keyboard.shown).contains(natural[1]), "已有置顶，补查不露头");
        tap("置顶/" + natural[0]);
        check(Keyboard.pins.isEmpty() && Arrays.equals(Keyboard.shown, natural), "解除置顶后恢复分级");

        // Force an empty primary and a single completion path for every edit type.
        for (String code : new String[]{"65426", "644226", "64462", "6446"}) {
            enter(code);
            String[] empty = Associations.EMPTY;
            ExpandedCandidates rescue = ExpandedCandidates.supplement(EngineWorker.request, empty,
                    k -> k.equals("64426") ? new String[]{"你好"} : empty);
            EngineWorker.Result pending = EngineWorker.pending;
            EngineWorker.pending = null;
            pending.show(empty, rescue);
            check(rescue.correctionsFolded && Arrays.equals(Keyboard.shown, new String[]{"你好"}),
                    code + " 模拟无精确时折叠救援");
            tap("空格");
            check("你好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), code + " 模拟救援空格整串上屏");
        }
        FrequencyChecks.run();
        Build064Checks.run();
        Build058Checks.run();
        StripLockChecks.run();
        Build059Checks.run();
        Build060Checks.run();
        Build054Checks.run();
        Build055Checks.run();
        Build056Checks.run();
        PersonalWordChecks.run();
        LongInputChecks.run();
        ime.onDestroy();
        check(android.os.Handler.pending == null, "切换服务实例前销毁旧实例并取消待确认学习");
        Build061Checks.run();
        ime.onDestroy();
        EnglishChecks.run();
        EnglishSegmentChecks.run();
        PanelChecks.run();
        OperationPathChecks.run();
        EditorTypeChecks.run();
        DefaultOrderChecks.run();
        SentenceOrderChecks.run();
        NeuralChecks.run();
        BeamChecks.run();
        Rime.closeSession();
    }
}
