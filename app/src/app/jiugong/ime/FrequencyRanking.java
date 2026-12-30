package app.jiugong.ime;

import java.util.*;

/** Allocate promotions once for a lookup. Both presentations use the same word budget. */
final class FrequencyRanking {
    private static final int WINDOW = 50;
    private final Composition composition;
    private final ExpandedCandidates more;
    private final List<String> pins;
    private final String[] base;
    private final Map<String, String> wholeKeys = new LinkedHashMap<>();
    private final Map<String, Integer> order = new HashMap<>();
    private final List<String> front = new ArrayList<>();

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base, Set<String> hidden, int limit) {
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        this.base = base;
        if (limit == 0 || base.length == 0 || data.size() == 0 || composition.inFallback()) return;

        List<String> natural = Arrays.asList(base);
        List<WordFrequency.Entry> whole = new ArrayList<>();
        for (WordFrequency.Entry e : data.wholeWords(composition)) {
            if (hidden.contains(e.word) || !composition.matchesFull(e.reading)) continue;
            if (pins.contains(e.word) && !natural.contains(e.word)) {
                // A manually pinned, learned-only word retains its pin without using a slot.
                wholeKeys.putIfAbsent(e.word, e.key);
            } else if (!protectedWord(e.word)) whole.add(e);
        }
        // Stable for ties: existing order, then deterministic key order for missing words.
        whole.sort(Comparator.comparingInt((WordFrequency.Entry e) -> e.count).reversed()
                .thenComparingInt(e -> natural.contains(e.word) ? natural.indexOf(e.word) : base.length));
        int remaining = limit;
        for (WordFrequency.Entry entry : whole) {
            if (remaining == 0) break;
            if (wholeKeys.putIfAbsent(entry.word, entry.key) == null) remaining--;
        }
        // One natural order and one allowance for the entire result. An expanded-only
        // word can move within the panel, but never joins the folded list as a single.
        List<String> window = new ArrayList<>(natural.subList(0, Math.min(WINDOW, base.length)));
        if (more != null && window.size() < WINDOW) {
            outer: for (List<String> group : CandidatePins.groups(more.groups, pins)) {
                for (String word : group) {
                    if (!window.contains(word)) window.add(word);
                    if (window.size() == WINDOW) break outer;
                }
            }
        }
        Map<String, Integer> counts = new LinkedHashMap<>();
        Set<String> eligible = new HashSet<>();
        if (remaining > 0) {
            for (String word : window) {
                if (wholeKeys.containsKey(word) || protectedWord(word)) continue;
                String key = composition.frequencyKey(word, more);
                if (key == null) continue;
                eligible.add(word);
                int count = data.count(key);
                if (count >= 3) counts.put(word, count);
            }
        }
        List<String> candidates = new ArrayList<>(counts.keySet());
        candidates.sort(Comparator.comparingInt(counts::get).reversed());
        for (int i = remaining; i < candidates.size(); i++) counts.remove(candidates.get(i));

        if (!wholeKeys.isEmpty()) {
            for (String pin : pins)
                if (natural.contains(pin) || wholeKeys.containsKey(pin)) front.add(pin);
            for (String word : base) {
                if (!protectedWord(word)) break;
                if (!front.contains(word)) front.add(word);
            }
            // Allocate to whole words first, then order the awarded words by count.
            List<String> promoted = new ArrayList<>();
            for (String word : wholeKeys.keySet()) {
                if (front.contains(word)) continue;
                promoted.add(word);
                counts.put(word, data.count(wholeKey(word)));
            }
            if (!promoted.isEmpty()) {
                for (String word : candidates)
                    if (counts.containsKey(word) && natural.contains(word)) promoted.add(word);
                promoted.sort(Comparator.comparingInt((String word) -> counts.get(word)).reversed()
                        .thenComparingInt(word -> natural.contains(word) ? natural.indexOf(word) : base.length));
                front.addAll(promoted);
                for (String word : promoted) counts.remove(word);
            }
        }
        if (!counts.isEmpty()) rank(window, eligible, counts);
    }

    private boolean protectedWord(String word) {
        return (base.length > 0 && word.equals(base[0])) || pins.contains(word)
                || (more != null && (more.customExact.contains(word) || more.customInitials.contains(word)
                || Arrays.asList(more.corrections).contains(word)));
    }

    String wholeKey(String word) { return wholeKeys.get(word); }

    String selection(String word) {
        if (protectedWord(word)) return null;
        String key = wholeKey(word);
        return key != null ? key : composition.frequencyKey(word, more);
    }

    // For individual words retain the existing 2/4/6/8-slot gain and barriers.
    // Record the permutation once. Project it inside each original syllable group.
    private void rank(List<String> window, Set<String> eligible, Map<String, Integer> counts) {
        List<String> result = new ArrayList<>(window);
        int[] slots = new int[window.size()];
        int size = 0;
        for (int i = 1; i < window.size(); i++) {
            String word = window.get(i);
            if (protectedWord(word)) {
                size = 0;
                continue;
            }
            if (!eligible.contains(word) || front.contains(word)) continue;
            int count = counts.getOrDefault(word, 0);
            int gain = count < 3 ? 0 : (Math.min(6, count) - 2) * 2;
            int at = size;
            slots[size++] = i;
            while (at > 0 && slots[at - 1] >= i - gain) {
                String previous = result.get(slots[at - 1]);
                if (counts.getOrDefault(previous, 0) >= count) break;
                result.set(slots[at], previous);
                at--;
            }
            result.set(slots[at], word);
        }
        // With several winners the old gain alone can put a less frequent word
        // before a stronger one. Sort only the awarded slots, keeping barriers fixed.
        if (counts.size() > 1) {
            List<String> winners = new ArrayList<>();
            int start = 1;
            for (int i = start; i <= result.size(); i++) {
                if (i < result.size() && !protectedWord(result.get(i))) {
                    if (counts.containsKey(result.get(i))) winners.add(result.get(i));
                    continue;
                }
                winners.sort(Comparator.comparingInt(counts::get).reversed());
                int next = 0;
                for (int k = start; k < i; k++)
                    if (counts.containsKey(result.get(k))) result.set(k, winners.get(next++));
                winners.clear();
                start = i + 1;
            }
        }
        for (int i = 0; i < result.size(); i++)
            if (!result.get(i).equals(window.get(i))) order.put(result.get(i), i);
    }

    private List<String> project(List<String> group) {
        List<String> result = new ArrayList<>();
        List<String> moved = new ArrayList<>();
        for (String word : group) {
            if (front.contains(word)) continue;
            result.add(word);
            if (order.containsKey(word)) moved.add(word);
        }
        moved.sort(Comparator.comparingInt(order::get));
        int next = 0;
        for (int i = 0; i < result.size(); i++)
            if (order.containsKey(result.get(i))) result.set(i, moved.get(next++));
        return result;
    }

    String[] folded() {
        if (front.isEmpty() && order.isEmpty()) return base;
        List<String> result = new ArrayList<>(front);
        result.addAll(project(Arrays.asList(base)));
        return result.toArray(new String[0]);
    }

    ExpandedCandidates expanded() {
        if (front.isEmpty() && order.isEmpty()) return more;
        Map<String, List<String>> groups = more == null ? composition.groups(base) : more.groups;
        ExpandedCandidates result = ExpandedCandidates.display(more);
        result.whole = wholeKeys.keySet();
        result.learnedOrder = order;
        if (!front.isEmpty()) result.groups.put("学习", front);
        groups.forEach((key, group) -> {
            List<String> visible = project(group);
            if (!visible.isEmpty()) result.groups.put(key, visible);
        });
        return result;
    }
}
