package app.jiugong.ime;

import android.content.SharedPreferences;
import android.os.Handler;
import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

/** Offline editor replay plus the disk, archive and beam boundaries. */
public final class PersonalMemoryTest {
    private static int passed;
    private static final long DAY = 86400000L;
    private static long now = 20000 * DAY;
    private static WordFrequency db;
    private static SharedPreferences prefs;
    private static final String A = "明天\tming tian", B = "红茶\thong cha", C = "湖边\thu bian";
    private static final String AB = "明天红茶", FULL = code("ming tian hong cha"), INITIAL = code("mthc");
    private static final Path ROOT = Path.of("build/iter21");
    private static String code(String py) { return WordFrequency.readingDigits(py); }
    private static PersonalMemory.Block block(String... words) { return new PersonalMemory.Block(Arrays.asList(words)); }
    private static void verify(boolean yes, String label) {
        if (!yes) throw new AssertionError(label + " / " + Arrays.toString(Keyboard.shown));
        passed++;
        System.out.println("PASS 个人词库 " + label);
    }
    private static void type(String digits, String... words) {
        for (char d : digits.toCharArray()) tap(String.valueOf(d));
        EngineWorker.deliver(words);
    }
    private static void pick(String key) {
        String word = PersonalMemory.text(key);
        type(code(PersonalMemory.reading(key)), word, word.substring(0,1));
        tap("词/" + word);
    }
    private static void settle() {
        now += 4000;
        if (Handler.pending != null) Handler.pending.run();
    }
    private static void replay() {
        fresh();
        pick(A);
        pick(B);
        settle();
    }
    private static int position(String word) { return Arrays.asList(Keyboard.shown).indexOf(word) + 1; }

    static void editorReplay() {
        verify(InputSettings.MEMORY.read(prefs), "默认开启");
        replay();
        verify(db.count(A) == 1 && db.count(B) == 1 && db.edgeCount() == 1 && db.nodeCount() == 2,
                "两次独立实选共享两词和一条跨段边");
        type(FULL, "明", "名");
        verify(position(AB) > 1, "一次精确全拼注入但不置顶");
        fresh();
        type(INITIAL, "明", "名");
        verify(position(AB) > 1, "一次精确简拼注入但不置顶");
        replay();
        fresh();
        type(FULL, "明", "名");
        verify(position(AB) == 1 && Keyboard.more.extraEnds.get(AB) == FULL.length(), "重复全拼第一且完整消费");
        tap("候选切换");
        verify(Collections.frequency(Keyboard.expandedWords, AB) == 1 && AB.equals(Keyboard.expandedWords.get(0)),
                "展开与折叠去重并同首选");
        tap("候选切换", "空格");
        settle();
        verify(AB.contentEquals(ime.text) && db.count(A) == 2 && db.count(B) == 2
                && db.count(AB + "\t" + FULL) == 0, "组合上屏不增加单词或精确整句计数");
        verify(prefs.getLong("rank_saved",0) == 1, "实际首选救回对账");
        fresh();
        type(INITIAL, "明", "名");
        verify(position(AB) == 1, "重复简拼第一");
        tap("词/明");
        verify("明".contentEquals(ime.text) && prefs.getLong("rank_lost",0) == 1, "旧首选命中新首选带偏");
        fresh();
        type(FULL.substring(0, FULL.length()-1) + "9", "明");
        verify(position(AB) == 0, "错键不触发组合召回");
        fresh();
        type(FULL, "明", "名");
        InputSettings.MEMORY.save(prefs, false);
        if (EngineWorker.pending != null) EngineWorker.deliver("明", "名");
        verify(position(AB) == 0 && db.edgeCount() > 0, "关闭立即恢复原候选并保留数据");
        int before = db.edgeCount();
        fresh(); pick(B); pick(C); settle();
        verify(db.edgeCount() == before, "关闭不采集");
        InputSettings.MEMORY.save(prefs, true);
        fresh(); type(FULL, "明", "名");
        verify(position(AB) == 1, "重新开启立即召回");
        db.clearMemory();
        verify(db.nodeCount() == 0 && db.count(B) == 3 && position(AB) == 0, "单独清空组合保留词频");
    }

    static void boundaries() {
        for (String boundary : List.of("。", "回车", "换应用")) {
            fresh(); db.clear();
            pick(A); settle();
            if (boundary.equals("换应用")) {
                EditorInfo e = new EditorInfo();
                e.inputType = TYPE_CLASS_TEXT;
                e.packageName = "another.editor";
                ime.onStartInput(e, false); ime.onStartInputView(e, false);
            } else tap(boundary);
            pick(B); settle();
            verify(db.count(B) == 1 && db.edgeCount() == 0, boundary + "断开");
        }
        fresh(); db.clear();
        long deletes = prefs.getLong("rank_deleted", 0);
        pick(A); pick(B);
        tap("退格");
        settle();
        verify(db.count(B) == 0 && db.edgeCount() == 0 && prefs.getLong("rank_deleted", 0) == deletes+1,
                "立即删除撤销待确认槽并仅计一次删除");
        for (String mode : List.of("直输", "网页", "浏览器", "禁止学习")) {
            fresh(); db.clear();
            EditorInfo e = new EditorInfo();
            e.packageName = mode.equals("浏览器") ? "org.chromium.browser" : "app.editor";
            e.inputType = mode.equals("直输") ? TYPE_CLASS_NUMBER : mode.equals("网页") ? 0xa1 : TYPE_CLASS_TEXT;
            if (mode.equals("禁止学习")) e.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            ime.onStartInput(e, false); ime.onStartInputView(e, false); ime.onWindowShown();
            long total = prefs.getLong("rank_trials",0);
            if (mode.equals("直输")) tap("1","2");
            else { pick(A); pick(B); settle(); }
            verify(db.nodeCount() == 0 && db.size() == 0 && prefs.getLong("rank_trials",0) == total, mode + "无学习和对账");
        }
        fresh();
    }

    static void selections() {
        fresh(); db.clear();
        String digits = code("hang") + code("ni hao").repeat(12);
        type(digits, "航", "行");
        tap("词/航", "退格");
        EngineWorker.deliver("航", "行");
        tap("词/行");
        for (int repeat = 0; repeat < 12; repeat++) {
            EngineWorker.deliver("你"); tap("词/你");
            EngineWorker.deliver("好"); tap("词/好");
        }
        settle();
        String text = "行" + "你好".repeat(12);
        PersonalMemory graph = db.snapshot(true,5,1).memory;
        verify(text.contentEquals(ime.text) && graph.terms.containsKey(text + "\thang" + " ni hao".repeat(12)),
                "25 段实际暂存、撤段重选保留非主读音和完整长块");
        verify(graph.edges.containsKey("行\thang\n你\tni") && graph.edges.get("你\tni\n好\thao").internal == 1
                && !db.hasLearning("航"), "逐段边界不被长词覆盖，同块重复边只计一次");
        fresh(); db.clear();
        NeuralChecks.prefixLookup(new String[]{"吗", "那"}, null);
        String selected = Keyboard.shown[0], path = Keyboard.more.beamReadings.get(selected);
        verify(path != null && path.contains("|"), "实际 JNI 长句返回带边界的胜出路径");
        tap("词/" + selected); settle();
        graph = db.snapshot(true,5,1).memory;
        String previous = null;
        int offset = 0;
        for (String unit : path.split("\\|")) {
            int end = offset + unit.split("'").length;
            String key = selected.substring(offset, end) + "\t" + unit.replace('\'', ' ');
            if (previous != null && !graph.edges.containsKey(previous + "\n" + key))
                throw new AssertionError("JNI 路径分词边丢失：" + offset);
            previous = key;
            offset = end;
        }
        verify(offset == selected.length() && graph.terms.containsKey(selected + "\t" + BeamSearch.spelling(path)),
                "实际 JNI 长句每个分词边和整块读音均保留");
    }

    static void graph() {
        db.clear();
        PersonalMemory.Block a = block(A), b = block(B,C,"喝茶\the cha");
        List<String> longWords = new ArrayList<>();
        for (int i = 0; i < 8; i++) longWords.addAll(List.of("今天\tjin tian","周末\tzhou mo","晴天\tqing tian"));
        PersonalMemory.Block many = new PersonalMemory.Block(longWords);
        db.record(null, a); db.record(a, b); db.record(b, many);
        PersonalMemory m = db.snapshot(true,5,1).memory;
        verify(m.terms.containsKey(many.key) && m.terms.containsKey(b.key)
                && m.terms.containsKey(PersonalMemory.combine(B,C)) && m.terms.size() < 36, "一词、三词、24 词块与内部片段去重");
        verify(m.edges.values().stream().anyMatch(e -> e.left.equals(b.key) && e.right.equals(many.key)
                && e.direct == 1), "长块保留完整跨段边");
        PersonalMemory.Edge direct = m.edges.get(A+"\n"+B);
        PersonalMemory.Edge inner = m.edges.get(B+"\n"+C);
        verify(direct.weight(db.day()) > inner.weight(db.day()) && Math.abs(inner.weight(db.day())-Math.log1p(.45)) < 1e-9,
                "内部边固定四五折");
        verify(m.edges.get(longWords.get(0)+"\n"+longWords.get(1)).count() == 1,
                "单次长块重复短语不算独立上屏");
        verify(m.search(code("jt z m q t".replace(" ","")), db.day()).get(0).count == 1, "多段精确简拼路径");
        verify(!m.search(code("mthchb"), db.day()).isEmpty(), "跨段接内部路径");
        db.clear(); db.record(null,a); db.record(a,block(B)); db.record(a,block(B));
        PersonalMemory.Path path = db.recall(FULL).get(0);
        verify(path.score > db.recall(INITIAL).get(0).score && path.eligible(), "同次数全拼权重高于简拼");
        now += DAY * 240;
        verify(!db.recall(FULL).get(0).eligible(), "旧边衰减失去首选资格");
        db.clear();
        PersonalMemory.Block one = block("明\tming"), two = block("茶\tcha");
        db.record(null,one); db.record(one,two); db.record(one,two);
        verify(!db.recall(code("mc")).get(0).eligible() && db.recall(code("m")).isEmpty(), "一两个首字母不置顶");
        fresh(); type(code("mc"), "那", "你");
        verify(position("明茶") > 1, "短简拼在实际候选中靠后");
    }

    static void pathEvidence() {
        fresh(); db.clear();
        PersonalMemory.Block first = block(A), middle = block(B), last = block(C);
        db.record(null, first);
        for (int repeat = 0; repeat < 2; repeat++) {
            db.record(first, middle);
            db.record(middle, last);
        }
        String full = FULL + code("hu bian");
        verify(!db.recall(full).get(0).eligible(), "两条各自重复的边不能替代整段重复证据");
        type(full, "明", "名");
        verify(position(AB + "湖边") > 1, "纯拼接多跳只参评不抢首选");
        tap("忘记/" + AB + "湖边");
        verify(db.recall(full).isEmpty() && !db.hasLearning(AB + "湖边") && !db.recall(FULL).isEmpty(),
                "纯边候选可直接忘记且保留独立前缀");
        db.record(middle, last);
        db.record(null, block(A,B,C));
        verify(!db.recall(full).get(0).eligible(), "整段只上屏一次不能借旧边升首");
        db.record(null, block(A,B,C));
        verify(db.recall(full).get(0).eligible(), "整段独立上屏两次可以升首");
        now += DAY * 300;
        db.record(null, block(PersonalMemory.combine(A,B)));
        verify(!db.recall(FULL).get(0).eligible(), "单词上屏不续活旧片段");
        db.clear(); db.add(A); db.add(C);
        db.record(null, first); db.record(first, middle); db.record(middle, last);
        List<WordFrequency.Entry> removed = db.delete(A);
        db.forgetWord("湖边");
        db.restore(removed);
        verify(db.edgeCount() == 1 && !db.hasLearning("湖边") && !db.recall(FULL).isEmpty(),
                "撤销只还原本次删除，不复活后来忘记的无关边");
        removed = db.delete(A);
        db.forgetWord("红茶");
        db.restore(removed);
        verify(db.count(A) == 1 && !db.hasLearning("红茶") && db.edgeCount() == 0,
                "另一端已忘记时撤销不重建悬空边");
    }

    static void effective() {
        fresh(); db.clear(); RankingStats.reset(prefs);
        String frequent = "时\tshi", rare = "市\tshi";
        for (int index = 0; index < 5; index++) db.add(frequent);
        db.add(rare); db.add(rare);
        WordFrequency.Entry history = db.snapshot(true, 5, 1).records.get(frequent);
        int day = db.day();
        verify(Math.abs(history.active(day + 89) - 5 * Math.pow(.5, 89 / 60.0)) < 1e-9,
                "第 89 天按 60 天半衰期计分");
        verify(history.active(day + 90) == 0 && history.active(day + 91) == 0, "第 90、91 天过期");
        now += 91 * DAY;
        type("744", "是", "事", "市", "时");
        verify(Arrays.asList(Keyboard.shown).subList(0, 4).equals(List.of("时", "市", "是", "事")), "过期按历史次数排在未学原序之前");
        db.add("事\tshi");
        fresh(); type("744", "是", "事", "市", "时");
        verify(position("事") == 1 && position("时") == 2 && position("市") == 3, "新学一次领先、历史保底第二档");
        tap("词/时"); settle();
        verify(prefs.getLong("rank_lost", 0) == 1 && prefs.getLong("rank_old", 0) == 1
                && prefs.getLong("rank_new", 0) == 0, "历史首选命中新排序带偏实际对账");
        verify(db.snapshot(true, 5, 1).records.get(frequent).active(db.day()) == 1, "新选择不续活旧次数");
        verify(RankingStats.report(prefs).contains("旧首选命中率 100.0%"), "诊断命中率");
        FrequencyRanking pinned = new FrequencyRanking(db, EngineWorker.request, null, List.of("是"),
                new String[]{"是", "时", "事"}, Set.of(), 5, 1, null);
        verify(pinned.folded()[0].equals("是"), "置顶先于有效次数");
    }

    static void migration() throws Exception {
        Path dir = Files.createTempDirectory(ROOT, "migration-");
        Path file = dir.resolve("frequency.bin");
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file))) {
            out.writeUTF(A); out.writeInt(7);
            out.writeUTF(AB + "\t" + FULL); out.writeInt(4);
        }
        WordFrequency original = new WordFrequency(dir.toFile(), () -> now);
        byte[] legacy = original.rollbackV2();
        Files.write(file, legacy);
        for (int index = 0; index < 2; index++) {
            WordFrequency reopened = new WordFrequency(dir.toFile(), () -> now);
            reopened.replaceSync(reopened.snapshot(true, 5, 1));
            verify(reopened.size() == 2 && reopened.count(A) == 7 && reopened.edgeCount() == 0
                    && Arrays.equals(legacy, reopened.rollbackV2()), "旧行与二版迁移、整句不造边、幂等回滚 #" + index);
        }
        WordFrequency restored = new WordFrequency(dir.toFile(), () -> now);
        WordFrequency.Snapshot snap = restored.snapshot(true, 5, 1);
        snap.memory.record(null, block(A), db.day());
        snap.memory.record(block(A), block(B), db.day());
        restored.replaceSync(snap);
        WordFrequency disk = new WordFrequency(dir.toFile(), () -> now);
        verify(disk.count(A) == 7 && disk.recall(FULL).size() == 1 && Arrays.equals(legacy, disk.rollbackV2()),
                "合库重开加载索引、旧版投影不含边");
        List<WordFrequency.Entry> removed = disk.delete(A);
        verify(disk.count(A) == 0 && disk.edgeCount() == 0 && disk.recall(FULL).isEmpty(), "删除级联");
        disk.restore(removed);
        verify(disk.count(A) == 7 && disk.recall(FULL).size() == 1, "撤销恢复词条和边");
        disk.forgetWord("明天");
        verify(!disk.hasLearning("明天") && disk.edgeCount() == 0, "忘记候选级联");
    }

    static void prepare(BackupStore store, BackupData before, BackupData target, PersonalWords.Readings table) throws Exception {
        java.util.concurrent.FutureTask<Void> task = new java.util.concurrent.FutureTask<>(() -> {
            store.prepare(before, target, table);
            return null;
        });
        new Thread(task).start();
        task.get();
    }

    static void backup() throws Exception {
        fresh(); db.clear(); replay(); replay();
        BackupStore store = new BackupStore(ime.getNoBackupFilesDir(), ime.getSharedPreferences("candidates", 0),
                prefs, ime.getSharedPreferences("phrases", 0), ime.getSharedPreferences("clips", 0), "0.1.89");
        PersonalWords.Readings table = new PersonalWords.Readings(ime.getAssets().open("rime/spellings.tsv"),
                ime.getAssets().open("character-readings.tsv"));
        BackupOptions options = new BackupOptions();
        android.widget.CompoundButton toggle = new android.widget.CompoundButton();
        options.bindMemory(toggle);
        verify(toggle.isChecked(), "导出组合选项首次绑定默认勾选");
        BackupData source = store.snapshot(false);
        options.apply(source);
        verify(source.evolution.memory.edges.size() == 1 && source.settings.keySet().stream().noneMatch(key -> key.startsWith("rank_")),
                "默认备份含组合不含统计");
        BackupData other = store.snapshot(false);
        PersonalMemory incoming = new PersonalMemory();
        incoming.record(null, block(A), db.day() - 1);
        incoming.record(block(A), block(B), db.day() - 1);
        incoming.record(null, block(A, B), db.day() - 1);
        incoming.record(null, block(A, B), db.day() - 1);
        other.evolution.memory = incoming;
        BackupData combined = BackupData.merge(source, other).target;
        PersonalMemory.Edge edge = combined.evolution.memory.edges.get(A + "\n" + B);
        verify(edge.direct == 2 && edge.internal == 2 && edge.day == db.day()
                && combined.evolution.memory.edges.size() == 1, "同边交叉冲突分别取直接、内部次数及最近日期的较高值");
        BackupData repeated = BackupData.merge(combined, other).target;
        PersonalMemory.Edge again = repeated.evolution.memory.edges.get(A + "\n" + B);
        verify(again.direct == 2 && again.internal == 2 && again.day == db.day()
                && repeated.evolution.memory.edges.size() == 1, "同一组合备份重复导入不累加边权或回退日期");
        toggle.setChecked(false);
        android.widget.CompoundButton rebound = new android.widget.CompoundButton();
        options.bindMemory(rebound);
        verify(!rebound.isChecked(), "取消勾选后重建控件保持选择");
        BackupData excluded = store.snapshot(true);
        options.apply(excluded);
        verify(excluded.evolution.memory.terms.isEmpty() && excluded.clips == null && db.edgeCount() == 1,
                "取消仅作用于导出快照而非本机组合");
        for (boolean locked : List.of(false, true)) {
            String mode = locked ? "加锁" : "明文";
            File file = ROOT.resolve(locked ? "locked.jg" : "plain.jg").toFile();
            char[] password = locked ? "test-passphrase".toCharArray() : null;
            File limited = ROOT.resolve(locked ? "locked-no-memory.jg" : "plain-no-memory.jg").toFile();
            try (OutputStream output = new FileOutputStream(limited)) {
                BackupFile.write(output, excluded, password, now, "0.1.89");
            }
            BackupData without = BackupFile.read(limited, password, table);
            verify(without.evolution.memory.terms.isEmpty() && without.evolution.memory.edges.isEmpty()
                    && without.learned.equals(source.learned) && BackupData.merge(source, without).target.evolution.memory.edges.size() == 1,
                    mode + "取消组合导出读回无节点无边，词频保留且合并不清空本地边");
            try (OutputStream output = new FileOutputStream(file)) {
                BackupFile.write(output, source, password, now, "0.1.89");
            }
            BackupData decoded = BackupFile.read(file, password, table);
            verify(decoded.evolution.memory.edges.get(A + "\n" + B).direct == 2 && decoded.learned.get(A) == 2
                    && decoded.settings.keySet().stream().noneMatch(key -> key.startsWith("rank_")),
                    mode + "往返保留边和次数无统计");
            fresh(); db.clear(); db.add(C); db.add(A);
            BackupData before = store.snapshot(true);
            BackupData target = BackupData.merge(before, decoded).target;
            prepare(store, before, target, table);
            RankingStats.selected(prefs, true, false);
            store.commit(before, target, false);
            verify(db.count(A) == 2 && db.count(C) == 1 && db.recall(FULL).get(0).count == 2
                    && prefs.getLong("rank_trials", 0) == 0, mode + "合并取高保留本地、统计归零");
            fresh(); type(FULL, "明", "名");
            verify(position(AB) == 1, mode + "导入后下次查询立即生效");
            BackupData current = store.snapshot(true), prior = store.previous(table);
            prepare(store, current, prior, table); store.commit(current, prior, true);
            verify(db.count(A) == 1 && db.count(C) == 1 && db.recall(FULL).isEmpty(), mode + "撤销导入恢复索引");
        }
        now += 400 * DAY;
        db.add(A); now += DAY; db.add(A);
        BackupData dated = store.snapshot(false);
        File archive = ROOT.resolve("history.jg").toFile();
        try (OutputStream output = new FileOutputStream(archive)) {
            BackupFile.write(output, dated, null, now, "0.1.89");
        }
        BackupData decoded = BackupFile.read(archive, null, table);
        WordFrequency.Entry recent = decoded.evolution.records.get(A), cold = decoded.evolution.records.get(C);
        verify(cold.count == 1 && cold.active(db.day()) == 0 && recent.count == 3
                && Math.abs(recent.active(db.day()) - 1 - Math.pow(.5, 1.0 / 60)) < 1e-9,
                "过期历史与跨日有效桶真实备份往返，新增选择不激活旧次数");
    }

    static void capacity() throws Exception {
        PersonalMemory memory = new PersonalMemory();
        memory.record(null, block(A), 1); memory.record(null, block(B), 1);
        memory.record(null, block(C), 1);
        for (int index = 0; index < PersonalMemory.TERMS - 2; index++)
            memory.record(null, block((char)(0x4e00 + index) + "\tshi"), 2);
        memory.trim(Set.of("明天", "红茶"));
        verify(memory.terms.size() == PersonalMemory.TERMS && memory.terms.containsKey(A) && memory.terms.containsKey(B)
                && !memory.terms.containsKey(C), "词条容量优先淘汰久未用、保留置顶和手动词");
        List<String> keys = new ArrayList<>(memory.terms.keySet());
        for (int index = 0; index <= PersonalMemory.EDGES; index++) {
            String left = keys.get(index / keys.size()), right = keys.get(index % keys.size());
            memory.record(block(left), block(right), 3);
        }
        memory.trim(Set.of());
        verify(memory.edges.size() == PersonalMemory.EDGES && !memory.edges.containsKey(A + "\n" + A), "边容量和最旧淘汰");
        BackupData local = new BackupData(), incoming = new BackupData();
        local.pins.put(CandidatePins.index(code("ming tian")), List.of("明天"));
        incoming.words.add(B);
        local.learned.put(A, 1); incoming.learned.put(B, 1);
        local.learned.put(C, 100);
        for (int index = 0; index < WordFrequency.LIMIT - 2; index++)
            local.learned.put((char)(0x4e00 + index) + "\tshi", 3);
        BackupData legacy = BackupData.merge(local, incoming).target;
        verify(legacy.learned.size() == WordFrequency.LIMIT && legacy.learned.containsKey(A)
                && legacy.learned.containsKey(B), "旧档超限保护两侧置顶与手动词");
        WordFrequency.Config config = new WordFrequency.Config(true,5,1);
        local.evolution = new WordFrequency.Snapshot(db.day(), config);
        local.evolution.addLegacy(local.learned);
        local.evolution.records.put(C, local.evolution.records.get(C).shift(-120));
        incoming.evolution = new WordFrequency.Snapshot(db.day(), config);
        incoming.evolution.addLegacy(incoming.learned);
        local.evolution.memory = memory;
        incoming.evolution.memory.record(null, block(C), 4);
        incoming.evolution.memory.record(block(C), block(A), 4);
        BackupData.Plan plan = BackupData.merge(local, incoming);
        WordFrequency.Snapshot merged = plan.target.evolution;
        verify(plan.lostWords == 1 && !merged.records.containsKey(C) && merged.records.containsKey(A)
                && merged.records.containsKey(B) && merged.counts().equals(plan.target.learned),
                "合并正式池按最近使用裁剪，老高频先于置顶与手动词淘汰");
        verify(merged.memory.terms.size() == PersonalMemory.TERMS && merged.memory.terms.containsKey(A)
                && merged.memory.terms.containsKey(B) && merged.memory.edges.size() <= PersonalMemory.EDGES
                && merged.memory.edges.containsKey(C + "\n" + A), "两侧图超限保留保护项与新边");
        WordFrequency live = new WordFrequency(Files.createTempDirectory(ROOT, "capacity-").toFile(), () -> now);
        live.protect(() -> Set.of("明天", "红茶"));
        live.replaceSync(merged);
        now += DAY;
        live.add(C);
        verify(live.size() == WordFrequency.LIMIT && live.count(A) == 1 && live.count(B) == 1 && live.count(C) == 1,
                "运行中正式池超限仍保留置顶和手动词");
    }

    static void neural() {
        fresh(); db.clear(); replay(); replay();
        EngineWorker.lastScore = null;
        fresh(); type(FULL, "明", "名");
        Composition query = EngineWorker.request;
        NeuralRank request = EngineWorker.lastScore;
        verify(request != null && Arrays.asList(request.choices).contains(AB)
                && NeuralRank.score(request, () -> ime.getAssets().open(NeuralRank.ASSET)) >= 0,
                "个人路径由服务注入、进入真实神经评分");
        fresh(); EngineWorker.holdScore = true;
        type(FULL, "明", "名");
        Runnable delayed = EngineWorker.delayed;
        ExpandedCandidates extra = ExpandedCandidates.display(null);
        extra.groups.putAll(EngineWorker.request.groups(EngineWorker.primary));
        EngineWorker.supplement.accept(extra);
        tap("空格");
        verify(delayed != null && ime.text.length() == 0, "个人评分期间补查不抢先发布或上屏");
        delayed.run(); settle();
        verify(AB.contentEquals(ime.text) && db.count(A) == 2 && db.count(B) == 2, "补查后按最终个人首选提交且不重复计词频");
        fresh(); type(FULL, "明", "名");
        delayed = EngineWorker.delayed;
        EngineWorker.holdScore = false;
        InputSettings.MEMORY.save(prefs, false);
        EngineWorker.deliver("明", "名"); delayed.run();
        verify(position(AB) == 0 && position("明") == 1, "关组合后迟到评分不得回写旧个人首选");
        InputSettings.MEMORY.save(prefs, true);
        String[] base = {"明", "名"};
        BeamSearch.Personal pin = new BeamSearch.Personal(db, query, null, List.of("明"), null, Set.of(), base, base);
        verify(pin.finish(pin.folded, "明")[0].equals("明"), "个人路径不越置顶");
        BeamSearch.Personal hidden = new BeamSearch.Personal(db, query, null, List.of(), null, Set.of(AB), base, base);
        verify(hidden.paths.isEmpty(), "隐藏项无组合注入");
        db.add("明天红叉\t" + FULL);
        fresh(); type(FULL, "明", "名");
        verify(position("明天红叉") == 1 && position(AB) > 1, "全码学习硬保护");
        fresh(); db.clear();
        PersonalMemory.Block head = block("拟\tni"), tail = block("好\thao");
        db.record(null, head); db.record(head, tail); db.record(head, tail);
        type(code("ni hao"), "你好", "你");
        verify(position("你好") == 1 && position("拟好") > 1, "未降权词典精确首选硬保护");
        tap("候选切换");
        verify(Keyboard.expandedWords.subList(0,2).equals(List.of("你好", "拟好")), "展开保留词典首选和组合次序");
    }

    static void pending() {
        fresh(); db.clear(); pick(A);
        InputSettings.MEMORY.save(prefs, false); InputSettings.MEMORY.save(prefs, true);
        settle(); pick(B); settle();
        verify(db.count(A) == 1 && db.edgeCount() == 0, "切换开关丢弃待确认组合、不丢普通词频");
        fresh(); db.clear(); pick(A); fresh(); settle();
        verify(db.nodeCount() == 0 && db.count(A) == 0, "切框丢弃待确认槽");
        pick(A); db.clearMemory(); settle();
        verify(db.nodeCount() == 0 && db.count(A) == 0, "管理清空后旧确认槽不能回写");
        fresh(); pick(A); pick(B); tap("退格"); settle();
        verify(db.edgeCount() == 0 && db.count(B) == 0, "退回改选不落账");
    }

    public static void main(String[] args) throws Exception {
        Files.createDirectories(ROOT);
        ime = new JiugongService(() -> now);
        ime.onCreate(); ime.onCreateInputView(); fresh();
        prefs = ime.getSharedPreferences("settings", 0);
        InputSettings.ENGLISH.save(prefs, false);
        db = WordFrequency.get(ime.getNoBackupFilesDir());
        editorReplay(); boundaries(); selections(); graph(); pathEvidence(); effective(); migration(); backup(); capacity(); pending(); neural();
        System.out.println("PersonalMemoryTest passed=" + passed + " failed=0 skipped=0");
    }
}

