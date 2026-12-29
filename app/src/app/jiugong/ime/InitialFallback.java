package app.jiugong.ime;

import java.util.*;

/** Read-only after dictionary loading. Rank repeated characters, never user input. */
final class InitialFallback {
    private static final String[] KEYS = {"abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"};
    private static final int LIMIT = 3;
    private final Map<Character, List<Choice>> best = new HashMap<>();

    private static final class Choice {
        final char han, letter;
        final int length, weight;

        Choice(String word, char letter, int weight) {
            han = word.charAt(0);
            this.letter = letter;
            length = word.length();
            this.weight = weight;
        }

        boolean before(Choice other) {
            if (length != other.length) return length > other.length;
            if (weight != other.weight) return weight > other.weight;
            return han < other.han;
        }
    }

    private void offer(char key, Choice choice) {
        List<Choice> row = best.computeIfAbsent(key, k -> new ArrayList<>());
        int at = 0;
        for (Choice old : row) {
            if (old.han == choice.han && !choice.before(old)) return;
            if (old.before(choice)) at++;
        }
        if (at >= LIMIT) return;
        row.removeIf(old -> old.han == choice.han);
        row.add(at, choice);
        if (row.size() > LIMIT) row.remove(LIMIT);
    }

    // The caller has already checked the first pair and the common-Han bitmap.
    void add(String word, String spelling, int weight) {
        int space = spelling.indexOf(' ');
        if (space <= 0) return;
        String syllable = spelling.substring(0, space);
        if (spelling.length() != word.length() * (space + 1) - 1) return;
        for (int i = 1; i < word.length(); ++i) {
            int start = i * (space + 1);
            if (word.charAt(i) != word.charAt(0) || spelling.charAt(start - 1) != ' '
                    || !spelling.startsWith(syllable, start)) return;
        }
        // Each segment is one letter, so prefer literal one-letter initials over zh/ch/sh.
        if (syllable.startsWith("zh") || syllable.startsWith("ch") || syllable.startsWith("sh")) return;
        char letter = syllable.charAt(0);
        Choice choice = new Choice(word, letter, weight);
        offer(letter, choice);
        for (int i = 0; i < KEYS.length; ++i)
            if (KEYS[i].indexOf(letter) >= 0) offer((char) ('2' + i), choice);
        // i, u and ü (v) have no standalone dictionary initials. Use their zero-initial
        // spellings only on explicit selection, never to rank the automatic results.
        if (syllable.equals("yi")) offer('i', new Choice(word, 'i', weight));
        if (syllable.equals("wu")) offer('u', new Choice(word, 'u', weight));
        if (syllable.equals("yu")) offer('v', new Choice(word, 'v', weight));
    }

    static String letters(char key) { return KEYS[key - '2']; }

    static char keyOf(char letter) {
        for (int i = 0; i < KEYS.length; i++)
            if (KEYS[i].indexOf(letter) >= 0) return (char) ('2' + i);
        return 0;
    }

    static List<String> options(char key) {
        String labels = KEYS[key - '2'] + key;
        List<String> options = new ArrayList<>();
        for (int i = 0; i < labels.length(); i++) options.add(labels.substring(i, i + 1));
        return options;
    }

    // Read rank zero without generating candidates. Dictionary-free compositions
    // can still show the first letter printed on the key.
    char firstLetter(char digit) {
        List<Choice> row = best.get(digit);
        return row == null ? KEYS[digit - '2'].charAt(0) : row.get(0).letter;
    }

    private Choice choiceAt(CharSequence digits, char first, int position, int rank) {
        List<Choice> row = best.get(position == 0 && first != 0 ? first : digits.charAt(position));
        return row == null ? null : row.get(rank < row.size() ? rank : 0);
    }

    // Match an existing pin against the same ranks as generate(), without creating
    // candidates. The first matching rank wins, just like putIfAbsent below.
    String pinnedReading(CharSequence digits, char first, String word) {
        if (word.length() != digits.length()) return null;
        ranks:
        for (int rank = 0; rank < LIMIT; ++rank) {
            StringBuilder display = new StringBuilder();
            for (int i = 0; i < digits.length(); i++) {
                Choice choice = choiceAt(digits, first, i, rank);
                if (choice == null) return null;
                if (choice.han != word.charAt(i)) continue ranks;
                display.append(choice.letter).append('\'');
            }
            return display.toString();
        }
        return null;
    }

    /** Pair equal ranks across positions instead of expanding the Cartesian product. */
    Map<String, String> generate(CharSequence digits, char first) {
        Map<String, String> readings = new LinkedHashMap<>();
        for (int rank = 0; rank < LIMIT; ++rank) {
            StringBuilder word = new StringBuilder(), display = new StringBuilder();
            for (int i = 0; i < digits.length(); i++) {
                Choice choice = choiceAt(digits, first, i, rank);
                if (choice == null) return Collections.emptyMap();
                word.append(choice.han);
                display.append(choice.letter).append('\'');
            }
            readings.putIfAbsent(word.toString(), display.toString());
        }
        return readings;
    }
}
