package app.jiugong.ime;

import java.util.*;
import static app.jiugong.ime.CandidatePanel.Layer.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Fixed fixtures only. Exercise the same projection, action and service consumption as the keyboard. */
final class Build055Checks {
    private static final String CODE = "96636986337487832", TARGET = "我们做的输入法";
    private static final String OTHER = "哟们做的输入法";

    static void run() {
        sentences();
        budgets();
        sameText();
        conflicts();
        fresh();
    }

    private static CandidatePanel.Item item(List<CandidatePanel.Item> panel, String word) {
        for (CandidatePanel.Item hit : panel) if (word.equals(hit.word)) return hit;
        throw new AssertionError("missing fixture " + word);
    }

    private static boolean before(List<CandidatePanel.Item> panel, String a, String b) {
        return panel.indexOf(item(panel, a)) < panel.indexOf(item(panel, b));
    }

    private static long count(List<CandidatePanel.Item> panel, CandidatePanel.Layer layer) {
        return panel.stream().filter(h -> h.layer == layer).count();
    }

    private static void sentences() {
        // This historical layout forbids any other long result in the first 21 slots.
        // Verify it with the new channel disabled, then check the same keys with it on.
        var settings = ime.getSharedPreferences("settings", 0);
        InputSettings.BEAM.save(settings, false);
        lookup(CODE);
        String[] original = Keyboard.shown.clone();
        tap("候选切换");
        List<CandidatePanel.Item> panel = Keyboard.expandedItems;
        check(TARGET.equals(original[0]) && Arrays.equals(Keyboard.shown, original)
                && "wo'men'zuo'de'shu'ru'fa".equals(Keyboard.display)
                && item(panel, TARGET).layer == PRIORITY && item(panel, "我们").layer == SHORT
                && item(panel, "我").layer == SINGLE && item(panel, OTHER).layer == MORE
                && before(panel, TARGET, "我们") && before(panel, "我们", "我") && before(panel, "我", OTHER),
                "固定长句首选、短词、常用字、错误切分分层且折叠顺序不动");
        CandidateBox.Flow flow = new CandidateBox.Flow(300);
        int targetRow = -1, shortRow = -1, charRow = -1, otherRow = -1;
        int position = 0;
        for (CandidatePanel.Item hit : panel) {
            CandidateBox.Kind kind = CandidateBox.kind(hit.word);
            flow.place(Math.max(CandidateBox.MIN_WORD_DP,
                    2 * CandidateBox.paddingDp(kind) + 20 * CandidateBox.hanCount(hit.word)), kind);
            if (position++ < 21 && (!EngineWorker.request.commonHan(hit.word)
                    || (CandidateBox.hanCount(hit.word) >= 4 && !TARGET.equals(hit.word))))
                throw new AssertionError("unexpected long or rare result in first 21 items");
            if (TARGET.equals(hit.word)) targetRow = flow.row;
            if ("我们".equals(hit.word)) shortRow = flow.row;
            if ("我".equals(hit.word)) charRow = flow.row;
            if (OTHER.equals(hit.word)) otherRow = flow.row;
        }
        check(targetRow == 0 && shortRow == 0 && charRow == 0 && otherRow == 4,
                "固定长句前 21 项无杂句生僻字，目标、短词、常用字、备选所在行 "
                        + (targetRow + 1) + "/" + (shortRow + 1) + "/" + (charRow + 1) + "/" + (otherRow + 1));
        tap("空格");
        check(TARGET.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开后空格仍提交原首选整句");
        InputSettings.BEAM.reset(settings);
        lookup(CODE);
        tap("候选切换");
        panel = Keyboard.expandedItems;
        check(TARGET.equals(Keyboard.shown[0]) && original[1].equals(Keyboard.shown[1])
                && "wo'men'zuo'de'shu'ru'fa".equals(Keyboard.display)
                && Keyboard.more.beamPanel.size() > 1 && panel.get(2).word.equals(Keyboard.shown[2])
                && before(panel, TARGET, "我们") && before(panel, "我们", "我") && before(panel, "我", OTHER),
                "开启长句补位后保留原前二、首选读音及短词与单字的相对顺序");
        lookup("942692494343");
        tap("候选切换");
        CandidatePanel.Item alt = item(Keyboard.expandedItems, "校外这个");
        check(alt.layer == MORE && before(Keyboard.expandedItems, "现在", alt.word)
                && before(Keyboard.expandedItems, "先", alt.word), "备选切分长句让位于主切分短词和单字");
        tap(alt.action());
        check(alt.word.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "备选切分正确答案可点选并消费全码");
        lookup("64");
        tap("候选切换");
        panel = Keyboard.expandedItems;
        check(count(panel, SINGLE) >= 40 && count(panel, SINGLE) <= 60
                && item(panel, "你好").layer == MORE && before(panel, "拟", "你好")
                && before(panel, "米", "拟") && before(panel, "米", "你好"),
                "单音节按完整匹配读音词频排序，常用单字先于简拼");
    }

    private static void budgets() {
        enter(CODE);
        Composition c = EngineWorker.request;
        String[] base = {TARGET, "我们做的", OTHER, "唷们做的输入法", "我们", "我"};
        ExpandedCandidates more = ExpandedCandidates.exactGroups(c, base, code -> code.startsWith("wo")
                ? new String[]{"喔们做的输入法", "握们做的输入法", "卧们做的输入法", "沃们做的输入法", "窝们做的输入法"}
                : new String[]{OTHER, "唷们做的输入法"});
        List<CandidatePanel.Item> panel = CandidatePanel.project(c, base, more, Collections.emptyList());
        check(count(panel, LONG) >= 3 && count(panel, LONG) <= 5
                && before(panel, "喔们做的输入法", "握们做的输入法")
                && before(panel, "握们做的输入法", "我们做的")
                && before(panel, "喔们做的输入法", OTHER)
                && panel.stream().filter(h -> h.layer == LONG && (h.word.startsWith("哟") || h.word.startsWith("唷"))).count() <= 1
                && item(panel, "唷们做的输入法").layer == MORE,
                "长句首批主切分完整匹配依引擎顺序，备选合计至多一条，余项保留");
        List<String> phrases = new ArrayList<>();
        for (String first : Arrays.asList("我", "喔", "窝", "握", "卧", "沃", "涡", "倭"))
            for (String last : Arrays.asList("们", "门", "闷", "焖", "扪")) phrases.add(first + last);
        String[] natural = {TARGET, "我们", "我"};
        more = ExpandedCandidates.exactGroups(c, natural, code -> code.startsWith("wo")
                ? phrases.toArray(new String[0]) : new String[]{"哟们", "哟"});
        panel = CandidatePanel.project(c, natural, more, Collections.emptyList());
        check(count(panel, SHORT) == 25 && item(panel, "哟们").layer == SHORT
                && before(panel, "我们", "哟们") && before(panel, "哟们", "我")
                && before(panel, "我", "倭门"), "短词首批 25 个，主切分优先且备选可达，超额只延后");
        lookup("43464");
        tap("候选切换");
        Composition gei = EngineWorker.request;
        panel = Keyboard.expandedItems;
        check(panel.stream().filter(h -> !gei.commonHan(h.word)).count() == 20
                && panel.stream().noneMatch(h -> !gei.commonHan(h.word) && h.layer != MORE)
                && before(panel, "给", "給"), "生僻字只用补充层余位且最多 20 条");
        tap("置顶/給");
        check(item(Keyboard.expandedItems, "給").layer == PRIORITY
                && Keyboard.expandedItems.stream().filter(h -> !gei.commonHan(h.word)).count() == 20,
                "生僻字手动置顶保留、总预算不重复发放");
        tap("置顶/給");
        lookup("7");
        tap("候选切换");
        c = EngineWorker.request;
        more = Keyboard.more;
        Set<String> excluded = new HashSet<>(Keyboard.expandedWords.subList(0, 60));
        String[] rest = Arrays.stream(Keyboard.shown).filter(w -> !excluded.contains(w)).toArray(String[]::new);
        ExpandedCandidates filtered = ExpandedCandidates.personalize(c, Keyboard.shown, more,
                Collections.emptySet(), Collections.emptySet(), excluded);
        panel = CandidatePanel.project(c, rest, filtered, Collections.emptyList());
        check(panel.size() == 200 && panel.stream().noneMatch(h -> excluded.contains(h.word))
                && panel.stream().anyMatch(h -> !Keyboard.expandedWords.contains(h.word)),
                "隐藏先于最终截断，单字补足其他层空位，旧窗口后的候选可达");
        String deep = null;
        for (CandidatePanel.Item hit : panel) {
            if (!more.extraEnds.containsKey(hit.word) && !Arrays.asList(Keyboard.shown).contains(hit.word)) {
                deep = hit.word;
                break;
            }
        }
        if (deep == null) throw new AssertionError("no result past previous cutoff");
        List<String> pins = Collections.singletonList(deep);
        ExpandedCandidates pinned = filtered.withPins(rest, pins);
        String[] bar = CandidatePins.rank(rest, pinned, pins);
        check(deep.equals(bar[0]) && item(CandidatePanel.project(c, bar, pinned, pins), deep).layer == PRIORITY
                && !more.extraEnds.containsKey(deep), "旧截断以外的补查项可置顶且不回写原始查询");
    }

    private static void sameText() {
        for (int end : new int[]{2, 3}) {
            enter("33464");
            EngineWorker.deliver("的");
            EngineWorker.deliverMore(code -> code.startsWith("de") ? new String[]{"得", "得"} : Associations.EMPTY);
            tap("候选切换");
            List<CandidatePanel.Item> variants = new ArrayList<>();
            for (CandidatePanel.Item row : Keyboard.expandedItems) if (row.word.equals("得")) variants.add(row);
            check(variants.size() == 2 && variants.get(0).end != variants.get(1).end,
                    "得的 de 与 dei 保留不同消费位置，相同位置只出现一次 #" + end);
            tap("展开词/4/得");
            check(ime.text.length() == 0 && Keyboard.raw.equals("33464"), "拒绝未展示的消费位置 #" + end);
            CandidatePanel.Item selected = variants.stream().filter(h -> h.end == end).findFirst().orElseThrow();
            tap(selected.action());
            check(ime.text.length() == 0 && "得".equals(Keyboard.staged) && "33464".substring(end).equals(Keyboard.raw),
                    "同文点选按实际读音消费并保留余码 #" + end);
        }
    }

    private static void conflicts() {
        enter("43464");
        Composition c = EngineWorker.request;
        String[] base = {"给你", "给", "黑", "嘿", "嗨"};
        ExpandedCandidates more = ExpandedCandidates.exactGroups(c, base,
                code -> new String[]{"給", "和", "个", "黑你", "给"});
        more.corrections = new String[]{"你好"};
        more.edits = new Corrections.Edit[1];
        more.groups.put("容错", Arrays.asList(more.corrections));
        more.extraEnds.put("你好", c.rawLength());
        Set<String> full = Collections.singleton("自选");
        Set<String> abbreviated = Collections.singleton("缩写");
        Set<String> hidden = Collections.singleton("个");
        more = ExpandedCandidates.personalize(c, base, more, full, abbreviated, hidden);
        List<String> pins = Arrays.asList("給", "个");
        String[] bar = CandidatePins.rank(new String[]{"自选", "给你", "给", "黑", "嘿", "嗨"}, more, pins);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        for (int i = 0; i < 6; i++) {
            data.add("嗨\thei");
            data.add("个\tge");
            data.add("你好\tni hao");
        }
        FrequencyRanking ranking = new FrequencyRanking(data, c, more, pins, bar, hidden, 5);
        List<CandidatePanel.Item> panel = CandidatePanel.project(c, ranking.folded(), ranking.expanded(), pins);
        check(panel.stream().noneMatch(h -> h.word.equals("个")) && item(panel, "給").layer == PRIORITY
                && before(panel, "給", "自选") && before(panel, "自选", "给你")
                && item(panel, "缩写").layer == MORE && item(panel, "你好").layer == MORE
                && before(panel, "缩写", "你好"), "隐藏覆盖置顶与学习，显式置顶生僻字在自定义之前，简拼容错不越级");
        check(before(panel, "給", "嗨") && before(panel, "嗨", "自选") && before(panel, "嗨", "给") && before(panel, "嗨", "嘿") && before(panel, "嗨", "你好"),
                "学习单字紧随置顶并先于未学个人词，跨音节领先普通候选");
        data.clear();
    }
}
