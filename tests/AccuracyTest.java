package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Reproducible host-side first-choice measurement over a plain TSV dataset. */
public final class AccuracyTest {
    // One orthogonal neighbour for each key in 23456789 order.
    private static final String NEIGHBOUR = "32523456";

    private static final class Sample {
        final String digits, expected;
        Sample(String digits, String expected) { this.digits = digits; this.expected = expected; }
    }

    private static List<Sample> readSamples(Path file) throws IOException {
        List<Sample> result = new ArrayList<>();
        for (String line : Files.readAllLines(file)) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] fields = line.split("\\t", -1);
            if (fields.length != 2 || fields[0].isEmpty() || fields[1].isEmpty())
                throw new IOException("数据行必须是数字串和期望词：" + line);
            result.add(new Sample(fields[0], fields[1]));
        }
        return result;
    }

    private static void type(Composition c, String digits) {
        c.clear();
        for (char key : digits.toCharArray()) {
            if (key == '\'') {
                if (!c.separate()) throw new AssertionError("无法插入分词符：" + digits);
            } else if (!c.push(key)) {
                throw new AssertionError("无法输入数字串：" + digits);
            }
        }
    }

    // Work on digit offsets, preserving manual breaks. For transpositions use
    // the nearest unequal, unbroken pair to the centre, breaking ties to the left.
    private static String mistake(String code, int kind) {
        int n = code.replace("'", "").length();
        if (n < 2) return null;
        int mid = (n - 1) / 2, best = -1, distance = n + 1;
        for (int pos = 0, digit = 0; pos < code.length(); pos++) {
            char d = code.charAt(pos);
            if (d == '\'') continue;
            String left = code.substring(0, pos), right = code.substring(pos + 1);
            if (digit == mid) {
                if (kind == 0) return left + NEIGHBOUR.charAt(d - '2') + right;
                if (kind == 1) return left + right;
                if (kind == 2) return left + d + d + right;
            }
            int gap = Math.abs(2 * digit + 2 - n);
            if (!right.isEmpty() && right.charAt(0) != '\'' && right.charAt(0) != d && gap < distance) {
                best = pos;
                distance = gap;
            }
            digit++;
        }
        if (best < 0) return null;
        return code.substring(0, best) + code.charAt(best + 1) + code.charAt(best) + code.substring(best + 2);
    }

    private static final class Metrics {
        final List<Long> nanos = new ArrayList<>();
        final List<Integer> calls = new ArrayList<>();
        final int[] correct = new int[16], folded = new int[5];
        int before, legal, min = Integer.MAX_VALUE, max, capped, skipped, promoted, rescued;

        String[] measure(Composition c, String code, String expected, String[] primary) {
            ExpandedCandidates more = ExpandedCandidates.exactGroups(c, primary, Rime::lookup);
            Set<String> excluded = more.exclusions(primary);
            long start = System.nanoTime();
            Corrections ranked = c.correct(excluded, Rime::lookup);
            nanos.add(System.nanoTime() - start);
            more.addCorrections(c, primary, ranked);
            String[] words = more.folded(c.resolveCandidates(primary, more));
            if (primary.length > 0 && !words[0].equals(primary[0])) throw new AssertionError(code);
            if (more.promote) promoted++;
            if (more.correctionsFolded) rescued++;
            if (ranked.queries > Corrections.MAX_QUERIES) throw new AssertionError("超限");
            int length = code.replace("'", "").length();
            min = Math.min(min, length);
            max = Math.max(max, length);
            before += ranked.variants;
            legal += ranked.legal;
            if (ranked.queries < ranked.legal) capped++;
            calls.add(ranked.queries);
            int rank = Arrays.asList(more.corrections).indexOf(expected);
            if (rank >= 0) correct[rank]++;
            rank = Arrays.asList(words).indexOf(expected);
            if (rank >= 0 && rank < folded.length) folded[rank]++;
            return words;
        }

        void include(Metrics part) {
            nanos.addAll(part.nanos);
            calls.addAll(part.calls);
            before += part.before;
            legal += part.legal;
            capped += part.capped;
            min = Math.min(min, part.min);
            max = Math.max(max, part.max);
        }

        void reportTiming() {
            int n = calls.size(), p95 = (int) Math.ceil(n * .95) - 1;
            Collections.sort(calls);
            Collections.sort(nanos);
            System.out.printf(Locale.ROOT, "n=%d keys=%d-%d variants=%d legal=%d calls=%d capped=%d median=%d p95=%d max=%d "
                    + "mean_ms=%.3f median_ms=%.3f p95_ms=%.3f max_ms=%.3f%n", n, min, max, before, legal,
                    calls.stream().mapToInt(Integer::intValue).sum(), capped, calls.get((n - 1)/2), calls.get(p95),
                    calls.get(n - 1), nanos.stream().mapToLong(Long::longValue).average().getAsDouble()/1e6,
                    nanos.get((n - 1)/2)/1e6, nanos.get(p95)/1e6, nanos.get(n - 1)/1e6);
        }

        void report(String label) {
            int n = calls.size();
            int c = Arrays.stream(correct).sum(), f = Arrays.stream(folded).sum();
            System.out.printf(Locale.ROOT, "%s n=%d skipped=%d keys=%d-%d promote=%d rescue=%d "
                    + "correct=%d(%.2f%%)%s folded=%d(%.2f%%)%s%n", label, n, skipped, min, max,
                    promoted, rescued, c, 100.0*c/n, Arrays.toString(correct), f, 100.0*f/n, Arrays.toString(folded));
            reportTiming();
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 3) throw new IllegalArgumentException("usage: AccuracyTest <rime-root> <data.tsv> <baseline.tsv>");
        Path root = Paths.get(args[0]).toAbsolutePath();
        List<Sample> samples = readSamples(Paths.get(args[1]));
        try (InputStream spellings = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dictionary = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            Composition c = new Composition(spellings, dictionary, han, new Associations(index));
            if (!Rime.open(root.toString(), true)) throw new IllegalStateException("Rime open failed");
            int top1 = 0, top5 = 0, missing = 0;
            int[][] byLength = new int[8][3];
            List<String> baseline = Files.readAllLines(Paths.get(args[2]));
            boolean hasBaseline = baseline.size() == samples.size();
            int i = 0, changed = 0, reordered = 0;
            Metrics original = new Metrics(), mistakes = new Metrics();
            List<String> misses = new ArrayList<>();
            for (Sample sample : samples) {
                type(c, sample.digits);
                String[] primary = c.filterCandidates(Rime.lookup(c.input()));
                String[] base = hasBaseline ? baseline.get(i).split("\t") : new String[0];
                i++;
                if (hasBaseline && !sample.digits.equals(base[0])) throw new AssertionError("基线样本顺序");
                String[] words = original.measure(c, sample.digits, sample.expected, primary);
                if (hasBaseline && (primary.length == 0 || !base[1].equals(primary[0]) || !base[1].equals(words[0]))) {
                    changed++;
                    System.out.println("CHANGED " + sample.digits + " " + base[1] + " " + Arrays.toString(words));
                }
                String digest = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                        .digest(String.join("\n", primary).getBytes(java.nio.charset.StandardCharsets.UTF_8)));
                if (hasBaseline && !base[2].equals(digest)) reordered++;
                int len = Math.min(sample.expected.length(), 7);
                byLength[len][0]++;
                if (sample.expected.equals(words[0])) { top1++; byLength[len][1]++; }
                else misses.add(sample.digits + "\t" + sample.expected + "\t" + words[0]);
                int at = Arrays.asList(words).indexOf(sample.expected);
                if (at < 0) missing++;
                else if (at < 5) { top5++; byLength[len][2]++; }
            }
            original.report("original");
            System.out.printf(Locale.ROOT, "samples=%d%n", samples.size());
            System.out.printf(Locale.ROOT, "top1_hits=%d top1_rate=%.2f%%%n", top1, 100.0 * top1 / samples.size());
            System.out.printf(Locale.ROOT, "top5_hits=%d top5_rate=%.2f%%%n", top5, 100.0 * top5 / samples.size());
            System.out.printf(Locale.ROOT, "missing=%d missing_rate=%.2f%%%n", missing, 100.0 * missing / samples.size());
            for (int len = 1; len < byLength.length; len++)
                if (byLength[len][0] > 0)
                    System.out.printf(Locale.ROOT, "len=%d n=%d top1=%.2f%% top5=%.2f%%%n", len, byLength[len][0],
                            100.0 * byLength[len][1] / byLength[len][0], 100.0 * byLength[len][2] / byLength[len][0]);
            System.out.printf("top1=%d top5=%d missing=%d changed=%d reordered=%d%n",
                    top1, top5, missing, changed, reordered);
            String[] names = {"neighbour", "missing", "extra", "reversed"};
            for (int kind = 0; kind < names.length; kind++) {
                Metrics metrics = new Metrics();
                for (Sample sample : samples) {
                    String code = mistake(sample.digits, kind);
                    if (code == null) { metrics.skipped++; continue; }
                    type(c, code);
                    metrics.measure(c, code, sample.expected, c.filterCandidates(Rime.lookup(c.input())));
                }
                metrics.report(names[kind]);
                mistakes.include(metrics);
            }
            System.out.print("all_mistakes ");
            mistakes.reportTiming();
            System.out.println("top1_misses=" + misses.size());
            System.out.println("unmatched_samples:");
            for (String miss : misses) System.out.println("MISS " + miss);
            Rime.closeSession();
            if (original.promoted * 20 > samples.size() || (hasBaseline && (changed != 0 || reordered != 0)))
                throw new AssertionError("打对时精确候选变化或误插超过 5%");
        }
    }
}
