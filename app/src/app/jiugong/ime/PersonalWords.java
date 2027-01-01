package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.util.*;

/** Only guide edits and explicit candidate actions write to this store. */
final class PersonalWords {
    static final String WORDS = "words_v1";
    static final String HIDDEN = "hidden_v1";
    private final SharedPreferences store;
    private String indexedWords, indexedHidden;
    private final Map<String, List<Entry>> full = new HashMap<>();
    private final Map<String, Set<String>> initials = new HashMap<>();
    private final Map<String, Set<String>> hidden = new HashMap<>();

    PersonalWords(SharedPreferences store) { this.store = store; }

    static final class Entry {
        final String word, reading;
        Entry(String word, String reading) { this.word = word; this.reading = reading; }
    }

    private static List<Entry> parse(String value) {
        List<Entry> rows = new ArrayList<>();
        if (!value.isEmpty()) for (String line : value.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0 && tab < line.length() - 1)
                rows.add(new Entry(line.substring(0, tab), line.substring(tab + 1)));
        }
        return rows;
    }

    private static void write(SharedPreferences.Editor editor, String key, List<Entry> rows) {
        if (rows.isEmpty()) editor.remove(key);
        else {
            StringJoiner lines = new StringJoiner("\n");
            for (Entry row : rows) lines.add(row.word + "\t" + row.reading);
            editor.putString(key, lines.toString());
        }
        editor.apply();
    }

    List<Entry> words() { return parse(store.getString(WORDS, "")); }
    List<Entry> hidden() { return parse(store.getString(HIDDEN, "")); }
    void clearHidden() { store.edit().remove(HIDDEN).apply(); }

    Runnable delete(int index) {
        return remove(WORDS, words(), index);
    }

    Runnable restore(Entry item) {
        if (item == null) return null;
        List<Entry> rows = hidden();
        for (int index = 0; index < rows.size(); index++) {
            Entry row = rows.get(index);
            if (row.word.equals(item.word) && row.reading.equals(item.reading))
                return remove(HIDDEN, rows, index);
        }
        return null;
    }

    private Runnable remove(String key, List<Entry> rows, int index) {
        if (index < 0 || index >= rows.size()) return null;
        Entry removed = rows.remove(index);
        write(store.edit(), key, rows);
        return () -> {
            List<Entry> current = parse(store.getString(key, ""));
            for (Entry row : current)
                if (row.word.equals(removed.word) && row.reading.equals(removed.reading)) return;
            current.add(Math.min(index, current.size()), removed);
            write(store.edit(), key, current);
        };
    }

    void hide(String code, String word, CandidatePins pins) {
        if (code.isEmpty() || word.isEmpty() || word.contains("\n") || word.contains("\t")) return;
        List<Entry> rows = hidden();
        for (Entry row : rows) if (row.word.equals(word) && row.reading.equals(code)) return;
        rows.add(0, new Entry(word, code));
        SharedPreferences.Editor editor = store.edit();
        pins.unpin(editor, code, word);
        write(editor, HIDDEN, rows);
    }

    static final class Readings {
        private final Set<String> syllables = new HashSet<>();
        private final Map<Integer, String> best = new HashMap<>();

        Readings(InputStream spellings, InputStream characters) throws IOException {
            BufferedReader input = new BufferedReader(new InputStreamReader(spellings, "US-ASCII"));
            String line;
            while ((line = input.readLine()) != null)
                syllables.add(line.substring(line.indexOf('\t') + 1));
            input = new BufferedReader(new InputStreamReader(characters, "UTF-8"));
            while ((line = input.readLine()) != null) {
                int tab = line.indexOf('\t');
                String reading = line.substring(0, tab);
                for (int i = tab + 1; i < line.length();) {
                    int ch = line.codePointAt(i);
                    best.put(ch, reading);
                    i += Character.charCount(ch);
                }
            }
        }

        private String generate(String word) {
            StringJoiner parts = new StringJoiner(" ");
            for (int i = 0; i < word.length();) {
                int ch = word.codePointAt(i);
                String reading = best.get(ch);
                if (reading == null) return "";
                parts.add(reading);
                i += Character.charCount(ch);
            }
            return parts.toString();
        }
    }

    enum Status { SAVED, PREVIEW, BAD_WORD, NEED_READING, BAD_READING, DUPLICATE }

    static final class Result {
        final Status status;
        final String reading;
        Result(Status status, String reading) { this.status = status; this.reading = reading; }
    }

    private static boolean validWord(String word) {
        if (word.isEmpty() || word.codePointCount(0, word.length()) > 16) return false;
        for (int i = 0; i < word.length();) {
            int ch = word.codePointAt(i);
            if (!Character.isIdeographic(ch) && !(ch >= 'A' && ch <= 'Z')
                    && !(ch >= 'a' && ch <= 'z') && !(ch >= '0' && ch <= '9')) return false;
            i += Character.charCount(ch);
        }
        return true;
    }

    static boolean validEntry(Readings table, String word, String reading) {
        if (!validWord(word) || !reading.matches("[a-z]+( [a-z]+)*")) return false;
        String[] syllables = reading.split(" ");
        if (syllables.length != word.codePointCount(0, word.length())
                && word.codePoints().allMatch(Character::isIdeographic)) return false;
        for (String syllable : syllables) if (!table.syllables.contains(syllable)) return false;
        return true;
    }

    Result save(Readings table, int index, String text, String spelling) {
        String word = text.trim();
        if (!validWord(word)) return new Result(Status.BAD_WORD, "");
        String reading = spelling.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        boolean preview = reading.isEmpty();
        if (preview) {
            reading = table.generate(word);
            if (reading.isEmpty()) return new Result(Status.NEED_READING, "");
        }
        if (!preview && !validEntry(table, word, reading))
            return new Result(Status.BAD_READING, reading);
        if (preview) for (String syllable : reading.split(" "))
            if (!table.syllables.contains(syllable)) return new Result(Status.BAD_READING, reading);
        List<Entry> rows = words();
        for (int i = 0; i < rows.size(); i++) {
            Entry row = rows.get(i);
            if (i != index && row.word.equals(word) && row.reading.equals(reading))
                return new Result(Status.DUPLICATE, reading);
        }
        // Generated readings stay editable. Only the next explicit save persists them.
        if (preview) return new Result(Status.PREVIEW, reading);
        Entry next = new Entry(word, reading);
        if (index < 0 || index >= rows.size()) rows.add(0, next);
        else rows.set(index, next);
        write(store.edit(), WORDS, rows);
        return new Result(Status.SAVED, reading);
    }

    private void index(Composition c) {
        String value = store.getString(WORDS, "");
        if (value.equals(indexedWords)) return;
        full.clear();
        initials.clear();
        for (Entry row : parse(value)) {
            StringJoiner parts = new StringJoiner("'");
            StringBuilder shortCode = new StringBuilder();
            for (String syllable : row.reading.split(" ")) {
                String digits = c.digitsFor(syllable);
                if (digits == null) { shortCode.setLength(0); break; }
                parts.add(digits);
                shortCode.append(digits.charAt(0));
            }
            if (shortCode.length() == 0) continue;
            String split = parts.toString();
            full.computeIfAbsent(split.replace("'", ""), k -> new ArrayList<>())
                    .add(row);
            initials.computeIfAbsent(shortCode.toString(), k -> new LinkedHashSet<>()).add(row.word);
        }
        indexedWords = value;
    }

    static final class Matches {
        final Set<String> exact = new LinkedHashSet<>(), abbreviated = new LinkedHashSet<>();
        final Map<String, String> readings = new HashMap<>();
        Set<String> excluded = Collections.emptySet();

        void clear() {
            exact.clear();
            abbreviated.clear();
            readings.clear();
            excluded = Collections.emptySet();
        }

        String[] prepend(String[] engine) {
            if (exact.isEmpty()) return engine;
            Set<String> ordered = new LinkedHashSet<>(exact);
            Collections.addAll(ordered, engine);
            return ordered.toArray(new String[0]);
        }

        String[] visible(String[] ranked) {
            if (excluded.isEmpty()) return ranked;
            List<String> result = new ArrayList<>();
            for (String word : ranked) if (!excluded.contains(word)) result.add(word);
            return result.toArray(new String[0]);
        }
    }

    Set<String> hiddenFor(String code) {
        String value = store.getString(HIDDEN, "");
        if (!value.equals(indexedHidden)) {
            hidden.clear();
            for (Entry row : parse(value))
                hidden.computeIfAbsent(row.reading, k -> new HashSet<>()).add(row.word);
            indexedHidden = value;
        }
        return hidden.getOrDefault(code, Collections.emptySet());
    }

    Matches match(Composition c, boolean ordinary) {
        return match(c, ordinary, null);
    }

    Matches match(Composition c, boolean ordinary, Matches reuse) {
        Matches result = reuse == null ? new Matches() : reuse;
        result.clear();
        if (c.empty() || c.isLiteral()) return result;
        String code = c.input();
        result.excluded = hiddenFor(code);
        if (!ordinary || c.lockedCount() != 0) return result;
        index(c);
        String digits = code.replace("'", "");
        for (Entry row : full.getOrDefault(digits, Collections.emptyList())) {
            if (!c.matchesFull(row.reading)) continue;
            // Same word and code can have two readings. Neither is safe to learn.
            if (result.exact.add(row.word)) result.readings.put(row.word, row.reading);
            else result.readings.remove(row.word);
        }
        result.abbreviated.addAll(initials.getOrDefault(digits, Collections.emptySet()));
        result.exact.removeAll(result.excluded);
        result.abbreviated.removeAll(result.excluded);
        result.abbreviated.removeAll(result.exact);
        return result;
    }
}
