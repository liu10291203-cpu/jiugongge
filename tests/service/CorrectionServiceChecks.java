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
        if (CandidatePins.needsSupplement(request, primary, EngineWorker.requestedPins)) {
            EngineWorker.Result pending = EngineWorker.pending;
            EngineWorker.pending = null;
            pending.show(primary, ExpandedCandidates.supplement(request, primary, Rime::lookup));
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
        int differences = 0;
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
            check(fingerprint.equals(changed.getOrDefault(fields[0], fields[2])) && Keyboard.expandedWords.size() <= 200
                    && Keyboard.expandedWords.get(0).equals(Keyboard.shown[0])
                    && Keyboard.expandedItems.stream().map(CandidatePanel.Item::action).distinct().count()
                    == Keyboard.expandedItems.size(),
                    mode + "逐条对照简混拼修订后的折叠和原分组，展开首选、限量与消费去重 #" + (cases + 1));
            baseline.update((folded + "\n" + Keyboard.more.groups + "\n")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            tap("候选切换");
            tap("空格");
            if (!fields[1].contentEquals(ime.text)) throw new AssertionError(fields[0]);
            cases++;
        }
        check(cases == 254 && frozen.size() == cases, mode + "全 254 条历史输入的真实首选与空格上屏逐条符合 0.1.59 快照");
        check(changed.size() == 54 && differences == 58 && HexFormat.of().formatHex(baseline.digest())
                .equals("bd7b147340dfb0d599c032ea220ccb73bbbd5f81099a58fb31395a25846fc8a3"),
                mode + "全 254 条折叠及展开候选核对，58 条顺序更新，196 条与原快照一致");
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

        for (String row : new String[]{
                "746946 拼音 拼音", "64426 你好 你好", "9426924 现在 现在",
                "776946 拼音 拼音", "65426 嗯叫 你好",
                "74646 器皿 拼音", "6446 你 你好", "942692 闲杂 现在",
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
        Rime.closeSession();
    }
}
