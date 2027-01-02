package app.jiugong.ime;

import java.util.*;

/** Read-only after dictionary loading. A mixed key uses either one initial or a
 * complete syllable at each position, never an arbitrary prefix of a syllable. */
final class Abbreviations {
    private static final int MIXED_LIMIT = 16;
    private static final int PROMOTION_THRESHOLD = 200;
    private final Map<String, List<Hit>> mixed = new HashMap<>();

    private static final class Hit {
        final String word, display;
        final int weight;

        Hit(String word, String display, int weight) {
            this.word = word;
            this.display = display;
            this.weight = weight;
        }
    }

    void add(String word, String spelling, int weight, boolean derived) {
        int length = word.length();
        // Bound startup memory and the number of masks per word. Long phrases
        // and less frequent words still have the bundled pure-initial index.
        if (length < 2 || length > 4) return;
        int threshold = length == 2 ? 1000 : length == 3 ? 350 : 250;
        boolean edgesOnly = !derived && weight < threshold;
        // Keep the two boundary forms of lower-frequency four-character words. Do not
        // expand every mask (especially for the many low-weight idioms).
        if (edgesOnly && (length != 4 || weight < 160)) return;
        String[] parts = spelling.split(" ");
        if (parts.length != length) return;
        int masks = 1 << length;
        for (int mask = derived ? 0 : 1; mask < masks - 1; mask++) {
            if (edgesOnly && mask != 1 && mask != (1 << (length - 1))) continue;
            StringBuilder key = new StringBuilder(), display = new StringBuilder();
            for (int i = 0; i < length; i++) {
                String part = parts[i];
                int end = (mask & (1 << i)) == 0 ? 1 : part.length();
                if (i > 0) display.append('\'');
                display.append(part, 0, end);
                for (int j = 0; j < end; j++) key.append(InitialFallback.keyOf(part.charAt(j)));
            }
            if (key.length() == spelling.length() - length + 1 || (!derived && key.length() == length)) continue;
            List<Hit> row = mixed.computeIfAbsent(key.toString(), k -> new ArrayList<>(1));
            boolean duplicate = false;
            for (Hit old : row) if (old.word.equals(word)) { duplicate = true; break; }
            if (!duplicate) row.add(new Hit(word, display.toString(), weight));
        }
    }

    String display(String key, String word) {
        List<Hit> row = mixed.get(key);
        if (row != null) for (Hit hit : row) if (hit.word.equals(word)) return hit.display;
        return null;
    }

    int weight(String key, String word) {
        List<Hit> hits = mixed.get(key);
        if (hits != null) for (Hit hit : hits) if (hit.word.equals(word)) return hit.weight;
        return 0;
    }

    boolean contains(String key) { return mixed.containsKey(key); }

    // Word frequencies span different orders of magnitude by length. Give
    // comparable evidence to common multi-syllable phrases and shorter words.
    static double score(String word, int weight) {
        int n = word.length();
        double value = weight / (n == 2 ? 10.0 : n == 3 ? 2.0 : 1.0);
        if ("你我他她咱".indexOf(word.charAt(0)) >= 0) value *= n == 2 ? 1.60 : 1.20;
        else if ("请再来去".indexOf(word.charAt(0)) >= 0) value *= 1.20;
        if (n >= 3 && weight >= 800 && word.charAt(n - 1) == word.charAt(n - 2)
                && word.charAt(n - 3) != word.charAt(n - 1)) value *= 1.08;
        return value;
    }

    String[] merge(Composition c, String key, List<String> nativeWords, String[] initials) {
        String first = nativeWords.isEmpty() ? null : nativeWords.get(0);
        boolean full = first != null && c.fullWord(first);
        Map<String, Double> scores = new LinkedHashMap<>();
        for (String word : initials) scores.put(word, score(word, c.weight(word)));
        List<Hit> row = mixed.get(key);
        if (row != null) for (Hit hit : row) scores.put(hit.word, score(hit.word, hit.weight));
        List<String> ranked = new ArrayList<>(scores.keySet());
        ranked.sort(Comparator.comparingDouble(scores::get).reversed());
        // The bundled sixteen initials are still reachable, even where many
        // mixed codes collide. Bound only the additional words.
        if (ranked.size() > MIXED_LIMIT) {
            List<String> original = Arrays.asList(initials);
            int added = 0;
            for (Iterator<String> it = ranked.iterator(); it.hasNext();)
                if (!original.contains(it.next()) && ++added > MIXED_LIMIT) it.remove();
        }

        int keep = Math.min(5, nativeWords.size());
        if (!ranked.isEmpty() && scores.get(ranked.get(0)) >= PROMOTION_THRESHOLD && first != null) {
            // Preserve genuine full readings. A partial Rime prefix has no
            // whole-input bonus, even when its first character is very common.
            if (full || first.length() == 1 && c.hasSyllable(key)) {
                keep = 2;
                // A fixed two-character quota lets a rare second reading displace a
                // strong shortcut and hides frequent alternatives on other syllables.
                if (full && first.length() == 1 && key.length() <= 3) {
                    keep = 1;
                    double best = scores.get(ranked.get(0));
                    while (keep < Math.min(5, nativeWords.size())) {
                        String word = nativeWords.get(keep);
                        if (word.length() != 1 || c.typedWeight(word) < best) break;
                        keep++;
                    }
                }
                // Keep other fully typed homophones in the leading five.
                if (key.length() >= 4) {
                    keep = 3;
                    for (int i = keep; i < Math.min(5, nativeWords.size()); i++)
                        if (c.fullWord(nativeWords.get(i))) keep = i + 1;
                }
            } else if (first.length() >= 2 && c.matchedEnd(first, null) == key.length()
                    && Math.max(400, 1.6 * score(first, c.weight(first))) >= scores.get(ranked.get(0))) keep = 1;
            else keep = 0;
        }
        keep = Math.min(keep, nativeWords.size());
        Set<String> result = new LinkedHashSet<>(nativeWords.subList(0, keep));
        for (String word : ranked) {
            if (result.size() >= 5 || scores.get(word) < PROMOTION_THRESHOLD) break;
            result.add(word);
        }
        result.addAll(nativeWords.subList(keep, Math.min(5, nativeWords.size())));
        result.addAll(ranked);
        result.addAll(nativeWords);
        return result.toArray(new String[0]);
    }
}
