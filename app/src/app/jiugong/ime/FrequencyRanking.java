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
        this(data, composition, more, pins, base, hidden, limit, threshold, null);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold, String previous) {
        this(data, composition, more, pins, base, hidden, limit, threshold, previous, true);
    }

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit, int threshold, String previous,
                     boolean english) {
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        if (!hidden.isEmpty()) base = Arrays.stream(base).filter(word -> !hidden.contains(word)).toArray(String[]::new);
        this.base = base;
        data.maintain(threshold);
        if (data.size() == 0) return;
        String digits = composition.digits();
        List<WordFrequency.Entry> matches = limit == 0 ? new ArrayList<>() : data.matches(composition, threshold);
        Map<String, Double> pairs = limit == 0 || composition.inFallback()
                ? Collections.emptyMap() : data.associations(previous);
        List<String> nativeOrder = new ArrayList<>();
        Map<String, Integer> demoted = new LinkedHashMap<>();
        Map<String, Integer> natural = new HashMap<>();
        Map<String, Integer> penalties = data.penalties(digits);
        if (matches.isEmpty() && pairs.isEmpty() && penalties.isEmpty()) return;
        for (String word : base) {
            if (hidden.contains(word) || natural.putIfAbsent(word, natural.size()) != null) continue;
            int tier = pins.contains(word) ? 0 : penalties.getOrDefault(word, 0);
            if (tier > 0) demoted.put(word, tier);
            else nativeOrder.add(word);
        }
        if (matches.isEmpty() && pairs.isEmpty() && demoted.isEmpty()) return;
        if (more != null) {
            for (List<String> group : more.groups.values())
                for (String word : group) natural.putIfAbsent(word, natural.size());
            for (ExpandedCandidates.Hit hit : more.hits()) natural.putIfAbsent(hit.word, natural.size());
        }
        int today = data.day();
        matches.sort(Comparator.comparingDouble((WordFrequency.Entry entry) -> Math.log1p(entry.effective(today))).reversed()
                .thenComparing(Comparator.comparingInt((WordFrequency.Entry entry) -> entry.count).reversed())
                .thenComparingInt(entry -> entry.word.length() == 1 ? 1 : 0)
                .thenComparingInt(entry -> natural.getOrDefault(entry.word, natural.size())));
        Map<String, WordFrequency.Entry> valid = new LinkedHashMap<>();
        for (WordFrequency.Entry entry : matches) {
            if (!english && entry.english()) continue;
            if (hidden.contains(entry.word) || composition.inFallback() && !entry.english() && !entry.exact()) continue;
            int end = composition.learnedEnd(entry.digits.length());
            if (end <= 0 || entry.word.length() > 1 && end != composition.rawLength()) continue;
            if (entry.exact()) {
                if (composition.lockedCount() != 0 || end != composition.rawLength()) continue;
            } else if (entry.word.length() > 1 && !entry.english() && !composition.matchesLockedPrefix(entry.reading)) continue;
            // An exact TERM and an active AUTO may represent the same selection.
            // Keep the automatic word's original promotion and active-hit rules.
            WordFrequency.Entry existing = valid.get(entry.word);
            if (existing == null || existing.exact() && entry.kind == WordFrequency.Kind.AUTO)
                valid.put(entry.word, entry);
        }
        learnedLead = base.length > 0 && valid.containsKey(base[0]);
        LinkedHashSet<String> locked = new LinkedHashSet<>();
        for (String pin : pins) {
            if (nativeOrder.contains(pin)) locked.add(pin);
            else if (valid.containsKey(pin) && !valid.get(pin).english()) {
                locked.add(pin);
                recall(valid.get(pin));
            }
        }
        String lead = nativeOrder.isEmpty() ? null : nativeOrder.get(0);
        int pinCount = locked.size();
        boolean autoLead = false;
        if (locked.isEmpty() && limit > 0) {
            for (WordFrequency.Entry entry : valid.values()) {
                if (entry.kind != WordFrequency.Kind.AUTO || entry.hits < 5 || penalties.containsKey(entry.word)) continue;
                if (hasNativePhrase()) break;
                locked.add(entry.word);
                recall(entry);
                autoLead = true;
                limit--;
                break;
            }
        }
        if (locked.isEmpty() && lead == null && demoted.isEmpty()) {
            valid.values().removeIf(entry -> entry.english() || entry.digits.length() != digits.length());
            if (valid.isEmpty()) return;
        }
        // A native prefix with the same text must consume the full learned code on recall.
        for (WordFrequency.Entry entry : valid.values()) {
            if (entry.exact() && nativeOrder.contains(entry.word)) recall(entry);
        }
        if (locked.isEmpty() && lead != null) locked.add(lead);
        boolean correctionList = more != null && more.correctionsFolded && more.corrections.length > 1
                && valid.values().stream().anyMatch(WordFrequency.Entry::english);
        for (String word : nativeOrder) if (protectedWord(word, correctionList)) locked.add(word);
        int auto = autoLead ? 1 : 0;
        List<String> pool = new ArrayList<>();
        List<String> contextual = new ArrayList<>();
        for (String word : nativeOrder) {
            if (pairs.containsKey(word) && !locked.contains(word) && composition.fullWord(word)) contextual.add(word);
        }
        contextual.sort(Comparator.comparingDouble((String word) -> pairs.get(word)).reversed());
        for (String word : contextual) {
            if (pool.size() >= Math.min(2, limit) || locked.size() + pool.size() >= 5) break;
            pool.add(word);
        }
        for (WordFrequency.Kind kind : new WordFrequency.Kind[]{WordFrequency.Kind.AUTO, WordFrequency.Kind.TERM}) {
            for (WordFrequency.Entry entry : valid.values()) {
                if (pool.size() >= limit || kind == WordFrequency.Kind.AUTO && auto >= 2) break;
                if (entry.kind != kind || locked.contains(entry.word) || pool.contains(entry.word)) continue;
                if (penalties.containsKey(entry.word)) {
                    if (!natural.containsKey(entry.word)) {
                        demoted.put(entry.word, penalties.get(entry.word));
                        recall(entry);
                    }
                    continue;
                }
                pool.add(entry.word);
                recall(entry);
                if (kind == WordFrequency.Kind.AUTO) auto++;
            }
        }
        if (pool.isEmpty() && keys.isEmpty() && demoted.isEmpty()) return;
        List<String> order = new ArrayList<>(locked);
        int early = Math.min(pool.size(), Math.min(autoLead ? 2 : 3, Math.max(0, 5 - order.size())));
        order.addAll(pool.subList(0, early));
        List<String> late = new ArrayList<>(pool.subList(early, pool.size()));
        if (order.size() < 5 && base.length > 1 && late.remove(base[1])) order.add(base[1]);
        if (order.size() == 4 && base.length > 1 && order.get(1).equals(base[1])
                && pool.contains(base[1]) && !late.isEmpty()) order.add(late.remove(0));
        List<String> rest = new ArrayList<>(nativeOrder);
        rest.removeAll(order);
        rest.removeAll(late);
        int fill = late.isEmpty() ? 0 : Math.min(rest.size(), Math.max(0, 5 - order.size()));
        order.addAll(rest.subList(0, fill));
        if (order.size() >= 5) order.addAll(late);
        else for (String word : late) {
            if (nativeOrder.contains(word)) order.add(word);
            keys.remove(word);
            ends.remove(word);
        }
        int prefix = order.size();
        order.addAll(rest.subList(fill, rest.size()));
        for (Map.Entry<String, Integer> entry : demoted.entrySet()) {
            int floor = 2 * entry.getValue() - 1;
            int index = Math.min(order.size(), Math.max(Math.max(floor, pinCount), natural.getOrDefault(entry.getKey(), 0)));
            order.add(index, entry.getKey());
            prefix = Math.max(prefix + (index <= prefix ? 1 : 0), index + 1);
        }
        front.addAll(order.subList(0, Math.min(prefix, order.size())));
    }

    private boolean hasNativePhrase() {
        for (String word : base) if (word.length() > 1 && composition.fullWord(word)) return true;
        return false;
    }

    private void recall(WordFrequency.Entry entry) {
        keys.put(entry.word, entry.key);
        ends.put(entry.word, composition.learnedEnd(entry.digits.length()));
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
