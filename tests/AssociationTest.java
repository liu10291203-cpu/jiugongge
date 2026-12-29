package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Test the production binary search against every packaged key. Timings exclude rendering. */
public final class AssociationTest {
    private static int count;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        count++;
        System.out.println("PASS " + name);
    }

    public static void main(String[] args) throws IOException {
        Path file = Paths.get("build/out/assets/associations.tsv");
        Associations table;
        long start = System.nanoTime();
        try (InputStream in = Files.newInputStream(file)) {
            table = new Associations(in);
        }
        long load = System.nanoTime() - start;
        List<String> keys = new ArrayList<>();
        for (String row : Files.readAllLines(file)) {
            int end = row.indexOf('\t');
            String key = row.substring(0, end);
            String[] actual = table.lookup(key);
            if (actual.length == 0 || actual.length > 8 || !String.join("\t", actual).equals(row.substring(end + 1))
                    || new HashSet<>(Arrays.asList(actual)).size() != actual.length)
                throw new AssertionError("row " + keys.size());
            keys.add(key);
        }
        check(!keys.isEmpty(), "二分查找逐行核对全部联想与去重上限");
        check(table.lookup("").length == 0 && table.lookup("生日快乐").length == 0
                && table.lookup("快乐").length == 0 && table.lookup("\uffff").length == 0,
                "空前缀、全词、无后续和表尾越界均不出联想");
        String[] result = table.lookup("生日");
        result[0] = "";
        check(Arrays.equals(table.lookup("生日"), new String[]{"快乐", "礼物"}),
                "查询结果独立，不保留上次返回值");
        Collections.shuffle(keys, new Random(26));
        long[] samples = new long[keys.size() * 5];
        int total = 0;
        for (int i = -keys.size(); i < samples.length; ++i) {
            String key = keys.get((i + keys.size()) % keys.size());
            long begin = System.nanoTime();
            String[] values = table.lookup(key);
            long duration = System.nanoTime() - begin;
            if (i >= 0) {
                samples[i] = duration;
                total += values.length;
            }
        }
        Arrays.sort(samples);
        System.out.printf(Locale.ROOT,
                "Association lookup: load=%.3f ms warmup=%d n=%d p50=%.3f us p95=%.3f us returned=%d%n",
                load / 1e6, keys.size(), samples.length, samples[samples.length / 2] / 1e3,
                samples[(samples.length * 95 - 1) / 100] / 1e3, total);
        System.out.println("AssociationTest passed=" + count);
    }
}
