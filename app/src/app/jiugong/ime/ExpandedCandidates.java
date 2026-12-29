package app.jiugong.ime;

import java.util.*;
import java.util.function.Function;

/** Extra Rime results for the expanded panel only. Built on the engine thread. */
final class ExpandedCandidates {
    private static final int LIMIT = 200;
    private static final int FALLBACK_LIMIT = 20;
    final Map<String, List<String>> groups = new LinkedHashMap<>();
    final Map<String, Integer> extraEnds = new HashMap<>();
    String[] corrections = Associations.EMPTY;
    boolean correctionsFolded;

    private ExpandedCandidates() {}

    /** Keep the exact merge (including its fallback budget) ahead of a separate tail group. */
    static ExpandedCandidates supplement(Composition c, String[] primary, Function<String, String[]> lookup) {
        if (c.empty() || c.lockedCount() != 0) return null;
        ExpandedCandidates result;
        if (c.options().isEmpty()) {
            result = new ExpandedCandidates();
            result.groups.putAll(c.groups(primary));
        } else {
            result = query(c, primary, lookup);
            if (result == null) return null;
        }
        Set<String> exact = new HashSet<>(Arrays.asList(primary));
        exact.addAll(result.extraEnds.keySet());
        result.corrections = c.corrections(exact, lookup);
        if (result.corrections == null) return null;
        if (result.corrections.length > 0) {
            result.correctionsFolded = primary.length == 0;
            result.groups.put("容错", Arrays.asList(result.corrections));
            int end = c.input().length();
            for (String word : result.corrections) result.extraEnds.put(word, end);
        }
        return result;
    }

    // A null lookup means the request was superseded. Never publish a partial merge.
    static ExpandedCandidates query(Composition c, String[] primary, Function<String, String[]> lookup) {
        if (c.empty() || c.lockedCount() != 0) return null;
        List<String> options = c.options();
        if (options.isEmpty()) return null;
        ExpandedCandidates result = new ExpandedCandidates();
        List<Iterator<String>> batches = new ArrayList<>();
        List<Iterator<String>> fallbacks = new ArrayList<>();
        for (String first : options) {
            String[] words = lookup.apply(c.inputWithFirst(first));
            if (words == null) return null;
            List<String> common = new ArrayList<>();
            List<String> fallback = new ArrayList<>();
            for (String word : words) {
                if (c.commonHan(word)) common.add(word);
                else fallback.add(word);
            }
            batches.add(common.iterator());
            fallbacks.add(fallback.iterator());
            result.groups.put(first, new ArrayList<>());
        }

        // Reserve the folded list (up to 40 Rime and 16 initial matches) in within-group order.
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, List<String>> group : c.groups(primary).entrySet()) {
            List<String> target = result.groups.computeIfAbsent(group.getKey(), k -> new ArrayList<>());
            for (String word : group.getValue()) if (seen.add(word)) target.add(word);
        }

        result.mergeRounds(c, options, batches, seen, LIMIT, null);

        // Only the spare slots at the very end may contain out-of-table words.
        // An unclassified primary group can follow the last syllable group.
        List<String> tail = null;
        for (List<String> group : result.groups.values()) tail = group;
        result.mergeRounds(c, options, fallbacks, seen, Math.min(LIMIT, seen.size() + FALLBACK_LIMIT), tail);
        result.groups.values().removeIf(List::isEmpty);
        return result;
    }

    // Take one valid word per split each round, preserving order within a split.
    // Even a single split can have more than 20 out-of-table words.
    private void mergeRounds(Composition c, List<String> options, List<Iterator<String>> batches,
                             Set<String> seen, int limit, List<String> tail) {
        int before;
        do {
            before = seen.size();
            for (int i = 0; i < options.size() && seen.size() < limit; i++) {
                String first = options.get(i);
                Iterator<String> batch = batches.get(i);
                while (batch.hasNext()) {
                    String word = batch.next();
                    if (seen.contains(word)) continue;
                    int end = c.matchedEnd(word, first);
                    if (end <= 0) continue;
                    seen.add(word);
                    (tail == null ? groups.get(first) : tail).add(word);
                    extraEnds.put(word, end);
                    break;
                }
            }
        } while (seen.size() > before && seen.size() < limit);
    }
}
