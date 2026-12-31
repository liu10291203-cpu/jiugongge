package app.jiugong.ime;

import java.io.*;
import java.util.*;

/** Immutable, frequency-ordered T9 postings. Only the bundled dictionary is indexed. */
final class EnglishIndex {
    // Match the engine's lookup budget (bridge.c). No slots are reserved in the merged list.
    private static final int LOOKUP_SIZE = 40;
    private static final class Entry {
        final String word, digits;
        final int frequency;

        Entry(String word, int frequency) {
            this.word = word;
            digits = WordFrequency.englishDigits(word);
            this.frequency = frequency;
        }
    }

    private final Map<String, List<Entry>> postings = new HashMap<>();

    EnglishIndex(InputStream input) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, "US-ASCII"));
        int previous = Integer.MAX_VALUE;
        for (String line; (line = reader.readLine()) != null;) {
            int tab = line.indexOf('\t');
            if (tab < 0 || !WordFrequency.isEnglish(line.substring(0, tab))) throw new IOException("英文词表格式错误");
            int frequency;
            try {
                frequency = Integer.parseInt(line.substring(tab + 1));
            } catch (NumberFormatException invalid) {
                throw new IOException("英文词频格式错误", invalid);
            }
            if (frequency <= 0 || frequency > previous) throw new IOException("英文词频顺序错误");
            previous = frequency;
            Entry entry = new Entry(line.substring(0, tab), frequency);
            // Bound index size. Longer prefixes filter just the matching three-key bucket.
            for (int n = 2; n <= Math.min(3, entry.digits.length()); n++) {
                String key = entry.digits.substring(0, n);
                postings.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
            }
        }
    }

    String[] merge(Composition c, String[] base, List<String> pins, PersonalWords.Matches personal) {
        if (c.empty() || c.isLiteral() || c.lockedCount() != 0) return base;
        String code = c.input();
        if (code.length() < 2 || code.indexOf('\'') >= 0) return base;
        List<Entry> bucket = postings.get(code.substring(0, Math.min(3, code.length())));
        if (bucket == null) return base;
        Map<String, Integer> frequencies = new LinkedHashMap<>();
        for (Entry entry : bucket) {
            if (!entry.digits.startsWith(code) || personal.excluded.contains(entry.word)
                    || personal.exact.contains(entry.word)) continue;
            frequencies.put(entry.word, entry.frequency);
            if (frequencies.size() == LOOKUP_SIZE) break;
        }
        if (frequencies.isEmpty()) return base;

        List<String> words = new ArrayList<>(base.length + frequencies.size());
        Set<String> fixedWords = new LinkedHashSet<>();
        for (String word : base) {
            if (pins.contains(word) || personal.exact.contains(word)) {
                words.add(word);
                fixedWords.add(word);
            }
        }
        // A bundled English hit is absent from the engine's base array, so a
        // pin for it must be fixed explicitly before the shared frequency sort.
        for (String pin : pins)
            if (frequencies.containsKey(pin) && fixedWords.add(pin)) words.add(pin);
        for (String exact : personal.exact)
            if (frequencies.containsKey(exact) && fixedWords.add(exact)) words.add(exact);
        int fixed = words.size();
        frequencies.keySet().removeAll(fixedWords);
        // Compare words covering the same keys. Preserve the decoder's fallback
        // order for shorter spans and for initials behind a full spelling.
        boolean fullSpelling = base.length > 0 && c.fullWord(base[0]);
        List<String> fallback = new ArrayList<>();
        for (String word : base) {
            if (pins.contains(word) || personal.exact.contains(word)) continue;
            boolean initial = c.isInitialWord(word);
            if (initial ? fullSpelling && !c.fullWord(word) : c.consumptionEnd(word, null) < c.rawLength())
                fallback.add(word);
            else frequencies.put(word, c.totalWeight(word));
        }
        words.addAll(frequencies.keySet());
        words.subList(fixed, words.size()).sort(Comparator.comparingInt(frequencies::get).reversed());
        words.addAll(fallback);
        return words.toArray(new String[0]);
    }
}
