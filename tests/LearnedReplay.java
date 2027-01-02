package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Same host JNI pipeline as DecodeAudit, with a fixed history, no pins or preceding context. */
public final class LearnedReplay {
    private static final List<String> PINS = Collections.emptyList();

    private static WordFrequency history(Path dir) throws IOException {
        WordFrequency data = new WordFrequency(Files.createDirectories(dir).toFile());
        Map<String,Integer> counts = new LinkedHashMap<>();
        String[] items = {"我\two", "字\tzi", "这\tzhe", "你\tni", "他\tta", "在\tzai", "是\tshi", "好\thao",
                "不\tbu", "明天\tming tian", "今天\tjin tian", "这个\tzhe ge", "视频\tshi pin",
                "我们\two men", "可以\tke yi", "谢谢\txie xie"};
        for (int i = 0; i < items.length; i++) counts.put(items[i], items.length - i);
        data.replaceSync(counts);
        // Nonempty personal graph with no evaluation targets. Keep the 16
        // original frequency counts identical to the previous release.
        PersonalMemory.Block a = new PersonalMemory.Block(List.of("紫色\tzi se"));
        PersonalMemory.Block b = new PersonalMemory.Block(List.of("松鼠\tsong shu"));
        data.record(null, a);
        data.record(a, b);
        return data;
    }

    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]), out = Paths.get(args[2]);
        WordFrequency data = history(out.resolve("history"));
        try (InputStream table = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dict = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"));
             InputStream en = Files.newInputStream(Paths.get("engine/data/english.tsv"));
             PrintWriter results = new PrintWriter(out.resolve(args[3]+".tsv").toFile(), "UTF-8")) {
            Composition c = new Composition(table, dict, han, new Associations(index));
            EnglishIndex english = new EnglishIndex(en);
            if (!Rime.open(root.toString(), true)) throw new IllegalStateException("open");
            results.println("id\ttarget\tkeys\tn\tns\tbeam_ns\teligible\tnatural\tpriority\tfront\tbefore\tpaths\tpanel\tchoices\twinner\tfirst\tend\tpreview\trank\texpandedRank\tretained");
            int id = 0;
            for (String line : Files.readAllLines(Paths.get(args[1]))) {
                String[] f = line.split("\t");
                String target = f[1], digits = f[2];
                if (f[0].matches("真机|边界") && !digits.equals(WordFrequency.readingDigits(f[3])))
                    throw new AssertionError("bad transcription");
                id++;
                c.clear();
                for (char d : digits.toCharArray()) {
                    if (!c.push(d)) throw new AssertionError(line);
                    long start = System.nanoTime();
                    String[] primary = c.filterCandidates(Rime.lookup(c.decoderInput()));
                    ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
                    long t = System.nanoTime();
                    BeamSearch.supplement(c, more, () -> Files.newInputStream(Paths.get("build/out/assets/beam.bin")));
                    long beam = System.nanoTime() - t;
                    String[] resolved = c.resolveCandidates(primary, more);
                    more = BeamSearch.project(c, resolved, more, more, Collections.emptySet());
                    String[] base = CandidatePins.rank(resolved, more, PINS);
                    EnglishIndex.Result hits = english.merge(c, base, PINS, new PersonalWords.Matches());
                    if (hits != null) base = hits.expand(hits.groups);
                    FrequencyRanking old = new FrequencyRanking(data, c, more, PINS, base,
                            Collections.emptySet(), 5, 1, null, true, true);
                    String[] legacy = BeamSearch.merge(old.folded(), more, PINS, old);
                    NeuralRank baseline = NeuralRank.select(c, legacy, more, PINS, old);
                    FrequencyRanking ranked = new FrequencyRanking(data, c, more, PINS, base, Collections.emptySet(), 5, 1);
                    String[] before = ranked.folded();
                    String[] words = BeamSearch.merge(before, more, PINS, ranked);
                    BeamSearch.Personal personal = new BeamSearch.Personal(data, c, more, PINS,
                            ranked, Collections.emptySet(), base, words);
                    words = personal.folded;
                    more = personal.more;
                    ranked.displaySource(more);
                    NeuralRank batch = NeuralRank.select(c, words, more, PINS, ranked);
                    if (batch != null) batch.baseline = baseline;
                    int winner = batch == null ? -1 : NeuralRank.score(batch,
                            () -> Files.newInputStream(Paths.get("build/out/assets", NeuralRank.ASSET)));
                    if (winner >= 0) words = NeuralRank.select(c, words, more, PINS, ranked).promote(words, winner);
                    else if (words != before && ranked.softFront()) {
                        words = before;
                        more.beamPanel = Collections.emptyList();
                    }
                    if (batch != null && baseline != null) legacy = baseline.promote(legacy, batch.oldWinner);
                    words = personal.finish(words, legacy.length == 0 ? null : legacy[0]);
                    ExpandedCandidates published = more;
                    c.publish(words, published, ranked::learnedKey, w -> {
                        Integer stop = ranked.learnedEnd(w);
                        return stop == null ? c.consumptionEnd(w,published) : stop;
                    });
                    long elapsed = System.nanoTime() - start;
                    String first = words.length == 0 ? "" : words[0];
                    String preview = c.preview(words, more, c.display(words, more, false, PINS), ranked.learnedKey(first));
                    Integer learned = ranked.learnedEnd(first);
                    int end = first.isEmpty() ? 0 : learned != null ? learned : c.consumptionEnd(first, more);
                    int rank = Arrays.asList(words).indexOf(target) + 1, expanded = 0;
                    if (rank > 0 && c.consumptionEnd(target, more) != c.rawLength()) rank = 0;
                    if (c.rawLength() == digits.length()) {
                        int pos = 0;
                        for (CandidatePanel.Item item : CandidatePanel.project(c, words, ranked.expanded(), PINS)) {
                            pos++;
                            if (item.end == c.rawLength() && item.word.equals(target)) { expanded = pos; break; }
                        }
                    }
                    List<String> front = Arrays.asList(before).subList(0, ranked.priorityCount());
                    results.println(id+"\t"+target+"\t"+digits.length()+"\t"+c.rawLength()+"\t"+elapsed+"\t"+beam
                            +"\t"+c.beamEligible()+"\t"+(base.length == 0 ? "" : base[0])+"\t"+ranked.priorityCount()
                            +"\t"+String.join(",", front)+"\t"+(before.length == 0 ? "" : before[0])
                            +"\t"+more.beamOrder.size()+"\t"+String.join(",", more.beamPanel)
                            +"\t"+(batch == null ? "" : String.join(",", batch.choices))+"\t"+winner
                            +"\t"+first+"\t"+end+"\t"+preview+"\t"+rank+"\t"+expanded
                            +"\t"+Arrays.asList(words).containsAll(front));
                }
                results.flush();
            }
            if (results.checkError()) throw new IOException("write failed");
        }
    }
}
