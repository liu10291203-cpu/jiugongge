package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Time lookup and folding separately, excluding Rime, disk access and painting. */
public final class InitialsTest {
    private static void repeatedMembership(Composition c, Associations index) {
        c.clear();
        c.push('6');
        c.push('4');
        String[] row = index.lookup("64");
        String first = row[0], last = row[row.length - 1], other = index.lookup("65")[0];
        if (!c.isInitialWord(first) || !c.isInitialWord(last) || c.isInitialWord(other)
                || !c.separate() || c.isInitialWord(first) || !c.backspace() || !c.isInitialWord(first))
            throw new AssertionError("initial membership across a break");
        Composition copy = new Composition(c);
        if (!c.backspace() || !c.push('5') || c.isInitialWord(first) || !c.isInitialWord(other)
                || !copy.isInitialWord(first) || copy.isInitialWord(other))
            throw new AssertionError("initial membership after replacing a digit");
        c.clear();
        if (c.isInitialWord(other)) throw new AssertionError("stale initials");
        System.out.println("PASS 简拼判定区分手动分词、等长换键、查询副本和清空");

        // Compare allocations on the same host, independent of scheduler and clock speed.
        com.sun.management.ThreadMXBean bean = (com.sun.management.ThreadMXBean)
                java.lang.management.ManagementFactory.getThreadMXBean();
        long start = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 256; i++)
            if (!Arrays.asList(index.lookup("64")).contains(last)) throw new AssertionError();
        long parsed = bean.getCurrentThreadAllocatedBytes() - start;
        start = bean.getCurrentThreadAllocatedBytes();
        for (int i = 0; i < 256; i++)
            if (!copy.isInitialWord(last)) throw new AssertionError();
        long checked = bean.getCurrentThreadAllocatedBytes() - start;
        System.out.println("Initial membership bytes=" + checked + " repeated lookup bytes=" + parsed);
        if (checked >= parsed / 2) throw new AssertionError("repeated initial row allocation");
        System.out.println("PASS 同码连续判定简拼的分配量低于逐词拆行的一半");
    }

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
        repeatedMembership(c, index);
        System.out.println("InitialsTest passed=4");
    }
}
