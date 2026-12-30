package app.jiugong.ime;

import java.util.*;

/** Allocate one set of promotions for both presentations of a lookup. */
final class FrequencyRanking {
    private final Composition composition;
    private final ExpandedCandidates more;
    private final List<String> pins;
    private final String[] base;
    private final Map<String, String> keys = new LinkedHashMap<>();
    private final Map<String, Integer> ends = new HashMap<>();
    private final Set<String> front = new LinkedHashSet<>();

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit) {
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        this.base = base;
        if (limit == 0 || base.length == 0 || data.size() == 0 || composition.inFallback()) return;

        List<WordFrequency.Entry> matches = data.matches(composition);
        if (matches.isEmpty()) return;
        Map<String, Integer> natural = new HashMap<>();
        for (String word : base) natural.putIfAbsent(word, natural.size());
        if (more != null) {
            for (List<String> group : more.groups.values())
                for (String word : group) natural.putIfAbsent(word, natural.size());
            for (ExpandedCandidates.Hit hit : more.hits()) natural.putIfAbsent(hit.word, natural.size());
        }
        // Stable ties for absent words use the index's deterministic key order.
        matches.sort(Comparator.comparingInt((WordFrequency.Entry e) -> e.count).reversed()
                .thenComparingInt(e -> e.word.length() == 1 ? 1 : 0)
                .thenComparingInt(e -> natural.getOrDefault(e.word, natural.size())));
        List<String> folded = Arrays.asList(base);
        for (WordFrequency.Entry e : matches) {
            if (hidden.contains(e.word) || keys.containsKey(e.word)) continue;
            // A learned-only pin remains available even if all slots are taken.
            boolean pinned = pins.contains(e.word) && !folded.contains(e.word);
            if (!pinned && (limit == 0 || protectedWord(e.word))) continue;
            int end = composition.fullyTypedEnd(e.reading);
            if (end < 0 || (e.word.length() > 1 && end != composition.rawLength())) continue;
            keys.put(e.word, e.key);
            ends.put(e.word, end);
            if (!pinned) limit--;
        }
        if (keys.isEmpty()) return;
        for (String pin : pins)
            if (folded.contains(pin) || keys.containsKey(pin)) front.add(pin);
        for (String word : base) if (protectedWord(word)) front.add(word);
        front.addAll(keys.keySet());
    }

    private boolean protectedWord(String word) {
        return (base.length > 0 && word.equals(base[0])) || pins.contains(word)
                || (more != null && (more.customExact.contains(word) || more.customInitials.contains(word)
                || Arrays.asList(more.corrections).contains(word)));
    }

    String learnedKey(String word) { return keys.get(word); }
    Integer learnedEnd(String word) { return ends.get(word); }

    String selection(String word) {
        if (protectedWord(word)) return null;
        String key = learnedKey(word);
        return key != null ? key : composition.frequencyKey(word, more);
    }

    String[] folded() {
        if (front.isEmpty()) return base;
        List<String> result = new ArrayList<>(front);
        for (String word : base) if (!front.contains(word)) result.add(word);
        return result.toArray(new String[0]);
    }

    ExpandedCandidates expanded() {
        if (front.isEmpty()) return more;
        Map<String, List<String>> groups = more == null ? composition.groups(base) : more.groups;
        ExpandedCandidates result = ExpandedCandidates.display(more);
        result.learnedEnds = ends;
        result.groups.put("学习", new ArrayList<>(front));
        groups.forEach((key, group) -> {
            List<String> visible = new ArrayList<>(group);
            visible.removeAll(front);
            if (!visible.isEmpty()) result.groups.put(key, visible);
        });
        return result;
    }
}
