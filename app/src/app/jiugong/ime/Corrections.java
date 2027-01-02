package app.jiugong.ime;

import java.util.*;
import java.util.function.Function;

/** A single edit of the original code. No corrected spelling enters the live composition. */
final class Corrections {
    private static final String[] ADJACENT = {"35", "26", "57", "2468", "359", "48", "579", "68"};
    static final int MAX_QUERIES = 128;
    static final int OPEN_INSERT_LIMIT = 12;
    private static final int LIMIT = 16;

    enum Edit {
        DELETE(1.2, -1), SWAP(0.6, 0), NEIGHBOUR(1.0, 0), INSERT(2.0, 1);

        final double penalty;
        final int delta;
        Edit(double penalty, int delta) {
            this.penalty = penalty;
            this.delta = delta;
        }
    }

    /** The dictionary's digit trie. Only the last syllable may be incomplete. */
    static final class Syllables {
        private final Syllables[] next = new Syllables[8];
        private boolean terminal;

        private Syllables() {}

        Syllables(Set<String> codes) {
            for (String code : codes) {
                Syllables node = this;
                for (int i = 0; i < code.length(); i++) {
                    int key = code.charAt(i) - '2';
                    if (node.next[key] == null) node.next[key] = new Syllables();
                    node = node.next[key];
                }
                node.terminal = true;
            }
        }

        // Ignore explicit breaks only in this conservative prefilter. Rime and matchedEnd
        // both receive the unstripped variant and must respect the actual boundaries.
        boolean accepts(String code) {
            String digits = code.replace("'", "");
            boolean[] start = new boolean[digits.length() + 1];
            start[0] = true;
            for (int i = 0; i < digits.length(); i++) {
                if (!start[i]) continue;
                Syllables node = this;
                for (int j = i; j < digits.length(); j++) {
                    node = node.next[digits.charAt(j) - '2'];
                    if (node == null) break;
                    if (j + 1 == digits.length()) return true;
                    if (node.terminal) start[j + 1] = true;
                }
            }
            return false;
        }
    }

    private static final class Hit {
        final String word, code;
        final Edit edit;
        final double penalty, score;
        final boolean needsCompletion;

        Hit(String word, String code, Edit edit, double penalty, int weight, boolean needsCompletion) {
            this.word = word;
            this.code = code;
            this.edit = edit;
            this.penalty = penalty;
            this.needsCompletion = needsCompletion;
            this.score = weight == 0 ? Double.NEGATIVE_INFINITY : Math.log(weight) - penalty;
        }
    }

    String[] words = Associations.EMPTY;
    final Map<String, String> readings = new HashMap<>();
    final Map<String, String> keys = new HashMap<>();
    Edit[] edits = new Edit[0];
    private boolean needsCompletion;
    int variants, legal, queries;

    // An incomplete correction is useful in the tail, but too ambiguous for the second slot.
    boolean promote(Composition source, String first) {
        if (words.length == 0 || edits[0] == Edit.INSERT || words[0].length() < 2
                || needsCompletion || source.inFallback()) return false;
        int weight = source.weight(words[0]);
        if (weight < 1000) return false;
        int end = source.matchedEnd(first, null);
        if (end > 0 && end < source.input().length()) return true;
        int original = source.weight(first);
        return original == 0 || weight >= 32L * original;
    }

    private static Map<String, Edit> variants(Composition source, int digits) {
        String code = source.input();
        Map<String, Edit> result = new LinkedHashMap<>();
        int n = code.length();
        if (digits >= 2) {
            for (int i = 0; i < n; i++) {
                if (code.charAt(i) != '\'')
                    result.put(code.substring(0, i) + code.substring(i + 1), Edit.DELETE);
            }
            for (int i = 1; i < n; i++) {
                char a = code.charAt(i - 1), b = code.charAt(i);
                if (a != b && a != '\'' && b != '\'')
                    result.put(code.substring(0, i - 1) + b + a + code.substring(i + 1), Edit.SWAP);
            }
        }
        for (int i = 0; i < n; i++) {
            char key = code.charAt(i);
            if (key == '\'') continue;
            String neighbours = ADJACENT[key - '2'];
            for (int j = 0; j < neighbours.length(); j++)
                result.put(code.substring(0, i) + neighbours.charAt(j) + code.substring(i + 1), Edit.NEIGHBOUR);
        }
        Set<String> longer = source.longerWordCodes();
        if (digits >= 2 && (digits <= OPEN_INSERT_LIMIT || !longer.isEmpty())) {
            // Gaps on either side of a separator belong to different syllables.
            for (int i = 0; i <= n; i++)
                for (char key = '2'; key <= '9'; key++) {
                    String variant = code.substring(0, i) + key + code.substring(i);
                    if (digits <= OPEN_INSERT_LIMIT || longer.contains(variant.replace("'", "")))
                        result.put(variant, Edit.INSERT);
                }
        }
        return result;
    }

    static Corrections search(Composition source, int digits, Syllables codes,
                              Set<String> exact, Function<String, String[]> lookup) {
        Corrections result = new Corrections();
        // Count keys, never delimiters. Stop before allocating any long-code variants.
        if (digits > 24) return result;
        int budget = digits <= 16 ? MAX_QUERIES : 48;
        Composition trial = new Composition(source);
        Map<String, Edit> variants = variants(source, digits);
        result.variants = variants.size();
        Map<String, Hit> hits = new LinkedHashMap<>();
        for (Map.Entry<String, Edit> variant : variants.entrySet()) {
            String code = variant.getKey();
            if (!codes.accepts(code)) continue;
            result.legal++;
            if (result.queries == budget) continue;
            result.queries++;
            String[] matches = lookup.apply(code);
            if (matches == null) return null;
            Edit edit = variant.getValue();
            trial.setTrial(code, digits + edit.delta);
            for (String word : matches) {
                Hit previous = hits.get(word);
                if (previous != null && previous.penalty <= edit.penalty) continue;
                if (exact.contains(word) || !trial.commonHan(word)) continue;
                int missing = edit == Edit.INSERT && digits > OPEN_INSERT_LIMIT
                        ? (trial.fullWord(word) ? 0 : -1) : trial.correctionCompletion(word);
                if (missing < 0) continue;
                // A short prefix and a single character each have many high-frequency
                // alternatives. Charge these ambiguous matches in every edit class.
                double penalty = edit.penalty + (missing == 0 ? 0 : 3.5)
                        + (word.length() == 1 ? 5.0 : 0);
                if (previous == null || previous.penalty > penalty)
                    hits.put(word, new Hit(word, code, edit, penalty, source.weight(word), missing > 0));
            }
        }
        // Stable ties keep variant order, then Rime order. Zero-weight sentences sort last.
        List<Hit> ranked = new ArrayList<>(hits.values());
        ranked.sort(Comparator.comparingDouble((Hit hit) -> hit.score).reversed());
        int n = Math.min(LIMIT, ranked.size());
        result.words = new String[n];
        result.edits = new Edit[n];
        for (int i = 0; i < n; i++) {
            Hit hit = ranked.get(i);
            result.words[i] = hit.word;
            result.edits[i] = hit.edit;
            // A completion or ambiguous edit can be shown without being learnable.
            trial.setTrial(hit.code, digits + hit.edit.delta);
            String reading = trial.matchedReading(hit.word);
            if (reading != null) result.readings.put(hit.word, reading);
            if (!hit.needsCompletion && hit.word.length() <= 6) {
                String key = trial.correctedKey(hit.word, null);
                if (key != null) result.keys.put(hit.word, key);
            }
        }
        if (n > 0) result.needsCompletion = ranked.get(0).needsCompletion;
        return result;
    }
}
