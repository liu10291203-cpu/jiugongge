package app.jiugong.ime;

import java.util.*;

/** A display-only projection. The folded array and the worker's groups are never sorted in place. */
final class CandidatePanel {
    enum Layer { PRIORITY, LONG, SHORT, SINGLE, MORE }
    private static final int LONG = 4, SHORT = 25, SINGLE = 50;

    static final class Item {
        final String word;
        final int end;
        final Layer layer;

        Item(String word, int end, Layer layer) {
            this.word = word;
            this.end = end;
            this.layer = layer;
        }

        String action() { return "展开词/" + end + "/" + word; }
    }

    private final Composition c;
    private final ExpandedCandidates more;
    private final String main;
    private final boolean oneSyllable;
    private final Set<String> corrections;
    private final Map<String, Set<Integer>> seen = new HashMap<>();
    private final Map<String, Integer> foldedEnds = new HashMap<>();
    private final List<Item> result = new ArrayList<>();
    private final List<ExpandedCandidates.Hit> complete = new ArrayList<>(), partial = new ArrayList<>(),
            alternate = new ArrayList<>(), weak = new ArrayList<>(), rare = new ArrayList<>(),
            initials = new ArrayList<>();
    private final Map<String, List<ExpandedCandidates.Hit>> shorts = new LinkedHashMap<>(),
            singles = new LinkedHashMap<>();

    static List<Item> project(Composition c, String[] folded, ExpandedCandidates more, List<String> pins) {
        Map<String, List<String>> primary = c.groups(folded);
        CandidatePanel panel = new CandidatePanel(c, primary, more);
        panel.collect(folded, pins, primary);
        return panel.arrange();
    }

    private CandidatePanel(Composition c, Map<String, List<String>> primary, ExpandedCandidates source) {
        this.c = c;
        more = source == null ? ExpandedCandidates.display(null) : source;
        corrections = new HashSet<>(Arrays.asList(more.corrections));
        main = !more.main.isEmpty() ? more.main : primary.isEmpty() ? "" : primary.keySet().iterator().next();
        String digits = c.digitsFor(main);
        oneSyllable = digits != null && digits.startsWith(c.digits()) && !c.input().contains("'");
    }

    private boolean take(String word, int end) {
        return seen.computeIfAbsent(word, k -> new HashSet<>()).add(end);
    }

    private int end(String word) {
        Integer learned = more.learnedEnds.get(word);
        return learned != null ? learned : c.consumptionEnd(word, more);
    }

    private void priority(String word) {
        int end = end(word);
        if (take(word, end)) result.add(new Item(word, end, Layer.PRIORITY));
    }

    private void collect(String[] folded, List<String> pins, Map<String, List<String>> primary) {
        List<String> bar = Arrays.asList(folded);
        // A pinned custom abbreviation exists only in the panel, even in English mixed mode.
        for (String pin : pins) {
            if (bar.contains(pin) || more.extraEnds.containsKey(pin)) priority(pin);
        }
        if (!more.personalPaths.isEmpty()) {
            for (String word : folded) priority(word);
            for (String word : more.personalPaths.keySet()) priority(word);
        }
        if (!more.beamPanel.isEmpty()) {
            priority(folded[0]);
            priority(folded[1]);
            priority(folded[2]); // A promoted beam sentence can displace the old second choice.
            for (String word : more.beamPanel) priority(word);
        }
        // Keep the shared frequency order before adding the expansion-only groups.
        for (String word : folded) {
            if (WordFrequency.isEnglish(word) && !more.customExact.contains(word)
                    && !more.learnedEnds.containsKey(word)) {
                for (String candidate : folded) priority(candidate);
                break;
            }
        }
        if (folded.length > 0) priority(folded[0]);
        // Keep the entire learned prefix together before unlearned personal words.
        for (String word : more.groups.getOrDefault("学习", Collections.emptyList())) {
            priority(word);
        }
        // Keep the former panel leader ahead of the other unlearned layers.
        if (more.originalLead != null) priority(more.originalLead);
        for (String word : more.customExact) priority(word);
        // A learned end describes consumption.
        // Deduplicate by (word, end) against the priorities actually emitted.
        for (Map.Entry<String, List<String>> group : primary.entrySet()) {
            for (String word : group.getValue()) {
                if (corrections.contains(word) || more.customExact.contains(word)
                        || more.customInitials.contains(word)) continue;
                int end = end(word);
                if (!take(word, end)) continue;
                foldedEnds.put(word, end);
                ExpandedCandidates.Hit hit = new ExpandedCandidates.Hit(word, group.getKey(), end,
                        bar.indexOf(word), c.commonHan(word));
                if (c.isInitialWord(word) || c.inFallback()) initials.add(hit);
                else classify(hit, true);
            }
        }
        for (ExpandedCandidates.Hit hit : more.hits()) {
            if (take(hit.word, hit.end)) classify(hit, false);
        }
    }

    private void classify(ExpandedCandidates.Hit hit, boolean primary) {
        if (!hit.common) {
            rare.add(hit);
            return;
        }
        int count = CandidateBox.hanCount(hit.word);
        if (count >= 4) {
            boolean full = hit.end == c.rawLength();
            if (!main.isEmpty() && main.equals(hit.first)) (full ? complete : partial).add(hit);
            // An alternate must also have independent support near the top of the
            // original lookup. A forced first-syllable lookup alone is insufficient.
            else if (primary && full && hit.rank < 5) alternate.add(hit);
            else weak.add(hit);
        } else {
            Map<String, List<ExpandedCandidates.Hit>> groups =
                    CandidateBox.single(hit.word) ? singles : shorts;
            groups.computeIfAbsent(hit.first, k -> new ArrayList<>()).add(hit);
        }
    }

    private List<ExpandedCandidates.Hit> rounds(Map<String, List<ExpandedCandidates.Hit>> groups) {
        List<ExpandedCandidates.Hit> ordered = new ArrayList<>();
        List<Iterator<ExpandedCandidates.Hit>> others = new ArrayList<>();
        Iterator<ExpandedCandidates.Hit> preferred = Collections.emptyIterator();
        for (Map.Entry<String, List<ExpandedCandidates.Hit>> entry : groups.entrySet()) {
            Iterator<ExpandedCandidates.Hit> it = entry.getValue().iterator();
            if (entry.getKey().equals(main)) preferred = it;
            else others.add(it);
        }
        // A main-syllable head start, then coverage across the other valid splits.
        while (preferred.hasNext() || !others.isEmpty()) {
            for (int i = 0; i < 3 && preferred.hasNext(); i++) ordered.add(preferred.next());
            for (Iterator<Iterator<ExpandedCandidates.Hit>> it = others.iterator(); it.hasNext();) {
                Iterator<ExpandedCandidates.Hit> batch = it.next();
                ordered.add(batch.next());
                if (!batch.hasNext()) it.remove();
            }
        }
        return ordered;
    }

    private void emit(List<ExpandedCandidates.Hit> list, int from, int to, Layer layer) {
        for (int i = from; i < Math.min(list.size(), to); i++) {
            ExpandedCandidates.Hit hit = list.get(i);
            result.add(new Item(hit.word, hit.end, layer));
        }
    }

    private List<Item> arrange() {
        List<ExpandedCandidates.Hit> words = rounds(shorts), chars = rounds(singles);
        if (oneSyllable) {
            // A forced pronunciation should not give three low-frequency characters
            // precedence over an exact, more frequent alternative. Keep round-robin
            // order for ties and for completions or shorter consumption spans.
            if (c.lockedCount() == 0) {
                String code = c.digits();
                chars.sort(Comparator.comparingInt((ExpandedCandidates.Hit hit) ->
                        hit.end == c.rawLength() && code.equals(c.digitsFor(hit.first))
                                ? c.readingWeight(hit.word, hit.first) : -1).reversed());
            }
            emit(chars, 0, SINGLE, Layer.SINGLE);
        }
        emit(complete, 0, LONG, Layer.LONG);
        emit(partial, 0, LONG - complete.size(), Layer.LONG);
        int alternateCount = Math.min(1, alternate.size());
        emit(alternate, 0, alternateCount, Layer.LONG);
        emit(words, 0, SHORT, Layer.SHORT);
        if (!oneSyllable) emit(chars, 0, SINGLE, Layer.SINGLE);

        int front = result.size();
        // Protect the existing abbreviation/correction tail from a busy single-key lookup.
        List<Item> tail = new ArrayList<>();
        for (String word : more.customInitials)
            if (take(word, c.rawLength())) tail.add(new Item(word, c.rawLength(), Layer.MORE));
        for (String word : more.corrections)
            if (take(word, c.rawLength())) tail.add(new Item(word, c.rawLength(), Layer.MORE));
        emit(initials, 0, initials.size(), Layer.MORE);
        emit(complete, LONG, complete.size(), Layer.MORE);
        emit(partial, Math.max(0, LONG - complete.size()), partial.size(), Layer.MORE);
        emit(alternate, alternateCount, alternate.size(), Layer.MORE);
        // Keep one early answer per alternate split reachable under the final cap.
        // Partial or deep alternatives come after the remaining ordinary candidates.
        weak.sort(Comparator.comparingInt(h -> h.rank));
        Set<String> covered = new HashSet<>();
        List<ExpandedCandidates.Hit> late = new ArrayList<>();
        for (ExpandedCandidates.Hit hit : weak) {
            if (hit.end == c.rawLength() && hit.rank < 5 && covered.add(hit.first))
                result.add(new Item(hit.word, hit.end, Layer.MORE));
            else late.add(hit);
        }
        emit(words, SHORT, words.size(), Layer.MORE);
        emit(chars, SINGLE, chars.size(), Layer.MORE);
        emit(late, 0, late.size(), Layer.MORE);
        // A rare hit with another weak signal is last even among rare results.
        rare.sort(Comparator.comparingInt(h -> (main.equals(h.first) ? 0 : 1) + (h.rank >= 10 ? 1 : 0)));
        int limit = ExpandedCandidates.LIMIT;
        int keep = Math.min(limit, Math.min(result.size(), Math.max(front, limit - tail.size())));
        // Trim supplemental rows from the back first. A polyphone's other span
        // cannot stand in for the action the user saw in the folded bar.
        for (int i = result.size() - 1; i >= front && result.size() > keep; i--) {
            Item item = result.get(i);
            if (foldedEnds.getOrDefault(item.word, -1) != item.end) result.remove(i);
        }
        result.subList(keep, result.size()).clear();
        result.addAll(tail.subList(0, Math.min(tail.size(), limit - keep)));
        int rareBudget = ExpandedCandidates.FALLBACK_LIMIT;
        for (Item item : result)
            if (item.layer == Layer.PRIORITY && !c.commonHan(item.word)) rareBudget--;
        emit(rare, 0, Math.min(limit - result.size(), rareBudget), Layer.MORE);
        return result;
    }
}
