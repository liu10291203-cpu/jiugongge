package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Same folded order as AccuracyTest, including the correction slot. No personal data. */
public final class AbbrevAudit {
    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]);
        try (InputStream table = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dict = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            Composition c = new Composition(table, dict, han, new Associations(index));
            if (!Rime.open(root.toString(), true)) throw new IllegalStateException("Rime open failed");
            for (String line : Files.readAllLines(Paths.get(args[1]))) {
                String[] fields = line.split("\t");
                c.clear();
                for (char key : fields[1].toCharArray())
                    if (!(key == '\'' ? c.separate() : c.push(key))) throw new AssertionError(fields[1]);
                String[] primary = c.filterCandidates(Rime.lookup(c.decoderInput()));
                ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
                String[] words = more.folded(c.resolveCandidates(primary, more));
                int rank = Arrays.asList(words).indexOf(fields[2]) + 1;
                String first = words.length == 0 ? "" : words[0];
                System.out.println(line + "\t" + rank + "\t" + first + "\t"
                        + (first.isEmpty() ? 0 : c.consumptionEnd(first, more)) + "\t"
                        + String.join(",", Arrays.copyOf(words, Math.min(5, words.length))));
            }
        }
    }
}
