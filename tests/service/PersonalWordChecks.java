package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;
import static app.jiugong.ime.PersonalWords.Status.*;

/** Real packaged data, candidate callbacks and editor. Never print stored entries. */
final class PersonalWordChecks {
    private static final String CUSTOM = "阿探", HELLO = "你好";
    private static PersonalWords db;
    private static PersonalWords.Readings table;

    private static List<String> folded() { return Arrays.asList(Keyboard.shown); }
    private static List<String> expanded() {
        if (!Keyboard.box.expanded()) tap("候选切换");
        return Keyboard.expandedWords;
    }
    private static int tail(String word) {
        return Arrays.asList(Keyboard.more.corrections).indexOf(word) + 1;
    }
    private static void restore(String code, String word) {
        for (PersonalWords.Entry e : db.hidden()) {
            if (code.equals(e.reading) && word.equals(e.word)) {
                db.restore(e);
                return;
            }
        }
        throw new AssertionError("缺少待恢复项");
    }
    private static void ranks(String id, String word, int bar, int correction) {
        int at = expanded().indexOf(word);
        check(folded().indexOf(word) + 1 == bar && at >= 0 && tail(word) == correction
                && Keyboard.expandedItems.get(at).layer == (bar == 1
                    ? CandidatePanel.Layer.PRIORITY : CandidatePanel.Layer.MORE),
                id + " 折叠与容错排名保持，展开归入优先或补充层");
    }

    private static void validationChecks() {
        SharedPreferences store = new SharedPreferences();
        PersonalWords words = new PersonalWords(store);
        words.delete(0);
        PersonalWords.Result shortReading = words.save(table, -1, CUSTOM, " A ");
        PersonalWords.Result longReading = words.save(table, -1, CUSTOM, "a   tan a");
        check(shortReading.status == BAD_READING && shortReading.reading.equals("a")
                && longReading.status == BAD_READING && longReading.reading.equals("a tan a")
                && store.writes == 0, "纯汉字音节过少或过多均保留规范读音，不写入");
        String supplementary = new String(Character.toChars(0x20000));
        check(words.save(table, -1, supplementary, "a").status == SAVED
                && words.save(table, 0, supplementary, "a tan").status == BAD_READING
                && words.words().get(0).reading.equals("a") && store.writes == 1,
                "补充平面汉字计一个码点，编辑时字音不等保留原记录");
        check(words.save(table, -1, CUSTOM + "A", "a").status == SAVED
                && words.save(table, -1, CUSTOM + "1", "a").status == SAVED,
                "夹拉丁字母或数字的词不限制音节数");
        int writes = store.writes;
        words.delete(-1);
        words.delete(words.words().size());
        words.delete(Integer.MAX_VALUE);
        check(store.writes == writes && words.words().size() == 3,
                "空表、负数、末端及更大删除索引不抛异常也不写入");
        words.hide("64", CUSTOM, new CandidatePins(store));
        PersonalWords.Entry item = words.hidden().get(0);
        writes = store.writes;
        words.restore(null);
        words.restore(new PersonalWords.Entry(item.word, "65"));
        check(store.writes == writes && words.hidden().size() == 1, "空项或不存在的隐藏项恢复无副作用");
        words.restore(item);
        words.restore(item);
        check(store.writes == writes + 1 && words.hidden().isEmpty(), "重复恢复只生效一次");
    }

    static void run() throws Exception {
        SharedPreferences store = ime.getSharedPreferences("candidate_pins", 0);
        db = new PersonalWords(store);
        try (InputStream a = ime.getAssets().open("rime/spellings.tsv");
             InputStream b = ime.getAssets().open("character-readings.tsv")) {
            table = new PersonalWords.Readings(a, b);
        }
        validationChecks();
        int writes = store.writes;
        PersonalWords.Result fill = db.save(table, -1, CUSTOM, "");
        check(fill.status == PREVIEW && fill.reading.equals("a tan") && db.words().isEmpty(),
                "空拼音按单字最高权重回填，等待确认");
        check(db.save(table, -1, CUSTOM, "a txx").status == BAD_READING
                && db.save(table, -1, "", "a").status == BAD_WORD
                && db.save(table, -1, "阿".repeat(17), "a").status == BAD_WORD
                && db.save(table, -1, CUSTOM + "!", "a").status == BAD_WORD
                && db.save(table, -1, CUSTOM + "A1", "").status == NEED_READING
                && store.writes == writes, "非法音节、空词、超长、符号和无法自动注音均不写入");
        check(db.save(table, -1, CUSTOM, fill.reading).status == SAVED
                && db.save(table, -1, CUSTOM, " A   TAN ").status == DUPLICATE
                && db.save(table, -1, CUSTOM, "").status == DUPLICATE
                && store.writes == writes + 1 && new PersonalWords(store).words().size() == 1,
                "确认后持久化，大小写和空白规范化，同词同音拒绝重复保存");
        check(db.save(table, -1, CUSTOM, "e tan").status == SAVED
                && db.save(table, 0, CUSTOM, "a tan").status == DUPLICATE
                && db.words().size() == 2, "同词不同音可并存，编辑不能覆盖另一条同音记录");
        lookup("3826");
        check(folded().get(0).equals(CUSTOM), "另一读音也能按全码匹配");
        check(db.save(table, 0, "阿".repeat(14) + "A1", "e tan").status == SAVED
                && db.words().get(0).word.length() == 16, "编辑允许十六字及夹字母数字");
        db.delete(0);
        lookup("3826");
        check(!folded().contains(CUSTOM) && db.words().size() == 1, "同词不同音仅删除指定记录并刷新索引");

        lookup("2826");
        String next = EngineWorker.request.filterCandidates(Rime.lookup("2826"))[0];
        check(folded().get(0).equals(CUSTOM) && folded().get(1).equals(next)
                && expanded().get(0).equals(CUSTOM) && Collections.frequency(expanded(), CUSTOM) == 1
                && tail(CUSTOM) == 0, "2826 自定义第 1、原引擎首选第 2，展开仅一次且不进容错");
        ranks("2826", CUSTOM, 1, 0);
        tap("置顶/" + next);
        check(folded().get(0).equals(next) && folded().get(1).equals(CUSTOM)
                && expanded().get(0).equals(next) && expanded().get(1).equals(CUSTOM),
                "手动置顶优于自定义全拼，两面板第 1 和第 2 一致");
        tap("置顶/" + next, "词/" + CUSTOM);
        check(CUSTOM.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开点自定义全拼整串上屏");
        tap("退格");
        check(ime.text.length() == 0 && Keyboard.raw.equals("2826"), "退格恢复自定义全码");
        enter("2826");
        writes = store.writes;
        tap("空格");
        EngineWorker.deliver(Rime.lookup("2826"));
        check(CUSTOM.contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && store.writes == writes, "回包之前按空格也提交自定义首选，选词无额外写入");
        lookup("2'826");
        check(folded().get(0).equals(CUSTOM) && "a'tan".equals(Keyboard.display),
                "手动分词匹配自定义全拼，顶部按原码分段");
        tap("空格", "退格");
        check(ime.text.length() == 0 && Keyboard.raw.equals("2'826"), "自定义空格提交后退格保留手动分词符");
        for (String code : new String[]{"2", "282", "28262", "28'26"}) {
            lookup(code);
            check(!folded().contains(CUSTOM) && !expanded().contains(CUSTOM),
                    code + " 前缀、过长或错误分词不注入自定义词");
        }
        lookup("28");
        ranks("28", CUSTOM, 0, 0);
        int shortAt = expanded().indexOf(CUSTOM);
        check(!folded().contains(CUSTOM) && shortAt > 0 && Collections.frequency(expanded(), CUSTOM) == 1
                && Arrays.stream(Keyboard.more.corrections).allMatch(w -> expanded().indexOf(w) > shortAt)
                && Keyboard.more.groups.get(ExpandedCandidates.SHORT).equals(Collections.singletonList(CUSTOM)),
                "28 简拼折叠无，展开独立组在精确之后和容错之前");
        tap("置顶/" + CUSTOM);
        check(expanded().get(0).equals(CUSTOM) && !folded().contains(CUSTOM),
                "仅简拼命中的手动置顶只在展开生效");
        tap("置顶/" + CUSTOM, "词/" + CUSTOM);
        check(CUSTOM.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "简拼点选消费整串");
        tap("退格");
        check(ime.text.length() == 0 && Keyboard.raw.equals("28"), "简拼退格恢复原码");

        enter("2826");
        EngineWorker.deliver(Rime.lookup("2826"));
        check(folded().get(0).equals(CUSTOM), "补查前已可选自定义词");
        tap("隐藏/" + CUSTOM);
        EngineWorker.deliverMore(Rime::lookup);
        check(!folded().contains(CUSTOM) && !expanded().contains(CUSTOM)
                && db.words().size() == 1 && db.hidden().size() == 1,
                "折叠隐藏自定义词，晚到的补查不带回，管理列表不删除");
        lookup("28");
        check(expanded().contains(CUSTOM), "隐藏全拼不影响同词简拼");
        restore("2826", CUSTOM);
        lookup("2826");
        check(folded().get(0).equals(CUSTOM), "恢复自定义词后全拼第 1");
        enter("2826");
        tap("音/a");
        EngineWorker.deliver();
        check(Keyboard.locks > 0 && !folded().contains(CUSTOM) && !expanded().contains(CUSTOM),
                "锁定音节后不注入自定义词");
        enter("2826");
        tap("长按/6");
        check(Keyboard.state == Composition.State.DIGITS && !folded().contains(CUSTOM),
                "原文直输不显示自定义词");
        for (int variant : new int[]{TYPE_TEXT_VARIATION_PASSWORD, TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_URI}) {
            start(TYPE_CLASS_TEXT | variant);
            tap("中文","2","8","2","6");
            if (Keyboard.mode == JiugongService.Mode.PINYIN) EngineWorker.deliver();
            check(!folded().contains(CUSTOM) && !Keyboard.expandedWords.contains(CUSTOM),
                    "直输或密码编辑器抑制自定义候选 " + variant);
        }
        db.delete(0);
        lookup("2826");
        check(!folded().contains(CUSTOM) && !expanded().contains(CUSTOM) && db.words().isEmpty(),
                "删除后 2826 两面板均无该词");

        lookup("28");
        String extra = expanded().stream().filter(w -> !folded().contains(w) && tail(w) == 0)
                .findFirst().orElseThrow(AssertionError::new);
        tap("隐藏/" + extra, "词/" + extra);
        check(!expanded().contains(extra) && !Keyboard.more.extraEnds.containsKey(extra)
                && Keyboard.raw.equals("28") && ime.text.length() == 0,
                "隐藏展开补充候选后同时移除点击消费位置");
        lookup("28");
        check(!expanded().contains(extra), "重新查询仍过滤隐藏的展开补充项");
        restore("28", extra);
        lookup("28");
        check(expanded().contains(extra), "恢复展开补充候选后可见");

        lookup("64426");
        ranks("64426-before", HELLO, 1, 0);
        String successor = folded().get(1);
        writes = store.writes;
        tap("隐藏/" + HELLO);
        ranks("64426-after", successor, 1, 0);
        check(!folded().contains(HELLO) && !expanded().contains(HELLO) && tail(HELLO) == 0
                && successor.equals(folded().get(0)) && store.writes == writes + 1,
                "展开隐藏 64426 首选后原第 2 升第 1，两面板与容错均排除");
        tap("置顶/" + HELLO, "词/" + HELLO, "空格");
        check(successor.contentEquals(ime.text) && !HELLO.contentEquals(ime.text)
                && store.writes == writes + 1, "过期操作无效，空格只提交下一可见词且不写历史");
        lookup("64426");
        check(!folded().contains(HELLO) && !expanded().contains(HELLO), "重新输入同码隐藏仍生效");
        lookup("64");
        ranks("64", HELLO, 8, 0);
        check(folded().contains(HELLO), "其他编码的原简拼候选不受隐藏影响");
        lookup("65426");
        ranks("65426", HELLO, 2, 1);
        check(folded().indexOf(HELLO) == 1 && tail(HELLO) == 1, "其他编码下邻键找回仍露头第 2");
        tap("置顶/" + HELLO);
        check(Keyboard.pins.contains(HELLO) && folded().get(0).equals(HELLO),
                "展开容错词置顶升为折叠第 1");
        writes = store.writes;
        tap("隐藏/" + HELLO);
        check(Keyboard.pins.isEmpty() && new CandidatePins(store).load("65426").isEmpty()
                && store.writes == writes + 1 && tail(HELLO) == 0 && !folded().contains(HELLO)
                && !expanded().contains(HELLO) && db.hidden().size() == 2,
                "隐藏置顶容错词同时撤销置顶，仅写一次并过滤三处");
        restore("64426", HELLO);
        lookup("64426");
        check(folded().get(0).equals(HELLO) && expanded().contains(HELLO) && db.hidden().size() == 1,
                "引导页按编码恢复，64426 重新为第 1");
        lookup("65426");
        check(!folded().contains(HELLO) && !expanded().contains(HELLO), "逐条恢复不影响另一隐藏编码");
        restore("65426", HELLO);
        lookup("65426");
        check(folded().indexOf(HELLO) == 1 && Keyboard.pins.isEmpty(), "恢复后露头回第 2，不恢复旧置顶");
        check(db.save(table, -1, HELLO, "ni hao").status == SAVED, "可添加词库已有词");
        lookup("64426");
        check(Collections.frequency(folded(), HELLO) == 1 && Collections.frequency(expanded(), HELLO) == 1
                && expanded().get(0).equals(HELLO) && tail(HELLO) == 0, "自定义与词库同词去重，两面板各一次");
        db.delete(0);
        check(db.save(table, -1, HELLO, "o jian").status == SAVED, "设置全拼与已知容错命中同码同词");
        lookup("65426");
        check(folded().indexOf(HELLO) == 0 && Collections.frequency(folded(), HELLO) == 1
                && expanded().indexOf(HELLO) == 0 && Collections.frequency(expanded(), HELLO) == 1
                && tail(HELLO) == 0 && "n'jiao".equals(Keyboard.display),
                "同词全拼优先于容错，顶部不套用自定义读音");
        tap("置顶/" + HELLO, "隐藏/" + HELLO);
        check(!folded().contains(HELLO) && !expanded().contains(HELLO) && tail(HELLO) == 0
                && Keyboard.pins.isEmpty() && db.words().size() == 1,
                "隐藏已置顶的自定义词后不从容错重现");
        restore("65426", HELLO);
        db.delete(0);
        lookup("74646");
        ranks("74646", "拼音", 0, 5);
        check(!folded().contains("拼音") && tail("拼音") == 5 && expanded().contains("拼音"),
                "74646 混拼已召回的词不重复占位，漏打目标只在展开容错第 5");
        for (String row : new String[]{"746946 拼音", "64426 你好", "9426924 现在"}) {
            String[] split = row.split(" ");
            lookup(split[0]);
            check(folded().get(0).equals(split[1]), split[0] + " 无个人设置干扰时首选不变");
        }
        String fixture = "A".repeat(16);
        String syllable = "zhuang";
        String digits = EngineWorker.request.digitsFor(syllable);
        String full = digits.repeat(16);
        check(full.length() == 96 && db.save(table, -1, fixture, (syllable + " ").repeat(16)).status == SAVED,
                "十六音节长全拼保存成功");
        lookup(full.substring(0, 95));
        check(!folded().contains(fixture) && !expanded().contains(fixture), "差一位不触发长全拼匹配");
        lookup(full);
        check(folded().get(0).equals(fixture) && expanded().get(0).equals(fixture)
                && Keyboard.more.extraEnds.get(fixture) == 96, "满 96 位自定义全拼两面板居首且消费长度正确");
        tap("空格");
        check(fixture.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "满位自定义全拼空格整词提交");
        tap("退格");
        check(ime.text.length() == 0 && full.equals(Keyboard.raw), "满位自定义全拼退格原码完整");
        String divided = digits + "'" + digits.repeat(15);
        lookup(divided);
        check(divided.equals(Keyboard.raw) && folded().get(0).equals(fixture)
                && Keyboard.more.extraEnds.get(fixture) == divided.length(), "分词符不挤占 96 位自定义全拼");
        db.delete(0);
        check(db.hidden().isEmpty() && db.words().isEmpty() && store.getAll().isEmpty(),
                "逐条撤销后无加词、隐藏、置顶或输入记录残留");
    }
}
