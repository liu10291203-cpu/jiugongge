package app.jiugong.ime;

import java.util.*;

/** Rank a projection of the existing visible order, never the underlying engine array. */
final class FrequencyRanking {
    static final int LIMIT = 50;
    private final WordFrequency data;
    private final Composition composition;
    private final ExpandedCandidates more;
    private final List<String> pins;
    private final String[] base;

    FrequencyRanking(WordFrequency data, Composition composition, ExpandedCandidates more,
                     List<String> pins, String[] base) {
        this.data = data;
        this.composition = composition;
        this.more = more;
        this.pins = pins;
        this.base = base;
    }

    private boolean protectedWord(String word) {
        return (base.length > 0 && word.equals(base[0])) || pins.contains(word)
                || (more != null && (more.customExact.contains(word) || more.customInitials.contains(word)
                || Arrays.asList(more.corrections).contains(word)));
    }

    String selection(String word) {
        return protectedWord(word) ? null : composition.frequencyKey(word, more);
    }

    private List<String> rank(List<String> group, int start) {
        int n = Math.min(group.size(), LIMIT - start);
        int floor = start == 0 ? 1 : 0;
        List<String> result = null;
        // Visit each original slot once. An insertion moves only earlier entries backwards.
        // Ineligible slots stay fixed. Pins, corrections, custom words and first choice are barriers.
        int[] eligible = new int[n];
        int size = 0;
        for (int i = floor; i < n; i++) {
            String word = group.get(i);
            if (protectedWord(word)) {
                size = 0;
                continue;
            }
            String key = composition.frequencyKey(word, more);
            if (key == null) continue;
            int count = data.count(key);
            int gain = count < 3 ? 0 : (Math.min(6, count) - 2) * 2;
            int at = size;
            eligible[size++] = i;
            while (at > 0 && eligible[at - 1] >= i - gain) {
                if (result == null) result = new ArrayList<>(group);
                result.set(eligible[at], result.get(eligible[at - 1]));
                at--;
            }
            if (result != null) result.set(eligible[at], word);
        }
        return result == null ? group : result;
    }

    String[] folded() {
        List<String> original = Arrays.asList(base);
        List<String> ranked = rank(original, 0);
        return ranked == original ? base : ranked.toArray(new String[0]);
    }

    ExpandedCandidates expanded() {
        Map<String, List<String>> groups = more == null ? composition.groups(base) : more.groups;
        Map<String, String> replacements = new HashMap<>();
        int offset = 0;
        for (List<String> group : CandidatePins.groups(groups, pins)) {
            if (offset >= LIMIT) break;
            List<String> ranked = rank(group, offset);
            if (ranked != group) {
                for (int i = 0; i < group.size() && i + offset < LIMIT; i++)
                    if (!group.get(i).equals(ranked.get(i))) replacements.put(group.get(i), ranked.get(i));
            }
            offset += group.size();
        }
        if (more != null && replacements.isEmpty()) return more;
        return ExpandedCandidates.display(more, groups, replacements);
    }
}
