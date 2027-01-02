package app.jiugong.ime;

import android.content.SharedPreferences;
import android.util.AtomicFile;
import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Exercise the same callbacks, commit boundary and private files as the IME.
 * Test names and measurements never contain a selection, reading, or editor content. */
final class FrequencyChecks {
    private static SharedPreferences settings, personal;
    private static WordFrequency data;
    private static String[] exact;
    private static String chosen, key;
    private static final String CODE = "744'"; // manual break suppresses the separate initial index

    static void run() throws Exception {
        settings = ime.getSharedPreferences("settings", 0);
        personal = ime.getSharedPreferences("candidate_pins", 0);
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        check(!settings.getBoolean(WordFrequency.ENABLED, false) && data.size() == 0,
                "已有明确关闭设置的升级状态保持关闭且无数据");
        enter(CODE);
        Composition c = EngineWorker.request;
        List<String> eligible = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of("engine/data/pinyin_simp.dict.yaml"))) {
            String[] parts = line.split("\t");
            if (parts.length == 3 && parts[1].equals("shi") && parts[0].length() == 1
                    && c.frequencyKey(parts[0], null) != null && !eligible.contains(parts[0]))
                eligible.add(parts[0]);
        }
        check(eligible.size() >= 52, "随包字典提供至少 52 个已核实完整同音候选");
        exact = eligible.subList(0, 52).toArray(new String[0]);
        chosen = exact[12];
        key = c.frequencyKey(chosen, null);
        customThreshold();
        thresholdAndSwitch();
        sourceAndUndo();
        privacy();
        realEngine();
        learnedReadingLocks();
        capacityAndTiming(c);
        learnedSearch();
        data.clear();
        enable(false);
        drain();
        fresh();
        check(personal.getAll().isEmpty() && data.size() == 0, "学习测试结束后个人条目无残留");
    }

    private static void learnedSearch() {
        data.clear();
        String first = "你好\tni hao";
        String second = "好看\thao kan";
        data.add(first);
        data.add(second);
        data.add(second);
        data.add("token");
        data.add("行\thang");
        data.add("行\txing");
        List<WordFrequency.Entry> entries = data.entries();
        LearnedPage words = new LearnedPage(entries, "好", 0);
        check(words.rows.size() == 2 && words.rows.get(0).key.equals(second),
                "按词中任一部分过滤，保留原有次数顺序");
        for (String query : List.of("Ni HaO", "NIHAO", "iHa", "nǐ hǎo", "NI'HAO", "ni’hao")) {
            LearnedPage result = new LearnedPage(entries, query, 0);
            check(result.rows.size() == 1 && result.rows.get(0).key.equals(first),
                    "已存拼音忽略大小写、分隔和声调，支持跨音节子串 " + query);
        }
        LearnedPage reading = new LearnedPage(entries, "XING", 0);
        check(reading.rows.size() == 1 && reading.rows.get(0).reading.equals("xing")
                && new LearnedPage(entries, "行", 0).rows.size() == 2, "同词不同读音按实际所学读音匹配");
        LearnedPage english = new LearnedPage(entries, " OKe ", 0);
        check(english.rows.size() == 1 && english.rows.get(0).english(), "英文词忽略大小写和首尾空格");
        LearnedPage none = new LearnedPage(entries, "missing", 0);
        check(none.rows.isEmpty() && "没有匹配的词。".equals(none.emptyMessage), "无匹配只显示简短空状态");
        check(new LearnedPage(entries, "", 0).rows.equals(entries) && data.size() == 5,
                "清空搜索恢复全部原记录，不改存储");
        data.delete(words.rows.get(0).key);
        LearnedPage remaining = new LearnedPage(data.entries(), "好", words.index);
        check(remaining.rows.size() == 1 && remaining.rows.get(0).key.equals(first) && data.size() == 4,
                "搜索中按原键删除，仅按当前搜索词刷新");
        data.forget(first);
        check(new LearnedPage(data.entries(), "好", 0).rows.isEmpty(), "外部隐藏移除记录后同一搜索不显示旧词");
        data.delete(reading.rows.get(0).key);
        LearnedPage deleted = new LearnedPage(data.entries(), "XING", reading.index);
        check(deleted.rows.isEmpty() && "没有匹配的词。".equals(deleted.emptyMessage)
                && data.count("行\thang") == 1, "删掉当前拼音唯一结果后显示无匹配，保留同字另一读音");
        data.add("女\tnv");
        LearnedPage umlaut = new LearnedPage(data.entries(), "NǙ", 0);
        check(umlaut.rows.size() == 1 && umlaut.rows.get(0).reading.equals("nv"),
                "带声调大写 ü 按已存无声调 v 查找");
        check(new LearnedPage(data.entries(), "'", 0).rows.isEmpty(), "只输入分隔符不误匹配所有记录");
        for (String word : exact) data.add(word + "\tshi");
        LearnedPage later = new LearnedPage(data.entries(), "shi", 1);
        check(later.index == 1 && later.last == 1 && later.rows.size() == 2,
                "先全表过滤再按五十条分页，能搜到原列表后页");
        for (WordFrequency.Entry row : later.rows) data.delete(row.key);
        LearnedPage clamped = new LearnedPage(data.entries(), "shi", later.index);
        check(clamped.index == 0 && clamped.last == 0 && clamped.rows.size() == 50,
                "搜索末页删空后回到最后有效页");
        data.clear();
        check("没有匹配的词。".equals(new LearnedPage(data.entries(), "shi", 1).emptyMessage),
                "搜索中清空全部记录后保留当前条件，回到空状态");
        check("还没有学过的词。".equals(new LearnedPage(data.entries(), "", 0).emptyMessage),
                "未学习与搜索无匹配的空状态有区别");
    }

    private static void enable(boolean on) {
        settings.edit().putBoolean(WordFrequency.ENABLED, on).apply();
    }

    private static void show() {
        enter(CODE);
        EngineWorker.deliver(exact);
    }

    private static int rank() { return Arrays.asList(Keyboard.shown).indexOf(chosen) + 1; }

    private static void customThreshold() throws Exception {
        enable(true);
        InputSettings.THRESHOLD.save(settings, "4");
        for (int count = 1; count <= 4; count++) {
            show();
            tap("词/" + chosen);
            settle();
            show();
            check(data.count(key) == count && rank() == (count < 4 ? 13 : 1),
                    "自定义四次门槛按新计数靠前 #" + count);
        }
        tap("候选切换");
        InputSettings.THRESHOLD.save(settings, "5");
        check(rank() == 13 && Keyboard.expandedWords.indexOf(chosen) == 12,
                "调高门槛，已有词即时退出折叠和展开靠前位");
        InputSettings.THRESHOLD.save(settings, "2");
        check(rank() == 1 && Keyboard.expandedWords.indexOf(chosen) == 0 && data.count(key) == 4,
                "调低门槛，不重输、不改计数，已有词立即靠前");
        data.add("token", null);
        data.add("token", null);
        lookup("86536");
        check(Arrays.asList(Keyboard.shown).indexOf("token") == 0, "英文词共用调低后的门槛");
        InputSettings.THRESHOLD.reset(settings);
        check(Arrays.asList(Keyboard.shown).contains("token") && data.count("token") == 2,
                "单项恢复立即按一次重判英文词，保留两次记录");
        data.add("token", null);
        lookup("86536");
        check(Arrays.asList(Keyboard.shown).indexOf("token") == 0, "恢复默认后第三次英文词仍靠前");
        resetWithData();
        enable(true);
        check(rank() == 1, "重新开启学习后原计数仍能靠前");
        WordFrequency.Entry entry = data.entries().get(0);
        data.delete(entry.key);
        check(rank() == 13 && data.count(key) == 0, "删除学习词立即恢复原排序");
        data.restore(entry);
        check(rank() == 1 && data.count(key) == 4, "撤销学习词删除恢复次数和排序");
        data.clear();
        InputSettings.resetAll(settings, true);
        fresh();
    }

    private static void resetWithData() throws Exception {
        SharedPreferences phrases = ime.getSharedPreferences(LocalTexts.PHRASES, 0);
        SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        SharedPreferences symbols = ime.getSharedPreferences("symbols", 0);
        CandidatePins pins = new CandidatePins(personal);
        personal.edit().putString("words_v1", "你好\tni hao").apply();
        pins.toggle("64", "你");
        new PersonalWords(personal).hide("426", "好", pins);
        new LocalTexts.Phrases(phrases).add("保留");
        LocalTexts.History history = LocalTexts.History.shared(clips);
        history.add("保留");
        RecentSymbols.save(symbols, Collections.singletonList("+"));
        List<SharedPreferences> stores = Arrays.asList(personal, phrases, clips, symbols);
        List<Map<String, ?>> snapshots = new ArrayList<>();
        for (SharedPreferences store : stores) snapshots.add(store.getAll());
        InputSettings.ROW_HEIGHT.save(settings, "70");
        InputSettings.CANDIDATE_SIZE.save(settings, "19");
        InputSettings.UPPER.save(settings, false);
        InputSettings.RESTORE_PINYIN.save(settings, false);
        InputSettings.AUTO_CALCULATE.save(settings, false);
        InputSettings.THRESHOLD.save(settings, "4");
        InputSettings.PROMOTIONS.save(settings, "1");
        show();
        drain();
        Path file = ime.getNoBackupFilesDir().toPath().resolve("frequency.bin");
        byte[] original = Files.readAllBytes(file);
        Map<String, ?> changed = settings.getAll();
        InputSettings.resetAll(settings, false);
        check(rank() == 1 && Keyboard.rowHeight == 70 && Keyboard.candidateSize == 19
                && changed.equals(settings.getAll()), "取消全局恢复不影响当前排序、尺寸和全部设置");
        InputSettings.resetAll(settings, true);
        check(rank() == 1 && InputSettings.AUTO_CALCULATE.read(settings) && data.count(key) == 4 && data.count("token") == 3,
                "全局恢复计算和学习为开，保留中英文已学记录");
        ime.onWindowHidden();
        ime.onWindowShown();
        check(Keyboard.rowHeight == 58 && Keyboard.candidateSize == 22,
                "全局恢复后仅重开键盘就恢复默认行高与字号");
        drain();
        WordFrequency reopened = new WordFrequency(ime.getNoBackupFilesDir());
        check(Arrays.equals(original, Files.readAllBytes(file)) && reopened.count(key) == 4
                && reopened.count("token") == 3, "全局恢复前后学习文件字节一致且重读计数保留");
        for (int index = 0; index < stores.size(); index++)
            check(!snapshots.get(index).isEmpty() && snapshots.get(index).equals(stores.get(index).getAll()),
                    "服务全局恢复不改变具名存储：" + Arrays.asList("个人词语及置顶隐藏", "常用语", "剪贴板", "最近符号").get(index));
        check(history.size() == 1 && history.text(0).equals("保留"), "剪贴板服务缓存保留");
        history.clear();
        for (SharedPreferences store : stores) store.edit().clear().apply();
        show();
    }

    private static void thresholdAndSwitch() throws Exception {
        InputSettings.THRESHOLD.save(settings, "3");
        enable(false);
        for (int i = 0; i < 20; i++) {
            show();
            if (!Arrays.equals(Keyboard.shown, exact)) throw new AssertionError("关闭排序");
            tap("词/" + chosen);
            if (!chosen.contentEquals(ime.text)) throw new AssertionError("关闭时提交");
        }
        check(data.size() == 0, "关闭下 20 次成功点选零计数且每次完整原序");
        enable(true);
        for (int n = 1; n <= 100; n++) {
            show();
            tap("词/" + chosen);
            settle();
            if (data.count(key) != n) throw new AssertionError("一次点击一次计数");
            show();
            int expected = n < 3 ? 13 : 1;
            String leader = n < 3 ? exact[0] : chosen;
            if (rank() != expected || !Keyboard.shown[0].equals(leader))
                throw new AssertionError("位移或首选 " + n + " " + rank());
            tap("空格");
            if (!leader.contentEquals(ime.text) || !Keyboard.raw.isEmpty() || data.size() != 1)
                throw new AssertionError("空格首选");
            if (n <= 6 || n == 100) check(data.count(key) == n, "累计 " + n + " 次实测第 " + expected + " 位，空格选当前第一");
        }
        for (int i = 0; i < 100; i++) {
            show();
            tap("词/" + chosen);
            if (!chosen.contentEquals(ime.text)) throw new AssertionError("点首选");
        }
        check(data.size() == 1 && data.count(key) == 100, "点首选和空格各 100 次后立即换框，均取消待确认槽");
        show();
        tap("候选切换");
        check(Keyboard.expandedWords.indexOf(chosen) == 0 && Keyboard.expandedWords.get(1).equals(exact[0]),
                "展开由达标词领头，原首选紧随");
        enable(false);
        check(Arrays.equals(Keyboard.shown, exact) && Keyboard.expandedWords.equals(Arrays.asList(exact))
                && data.count(key) == 100, "关闭立即恢复折叠展开全序且保留数据");
        enable(true);
        check(rank() == 1 && Keyboard.expandedWords.indexOf(chosen) == 0, "原组合重新开启立即生效");
        drain();
        WordFrequency disk = new WordFrequency(ime.getNoBackupFilesDir());
        check(disk.size() == 1 && disk.count(key) == 100, "后台写完后重新打开免备份文件计数一致");
        data.clear();
        check(settings.getBoolean(WordFrequency.ENABLED, false) && rank() == 13, "清空保持开启且恢复原序");
        enable(false);
        enable(true);
        check(data.size() == 0 && rank() == 13, "清空后重开不恢复");
        tap("词/" + chosen);
        check(data.count(key) == 0 && android.os.Handler.pending != null, "展开点选先待确认");
        tap("退格");
        check(data.size() == 0 && ime.text.length() == 0 && CODE.equals(Keyboard.raw), "同框整次恢复仅撤回本次计数");
    }

    private static void sourceAndUndo() throws Exception {
        show();
        ime.rejectCommit = true;
        tap("词/" + chosen);
        ime.rejectCommit = false;
        check(data.size() == 0 && ime.text.length() == 0, "编辑器拒绝提交不学");
        tap("词/" + chosen);
        settle();
        ime.rejectDelete = true;
        tap("退格");
        ime.rejectDelete = false;
        check(data.count(key) == 1 && chosen.contentEquals(ime.text), "撤销删除失败不减次数");
        show();
        ime.unknownCursor = true;
        tap("词/" + chosen, "退格");
        ime.unknownCursor = false;
        check(data.count(key) == 1, "光标不可核实不学习也不扣已有次数");
        enter(CODE + "64");
        EngineWorker.deliver(exact[0], chosen);
        tap("词/" + chosen);
        check("64".equals(Keyboard.raw) && data.count(key) == 1, "独立词段部分消费先待确认");
        tap("退格");
        check((CODE + "64").equals(Keyboard.raw) && data.count(key) == 1, "部分消费整次恢复不污染计数");
        show();
        tap("词/" + chosen);
        settle();
        show();
        tap("词/" + chosen);
        settle();
        show();
        tap("置顶/" + chosen, "置顶/" + exact[0], "词/" + chosen);
        check(data.count(key) == 3, "非首位的手动置顶词上屏后也需等待确认");
        show();
        tap("置顶/" + chosen, "置顶/" + exact[0]);
        check(rank() == 1, "取消置顶恢复已有学习顺序");
        enable(false);
        tap("隐藏/" + chosen);
        PersonalWords personalWords = new PersonalWords(personal);
        check(data.size() == 0 && rank() == 0 && personalWords.hidden().size() == 1, "关闭时隐藏也清除对应词音");
        personalWords.restore(personalWords.hidden().get(0));
        enable(true);
        show();
        check(rank() == 13 && data.size() == 0, "恢复隐藏从零开始");
        tap("词/" + chosen);
        settle();
        check(data.count(key) == 1, "恢复后首次选择数为一");
        data.delete(key);
        show();
        ime.text.setLength(0);
        tap("词/" + chosen);
        data.clear();
        data.add(key);
        tap("退格");
        check(data.count(key) == 1, "清空前的撤销凭据不能扣减重新学习的条目");
        data.clear();

        // Same word, two dictionary readings. Include a competing full word each time.
        for (int n = 0; n < 3; n++) {
            enter("9464");
            EngineWorker.deliver("星", "行");
            tap("词/行");
            settle();
        }
        enter("4264");
        EngineWorker.deliver("航", "行");
        tap("词/行");
        settle();
        List<WordFrequency.Entry> rows = data.entries();
        check(rows.size() == 2 && rows.get(0).count == 3 && rows.get(1).count == 1
                && rows.get(0).word.equals(rows.get(1).word) && !rows.get(0).reading.equals(rows.get(1).reading),
                "同词多音独立，列表次数降序");
        enter("4264");
        EngineWorker.deliver("航", "行");
        tap("隐藏/行");
        check(data.size() == 1 && data.count(rows.get(0).key) == 3, "隐藏仅清所选词音");
        personalWords.restore(personalWords.hidden().get(0));
        data.delete(rows.get(0).key);
        check(data.size() == 0 && settings.getBoolean(WordFrequency.ENABLED, false), "单项删除不改变开关");

        enter("74");
        EngineWorker.deliver(exact[0], chosen);
        tap("词/" + chosen);
        check(data.size() == 0, "末音节自动补全不学");
        enter("744744744");
        String sentence = exact[0] + chosen + exact[8];
        EngineWorker.deliver(exact[1], sentence);
        tap("词/" + sentence);
        check(sentence.contentEquals(ime.text) && data.size() == 0, "短组合句实际提交也不学");
        enter("64");
        EngineWorker.deliver("你", "你好");
        String[] shortOrder = Keyboard.shown.clone();
        tap("词/你好");
        check(data.size() == 0 && "你好".contentEquals(ime.text), "简拼提交不学");
        for (int n = 0; n < 6; n++) data.add("你好\tni hao");
        enter("64");
        EngineWorker.deliver("你", "你好");
        check(Arrays.equals(shortOrder, Keyboard.shown), "全拼学习不作用于简拼");
        data.clear();
        personal.edit().putString("words_v1", exact[0] + "\tshi\n" + chosen + "\tshi").apply();
        show();
        check(rank() == 2, "同音自定义词仍先于引擎候选");
        tap("词/" + chosen);
        check(data.size() == 0 && chosen.contentEquals(ime.text), "非首选自定义词不学");
        personal.edit().remove("words_v1").apply();
        lookup("65426");
        String correction = Keyboard.shown[1];
        tap("候选切换");
        check(Arrays.asList(Keyboard.more.corrections).contains(correction), "确认使用真实容错组样本");
        tap("词/" + correction);
        settle();
        check(data.size() == 1 && data.count("你好\t65426") == 1 && correction.contentEquals(ime.text),
                "单段展开纠正词绑定实际按键串");
        data.clear();
    }

    private static void privacy() {
        for (int i = 0; i < 6; i++) data.add(key);
        int[] blocked = {TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD,
                TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI,
                TYPE_NULL, TYPE_CLASS_TEXT};
        for (int type : blocked) {
            show();
            if (rank() != 1) throw new AssertionError("普通框恢复学习");
            EditorInfo e = new EditorInfo();
            e.inputType = type;
            if (type == TYPE_CLASS_TEXT) e.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            ime.onStartInput(e, true);
            ime.onStartInputView(e, true);
            if (Keyboard.mode != JiugongService.Mode.PINYIN) tap("中文");
            if (Keyboard.mode == JiugongService.Mode.PINYIN) {
                tap("7", "4", "4", "分词");
                EngineWorker.deliver(exact);
                if (!Arrays.equals(Keyboard.shown, exact)) throw new AssertionError("受限框排序");
                tap("词/" + chosen);
            } else {
                tap("词/" + chosen);
                if (Keyboard.shown.length != 0) throw new AssertionError("受限框中文候选");
            }
            if (data.count(key) != 6 || data.size() != 1) throw new AssertionError("受限框学习");
        }
        check(data.count(key) == 6, "12 类受限会话轮换普通框，不重排、不增加、返回普通框恢复");
        show();
        check(rank() == 1, "宿主禁止学习后下一会话重新判定");
        data.clear();
        fresh();
        ime.clipboard.copy(chosen, false);
        // As in ServiceTest.testPasswordClipboard, mark this as a later copy
        // even when switching back from a password field took under one ms.
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 1);
        tap("剪贴板");
        act(TextPanel.Action.SELECT, 0);
        check(ime.text.length() > 0 && data.size() == 0, "剪贴板提交不学");
        fresh();
        tap("常用语");
        act(TextPanel.Action.SELECT, 0);
        check(ime.text.length() > 0 && data.size() == 0, "常用语提交不学");
        fresh();
        birthday();
        int before = data.size();
        int length = ime.text.length();
        tap("联想/" + Keyboard.suggestions[0]);
        check(ime.text.length() > length && data.size() == before, "联想提交不新增词音");
        data.clear();
    }

    private static void realEngine() {
        lookup("744");
        String[] base = Keyboard.shown.clone();
        Composition c = EngineWorker.request;
        int target = -1;
        for (int i = 3; i < Math.min(40, base.length); i++) {
            if (c.frequencyKey(base[i], null) != null && c.frequencyKey(base[i - 1], null) != null
                    && c.frequencyKey(base[i - 2], null) != null) { target = i; break; }
        }
        check(target > 0, "真实引擎存在连续精确全拼候选");
        String word = base[target];
        for (int n = 1; n <= 3; n++) {
            tap("词/" + word);
            settle();
            lookup("744");
            check(Arrays.asList(Keyboard.shown).indexOf(word) == (n < 3 ? target : 0)
                    && Keyboard.shown[0].equals(n < 3 ? base[0] : word), "真实引擎学习 " + n + " 次，第 "
                    + (Arrays.asList(Keyboard.shown).indexOf(word) + 1) + " 位");
        }
        tap("空格");
        check(word.contentEquals(ime.text), "真实学习排序空格取已学首选");
        data.clear();
        lookup("744");
        tap("候选切换");
        String extra = null;
        for (String item : Keyboard.expandedWords)
            if (Keyboard.more.extraEnds.containsKey(item) && !Arrays.asList(Keyboard.more.corrections).contains(item)
                    && EngineWorker.request.frequencyKey(item, Keyboard.more) != null) {
                extra = item;
                break;
            }
        check(extra != null, "真实引擎补查存在展开独有精确候选");
        tap("词/" + extra);
        settle();
        check(data.size() == 0 && extra.equals(Keyboard.staged) && ime.text.length() == 0,
                "仅展开可见的独立词段未提交不计次");
        data.clear();
    }

    private static void learnedReadingLocks() {
        enter("43464");
        tap("音/hei");
        finishLookup();
        check("hei'64".equals(EngineWorker.input) && Keyboard.shown.length > 0
                && !Arrays.asList(Keyboard.shown).contains("给你"), "锁音后的正常查询排除同码异音词");

        for (int i = 0; i < 3; i++) data.add("给你\tgei ni");
        enter("4346'4");
        tap("音/gei");
        EngineWorker.deliver("给");
        check("gei'6'4".equals(Keyboard.raw) && Arrays.asList(Keyboard.shown).contains("给你"),
                "已学整词符合锁音时仍可跨尾段手动分词补入");

        enter("43464");
        tap("音/hei");
        finishLookup();
        boolean folded = Arrays.asList(Keyboard.shown).contains("给你");
        tap("候选切换");
        boolean expanded = Keyboard.expandedWords.contains("给你");
        check("hei'64".equals(Keyboard.raw) && ime.text.length() == 0 && !Keyboard.expandedWords.isEmpty(),
                "学习后展开候选保持锁音且未提交文字");
        tap("词/给你");
        check(!"给你".contentEquals(ime.text), "同码异音的学习词不能绕过锁音上屏");
        check(!folded && !expanded, "折叠和展开均不补入与锁音冲突的学习词");

        enter("43464");
        tap("音/gei", "音/mi");
        EngineWorker.deliver("给");
        check("gei'mi".equals(Keyboard.raw) && !Arrays.asList(Keyboard.shown).contains("给你"),
                "首音相同但第二锁音不符时也排除已学整词");
        data.clear();
    }

    private static ExecutorService writer() throws Exception {
        java.lang.reflect.Field field = WordFrequency.class.getDeclaredField("WRITER");
        field.setAccessible(true);
        return (ExecutorService) field.get(null);
    }

    static void drain() throws Exception {
        writer().submit(() -> {}).get(20, TimeUnit.SECONDS);
    }

    // Use a worst-case six-character, six-syllable key for every capacity record.
    private static String generated(int id) {
        return String.valueOf((char) (0x4e00 + id)).repeat(6) + "\t" + "zhuang ".repeat(5) + "zhuang";
    }

    private static void capacityAndTiming(Composition c) throws Exception {
        for (int n = 0; n < 6; n++) {
            data.add(key);
            data.add(c.frequencyKey(exact[50], null));
        }
        FrequencyRanking ranked = new FrequencyRanking(data, c, null, Collections.emptyList(), exact, Collections.emptySet(), 5);
        String[] result = ranked.folded();
        check(result[0].equals(exact[50]) && result[1].equals(chosen) && exact[12].equals(chosen)
                && result.length == exact.length && Collections.frequency(Arrays.asList(result), exact[50]) == 1,
                "同次同权按最近使用注入第 51 和第 13 位且去重，原候选数组未变");
        List<String> pins = Arrays.asList(exact[0], exact[1]);
        ExpandedCandidates more = ExpandedCandidates.exactGroups(c, exact, k -> Associations.EMPTY);
        more.customExact = Collections.singleton(exact[8]);
        more.corrections = new String[]{exact[10]};
        for (int n = 0; n < 6; n++) {
            data.add(c.frequencyKey(exact[5], null));
            data.add(c.frequencyKey(exact[9], null));
        }
        FrequencyRanking protectedOrder = new FrequencyRanking(data, c, more, pins, exact, Collections.emptySet(), 5);
        result = protectedOrder.folded();
        check(result[0].equals(exact[0]) && result[1].equals(exact[1]) && result[2].equals(exact[9])
                && result[3].equals(exact[5]) && result[4].equals(exact[50]) && result[5].equals(chosen)
                && result[6].equals(exact[2]), "置顶在前，同次同权按最近使用，未学个人词和容错不再提前");
        check(protectedOrder.selection(exact[1]) == null && protectedOrder.selection(exact[8]) == null
                && protectedOrder.selection(exact[10]) == null, "置顶、自定义和缺少纠正读音的候选均拒绝学习");
        data.clear();
        for (int i = 0; i < 6; i++) {
            String entry = c.frequencyKey(exact[4 + i * 2], null);
            for (int j = 0; j < 3 + i; j++) data.add(entry);
        }
        FrequencyRanking capped = new FrequencyRanking(data, c, null, Collections.emptyList(),
                exact, Collections.emptySet(), 5);
        List<String> folded = Arrays.asList(capped.folded());
        List<String> opened = new ArrayList<>();
        for (List<String> group : capped.expanded().groups.values()) opened.addAll(group);
        List<String> promoted = Arrays.asList(exact[14], exact[12], exact[10], exact[8], exact[6], exact[4]);
        check(folded.subList(0, 6).equals(promoted) && folded.get(6).equals(exact[0]),
                "六个单字按次数全部靠前，原首选随后");
        check(folded.equals(opened), "同组旧单字折叠与展开使用同一排序");
        data.clear();
        check(data.add("一".repeat(7) + "\t" + "yi ".repeat(6) + "yi") == null
                && data.add("一\tYI") == null && data.add("一\tyi yi") == null, "拒绝七字、非规范拼音、音节数不符");
        drain();
        CountDownLatch release = new CountDownLatch(1);
        writer().submit(() -> { release.await(20, TimeUnit.SECONDS); return null; });
        try {
            for (int i = 0; i < 5000; i++) data.add(generated(i));
            data.add(generated(0));
            data.add(generated(5000));
            check(data.size() == 5000 && data.count(generated(0)) == 2 && data.count(generated(1)) == 0
                    && data.count(generated(5000)) == 1, "5001 条时先淘汰最低次数，同次按键升序");
            check(data.entries().get(0).count == 2 && data.entries().get(4999).count == 1,
                    "满容量管理列表按次数降序");
        } finally { release.countDown(); }
        drain();
        File directory = ime.getNoBackupFilesDir();
        File disk = new File(directory, "frequency.bin");
        check(disk.length() <= 515000 && disk.length() > 0 && new WordFrequency(directory).size() == 5000,
                "5000 条最长合法记录共 " + disk.length() + " 字节，重载完整");
        for (int i = 0; i < 6; i++) data.add(key);
        time(c);
        data.clear();
        drain();
        check(!disk.exists() && new WordFrequency(directory).size() == 0, "清空后后台完成，文件移除且重启为空");
        for (int i = 0; i < 200; i++) {
            data.add(generated(i));
            data.clear();
        }
        data.add(key);
        drain();
        WordFrequency reloaded = new WordFrequency(directory);
        check(reloaded.size() == 1 && reloaded.count(key) == 1, "异步写与清空交错 200 轮，重载仅保留最后新增");
        AtomicFile.failWrites = 1;
        AtomicFile.lostWrites = 1;
        int before = AtomicFile.attempts;
        data.add(key);
        drain();
        check(AtomicFile.attempts == before + 3 && new WordFrequency(directory).count(key) == 2,
                "写入异常及静默丢写均自动重试，无需下一次选词");
        before = AtomicFile.attempts;
        AtomicFile.failWrites = 10;
        data.add(key);
        drain();
        check(AtomicFile.attempts == before + 3 && new WordFrequency(directory).count(key) == 2,
                "持续故障只尝试三次，不破坏旧快照");
        AtomicFile.failWrites = 0;
        data.add(key);
        drain();
        check(new WordFrequency(directory).count(key) == 4, "词频写失败有界重试后下一次变更可恢复持久化");
        AtomicFile.refuseDelete = true;
        AtomicFile.lostWrites = 1;
        data.clear();
        drain();
        AtomicFile.refuseDelete = false;
        check(disk.isFile() && disk.length() == 0 && new WordFrequency(directory).size() == 0,
                "空快照首次丢写且删除被拒时重试，重启无旧词复活");
    }

    private static void time(Composition c) {
        long[] times = new long[3000];
        int kept = 0;
        for (int i = -1000; i < times.length; i++) {
            long start = System.nanoTime();
            String[] out = new FrequencyRanking(data, c, null, Collections.emptyList(),
                    exact, Collections.emptySet(), 5).folded();
            long elapsed = System.nanoTime() - start;
            if (out[0].equals(chosen) && out[1].equals(exact[0])) kept++;
            if (i >= 0) times[i] = elapsed;
        }
        Arrays.sort(times);
        check(kept == 4000, String.format(Locale.ROOT,
                "52 项学习注入 3000 轮，平均 %.3f µs，P50 %.3f µs，P95 %.3f µs",
                Arrays.stream(times).average().getAsDouble() / 1000, times[1499] / 1000.0, times[2849] / 1000.0));
    }
}
