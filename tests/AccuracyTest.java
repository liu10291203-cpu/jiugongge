package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Reproducible host-side first-choice measurement over a plain TSV dataset. */
public final class AccuracyTest {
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

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("usage: AccuracyTest <rime-root> <data.tsv>");
        Path root = Paths.get(args[0]).toAbsolutePath();
        List<Sample> samples = readSamples(Paths.get(args[1]));
        try (InputStream spellings = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dictionary = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            Composition c = new Composition(spellings, dictionary, han, new Associations(index));
            if (!Rime.open(root.toString(), true)) throw new IllegalStateException("Rime open failed");
            int top1 = 0, top5 = 0, missing = 0;
            long[] timings = new long[samples.size()];
            int measured = 0, fallback = 0;
            List<String> misses = new ArrayList<>();
            for (Sample sample : samples) {
                type(c, sample.digits);
                String[] words = c.filterCandidates(Rime.lookup(c.input()));
                // Match the worker's exclusion set. Time only the incremental neighbour search.
                ExpandedCandidates exact = ExpandedCandidates.query(c, words, Rime::lookup);
                Set<String> excluded = new HashSet<>(Arrays.asList(words));
                if (exact != null) excluded.addAll(exact.extraEnds.keySet());
                long started = System.nanoTime();
                String[] corrections = c.corrections(excluded, Rime::lookup);
                timings[measured++] = System.nanoTime() - started;
                if (words.length == 0) {
                    words = corrections;
                    fallback++;
                }
                boolean hit1 = words.length > 0 && sample.expected.equals(words[0]);
                boolean hit5 = false;
                for (int i = 0; i < Math.min(words.length, 5); i++)
                    if (sample.expected.equals(words[i])) hit5 = true;
                if (hit1) top1++;
                if (hit5) top5++;
                if (!Arrays.asList(words).contains(sample.expected)) missing++;
                if (!hit1) {
                    misses.add(sample.digits + "\t" + sample.expected + "\t"
                            + (words.length == 0 ? "<空>" : words[0]));
                }
            }
            System.out.printf(Locale.ROOT, "samples=%d%n", samples.size());
            System.out.printf(Locale.ROOT, "top1_hits=%d top1_rate=%.2f%%%n", top1, 100.0 * top1 / samples.size());
            System.out.printf(Locale.ROOT, "top5_hits=%d top5_rate=%.2f%%%n", top5, 100.0 * top5 / samples.size());
            System.out.printf(Locale.ROOT, "missing=%d missing_rate=%.2f%%%n", missing, 100.0 * missing / samples.size());
            Arrays.sort(timings);
            System.out.printf(Locale.ROOT, "corrections n=%d fallback=%d mean_ms=%.3f median_ms=%.3f p95_ms=%.3f max_ms=%.3f%n",
                    measured, fallback, Arrays.stream(timings).average().getAsDouble() / 1e6,
                    timings[(measured - 1) / 2] / 1e6, timings[(int)Math.ceil(measured * .95) - 1] / 1e6,
                    timings[measured - 1] / 1e6);
            System.out.println("top1_misses=" + misses.size());
            System.out.println("unmatched_samples:");
            for (String miss : misses) System.out.println("MISS " + miss);
            Rime.closeSession();
        }
    }
}
