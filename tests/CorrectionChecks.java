package app.jiugong.ime;

import java.util.*;
import java.util.stream.Collectors;
import static app.jiugong.ime.EngineTest.check;
import static app.jiugong.ime.EngineTest.type;

/** Real Rime examples and controlled single-edit boundary cases. */
final class CorrectionChecks {
    static void run(Composition c) {
        // Code, exact first, target, path, rank in the tail, rank in the folded list.
        for (String row : new String[]{
                "746946 拼音 拼音 - 0 1", "64426 你好 你好 - 0 1", "9426924 现在 现在 - 0 1",
                "776946 - 拼音 NEIGHBOUR 1 1", "65426 嗯叫 你好 NEIGHBOUR 1 2",
                "74646 器皿 拼音 INSERT 5 0", "6446 迷宫 你好 INSERT 2 0", "942692 闲杂 现在 INSERT 1 0",
                "7469946 亲 拼音 DELETE 1 2", "644226 你哈按 你好 DELETE 1 2", "94269224 闲杂比 现在 DELETE 1 2",
                "746496 请我 拼音 SWAP 2 0", "64462 你 你好 SWAP 1 2", "9426294 下蚂蚁 现在 SWAP 1 2",
                "746646 贫民 拼音 NEIGHBOUR 1 0", "746'646 贫民 拼音 NEIGHBOUR 1 0"
        }) {
            String[] fields = row.split(" ");
            String code = fields[0], first = fields[1], target = fields[2];
            type(c, code);
            String[] primary = c.filterCandidates(Rime.lookup(code));
            String[] original = primary.clone();
            String top = primary.length == 0 ? "q'po'xin" : c.display(primary);
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
            String[] words = more.folded(c.resolveCandidates(primary, more));
            List<String> tail = Arrays.asList(more.corrections);
            List<String> expanded = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
            int rank = tail.indexOf(target) + 1;
            int folded = Arrays.asList(words).indexOf(target) + 1;
            check((first.equals("-") ? primary.length == 0 && words[0].equals(target)
                            : first.equals(primary[0]) && first.equals(words[0]))
                    && Arrays.equals(original, primary) && code.equals(c.input()) && top.equals(c.display(words, more)),
                    code + " 精确首选、空格目标、原码与顶部");
            check(rank == Integer.parseInt(fields[4]) && folded == Integer.parseInt(fields[5])
                    && (rank == 0 || more.edits[rank - 1].name().equals(fields[3]))
                    && (!more.promote || (words[1].equals(more.corrections[0])
                            && more.edits[0] != Corrections.Edit.INSERT && c.weight(words[1]) >= 1000
                            && words[1].length() >= 2 && words.length == primary.length + 1
                            && Arrays.equals(Arrays.copyOfRange(words, 2, words.length),
                                             Arrays.copyOfRange(primary, 1, primary.length)))),
                    code + " " + target + " 容错第 " + rank + " 折叠第 " + folded + "（0 表示不在）与路径");
            check(tail.size() <= 16 && expanded.size() == new HashSet<>(expanded).size()
                    && expanded.subList(expanded.size() - tail.size(), expanded.size()).equals(tail)
                    && tail.stream().allMatch(w -> c.commonHan(w) && more.extraEnds.get(w) == code.length())
                    && (rank == 0 || c.consumeCandidate(target, more).isEmpty() && c.empty()),
                    code + " 展开尾组去重、常用字、限量及整串消费");
        }
        boundaries(c);
        longInsertions(c);
    }

    private static void longInsertions(Composition composition) {
        for (String row : new String[]{"5426844664936 简体中文", "24269465464264 变形金刚",
                "334242694664926 非常重要", "9426442634269464 香港电影", "2436452654264 成交量"}) {
            String[] fields = row.split(" ");
            type(composition, fields[0]);
            String[] primary = composition.filterCandidates(Rime.lookup(composition.input()));
            ExpandedCandidates more = ExpandedCandidates.supplement(composition, primary, Rime::lookup);
            int index = Arrays.asList(more.corrections).indexOf(fields[1]);
            check(index >= 0 && index < 5 && more.edits[index] == Corrections.Edit.INSERT
                    && (!more.promote || !more.corrections[0].equals(fields[1]))
                    && fields[0].equals(composition.input()) && more.extraEnds.get(fields[1]) == fields[0].length(),
                    fields[0] + " 长码漏一键找回" + fields[1] + "，容错前五、保留原码和消费位置");
        }
        String full = "54268494664936";
        for (int offset : new int[]{0, 6, full.length() - 1}) {
            String shortened = full.substring(0, offset) + full.substring(offset + 1);
            type(composition, shortened);
            List<String> inserted = new ArrayList<>();
            Corrections result = composition.correct(Collections.emptySet(), variant -> {
                if (variant.length() == full.length()) inserted.add(variant);
                return variant.equals(full) ? new String[]{"简体中文", "简体中文", "简体"} : Associations.EMPTY;
            });
            check(inserted.equals(Collections.singletonList(full)) && result.queries <= Corrections.MAX_QUERIES
                    && Arrays.equals(result.words, new String[]{"简体中文"}) && !result.promote(composition, "简体")
                    && shortened.equals(composition.input()), "长码仅查词库全码、整词去重且不露头，漏位 " + offset);
        }
        type(composition, "542684'4664936");
        Corrections split = composition.correct(Collections.emptySet(), Rime::lookup);
        check(Arrays.asList(split.words).contains("简体中文") && composition.input().equals("542684'4664936"),
                "手动分词后漏打长词首键保持分隔符");
        type(composition, "5426844664936");
        check(composition.correct(Collections.emptySet(), variant -> variant.equals(full) ? null : Associations.EMPTY) == null,
                "长码补位查询过期丢弃整批");
        check(composition.correct(Collections.singleton("简体中文"), variant -> variant.equals(full)
                ? new String[]{"简体中文"} : Associations.EMPTY).words.length == 0, "长码补位不重复已有精确候选");
    }

    private static void boundaries(Composition c) {
        List<String> calls = new ArrayList<>();
        type(c, "6");
        c.correct(Collections.emptySet(), code -> { calls.add(code); return Associations.EMPTY; });
        check(calls.equals(Arrays.asList("3", "5", "9")), "单键仅查正交邻键");
        type(c, "6'4");
        calls.clear();
        c.correct(Collections.emptySet(), code -> { calls.add(code); return Associations.EMPTY; });
        check(calls.containsAll(Arrays.asList("26'4", "62'4", "6'24", "6'49", "'4", "6'"))
                && !calls.contains("4'6") && calls.stream().allMatch(k -> k.chars().filter(d -> d == '\'').count() == 1)
                && new HashSet<>(calls).size() == calls.size() && "6'4".equals(c.input()),
                "插入含首尾与分词符两侧、删位留符、换位不跨符、变体去重");
        for (String code : new String[]{"74'946", "746'46"}) {
            type(c, code);
            Corrections ranked = c.correct(Collections.emptySet(), Rime::lookup);
            check(Arrays.asList(ranked.words).contains("拼音") && code.equals(c.input()),
                    code + " 手动分词两侧插入找回拼音");
        }
        type(c, "6446");
        Corrections both = c.correct(Collections.emptySet(), code ->
                code.equals("644") || code.equals("64426") ? new String[]{"你好", "你好", "你"} : Associations.EMPTY);
        check(Arrays.equals(both.words, new String[]{"你好"}) && both.edits[0] == Corrections.Edit.INSERT
                && !both.promote(c, "你"), "同词删位补全和插入全拼择最低代价，只留一条，不露头");
        Corrections prefix = c.correct(Collections.emptySet(), code ->
                code.equals("644") ? new String[]{"你好", "你"} : Associations.EMPTY);
        check(Arrays.equals(prefix.words, new String[]{"你好"}) && prefix.edits[0] == Corrections.Edit.DELETE
                && !prefix.promote(c, "你"), "删位允许末音节补全，过滤仅匹配前段的词");
        check("你好\tni hao".equals(both.keys.get("你好")) && prefix.keys.isEmpty(),
                "同词只保留胜出全拼的学习键，单有删位补全则无键");
        for (String code : new String[]{"74646", "7469946", "746496", "746646", "746'646"}) {
            type(c, code);
            Corrections corrected = c.correct(Collections.emptySet(), Rime::lookup);
            check("拼音\tpin yin".equals(corrected.keys.get("拼音")) && code.equals(c.input()),
                    code + " 纠正键为 pin yin 且不改原码");
        }
        type(c, "5258");
        Corrections ambiguous = c.correct(Collections.emptySet(), code ->
                code.equals("5358") ? new String[]{"了绿"} : Associations.EMPTY);
        check(Arrays.asList(ambiguous.words).contains("了绿") && ambiguous.keys.isEmpty(),
                "纠正组合有 lv、lu 两种同码读音时可选但不猜学习键");
        type(c, "6446");
        check(c.correct(Collections.singleton("你好"), code -> new String[]{"你好"}).words.length == 0,
                "已入精确或展开合并项的词不再加入容错组");
        type(c, "65426");
        check(c.correct(Collections.emptySet(), code -> code.equals("64426") ? new String[]{"你好"}
                : code.equals("654269") ? null : Associations.EMPTY) == null, "命中后末次查询过期也丢弃整批");
        check(ExpandedCandidates.supplement(c, new String[]{"嗯叫"}, code ->
                code.equals("64426") ? new String[]{"你好"} : code.equals("654269") ? null : Associations.EMPTY) == null,
                "命中后过期时整个展开补查也无结果");
        Corrections eligible = c.correct(Collections.emptySet(), code ->
                code.equals("64426") ? new String[]{"你好"} : Associations.EMPTY);
        check(eligible.promote(c, "嗯叫") && !eligible.promote(c, "现在"),
                "相同容错路径对造句露头，对高权重精确词不露头");
        type(c, "555555");
        ExpandedCandidates empty = ExpandedCandidates.supplement(c, Associations.EMPTY, k -> Associations.EMPTY);
        c.resolveCandidates(Associations.EMPTY, empty);
        check(c.inFallback() && !eligible.promote(c, "嗯叫")
                && c.correct(Collections.emptySet(), k -> { throw new AssertionError(); }).queries == 0,
                "声母兜底激活不露头、不再纠错");
        type(c, "65426");
        check(c.weight("嗯叫") == 0 && c.weight("你好") == 20728 && new Composition(c).weight("现在") == 246032,
                "造句权重为零，快照共享随包词频");
        check(c.select('N', c.display()) && c.isLiteral()
                && c.correct(Collections.emptySet(), code -> { throw new AssertionError(); }).queries == 0,
                "直输状态零容错查询");
        for (int n : new int[]{12, 13, 16, 17, 24}) {
            String original = "62".repeat(12).substring(0, n);
            type(c, original);
            calls.clear();
            Corrections ranked = c.correct(Collections.emptySet(), code -> { calls.add(code); return Associations.EMPTY; });
            check(ranked.queries == calls.size() && calls.size() == Math.min(n <= 16 ? 128 : 48, ranked.legal)
                    && (n == 12 ? ranked.legal > 128 : n == 13 ? ranked.legal == 58 : ranked.legal > 48)
                    && calls.get(0).equals(original.substring(1)) && calls.get(n).startsWith("26")
                    && calls.get(2 * n - 1).startsWith("32")
                    && calls.stream().anyMatch(k -> k.length() == n + 1) == (n == 12)
                    && calls.size() == new HashSet<>(calls).size() && original.equals(c.input()),
                    n + " 位按删位、换位、邻键、插入截断，超过 12 位无词库全码不插入，按档限次");
        }
        for (int n : new int[]{25, 32, 33, 48, 49, 51, 56, 57, 64, 96}) {
            String original = "62".repeat(48).substring(0, n);
            type(c, original);
            Corrections ranked = c.correct(Collections.emptySet(), code -> { throw new AssertionError(); });
            check(ranked.queries == 0 && ranked.variants == 0 && original.equals(c.input()),
                    n + " 位不生成容错变体，组合完整");
            String[] primary = c.filterCandidates(Rime.lookup(original));
            calls.clear();
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, code -> {
                calls.add(code);
                return Associations.EMPTY;
            });
            check(primary.length > 0 && !c.options().isEmpty() && more != null
                    && calls.size() == (n <= Composition.MAX_SENTENCE_KEYS ? c.options().size() : 0)
                    && Arrays.equals(primary, more.folded(c.resolveCandidates(primary, more)))
                    && more.groups.values().stream().flatMap(List::stream).collect(Collectors.toSet())
                            .containsAll(Arrays.asList(primary)),
                    n + " 位按档合并首音切分，完整保留精确候选与手动选音");
        }
        type(c, "62'".repeat(28));
        calls.clear();
        ExpandedCandidates.supplement(c, Associations.EMPTY, code -> { calls.add(code); return Associations.EMPTY; });
        check(calls.size() > 0 && calls.size() == c.options().size() && c.push('6')
                && c.expansionOptions().isEmpty() && c.lock("na"), "手动分词不占 56 位补查预算，越档仍可锁音");
        type(c, "62".repeat(23));
        int[] count = {0};
        check(ExpandedCandidates.supplement(c, Associations.EMPTY,
                code -> ++count[0] == 2 ? null : new String[]{"那"}) == null && count[0] == 2,
                "长串补查中途换码整批作废");
        c.clear();
    }
}
