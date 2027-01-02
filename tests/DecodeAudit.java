package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Clean profile, final folded candidates including default English. One lookup per keystroke. */
public final class DecodeAudit {
    static String head(String[] words, int n) {
        return String.join(",", Arrays.copyOf(words, Math.min(n, words.length)));
    }
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]), out = Paths.get(args[2]);
        Path beam = Paths.get(System.getProperty("audit.beam", "build/out/assets/beam.bin"));
        boolean measure = args.length == 4;
        boolean neural = measure && args[3].equals("--neural");
        try (PrintWriter timings = measure ? new PrintWriter(out.resolve("timing.tsv").toFile(), "UTF-8") : null;
             InputStream table = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dict = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"));
             InputStream en = Files.newInputStream(Paths.get("engine/data/english.tsv"));
             PrintWriter keys = new PrintWriter(out.resolve("keys.tsv").toFile(), "UTF-8");
             PrintWriter paths = new PrintWriter(out.resolve("beam.tsv").toFile(), "UTF-8");
             PrintWriter panels = new PrintWriter(out.resolve("expanded.tsv").toFile(), "UTF-8");
             PrintWriter results = new PrintWriter(out.resolve("results.tsv").toFile(), "UTF-8")) {
            Associations initials = new Associations(index);
            Composition c = new Composition(table, dict, han, initials);
            EnglishIndex english = new EnglishIndex(en);
            if (!Rime.open(root.toString(), true)) throw new IllegalStateException("open");
            keys.println("group\ttarget\tkey\tfirst\tpreview\tend\tinitial\tfull\teditable\tcorrection\tfallback");
            paths.println("group\ttarget\tkey\tus\tbefore\tafter\tpanel\tpaths");
            results.println("group\ttarget\tkey\trank\tfirst\tpreview\tend\tinitial\tfull\ttop5\tnative\tmerged\tindex\tcount\tweight\tnativeCount\tmergedCount\tfoldedCount\tfoldedTop\tcorrectionCount");
            panels.println("group\ttarget\tkey\trank\tsize");
            if (measure) timings.println("id\tkey\tdecode_ns\tgate_ns\tmodel_ns\tapply_ns\tchoices\twinner\tfirst");
            int seq = 0;
            for (String line : Files.readAllLines(Paths.get(args[1]))) {
                String[] f = line.split("\t");
                String target = f[1];
                seq++;
                c.clear();
                for (char d : f[2].toCharArray()) {
                    if (!c.push(d)) throw new AssertionError(line);
                    long started = System.nanoTime();
                    String[] raw = Rime.lookup(c.decoderInput());
                    String[] primary = c.filterCandidates(raw);
                    ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
                    long begin = System.nanoTime();
                    BeamSearch.supplement(c, more, () -> Files.newInputStream(beam));
                    long us = (System.nanoTime() - begin) / 1000;
                    String[] resolved = c.resolveCandidates(primary, more);
                    more = BeamSearch.project(c, resolved, more, more, Collections.emptySet());
                    String[] base = more.folded(resolved);
                    EnglishIndex.Result hits = english.merge(c, base, Collections.emptyList(), new PersonalWords.Matches());
                    String[] words = hits == null ? base : hits.expand(hits.groups);
                    String[] original = words;
                    words = BeamSearch.merge(original, more, Collections.emptyList(), null);
                    long decoded = System.nanoTime() - started;
                    if (c.beamEligible()) {
                        if (original.length > 0 && !words[0].equals(original[0])
                                || original.length > 1 && !words[1].equals(original[1]))
                            throw new AssertionError("front changed");
                        if (!more.beamPanel.isEmpty()) {
                            List<CandidatePanel.Item> panel = CandidatePanel.project(c, words, more, Collections.emptyList());
                            if (!words[2].equals(more.beamPanel.get(0)) || panel.size() > 200
                                    || new HashSet<>(Arrays.asList(words)).size() != words.length)
                                throw new AssertionError("folded");
                            int i = 2;
                            for (String word : more.beamPanel) {
                                CandidatePanel.Item item = panel.get(i++);
                                if (!word.equals(item.word) || item.end != c.rawLength()
                                        || c.consumptionEnd(word, more) != c.rawLength())
                                    throw new AssertionError("panel " + word);
                            }
                        }
                        paths.println(f[0] + "\t" + target + "\t" + c.input() + "\t" + us + "\t" + head(original, 3)
                                + "\t" + head(words, 3) + "\t" + String.join(",", more.beamPanel) + "\t" + more.beamReadings);
                    }
                    if (measure) {
                        long t0 = System.nanoTime();
                        NeuralRank batch = neural ? NeuralRank.select(c, words, more, Collections.emptyList(), null) : null;
                        long t1 = System.nanoTime();
                        int winner = batch == null ? 0 : NeuralRank.score(batch,
                                () -> Files.newInputStream(Paths.get("build/out/assets", NeuralRank.ASSET)));
                        long t2 = System.nanoTime();
                        String[] before = words;
                        if (batch != null && winner >= 0 && !words[0].equals(batch.choices[winner])) {
                            NeuralRank current = NeuralRank.select(c, words, more, Collections.emptyList(), null);
                            words = current.promote(words, winner);
                        }
                        long t3 = System.nanoTime();
                        if (batch != null) {
                            if (winner < 0 || !words[0].equals(batch.choices[winner]))
                                throw new AssertionError("winner");
                            Set<String> expected = new HashSet<>(Arrays.asList(before));
                            boolean panel = expected.add(words[0]);
                            if (expected.size() != words.length || !expected.containsAll(Arrays.asList(words))
                                    || new HashSet<>(Arrays.asList(batch.choices)).size() != batch.choices.length)
                                throw new AssertionError("duplicate or lost candidate");
                            for (String word : batch.choices)
                                if (!c.assembled(word, more) || c.consumptionEnd(word, more) != c.rawLength())
                                    throw new AssertionError("incomplete sentence");
                            if (panel || !c.assembled(before[0], more)) {
                                if (!c.beamEligible() || more.beamOrder.isEmpty()
                                        || panel && !more.beamOrder.contains(words[0]))
                                    throw new AssertionError("unverified beam promotion");
                            } else {
                                for (int i = 0; i < words.length; ++i)
                                    if (!words[i].equals(before[i]) && (!c.assembled(words[i], more)
                                            || !c.assembled(before[i], more))) throw new AssertionError("slot");
                            }
                        }
                        timings.println(seq+"\t"+c.input()+"\t"+decoded+"\t"+(t1-t0)+"\t"+(t2-t1)+"\t"+(t3-t2)
                                +"\t"+(batch == null ? "" : String.join(",", batch.choices))+"\t"+winner
                                +"\t"+(words.length == 0 ? "" : words[0]));
                    }
                    String first = words.length == 0 ? "" : words[0];
                    ExpandedCandidates published = more;
                    c.publish(words,published,w -> null,w -> c.consumptionEnd(w,published));
                    String display = c.display(words, more, false, Collections.emptyList());
                    String label = c.preview(words, more, display);
                    int end = first.isEmpty() ? 0 : c.consumptionEnd(first, more);
                    boolean initial = c.isInitialWord(first);
                    if (more.flexible.containsKey(first)) {
                        SplitBeam path = c.hypothesis(first);
                        if (path != more.flexible.get(first) || !path.editable.equals(display)
                                || !path.preview.equals(label) || path.consumed != end)
                            throw new AssertionError("disconnected split");
                        int offset = 0;
                        for (SplitBeam.Part part : path.parts) {
                            if (part.start != offset || part.end <= part.start) throw new AssertionError("bad span");
                            if (part.mode == SplitBeam.Mode.INITIAL) initial = true;
                            offset = part.end;
                        }
                        if (offset != end) throw new AssertionError("truncated split");
                    }
                    String info = first + "\t" + label + "\t" + end + "\t" + initial + "\t" + c.fullWord(first);
                    keys.println(f[0] + "\t" + target + "\t" + c.input() + "\t" + info + "\t" + display
                            + "\t" + Arrays.asList(more.corrections).contains(first) + "\t" + c.inFallback());
                    if (c.rawLength() != f[2].length()) continue;
                    int rank = Arrays.asList(words).indexOf(target) + 1;
                    if (rank > 0 && c.consumptionEnd(target, more) != c.rawLength()) rank = 0;
                    results.println(f[0] + "\t" + target + "\t" + f[2] + "\t" + rank + "\t" + info + "\t" + head(words, 5)
                            + "\t" + head(raw, 3) + "\t" + head(primary, 3) + "\t" + head(initials.lookup(f[2]), 16)
                            + "\t" + words.length + "\t" + c.weight(target)
                            + "\t" + raw.length + "\t" + primary.length + "\t" + base.length + "\t" + head(base, 3)
                            + "\t" + more.corrections.length);
                    List<CandidatePanel.Item> expanded = CandidatePanel.project(c, words, more, Collections.emptyList());
                    int expandedRank = 0;
                    for (int i = 0; i < expanded.size(); i++) {
                        CandidatePanel.Item item = expanded.get(i);
                        if (item.end == c.rawLength() && item.word.equals(target)) {
                            expandedRank = i + 1;
                            break;
                        }
                    }
                    panels.println(f[0] + "\t" + target + "\t" + f[2] + "\t" + expandedRank + "\t" + expanded.size());
                    results.flush();
                }
            }
            if (results.checkError() || panels.checkError() || keys.checkError() || paths.checkError() || measure && timings.checkError()) throw new IOException("write failed");
        }
    }
}
