package app.jiugong.ime;

import java.io.InputStream;
import java.nio.file.*;
import java.util.*;

/** Offline, one worker, no UI. Only aggregated timings leave this fixture. */
public final class LongQueryBench {
    private static final String SENTENCE = "wo wen ni jin tian chi le mei you ni zai hui da wo shen me yi si "
            + "wo jiu shi xiang zhi dao ni dao di chi mei chi";

    private static void measure(Composition base, int length) {
        // Ten starting syllables, including the unrotated sentence. Cut at physical key count.
        String[] parts = SENTENCE.split(" ");
        Composition[] samples = new Composition[10];
        for (int i = 0; i < samples.length; i++) {
            Composition c = samples[i] = new Composition(base);
            int count = 0;
            for (int j = i * 3; count < length; j++) {
                for (char d : c.digitsFor(parts[j % parts.length]).toCharArray()) {
                    if (!c.push(d)) throw new AssertionError("early limit");
                    if (++count == length) break;
                }
            }
        }
        long[] first = new long[100], total = new long[first.length];
        int[] calls = {0};
        for (int i = -30; i < total.length; i++) {
            Composition c = samples[Math.floorMod(i, samples.length)];
            long start = System.nanoTime();
            String[] primary = c.filterCandidates(Rime.lookup(c.input()));
            long exact = System.nanoTime();
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, input -> {
                calls[0]++;
                return Rime.lookup(input);
            });
            long end = System.nanoTime();
            if (more == null || primary.length == 0) throw new AssertionError("missing result");
            if (i < 0) calls[0] = 0;
            else {
                first[i] = exact - start;
                total[i] = end - start;
            }
        }
        System.out.printf(Locale.ROOT, "%2d digits  exact %s  total %s  extra calls %.1f%n",
                length, ms(first), ms(total), (double) calls[0] / total.length);
    }

    private static String ms(long[] times) {
        Arrays.sort(times);
        return String.format(Locale.ROOT, "mean/P95 %.3f/%.3f ms",
                Arrays.stream(times).average().getAsDouble() / 1e6, times[94] / 1e6);
    }

    public static void main(String[] args) throws Exception {
        Path root = Path.of(args[0]);
        try (InputStream keys = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dict = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            Composition base = new Composition(keys, dict, han, new Associations(index));
            if (!Rime.open(root.toString(), true)) throw new AssertionError("Rime");
            try {
                for (int i = 1; i < args.length; i++) measure(base, Integer.parseInt(args[i]));
            } finally {
                Rime.closeSession();
            }
        }
    }
}
