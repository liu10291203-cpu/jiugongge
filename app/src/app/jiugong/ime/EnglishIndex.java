package app.jiugong.ime;

import java.io.*;
import java.util.*;

/** Immutable, frequency-ordered T9 postings. Only the bundled dictionary is indexed. */
final class EnglishIndex {
    // Match the engine's lookup budget (bridge.c). Count words before expanding spellings.
    private static final int LOOKUP_SIZE = 40;
    private static final int COMPLETION_WEIGHT_CAP = 350;
    private static final class Entry {
        final String word, lower, digits;
        final int frequency;
        final boolean added;

        Entry(String word, int frequency, boolean added) {
            this.word = word;
            lower = word.toLowerCase(Locale.ROOT);
            digits = WordFrequency.englishDigits(lower);
            this.frequency = frequency;
            this.added = added;
        }
    }

    private final Map<String, List<Entry>> postings = new HashMap<>();

    EnglishIndex(InputStream input) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, "US-ASCII"));
        int previous = Integer.MAX_VALUE;
        for (String line; (line = reader.readLine()) != null;) {
            int tab = line.indexOf('\t');
            if (tab < 0 || !WordFrequency.isEnglish(line.substring(0, tab))) throw new IOException("英文词表格式错误");
            int flag = line.indexOf('\t', tab + 1);
            boolean added = flag >= 0;
            if (added && !line.substring(flag).equals("\tnew")) throw new IOException("英文词表标记错误");
            int frequency;
            try {
                frequency = Integer.parseInt(line.substring(tab + 1, added ? flag : line.length()));
            } catch (NumberFormatException invalid) {
                throw new IOException("英文词频格式错误", invalid);
            }
            if (frequency <= 0 || frequency > previous) throw new IOException("英文词频顺序错误");
            previous = frequency;
            Entry entry = new Entry(line.substring(0, tab), frequency, added);
            // Bound index size. Longer prefixes filter just the matching three-key bucket.
            for (int n = 2; n <= Math.min(3, entry.digits.length()); n++) {
                String key = entry.digits.substring(0, n);
                postings.computeIfAbsent(key, k -> new ArrayList<>()).add(entry);
            }
        }
    }

    /** A pair uses one lower-case ranking key, including during learning and context promotion. */
    static final class Result {
        final String[] groups;
        final Map<String, String> preferred;
        final Set<String> pairedForms;

        Result(List<String> groups, Map<String, String> preferred, Set<String> pairedForms) {
            this.groups = groups.toArray(new String[0]);
            this.preferred = preferred;
            this.pairedForms = pairedForms;
        }

        String[] expand(String[] ordered) {
            if (preferred.isEmpty()) return ordered;
            List<String> words = new ArrayList<>(ordered.length + preferred.size());
            for (String word : ordered) {
                String form = preferred.get(word);
                if (form != null) words.add(form);
                words.add(word);
            }
            return words.toArray(new String[0]);
        }
    }

    Result merge(Composition c, String[] base, List<String> pins, PersonalWords.Matches personal) {
        if (c.empty() || c.isLiteral() || c.lockedCount() != 0) return null;
        String code = c.input();
        if (code.length() < 2 || code.indexOf('\'') >= 0) return null;
        List<Entry> bucket = postings.get(code.substring(0, Math.min(3, code.length())));
        if (bucket == null) return null;

        Map<String, Integer> weights = new HashMap<>();
        List<String> original = new ArrayList<>(), additions = new ArrayList<>();
        Map<String, String> pairs = new HashMap<>();
        Set<String> pairedForms = new HashSet<>();
        Set<String> matchedPins = new HashSet<>();
        // Only one new completion from the third digit. Original prefixes and
        // exact matches (including two-letter abbreviations) keep their weights.
        int completions = code.length() < 3 ? 0 : 1;
        int hits = 0;
        for (Entry entry : bucket) {
            if (!entry.digits.startsWith(code)) continue;
            boolean completion = entry.added && entry.digits.length() > code.length();
            if (completion && completions == 0) continue;
            boolean lower = available(entry.lower, personal);
            boolean preferred = !entry.word.equals(entry.lower) && available(entry.word, personal);
            if (!lower && !preferred) continue;
            if (!entry.word.equals(entry.lower)) {
                if (lower) pairedForms.add(entry.lower);
                if (preferred) pairedForms.add(entry.word);
            }
            // A pin moves only its own spelling. The other form keeps its normal weight.
            if (lower && pins.contains(entry.lower)) {
                matchedPins.add(entry.lower);
                lower = false;
            }
            if (preferred && pins.contains(entry.word)) {
                matchedPins.add(entry.word);
                preferred = false;
            }
            if (lower || preferred) {
                String key = lower ? entry.lower : entry.word;
                if (lower && preferred) pairs.put(key, entry.word);
                weights.put(key, completion ? Math.min(COMPLETION_WEIGHT_CAP, entry.frequency) : entry.frequency);
                (entry.added ? additions : original).add(key);
            }
            if (completion) completions--;
            if (++hits == LOOKUP_SIZE) break;
        }
        if (hits == 0) return null;

        Set<String> fixed = new LinkedHashSet<>();
        for (String pin : pins)
            if (matchedPins.contains(pin) || Arrays.asList(base).contains(pin)) fixed.add(pin);
        for (String word : base) if (personal.exact.contains(word)) fixed.add(word);
        List<String> words = new ArrayList<>(fixed);
        // With no original English match the decoder's order must stay intact.
        // Otherwise use the existing same-span frequency sort and fallback order.
        boolean mix = !original.isEmpty();
        boolean fullSpelling = base.length > 0 && c.fullWord(base[0]);
        List<String> fallback = new ArrayList<>();
        for (String word : base) {
            if (fixed.contains(word)) continue;
            boolean partial = c.isInitialWord(word) ? fullSpelling && !c.fullWord(word)
                    : c.consumptionEnd(word, null) < c.rawLength();
            if (!partial) weights.put(word, c.totalWeight(word));
            if (!mix) words.add(word);
            else if (partial) fallback.add(word);
            else original.add(word);
        }
        Comparator<String> byWeight = Comparator.comparingInt((String word) -> weights.get(word)).reversed();
        original.sort(byWeight);
        words.addAll(original);
        words.addAll(fallback);

        // Merge new groups behind explicit choices and the original leader.
        additions.sort(byWeight);
        int pos = Math.min(words.size(), Math.max(1, fixed.size()));
        for (String word : additions) {
            while (pos < words.size() && weights.getOrDefault(words.get(pos), 0) >= weights.get(word)) pos++;
            words.add(pos++, word);
        }
        return new Result(words, pairs, pairedForms);
    }

    private static boolean available(String form, PersonalWords.Matches personal) {
        return !personal.excluded.contains(form) && !personal.exact.contains(form);
    }
}
