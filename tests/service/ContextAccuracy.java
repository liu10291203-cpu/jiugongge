package app.jiugong.ime;

import java.nio.file.*;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;

final class ContextAccuracy {
    private static String[] lookup(String previous, String digits) {
        fresh();
        if (!previous.isEmpty()) {
            tap("2");
            EngineWorker.deliver(previous);
            tap("词/" + previous);
            if (!previous.contentEquals(ime.text) || !Keyboard.raw.isEmpty())
                throw new AssertionError("未上屏前词：" + previous);
        }
        for (char digit : digits.toCharArray()) tap(String.valueOf(digit));
        CorrectionServiceChecks.finishLookup();
        return Keyboard.shown;
    }

    private static final class Counts {
        int total, plain, first, five, missing, gained, lost;

        void add(int before, int after) {
            total++;
            if (before == 0) plain++;
            if (after == 0) first++;
            if (after < 0) missing++;
            else if (after < 5) five++;
            if (before != 0 && after == 0) gained++;
            if (before == 0 && after != 0) lost++;
        }

        void report(String group) {
            System.out.printf(Locale.ROOT, "%s n=%d plain=%d first=%d (%.2f%%) top5=%d (%.2f%%) missing=%d gained=%d lost=%d%n",
                    group, total, plain, first, 100.0 * first / total, five, 100.0 * five / total, missing, gained, lost);
        }
    }

    private static String[] expanded() {
        tap("候选切换");
        return Keyboard.expandedItems.stream().map(CandidatePanel.Item::action).sorted().toArray(String[]::new);
    }

    public static void main(String[] args) throws Exception {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        if (!Rime.open(args[0], true)) throw new AssertionError("Rime open failed");
        Counts all = new Counts(), manual = new Counts(), split = new Counts();
        int changed = 0;
        for (String line : Files.readAllLines(Path.of("tests/accuracy-context.tsv"))) {
            String[] fields = line.split("\t");
            String[] plain = lookup("", fields[1]);
            String[] items = expanded();
            String[] contextual = lookup(fields[0], fields[1]);
            if (!Arrays.equals(items, expanded())) throw new AssertionError("展开候选或消费位置变化：" + line);
            int before = Arrays.asList(plain).indexOf(fields[2]);
            int after = Arrays.asList(contextual).indexOf(fields[2]);
            (all.total < 80 ? manual : split).add(before, after);
            all.add(before, after);
            if (!Arrays.equals(plain, contextual)) {
                changed++;
                if (!Arrays.equals(Arrays.stream(plain).sorted().toArray(), Arrays.stream(contextual).sorted().toArray()))
                    throw new AssertionError("候选增删：" + line);
            }
        }
        Rime.closeSession();
        manual.report("manual");
        split.report("split");
        all.report("all");
        System.out.println("changed=" + changed + " folded_and_expanded_sets_equal=" + all.total);
    }
}
