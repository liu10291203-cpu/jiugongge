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
    private boolean learnedLead;

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit) {
        this(data, composition, more, pins, base, hidden, limit, InputSettings.THRESHOLD.fallback);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold) {
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        this.base = base;
        if (limit == 0 || base.length == 0 || data.size() == 0) return;

        List<WordFrequency.Entry> matches = data.matches(composition, threshold);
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
        boolean hasEnglish = false;
        for (WordFrequency.Entry e : matches) {
            if (hidden.contains(e.word) || keys.containsKey(e.word)) continue;
            // An initials-only Chinese lookup can still be an exact English code.
            if (composition.inFallback() && !e.english()) continue;
            int end = composition.learnedEnd(e.digits.length());
            if (end <= 0 || (e.word.length() > 1 && end != composition.rawLength())) continue;
            if (e.word.equals(base[0])) learnedLead = true;
            // A learned-only pin remains available even if all slots are taken.
            boolean pinned = !e.english() && pins.contains(e.word) && !folded.contains(e.word);
            if (!pinned && (limit == 0 || protectedWord(e.word))) continue;
            keys.put(e.word, e.key);
            hasEnglish |= e.english();
            ends.put(e.word, end);
            if (!pinned) limit--;
        }
        if (keys.isEmpty()) return;
        for (String pin : pins)
            if (folded.contains(pin) || keys.containsKey(pin)) front.add(pin);
        // With no regular hits (e.g. 86536), the whole bar can be the correction
        // list. Keep its lead and any pins, but don't put the entire tail before English.
        boolean correctionList = hasEnglish && more != null && more.correctionsFolded && more.corrections.length > 1;
        for (String word : base) if (protectedWord(word, correctionList)) front.add(word);
        front.addAll(keys.keySet());
    }

    private boolean protectedWord(String word) {
        return protectedWord(word, false);
    }

    private boolean fixedWord(String word) {
        return (base.length > 0 && word.equals(base[0])) || pins.contains(word)
                || (more != null && (more.customExact.contains(word) || more.customInitials.contains(word)));
    }

    private boolean protectedWord(String word, boolean leadCorrectionOnly) {
        return fixedWord(word) || (more != null && (leadCorrectionOnly ? word.equals(more.corrections[0])
                : Arrays.asList(more.corrections).contains(word)));
    }

    String learnedKey(String word) { return keys.get(word); }
    int priorityCount() { return learnedLead && front.isEmpty() ? 1 : front.size(); }
    Integer learnedEnd(String word) { return ends.get(word); }
    boolean learnedEnglish(String word) { return WordFrequency.isEnglish(keys.get(word)); }

    String selection(String word) {
        if (fixedWord(word) || learnedEnglish(word)) return null;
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
