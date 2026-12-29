package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Time lookup and folding separately, excluding Rime, disk access and painting. */
public final class InitialsTest {
    public static void main(String[] args) throws IOException {
        Path root = Paths.get("build/out/assets");
        Path file = root.resolve("initials.tsv");
        long start = System.nanoTime();
        Associations index;
        try (InputStream in = Files.newInputStream(file)) { index = new Associations(in); }
        long loaded = System.nanoTime() - start;
        Composition c;
        try (InputStream spellings = Files.newInputStream(root.resolve("rime/spellings.tsv"));
             InputStream han = Files.newInputStream(root.resolve("rime/common-han.bin"))) {
            c = new Composition(spellings, null, han, index);
        }
        List<String> codes = new ArrayList<>();
        for (String row : Files.readAllLines(file)) {
            String code = row.substring(0, row.indexOf('\t'));
            codes.add(code);
            String[] words = index.lookup(code);
            if (words.length == 0 || words.length > 16 || !row.equals(code + "\t" + String.join("\t", words)))
                throw new AssertionError("initial code lookup mismatch");
        }
        if (codes.isEmpty() || index.lookup("1").length != 0 || index.lookup("99'").length != 0)
            throw new AssertionError("initial code bounds");
        System.out.println("PASS 全部简拼码逐行精确查回，未命中与边界返回空");

        String[] full = new String[40];
        for (int pos = 0, ch = 0x4e00; pos < full.length; ch++) {
            String word = Character.toString((char) ch);
            if (c.commonHan(word)) full[pos++] = word;
        }
        Collections.shuffle(codes, new Random(27));
        long[] lookup = new long[codes.size() * 10], merged = new long[lookup.length];
        int pos = 0;
        for (int round = -4; round < 10; round++) {
            for (String code : codes) {
                c.clear();
                for (int i = 0; i < code.length(); i++) c.push(code.charAt(i));
                long t = System.nanoTime();
                String[] extra = index.lookup(code);
                long u = System.nanoTime();
                String[] words = c.filterCandidates(full);
                long v = System.nanoTime();
                if (round >= 0) {
                    lookup[pos] = u - t;
                    merged[pos++] = v - u;
                }
                if (words.length != full.length + extra.length
                        || !Arrays.equals(Arrays.copyOfRange(words, 5, 5 + extra.length), extra))
                    throw new AssertionError("merge mismatch");
            }
        }
        System.out.println("PASS 全部简拼组在 40 项全拼结果中按原词频顺序插入");
        Arrays.sort(lookup);
        Arrays.sort(merged);
        System.out.printf(Locale.ROOT, "Initials rows=%d load=%.3fms n=%d lookup median=%.3fus p95=%.3fus "
                + "filter+merge median=%.3fus p95=%.3fus%n", codes.size(), loaded / 1e6, pos,
                lookup[pos/2] / 1e3, lookup[pos*95/100] / 1e3, merged[pos/2] / 1e3, merged[pos*95/100] / 1e3);
        System.out.println("InitialsTest passed=2");
    }
}
