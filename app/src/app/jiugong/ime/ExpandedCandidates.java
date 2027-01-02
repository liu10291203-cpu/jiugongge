package app.jiugong.ime;

import java.util.*;
import java.util.function.Function;

/** Extra Rime results and optional folded correction. Built on the engine thread. */
final class ExpandedCandidates {
    static final String CUSTOM = "自定义", SHORT = "简拼";
    Set<String> customExact = Collections.emptySet(), customInitials = Collections.emptySet();
    static final int LIMIT = 200;
    static final int FALLBACK_LIMIT = 20;
    final Map<String, List<String>> groups = new LinkedHashMap<>();
    final Map<String, Integer> extraEnds = new HashMap<>();
    // The folded lookup needs its original bounded groups for pinning, correction
    // exclusions and learning. The panel must see every valid split before that cut.
    static final class Hit {
        final String word, first;
        final int end, rank;
        final boolean common;

        Hit(String word, String first, int end, int rank, boolean common) {
            this.word = word;
            this.first = first;
            this.end = end;
            this.rank = rank;
            this.common = common;
        }
    }

    private List<Hit> hits = Collections.emptyList();
    List<Hit> hits() { return hits; }
    String main = "";
    Map<String, Integer> learnedEnds = Collections.emptyMap();
    String originalLead;
    Map<String,String> personalPaths = Collections.emptyMap();
    Map<String,SplitBeam> flexible = Collections.emptyMap();
    Map<String,String> beamReadings = Collections.emptyMap();
    final List<String> beamOrder = new ArrayList<>();
    List<String> beamPanel = Collections.emptyList();

    String[] corrections = Associations.EMPTY;
    final Map<String, String> correctionReadings = new HashMap<>();
    final Map<String, String> correctionKeys = new HashMap<>();
    boolean correctionsFolded;
    boolean promote;
    Corrections.Edit[] edits;

    // The original exact array also backs space/undo and pin toggles. Never mutate it.
    String[] folded(String[] original) {
        if (!promote) return original;
        String[] result = new String[original.length + 1];
        result[0] = original[0];
        result[1] = corrections[0];
        System.arraycopy(original, 1, result, 2, original.length - 1);
        return result;
    }

    private ExpandedCandidates() {}

    // Display-only projection. Keep the worker result and consumption offsets untouched.
    static ExpandedCandidates display(ExpandedCandidates source) {
        ExpandedCandidates copy = new ExpandedCandidates();
        if (source != null) {
            copy.extraEnds.putAll(source.extraEnds);
            copy.flexible = source.flexible;
            copy.beamReadings = source.beamReadings;
            copy.personalPaths = source.personalPaths;
            copy.beamOrder.addAll(source.beamOrder);
            copy.beamPanel = source.beamPanel;
            copy.main = source.main;
            copy.hits = source.hits;
            copy.corrections = source.corrections;
            copy.correctionReadings.putAll(source.correctionReadings);
            copy.correctionKeys.putAll(source.correctionKeys);
            copy.edits = source.edits;
            copy.correctionsFolded = source.correctionsFolded;
            copy.promote = source.promote;
            copy.customExact = source.customExact;
            copy.customInitials = source.customInitials;
        }
        return copy;
    }

    // A pin chosen beyond the old 200-item window still needs its original span.
    // Do not add it to the worker's correction exclusions or change a folded reading.
    ExpandedCandidates withPins(String[] primary, List<String> pins) {
        if (pins.isEmpty()) return this;
        ExpandedCandidates result = this;
        for (String pin : pins) {
            if (extraEnds.containsKey(pin) || Arrays.asList(primary).contains(pin)) continue;
            for (Hit hit : hits) {
                if (!hit.word.equals(pin)) continue;
                if (result == this) {
                    result = display(this);
                    result.groups.putAll(groups);
                }
                result.extraEnds.put(pin, hit.end);
                break;
            }
        }
        return result;
    }

    // Project a worker result without modifying the original or feeding personal data to Rime.
    // Also used before the supplement arrives, so even an immediate tap consumes the full code.
    static ExpandedCandidates personalize(Composition c, String[] primary, ExpandedCandidates source,
                                           Set<String> full, Set<String> abbreviated, Set<String> hidden) {
        if (full.isEmpty() && abbreviated.isEmpty() && (source == null || hidden.isEmpty())) return source;
        ExpandedCandidates result = new ExpandedCandidates();
        if (source != null) {
            result.main = source.main;
            result.hits = source.hits;
            if (!hidden.isEmpty()) {
                result.hits = new ArrayList<>();
                for (Hit hit : source.hits) if (!hidden.contains(hit.word)) result.hits.add(hit);
            }
        }
        Set<String> seen = new HashSet<>(hidden);
        int end = c.input().length();
        result.customExact = full;
        if (!full.isEmpty()) {
            result.groups.put(CUSTOM, new ArrayList<>(full));
            seen.addAll(full);
            for (String word : full) result.extraEnds.put(word, end);
        }
        Map<String, List<String>> groups = source == null ? c.groups(primary) : source.groups;
        for (Map.Entry<String, List<String>> group : groups.entrySet()) {
            if (group.getKey().equals("容错")) continue;
            List<String> visible = new ArrayList<>();
            for (String word : group.getValue()) {
                if (!seen.add(word)) continue;
                visible.add(word);
                if (source != null && source.extraEnds.containsKey(word))
                    result.extraEnds.put(word, source.extraEnds.get(word));
            }
            if (!visible.isEmpty()) result.groups.put(group.getKey(), visible);
        }
        Set<String> shortOnly = new LinkedHashSet<>(abbreviated);
        shortOnly.removeAll(seen);
        if (!shortOnly.isEmpty()) {
            result.customInitials = shortOnly;
            result.groups.put(SHORT, new ArrayList<>(shortOnly));
            seen.addAll(shortOnly);
            for (String word : shortOnly) result.extraEnds.put(word, end);
        }
        if (source != null && source.corrections.length > 0) {
            List<String> tail = new ArrayList<>();
            List<Corrections.Edit> edits = new ArrayList<>();
            for (int i = 0; i < source.corrections.length; i++) {
                String word = source.corrections[i];
                if (!seen.add(word)) continue;
                tail.add(word);
                edits.add(source.edits[i]);
                String reading = source.correctionReadings.get(word);
                if (reading != null) result.correctionReadings.put(word, reading);
                String key = source.correctionKeys.get(word);
                if (key != null) result.correctionKeys.put(word, key);
                result.extraEnds.put(word, end);
            }
            if (!tail.isEmpty()) {
                result.groups.put("容错", tail);
                result.corrections = tail.toArray(new String[0]);
                result.edits = edits.toArray(new Corrections.Edit[0]);
                result.correctionsFolded = full.isEmpty() && source.correctionsFolded;
                result.promote = full.isEmpty() && source.promote && tail.get(0).equals(source.corrections[0]);
            }
        }
        return result;
    }

    /** Keep the exact merge (including its fallback budget) ahead of a separate tail group. */
    static ExpandedCandidates supplement(Composition c, String[] primary, Function<String, String[]> lookup) {
        ExpandedCandidates result = exactGroups(c, primary, lookup);
        if (result == null) return null;
        Corrections ranked = c.correct(result.exclusions(primary), lookup);
        if (ranked == null) return null;
        result.addCorrections(c, primary, ranked);
        return result;
    }

    static ExpandedCandidates exactGroups(Composition c, String[] primary, Function<String, String[]> lookup) {
        if (c.empty() || c.lockedCount() != 0) return null;
        if (!c.expansionOptions().isEmpty()) return query(c, primary, lookup);
        ExpandedCandidates result = new ExpandedCandidates();
        result.groups.putAll(c.groups(primary));
        return result;
    }

    Set<String> exclusions(String[] primary) {
        Set<String> exact = new HashSet<>(Arrays.asList(primary));
        exact.addAll(extraEnds.keySet());
        return exact;
    }

    void addCorrections(Composition c, String[] primary, Corrections ranked) {
        corrections = ranked.words;
        correctionReadings.putAll(ranked.readings);
        correctionKeys.putAll(ranked.keys);
        edits = ranked.edits;
        promote = primary.length > 0 && ranked.promote(c, primary[0]);
        if (corrections.length > 0) {
            correctionsFolded = primary.length == 0;
            groups.put("容错", Arrays.asList(corrections));
            int end = c.input().length();
            for (String word : corrections) extraEnds.put(word, end);
        }
    }

    // A null lookup means the request was superseded. Never publish a partial merge.
    static ExpandedCandidates query(Composition c, String[] primary, Function<String, String[]> lookup) {
        if (c.empty() || c.lockedCount() != 0) return null;
        List<String> options = c.expansionOptions();
        if (options.isEmpty()) return null;
        ExpandedCandidates result = new ExpandedCandidates();
        result.hits = new ArrayList<>();
        List<Iterator<Hit>> batches = new ArrayList<>();
        List<Iterator<Hit>> fallbacks = new ArrayList<>();
        for (String first : options) {
            String[] words = lookup.apply(c.inputWithFirst(first));
            if (words == null) return null;
            List<Hit> common = new ArrayList<>();
            List<Hit> fallback = new ArrayList<>();
            for (int rank = 0; rank < words.length; rank++) {
                String word = words[rank];
                int end = c.matchedEnd(word, first);
                if (end <= 0) continue;
                Hit hit = new Hit(word, first, end, rank, c.commonHan(word));
                result.hits.add(hit);
                (hit.common ? common : fallback).add(hit);
            }
            batches.add(common.iterator());
            fallbacks.add(fallback.iterator());
            result.groups.put(first, new ArrayList<>());
        }

        // Reserve the folded list (up to 40 Rime, 16 initial and 16 mixed matches) in within-group order.
        Set<String> seen = new HashSet<>();
        for (Map.Entry<String, List<String>> group : c.groups(primary).entrySet()) {
            if (result.main.isEmpty() && !group.getKey().isEmpty()) result.main = group.getKey();
            List<String> target = result.groups.computeIfAbsent(group.getKey(), k -> new ArrayList<>());
            for (String word : group.getValue()) if (seen.add(word)) target.add(word);
        }

        result.mergeRounds(options, batches, seen, LIMIT, null);

        // Only the spare slots at the very end may contain out-of-table words.
        // An unclassified primary group can follow the last syllable group.
        List<String> tail = null;
        for (List<String> group : result.groups.values()) tail = group;
        result.mergeRounds(options, fallbacks, seen, Math.min(LIMIT, seen.size() + FALLBACK_LIMIT), tail);
        result.groups.values().removeIf(List::isEmpty);
        return result;
    }

    // Compatibility view only. The expanded panel never takes its budget from these rounds.
    // Even a single split can have more than 20 out-of-table words.
    private void mergeRounds(List<String> options, List<Iterator<Hit>> batches,
                             Set<String> seen, int limit, List<String> tail) {
        int before;
        do {
            before = seen.size();
            for (int i = 0; i < options.size() && seen.size() < limit; i++) {
                String first = options.get(i);
                Iterator<Hit> batch = batches.get(i);
                while (batch.hasNext()) {
                    Hit hit = batch.next();
                    if (!seen.add(hit.word)) continue;
                    (tail == null ? groups.get(first) : tail).add(hit.word);
                    extraEnds.put(hit.word, hit.end);
                    break;
                }
            }
        } while (seen.size() > before && seen.size() < limit);
    }
}
