package app.jiugong.ime;

import java.util.*;

/** Rank the eligible selections once for both presentations of a lookup. */
final class FrequencyRanking {
    private final Composition composition;
    private ExpandedCandidates more;
    void displaySource(ExpandedCandidates source) { more = source; }
    private final List<String> pins;
    private final String[] base;
    private final Map<String, String> keys = new LinkedHashMap<>();
    private final Map<String, Integer> ends = new HashMap<>();
    private final Set<String> front = new LinkedHashSet<>();
    private int hardProtectionCount;

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit) {
        this(data, composition, more, pins, base, hidden, limit, InputSettings.THRESHOLD.fallback);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold) {
        this(data, composition, more, pins, base, hidden, limit, threshold, null);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold, String previous) {
        this(data, composition, more, pins, base, hidden, limit, threshold, previous, true);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold, String previous,
                     boolean english) {
        this(data, composition, more, pins, base, hidden, limit, threshold, previous, english, false);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold,
                     String previous, boolean english, boolean legacy) {
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        if (!hidden.isEmpty()) base = Arrays.stream(base).filter(word -> !hidden.contains(word)).toArray(String[]::new);
        this.base = base;
        data.maintain(threshold);
        // Zero is count-only, including for previously recorded mistakes.
        if (limit == 0) return;
        String digits = composition.digits();
        List<WordFrequency.Entry> matches = data.matches(composition, threshold);
        List<WordFrequency.Entry> pairs = composition.inFallback()
                ? Collections.emptyList() : data.matchingPairs(previous, threshold);
        Map<String, Integer> penalties = data.penalties(digits);
        if (!legacy) {
            Map<String,Double> scores = data.feedbackScores(digits);
            for (Map.Entry<String,Double> item : scores.entrySet()) {
                // Keep the whole-sentence cohort eligible for neural comparison.
                // A deleted sentence must never promote an English fragment over it.
                if (composition.beamEligible() && composition.assembled(item.getKey(), more)) continue;
                if (item.getValue() <= -.25 && !pins.contains(item.getKey())
                        && (more == null || !more.customExact.contains(item.getKey())
                        && !more.customInitials.contains(item.getKey())))
                    penalties.putIfAbsent(item.getKey(), 1);
            }
        }
        if (matches.isEmpty() && pairs.isEmpty() && penalties.isEmpty()) return;

        Map<String, Integer> natural = new HashMap<>();
        Map<String, Integer> demoted = new LinkedHashMap<>();
        List<String> nativeOrder = new ArrayList<>();
        for (String word : base) {
            if (natural.putIfAbsent(word, natural.size()) != null) continue;
            int tier = pins.contains(word) ? 0 : penalties.getOrDefault(word, 0);
            if (tier > 0) demoted.put(word, tier);
            else nativeOrder.add(word);
        }
        int today = data.day();
        Comparator<WordFrequency.Entry> bestFirst = Comparator.comparingDouble((WordFrequency.Entry e) -> legacy ? e.count : e.active(today))
                .thenComparingInt(e -> !legacy && e.active(today) == 0 ? e.count : 0)
                .thenComparingDouble(e -> e.effective(today))
                .thenComparingInt(e -> e.day)
                .thenComparingLong(e -> e.lastUse).reversed()
                .thenComparingInt(e -> natural.getOrDefault(e.word, natural.size()));
        // A selection gets its strongest individual record, never the sum of a
        // sentence, its automatic spelling and a contextual pair. Retain the
        // spelling for committing even when another row supplies the score.
        Map<String, WordFrequency.Entry> scores = new LinkedHashMap<>();
        Map<String, WordFrequency.Entry> selections = new HashMap<>();
        for (WordFrequency.Entry entry : matches) {
            if (legacy && entry.immuneUntil <= today && entry.effective(today) < .10) continue;
            String word = entry.word;
            if (!english && (entry.english() || entry.exact() && WordFrequency.englishSentence(word))) continue;
            if (hidden.contains(word) || composition.inFallback() && !entry.english() && !entry.exact()) continue;
            int end = composition.learnedEnd(entry.digits.length(), entry.english());
            if (end <= 0 || word.length() > 1 && end != composition.rawLength()) continue;
            if (entry.exact()) {
                if (!composition.allowsLearnedSentence(word) || end != composition.rawLength()) continue;
            } else if (word.length() > 1 && !entry.english() && !composition.matchesLockedPrefix(entry.reading)) continue;

            // matches() lists full codes before prefixes. A shorter homograph
            // must neither truncate a full selection nor lend it its frequency.
            WordFrequency.Entry old = selections.get(word);
            if (old != null && old.digits.equals(digits) && !entry.digits.equals(digits)) continue;
            scores.merge(word, entry, java.util.function.BinaryOperator.minBy(bestFirst));
            if (old == null || old.exact() && entry.kind == WordFrequency.Kind.AUTO
                    || old.kind == entry.kind && bestFirst.compare(entry, old) < 0)
                selections.put(word, entry);
        }
        for (WordFrequency.Entry pair : pairs) {
            if (natural.containsKey(pair.word) && composition.fullWord(pair.word))
                scores.merge(pair.word, pair, java.util.function.BinaryOperator.minBy(bestFirst));
        }
        if (scores.isEmpty() && demoted.isEmpty()) return;
        for (String pin : pins) {
            if (natural.containsKey(pin) || selections.containsKey(pin)) front.add(pin);
        }
        List<WordFrequency.Entry> learned = new ArrayList<>(scores.values());
        learned.sort(bestFirst);
        boolean longInput = composition.beamEligible();
        List<String> soft = new ArrayList<>();
        for (WordFrequency.Entry entry : learned) {
            String word = entry.word;
            WordFrequency.Entry selection = selections.get(word);
            if (selection != null) recall(selection);
            if (!front.contains(word) && penalties.containsKey(word)) demoted.put(word, penalties.get(word));
            else if (longInput && (selection == null || !selection.digits.equals(digits))) soft.add(word);
            else front.add(word);
        }
        // Exact selections keep their relative order ahead of frequent single-character prefixes.
        // Preserve a dictionary lead unless the user explicitly demoted it.
        if (longInput && base.length > 0 && !demoted.containsKey(base[0]) && composition.fullWord(base[0]))
            front.add(base[0]);
        hardProtectionCount = front.size();
        front.addAll(soft);
        if (demoted.isEmpty()) return;

        // Keep the old tier floors (2nd, 4th, 6th) behind all pins and eligible
        // learning. Include the affected stretch in the shared panel order.
        List<String> order = new ArrayList<>(front);
        for (String word : nativeOrder) if (!front.contains(word)) order.add(word);
        int prefix = front.size();
        for (Map.Entry<String, Integer> entry : demoted.entrySet()) {
            int floor = Math.max(front.size(), 2 * entry.getValue() - 1);
            int index = Math.min(order.size(), Math.max(floor, natural.getOrDefault(entry.getKey(), 0)));
            order.add(index, entry.getKey());
            prefix = Math.max(prefix + (index <= prefix ? 1 : 0), index + 1);
        }
        front.addAll(order.subList(front.size(), prefix));
    }

    private void recall(WordFrequency.Entry entry) {
        keys.put(entry.word, entry.key);
        ends.put(entry.word, composition.learnedEnd(entry.digits.length(), entry.english()));
    }

    private boolean fixedWord(String word) {
        return (base.length > 0 && word.equals(base[0])) || pins.contains(word)
                || (more != null && (more.customExact.contains(word) || more.customInitials.contains(word)));
    }

    String learnedKey(String word) { return keys.get(word); }
    int hardCount() { return hardProtectionCount; }
    int priorityCount() { return front.size(); }
    boolean softFront() { return !front.isEmpty() && !protectsOrder(); }
    boolean protectsOrder() {
        // Short and edited input retain the legacy gate, including penalty floors.
        return hardProtectionCount > 0 || !front.isEmpty() && !composition.beamEligible();
    }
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
        if (base.length > 0) result.originalLead = base[0];
        result.groups.put("学习", new ArrayList<>(front));
        groups.forEach((key, group) -> {
            List<String> visible = new ArrayList<>(group);
            visible.removeAll(front);
            if (!visible.isEmpty()) result.groups.put(key, visible);
        });
        return result;
    }
}
