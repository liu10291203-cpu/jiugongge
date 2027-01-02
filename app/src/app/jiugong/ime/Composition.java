package app.jiugong.ime;

import java.io.*;
import java.util.*;
import java.util.function.Function;

/** Keep every key until commit, including the key behind each literal character. */
final class Composition {
    enum State { PINYIN, UPPER, DIGITS }
    private State state = State.PINYIN;
    private final StringBuilder literal = new StringBuilder();
    private final char[] remembered = new char[8];
    static final int MAX_DIGITS = 96;
    private final Map<String, List<String>> spellings;
    // One weight per word, shared by all pronunciations and worker snapshots.
    private static final class Readings extends ArrayList<String> {
        int weight, total;
    }
    private final Map<String, Readings> readings;
    private final Map<Integer, Set<String>> longWordCodes;
    private final Corrections.Syllables codes;
    private final Map<String, String> syllableDigits;
    private final StringBuilder raw = new StringBuilder();
    private static final class Lock {
        final String syllable;
        final boolean singleKey;
        int end; // Exclusive raw offset, before any separator. A completion may use fewer keys.

        Lock(String syllable, int end) {
            this(syllable, end, false);
        }

        Lock(String syllable, int end, boolean singleKey) {
            this.syllable = syllable;
            this.end = end;
            this.singleKey = singleKey;
        }

        boolean accepts(String part) { return singleKey ? part.startsWith(syllable) : part.equals(syllable); }

        boolean isLiteral() {
            return singleKey && (Character.isUpperCase(syllable.charAt(0)) || isStripDigit(syllable));
        }
    }

    private final List<Lock> locks = new ArrayList<>();
    // Only the selected letter is fixed. Earlier, ambiguous digits remain editable.
    private final TreeMap<Integer, Lock> later = new TreeMap<>();
    private final byte[] common;
    private final Associations initials;
    private String initialKey;
    private List<String> initialWords;
    private final Abbreviations abbreviations;
    private final InitialFallback initialFallback;
    private Map<String, String> generated = Collections.emptyMap();
    private char firstInitial;
    private boolean segmented;
    private int digitCount;

    // Snapshots share read-only dictionaries and earlier selections. The decoder sees only raw.
    private static final class Stage {
        final Composition before;
        final String text, digits, lastWord;
        final int remaining;
        Stage(Composition before, String word, int end) {
            this.before = before;
            lastWord = before.lastWord(word);
            text = before.pendingText() + word;
            digits = before.pendingDigits() + before.raw.substring(0, end).replace("'", "");
            remaining = before.raw.length() - end;
        }
    }

    private Stage pending;
    boolean hasPending() { return pending != null; }
    boolean ready() { return hasPending() && empty(); }
    boolean idle() { return !hasPending() && empty(); }
    String pendingText() { return pending == null ? "" : pending.text; }
    String pendingWord() { return pending == null ? null : pending.lastWord; }
    String pendingDigits() { return pending == null ? "" : pending.digits; }

    void stage(String word, int end) {
        Stage next = new Stage(new Composition(this), word, end);
        consumeTo(end);
        pending = next;
        segmented = true;
    }

    Composition undoStage() {
        Composition restored = new Composition(pending.before);
        // Keys appended while choosing the tail still belong to the same sentence.
        for (int i = pending.remaining; i < raw.length(); i++) {
            char key = raw.charAt(i);
            if (key == '\'') restored.separate();
            else restored.push(key);
        }
        return restored;
    }

    Composition original() {
        Composition result = this;
        while (result.hasPending()) result = result.undoStage();
        return result;
    }
    private int longest;
    private static final Set<String> DEPRIORITIZED = new HashSet<>(Arrays.asList(
            "zhei", "dei", "kei", "tei", "zei", "shei", "dia", "hm", "ng", "lo", "yo"));
    private static final Set<String> STRIP_LAST = new HashSet<>(Arrays.asList("zhei", "kei", "tei", "lo"));

    Composition(InputStream stream, InputStream dictionary, InputStream han) throws IOException {
        this(stream, dictionary, han, null);
    }

    Composition(InputStream stream, InputStream dictionary, InputStream han, Associations initials) throws IOException {
        this.initials = initials;
        abbreviations = initials == null ? null : new Abbreviations();
        initialFallback = new InitialFallback();
        spellings = new HashMap<>();
        readings = new HashMap<>();
        longWordCodes = new HashMap<>();
        syllableDigits = new LinkedHashMap<>();
        common = new byte[(0xa000 - 0x4e00) / 8];
        new DataInputStream(han).readFully(common);
        if (han.read() != -1) throw new IOException("汉字表长度错误");
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "US-ASCII"));
        String row;
        while ((row = reader.readLine()) != null) {
            int split = row.indexOf('\t');
            if (split <= 0) continue;
            String key = row.substring(0, split);
            String spelling = row.substring(split + 1);
            if (!spellings.containsKey(key)) spellings.put(key, new ArrayList<>());
            spellings.get(key).add(spelling);
            syllableDigits.put(spelling, key);
            longest = Math.max(longest, key.length());
        }
        codes = new Corrections.Syllables(spellings.keySet());
        if (dictionary != null) loadReadings(dictionary);
    }

    /** Worker snapshot. Only share lookup tables, which never change after loading. */
    Composition(Composition source) {
        codes = source.codes;
        spellings = source.spellings;
        readings = source.readings;
        longWordCodes = source.longWordCodes;
        syllableDigits = source.syllableDigits;
        common = source.common;
        initials = source.initials;
        abbreviations = source.abbreviations;
        initialFallback = source.initialFallback;
        firstInitial = source.firstInitial;
        segmented = source.segmented;
        longest = source.longest;
        digitCount = source.digitCount;
        pending = source.pending;
        raw.append(source.raw);
        state = source.state;
        literal.append(source.literal);
        System.arraycopy(source.remembered, 0, remembered, 0, remembered.length);
        for (Lock lock : source.locks) locks.add(new Lock(lock.syllable, lock.end, lock.singleKey));
        for (Lock lock : source.later.values())
            later.put(lock.end - 1, new Lock(lock.syllable, lock.end, true));
    }

    private void loadReadings(InputStream stream) throws IOException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, "UTF-8"));
        String row;
        while ((row = reader.readLine()) != null) {
            if (row.startsWith("#") || row.equals("---") || row.equals("...")) continue;
            int split = row.indexOf('\t');
            if (split <= 0) continue;
            int end = row.indexOf('\t', split + 1);
            String word = row.substring(0, split);
            String spelling = row.substring(split + 1, end < 0 ? row.length() : end);
            if (!word.isEmpty() && !spelling.isEmpty()) {
                Readings entry = readings.computeIfAbsent(word, k -> new Readings());
                if (!entry.contains(spelling)) entry.add(spelling);
                int fullDigits = spelling.length() - (word.length() - 1);
                if (fullDigits > Corrections.OPEN_INSERT_LIMIT + 1) indexLongCode(spelling);
                int weight = end < 0 ? 0 : Integer.parseInt(row.substring(end + 1));
                entry.weight = Math.max(entry.weight, weight);
                entry.total += Math.max(0, weight);
                if (abbreviations != null && word.length() >= 2 && commonHan(word))
                    abbreviations.add(word, spelling, weight, false);
                if (end >= 0 && word.length() >= 2 && word.charAt(0) == word.charAt(1) && commonHan(word))
                    initialFallback.add(word, spelling, weight);
            }
        }
        if (abbreviations != null) addSpokenPhrases();
    }

    // Infer a missing ABB only from attested AB and BB with the same verb
    // reading. Keep the estimate out of Rime and the learning dictionary.
    private void addSpokenPhrases() {
        for (char subject : "你我他她咱再来去".toCharArray()) {
            for (char verb : "看想试说听找问等聊帮".toCharArray()) {
                String pair = "" + subject + verb, repeat = "" + verb + verb;
                if (readings.containsKey(pair + verb) || weight(pair) < 200 || weight(repeat) < 1000) continue;
                for (String spelling : readings.get(pair)) {
                    String part = spelling.substring(spelling.indexOf(' ') + 1);
                    if (readings.get(repeat).contains(part + " " + part))
                        abbreviations.add(pair + verb, spelling + " " + part,
                                Math.min(weight(pair) / 2, weight(repeat) / 3), true);
                }
            }
        }
    }

    private void indexLongCode(String spelling) {
        StringBuilder code = new StringBuilder();
        for (String part : spelling.split(" ")) {
            String keys = digitsFor(part);
            if (keys == null) return;
            code.append(keys);
        }
        longWordCodes.computeIfAbsent(code.length(), length -> new HashSet<>()).add(code.toString());
    }

    Set<String> longerWordCodes() {
        return longWordCodes.getOrDefault(digitCount + 1, Collections.emptySet());
    }

    boolean hasSyllable(String key) { return spellings.containsKey(key); }

    String digitsFor(String syllable) { return syllableDigits.get(syllable); }

    State state() { return state; }
    boolean isLiteral() { return state != State.PINYIN; }

    private char upper(char d) {
        char selected = remembered[d - '2'];
        return selected != 0 ? selected : Character.toUpperCase(InitialFallback.letters(d).charAt(0));
    }

    boolean push(char d) {
        if (d < '2' || d > '9' || digitCount + pendingDigits().length() >= MAX_DIGITS) return false;
        generated = Collections.emptyMap();
        raw.append(d);
        digitCount++;
        if (isLiteral()) literal.append(state == State.DIGITS ? d : upper(d));
        return true;
    }

    /** Uppercase letters and digits occupy one physical key but no Chinese syllable. */
    private Lock lockAtPosition(int position) {
        int start = 0;
        for (Lock lock : locks) {
            if (start == position) return lock;
            start = afterBreak(lock.end);
        }
        return later.get(position);
    }

    // A matched syllable consumes one key per letter up to the end of the input.
    // Explicit choices remember their original span, even after more keys are added.
    private int keyEnd(int position, String part, Lock lock) {
        return lock != null ? lock.end : Math.min(raw.length(), position + part.length());
    }

    private int afterBreak(int end) {
        return end < raw.length() && raw.charAt(end) == '\'' ? end + 1 : end;
    }

    /** Map the visible spelling back to physical keys. A completion can span fewer keys
     * than its spelling, and a manual boundary never counts as a key. */
    private String visibleLetters(String display) {
        StringBuilder result = new StringBuilder();
        int position = 0;
        for (String part : display.split("'")) {
            if (position >= raw.length()) break;
            int end = keyEnd(position, part, lockAtPosition(position));
            for (int i = 0; position < end && raw.charAt(position) != '\''; i++, position++) {
                char letter = part.charAt(i);
                result.append(InitialFallback.keyOf(letter) == raw.charAt(position)
                        ? letter : initialAt(position).charAt(0));
            }
            position = afterBreak(position);
        }
        while (position < raw.length()) {
            if (raw.charAt(position) != '\'') result.append(initialAt(position));
            position++;
        }
        return result.toString();
    }

    boolean select(char choice, String display) {
        boolean digit = choice >= '2' && choice <= '9';
        char d = digit ? choice : InitialFallback.keyOf(Character.toLowerCase(choice));
        if (d == 0) return false;
        if (choice >= 'a' && choice <= 'z') {
            if (!push(d)) return false;
            if (isLiteral()) literal.setCharAt(literal.length() - 1, choice);
            else {
                resetFallback();
                later.put(raw.length() - 1, new Lock(String.valueOf(choice), raw.length(), true));
                promoteLetters();
            }
            return true;
        }
        State next = digit ? State.DIGITS : State.UPPER;
        if (next == state && digitCount >= MAX_DIGITS) return false;
        if (!digit) remembered[d - '2'] = choice;
        if (next == state) return push(d);

        String visible = state == State.PINYIN && !digit ? visibleLetters(display) : null;
        if (state == State.PINYIN) {
            resetFallback();
            locks.clear();
            later.clear();
            for (int i = raw.length() - 1; i >= 0; --i)
                if (raw.charAt(i) == '\'') raw.deleteCharAt(i);
        }
        state = next;
        if (empty()) return push(d);
        literal.setLength(0);
        for (int i = 0; i < raw.length(); i++) {
            char key = raw.charAt(i);
            if (digit) literal.append(key);
            else if (visible != null && key != d) literal.append(Character.toUpperCase(visible.charAt(i)));
            else literal.append(upper(key));
        }
        return true;
    }

    boolean separate() {
        if (isLiteral() || empty() || trailingBreak()) return false;
        resetFallback();
        raw.append('\'');
        return true;
    }

    private boolean trailingBreak() {
        return !empty() && raw.charAt(raw.length() - 1) == '\'';
    }

    int lockedCount() { return locks.size() + later.size(); }

    String abbreviationKeys() {
        if (segmented || isLiteral() || lockedCount() != 0 || firstInitial != 0 || raw.length() != digitCount
                || digitCount < 2 || digitCount > 8) return "";
        return raw.toString();
    }

    private void promoteLetters() {
        while (!later.isEmpty() && later.firstKey() == tailStart())
            locks.add(later.pollFirstEntry().getValue());
    }

    private int tailStart() {
        if (locks.isEmpty()) return 0;
        return afterBreak(locks.get(locks.size() - 1).end);
    }

    boolean fullyLocked() { return !locks.isEmpty() && tailStart() == raw.length(); }

    // Only the strip uses alphabetical order. Keep engine priorities for preview and expansion.
    List<String> stripOptions() {
        int start = tailStart();
        if (isLiteral() || start >= raw.length()) return options();
        char key = raw.charAt(start);
        List<String> result = inFallback() ? new ArrayList<>() : syllablesAt(start, false);
        // Only hide these in the strip. Single letters appear exactly once below.
        result.removeIf(s -> s.length() == 1 || "hm".equals(s) || "ng".equals(s));
        result.sort(Comparator.comparing((String s) -> STRIP_LAST.contains(s))
                .thenComparing(Comparator.comparingInt(String::length).reversed())
                .thenComparing(Comparator.naturalOrder()));
        String lower = InitialFallback.letters(key);
        String choices = lower + key + lower.toUpperCase(Locale.ROOT);
        for (int i = 0; i < choices.length(); i++) result.add(choices.substring(i, i + 1));
        return result;
    }

    /** Engine order for the next syllable, or the original sequence for indexed unlocking. */
    List<String> options() {
        if (isLiteral()) return Collections.emptyList();
        if (inFallback()) return InitialFallback.options(raw.charAt(0));
        int start = tailStart();
        if (start == raw.length()) {
            List<String> result = new ArrayList<>();
            for (Lock lock : locks) result.add(lock.syllable);
            return result;
        }
        List<String> standard = new ArrayList<>();
        List<String> deprioritized = new ArrayList<>();
        for (String syllable : syllablesAt(start, true)) {
            if (DEPRIORITIZED.contains(syllable)) deprioritized.add(syllable);
            else standard.add(syllable);
        }
        standard.addAll(deprioritized);
        return standard;
    }

    private List<String> syllablesAt(int start, boolean includeCompletions) {
        List<String> result = new ArrayList<>();
        int boundary = raw.indexOf("'", start);
        if (!later.isEmpty() && (boundary < 0 || later.firstKey() < boundary)) boundary = later.firstKey();
        int end = boundary < 0 ? raw.length() : boundary;
        for (int n = Math.min(longest, end - start); n > 0; --n) {
            List<String> group = spellings.get(raw.substring(start, start + n));
            if (group != null) result.addAll(group);
        }
        // Let a short prefix such as 7 be completed before typing the next syllable.
        if (includeCompletions && boundary < 0 && end - start < longest) {
            String prefix = raw.substring(start);
            for (Map.Entry<String, String> e : syllableDigits.entrySet()) {
                String key = e.getValue();
                if (key.length() > prefix.length() && key.startsWith(prefix)) result.add(e.getKey());
            }
        }
        return result;
    }

    // Only speculative first-syllable lookups are optional. Manual locks always use options().
    List<String> expansionOptions() {
        return digitCount <= 48 ? options() : Collections.emptyList();
    }

    static boolean isStripDigit(String value) {
        return value.length() == 1 && value.charAt(0) >= '0' && value.charAt(0) <= '9';
    }

    boolean lock(String syllable) {
        if (isStripDigit(syllable)) return lockSingle(syllable);
        if (inFallback() || fullyLocked()) return false;
        String code = syllableDigits.get(syllable);
        if (code == null) return lockLetter(syllable);
        if (!options().contains(syllable)) return false;
        int end = Math.min(raw.length(), tailStart() + code.length());
        locks.add(new Lock(syllable, end));
        promoteLetters();
        return true;
    }

    // Unlike a long press on a number key, this fixes an existing key without appending one.
    boolean lockLetter(String letter) {
        if (letter.length() != 1 || isStripDigit(letter)) return false;
        return lockSingle(letter);
    }

    private boolean lockSingle(String value) {
        int start = tailStart();
        if (isLiteral() || start >= raw.length()) return false;
        char ch = value.charAt(0);
        if (ch >= 'A' && ch <= 'Z') ch = Character.toLowerCase(ch);
        char key = isStripDigit(value) ? ch : InitialFallback.keyOf(ch);
        if (key != raw.charAt(start)) return false;
        resetFallback();
        locks.add(new Lock(value, start + 1, true));
        promoteLetters();
        return true;
    }

    boolean unlockFrom(int index) {
        if (index < 0 || index >= locks.size()) return false;
        locks.subList(index, locks.size()).clear();
        return true;
    }

    /** Freeze the prefix exactly as displayed. Existing completions keep their raw offsets. */
    boolean reselect(int index, String displayed) {
        if (index < 0 || empty() || inFallback()) return false;
        String[] parts = displayed.split("'");
        if (index >= parts.length) return false;
        if (index < locks.size()) return unlockFrom(index);
        int before = locks.size();
        // Each lock can also absorb contiguous, previously selected letters.
        TreeMap<Integer, Lock> saved = later.isEmpty() ? null : new TreeMap<>(later);
        while (locks.size() < index) {
            if (!lock(parts[locks.size()])) {
                locks.subList(before, locks.size()).clear();
                if (saved != null) later.putAll(saved);
                return false;
            }
        }
        return index == locks.size() || unlockFrom(index);
    }

    // Validate both raw boundaries. A new split can change the ordinal, or erase the target.
    static final class Segment {
        final int start, end;
        Segment(int start, int end) { this.start = start; this.end = end; }
    }

    // Visible fragments such as h or zho need not be syllables in the dictionary.
    // Validate their keys here without relaxing the dictionary matcher used by queries.
    private int displayedEnd(String part, int start, int index) {
        Lock lock = lockAtPosition(start);
        if (lock != null && lock.isLiteral())
            return lock.syllable.equals(part) ? afterBreak(lock.end) : -1;
        if (lock != null) return advance(part, start, index);
        if (start + part.length() > raw.length()) return -1;
        for (int i = 0; i < part.length(); i++)
            if (InitialFallback.keyOf(part.charAt(i)) != raw.charAt(start++)) return -1;
        return afterBreak(start);
    }

    Segment segment(int index, String display) {
        String[] parts = display.split("'");
        if (index < 0 || index >= parts.length) return null;
        int start = 0;
        for (int i = 0; i <= index; i++) {
            int end = displayedEnd(parts[i], start, i);
            if (end <= start) return null;
            if (i == index) return new Segment(start, end);
            start = end;
        }
        return null;
    }

    int locate(Segment target, String display) {
        String[] parts = display.split("'");
        int start = 0;
        for (int i = 0; i < parts.length && start <= target.start; i++) {
            int end = displayedEnd(parts[i], start, i);
            if (end <= start) return -1;
            if (start == target.start && end == target.end) return i;
            start = end;
        }
        return -1;
    }

    boolean backspace() {
        if (empty()) return false;
        if (isLiteral()) {
            literal.setLength(--digitCount);
            raw.setLength(digitCount);
            if (empty()) clear();
            return true;
        }
        if (!later.isEmpty()) {
            later.pollLastEntry();
            return true;
        }
        if (!locks.isEmpty()) return unlockFrom(locks.size() - 1);
        if (!trailingBreak()) digitCount--;
        raw.setLength(raw.length() - 1);
        generated = Collections.emptyMap();
        if (empty()) clear();
        return true;
    }

    private StringJoiner lockedPrefix(boolean forDecoder) {
        StringJoiner prefix = new StringJoiner("'");
        for (Lock lock : locks)
            if (!forDecoder || !isStripDigit(lock.syllable)) prefix.add(lock.syllable);
        return prefix;
    }

    // The dictionary maps one BMP character to each matched syllable. Only include
    // literals inside the committed span, leaving locks on the remaining keys intact.
    String withLiterals(String word, int end) {
        if (locks.isEmpty()) return word;
        StringBuilder result = new StringBuilder();
        int i = 0;
        for (Lock lock : locks) {
            if (lock.end > end) break;
            if (lock.isLiteral()) result.append(lock.syllable);
            else if (i < word.length()) result.append(word.charAt(i++));
        }
        return result.append(word, i, word.length()).toString();
    }

    String input() { return input(false); }

    // Rime interprets digits 2–9 as pinyin keys. A locked digit is already resolved.
    String decoderInput() { return input(true); }

    private String input(boolean forDecoder) {
        if (isLiteral()) return literal.toString();
        if (locks.isEmpty() && later.isEmpty()) return raw.toString();
        StringJoiner input = lockedPrefix(forDecoder);
        int start = tailStart();
        for (Lock lock : later.values()) {
            int at = lock.end - 1;
            int end = at > start && raw.charAt(at - 1) == '\'' ? at - 1 : at;
            if (start < end) input.add(raw.substring(start, end));
            input.add(lock.syllable);
            start = lock.end;
            if (start < raw.length() && raw.charAt(start) == '\'') start++;
        }
        if (start < raw.length()) return input.add(raw.substring(start)).toString();
        return input.toString() + (trailingBreak() ? "'" : "");
    }

    /** Substitute only the selected prefix. A shorter split keeps every other digit. */
    String inputWithFirst(String syllable) {
        int end = syllableDigits.get(syllable).length();
        if (end >= raw.length()) return syllable;
        return syllable + (raw.charAt(end) == '\'' ? "" : "'") + raw.substring(end);
    }

    // Learned phrases match by digits across manual breaks, but must respect the chosen prefix.
    boolean matchesLockedPrefix(String reading) {
        if (locks.isEmpty()) return true;
        String[] parts = reading.split(" ");
        List<Lock> fixed = new ArrayList<>();
        for (Lock lock : locks) if (!lock.isLiteral()) fixed.add(lock);
        if (parts.length < fixed.size()) return false;
        for (int i = 0; i < fixed.size(); i++)
            if (!fixed.get(i).accepts(parts[i])) return false;
        return true;
    }

    /** Check the overlapping prefix only. Short candidates can commit part of the locks.
     * The pinned dictionary has one syllable per BMP character, also for phrase entries. */
    private boolean matchesLocks(String word) {
        List<Lock> fixed = new ArrayList<>();
        for (Lock lock : locks) if (!lock.isLiteral()) fixed.add(lock);
        for (int start = 0; start < word.length() && start < fixed.size();) {
            int end = word.length();
            List<String> choices = readings.get(word.substring(start, end));
            while (choices == null && --end > start) choices = readings.get(word.substring(start, end));
            if (choices == null) return true;
            boolean matched = false;
            for (String spelling : choices) {
                String[] parts = spelling.split(" ");
                int i = 0;
                while (i < parts.length && start + i < fixed.size()
                        && fixed.get(start + i).accepts(parts[i])) ++i;
                if (i == parts.length || start + i == fixed.size()) {
                    matched = true;
                    break;
                }
            }
            if (!matched) return false;
            start = end;
        }
        return true;
    }

    boolean commonHan(String word) {
        for (int i = 0; i < word.length();) {
            int cp = word.codePointAt(i);
            if (cp >= 0x4e00 && cp < 0xa000) {
                int bit = cp - 0x4e00;
                if ((common[bit >>> 3] & (1 << (bit & 7))) == 0) return false;
            } else if (cp == 0x3007 || (cp >= 0x3400 && cp <= 0x4dbf)
                    || (cp >= 0xf900 && cp <= 0xfaff)
                    || (cp >= 0x20000 && cp <= 0x323af)) return false;
            i += Character.charCount(cp);
        }
        return true;
    }

    // A few syllables have no in-range characters. Preserve the original fallback
    // there, but never reintroduce the nine excluded forms through that path.
    private static String fallback(String word) {
        String from = "給溼這攜獻憲餡銜嫻", to = "给湿这携献宪馅衔娴";
        for (int i = 0; i < from.length(); i++)
            word = word.replace(from.charAt(i), to.charAt(i));
        return word;
    }

    /** Filter once before either panel or the space key sees the result. */
    String[] filterCandidates(String[] words) {
        List<String> result = new ArrayList<>();
        String first = null;
        for (String word : words) {
            if (!matchesLocks(word)) continue;
            if (first == null) first = word;
            if (commonHan(word)) result.add(word);
        }
        String key = shortcutKey();
        String[] extra = key == null ? Associations.EMPTY : initials.lookup(key);
        boolean shortcuts = extra.length > 0 || key != null && abbreviations.contains(key);
        if (!shortcuts && result.size() == words.length) return words;
        if (result.isEmpty() && first != null) result.add(fallback(first));
        return shortcuts ? abbreviations.merge(this, key, result, extra) : result.toArray(new String[0]);
    }

    private String shortcutKey() {
        if (isLiteral() || initials == null || lockedCount() != 0 || digitCount < 2 || raw.length() != digitCount)
            return null;
        return raw.toString();
    }

    boolean isInitialWord(String word) {
        if (word.length() < 2 || word.length() > digitCount) return false;
        String key = shortcutKey();
        if (key == null) return false;
        if (abbreviations.display(key, word) != null) return true;
        if (word.length() != digitCount) return false;
        // Ranking checks many words against the same bundled row. Keep one per composition.
        if (!key.equals(initialKey)) {
            initialWords = Arrays.asList(initials.lookup(key));
            initialKey = key;
        }
        return initialWords.contains(word);
    }

    private void resetFallback() {
        generated = Collections.emptyMap();
        firstInitial = 0;
    }

    boolean inFallback() { return !generated.isEmpty(); }

    private boolean allowsInitialFallback() {
        return !isLiteral() && !empty() && lockedCount() == 0 && raw.length() == digitCount
                && initials != null && !abbreviations.contains(raw.toString())
                && initials.lookup(raw.toString()).length == 0;
    }

    // Only a completed, empty supplement proves that no expanded or corrected word exists.
    // The primary array has already passed through filterCandidates, including the exact index.
    String[] resolveCandidates(String[] primary, ExpandedCandidates more) {
        if (primary.length == 0 && more != null && more.groups.isEmpty() && more.corrections.length == 0
                && allowsInitialFallback()) {
            return generateInitials(firstInitial);
        }
        resetFallback();
        return more != null && more.correctionsFolded ? more.corrections : primary;
    }

    String[] selectInitial(char letter) {
        if (!inFallback() || letter < 'a' || letter > 'z'
                || !options().contains(String.valueOf(letter))) return null;
        return generateInitials(letter);
    }

    private String[] generateInitials(char first) {
        generated = initialFallback.generate(raw, first);
        firstInitial = first;
        return generated.keySet().toArray(new String[0]);
    }

    int weight(String word) {
        Readings entry = readings.get(word);
        return entry == null ? 0 : entry.weight;
    }

    // Mixed-language ranking compares whole words, including every dictionary reading.
    int totalWeight(String word) {
        Readings entry = readings.get(word);
        if (entry != null) return entry.total;
        // Derived spoken phrases have no dictionary row but do carry a weight.
        return abbreviations == null ? 0 : abbreviations.weight(shortcutKey(), word);
    }

    // Only the unlocked scratch copy is edited. Keep raw offsets and key count in sync.
    void setTrial(String code, int digits) {
        raw.setLength(0);
        raw.append(code);
        digitCount = digits;
    }

    Corrections correct(Set<String> exact, Function<String, String[]> lookup) {
        if (empty() || isLiteral() || lockedCount() != 0 || inFallback()) return new Corrections();
        return Corrections.search(this, digitCount, codes, exact, lookup);
    }

    String[] corrections(Set<String> exact, Function<String, String[]> lookup) {
        Corrections result = correct(exact, lookup);
        return result == null ? null : result.words;
    }

    /** Group only for presentation. Keep Rime's order within groups and every unclassified item. */
    Map<String, List<String>> groups(String[] words) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        for (String word : words) {
            if (generated.containsKey(word)) {
                String first = generated.get(word).substring(0, 1);
                result.computeIfAbsent(first, k -> new ArrayList<>()).add(word);
                continue;
            }
            String spelling = reading(word);
            if (spelling == null) {
                unknown.add(word);
                continue;
            }
            int space = spelling.indexOf(' ');
            String first = space < 0 ? spelling : spelling.substring(0, space);
            result.computeIfAbsent(first, k -> new ArrayList<>()).add(word);
        }
        if (!unknown.isEmpty()) result.put("", unknown);
        return result;
    }

    /** Validate a dictionary reading against the actual keystrokes, including manual breaks.
     * A shorter candidate can match a prefix, and Rime can complete the last syllable. */
    private int advance(String spelling, int position, int syllable) {
        for (String part : spelling.split(" ")) {
            Lock letter;
            while ((letter = lockAtPosition(position)) != null && letter.isLiteral())
                position = afterBreak(letter.end);
            if (position == raw.length()) return -1;
            Lock lock = lockAtPosition(position);
            if (lock != null) {
                if (!lock.accepts(part)) return -1;
                position = lock.end;
            } else {
                String key = syllableDigits.get(part);
                if (key == null) return -1;
                for (int i = 0; i < key.length() && position < raw.length(); ++i) {
                    if (later.containsKey(position) || raw.charAt(position++) != key.charAt(i)) return -1;
                }
            }
            position = afterBreak(position);
        }
        return position;
    }

    private static final class Match {
        final String spelling;
        final int position, lastStart;

        Match(String spelling, int position, int lastStart) {
            this.spelling = spelling;
            this.position = position;
            this.lastStart = lastStart;
        }
    }

    /** Read only text Rime has already returned. For a generated sentence, look up its
     * longest matching dictionary phrases in order, e.g. 参考 + 这个. */
    private Match matchReading(String word) { return matchReading(word, null); }

    int matchedEnd(String word, String first) {
        Match match = matchReading(word, first);
        return match == null ? -1 : match.position;
    }

    // Same matchedEnd check, plus the number of untyped letters in the final syllable.
    // The bundled spellings use one digit per letter, with spaces between syllables.
    int correctionCompletion(String word) {
        // The bundled dictionary has one syllable per BMP character, also for a
        // sentence assembled from its phrases. Skip impossibly short prefix words.
        if (word.length() * longest < digitCount) return -1;
        Match match = matchReading(word);
        if (match == null || match.position != raw.length()) return -1;
        int letters = 0;
        for (int i = 0; i < match.spelling.length(); i++)
            if (match.spelling.charAt(i) != ' ') letters++;
        return letters - digitCount;
    }

    private Match matchReading(String word, String first) {
        return matchReading(word, first, false);
    }

    private Match matchReading(String word, String first, boolean requireUnique) {
        StringBuilder result = new StringBuilder();
        int position = 0, lastStart = 0;
        for (int start = 0; start < word.length();) {
            lastStart = start;
            int next = -1;
            for (int end = word.length(); end > start && next < 0; --end) {
                List<String> choices = readings.get(word.substring(start, end));
                if (choices == null) continue;
                String selected = null;
                int selectedEnd = -1;
                for (String spelling : choices) {
                    if (start == 0 && first != null && !spelling.equals(first)
                            && !spelling.startsWith(first + " ")) continue;
                    int after = advance(spelling, position, start);
                    if (after < 0) continue;
                    if (selected != null) return null;
                    selected = spelling;
                    selectedEnd = after;
                    if (!requireUnique) break;
                }
                if (selected != null) {
                    if (result.length() > 0) result.append(' ');
                    result.append(selected);
                    position = selectedEnd;
                    next = end;
                }
            }
            if (next < 0) return null;
            start = next;
        }
        return result.length() == 0 ? null : new Match(result.toString(), position, lastStart);
    }

    String lastWord(String word) {
        if (readings.containsKey(word)) return word;
        Match match = matchReading(word);
        return match == null ? null : word.substring(match.lastStart);
    }

    boolean fullWord(String word) {
        List<String> choices = readings.get(word);
        if (choices != null) for (String spelling : choices) if (matchesFull(spelling)) return true;
        return false;
    }

    String correctedKey(String word, String first) {
        if (isInitialWord(word)) return null;
        Match match = matchReading(word, first, true);
        return match != null && matchesFull(match.spelling) ? word + "\t" + match.spelling : null;
    }

    private String alternateKey(String word, ExpandedCandidates more) {
        if (more == null || more.extraEnds.getOrDefault(word, -1) != raw.length()) return null;
        String code = digitsFor(more.main);
        if (code == null) return null;
        String first = null;
        for (ExpandedCandidates.Hit hit : more.hits()) {
            if (!hit.word.equals(word) || hit.end != raw.length()) continue;
            if (hit.first.equals(more.main) || !code.equals(digitsFor(hit.first))
                    || (first != null && !first.equals(hit.first))) return null;
            first = hit.first;
        }
        return first == null ? null : correctedKey(word, first);
    }

    String frequencyKey(String word, ExpandedCandidates more) {
        if (more != null && Arrays.asList(more.corrections).contains(word)) return more.correctionKeys.get(word);
        if (isLiteral() || inFallback() || word.isEmpty() || word.length() > 6 || !commonHan(word)
                || isInitialWord(word)) return null;
        List<String> choices = readings.get(word);
        if (choices == null) return alternateKey(word, more);
        Integer extra = more == null ? null : more.extraEnds.get(word);
        String unique = null;
        for (String spelling : choices) {
            int end = advance(spelling, 0, 0);
            if (end <= 0) continue;
            // A competing completion or another possible partial consumption is ambiguous.
            if (unique != null || (extra != null && end != extra)) return null;
            if (!fullyTyped(spelling, end)) return null;
            unique = word + "\t" + spelling;
        }
        return unique;
    }

    // A full match needs both the selected syllables and every physical key.
    // advance() alone also accepts completions and partial letter locks.
    private boolean fullyTyped(String spelling, int end) {
        int at = 0;
        for (int i = 0; i < spelling.length(); i++) {
            char ch = spelling.charAt(i);
            if (ch == ' ') {
                at = afterBreak(at);
                continue;
            }
            if (at >= end || raw.charAt(at++) != "22233344455566677778889999".charAt(ch - 'a'))
                return false;
        }
        return afterBreak(at) == end;
    }

    // A learned syllable may consume a prefix, including its trailing manual break.
    int fullyTypedEnd(String spelling) {
        if (empty() || isLiteral() || inFallback()) return -1;
        int end = advance(spelling, 0, 0);
        return end > 0 && fullyTyped(spelling, end) ? end : -1;
    }

    boolean matchesFull(String spelling) {
        return fullyTypedEnd(spelling) == raw.length();
    }

    String digits() { return raw.toString().replace("'", ""); }

    int learnedEnd(int length) {
        if (length == digitCount && locks.isEmpty()) return raw.length();
        int end = 0;
        while (length > 0 && end < raw.length()) {
            if (raw.charAt(end++) != '\'') length--;
        }
        if (length != 0) return -1;
        for (Lock lock : locks) {
            // Learned codes are indexed by the original keys, including the replaced one.
            if (isStripDigit(lock.syllable)) return -1;
            if (lock.end < end) continue;
            if (lock.end > end) return -1;
            break;
        }
        return afterBreak(end);
    }

    private String reading(String word) {
        Match match = matchReading(word);
        return match == null ? null : match.spelling;
    }

    String display(String[] words, ExpandedCandidates more, boolean loading, List<String> pins) {
        // Keep the single-key preview in sync with an explicitly ranked reading.
        if (loading && !pins.isEmpty() && allowsInitialFallback()) {
            for (String pin : pins) {
                String spelling = reading(pin);
                if (spelling == null) {
                    String fallback = initialFallback.pinnedReading(raw, firstInitial, pin);
                    if (fallback != null) return fallback;
                } else if (raw.length() == 1) return spelling.substring(0, 1);
            }
        }
        return display(words, more);
    }

    String display(String[] words, ExpandedCandidates more) {
        // Custom words can have unrelated dictionary readings. Keep the raw split editable.
        if (more != null && words != null && words.length > 0 && more.customExact.contains(words[0]))
            return displayTail(lockedPrefix(false), tailStart(), false);
        // A corrected word describes a different code. Keep the original split editable.
        if (more != null && (more.correctionsFolded || (words != null && words.length > 0
                && Arrays.asList(more.corrections).contains(words[0]))))
            return displayTail(lockedPrefix(false), tailStart(), false);
        return display(words);
    }

    String display(String[] words) {
        if (isLiteral()) return literal.toString();
        if (words == null || words.length == 0) return display();
        if (generated.containsKey(words[0])) return generated.get(words[0]);
        String key = shortcutKey();
        String mixed = key == null ? null : abbreviations.display(key, words[0]);
        if (mixed != null) return mixed;
        Match match = matchReading(words[0]);
        // A short first candidate may cover only a prefix of a long composition.
        if (match != null) {
            if (match.position < tailStart()) return display();
            StringJoiner prefix = new StringJoiner("'");
            int pos = 0;
            for (String part : match.spelling.split(" ")) {
                Lock lock = lockAtPosition(pos);
                while (lock != null && lock.isLiteral()) {
                    prefix.add(lock.syllable);
                    pos = afterBreak(lock.end);
                    lock = lockAtPosition(pos);
                }
                int end = keyEnd(pos, part, lock);
                prefix.add(lock == null ? part.substring(0, end - pos) : lock.syllable);
                pos = afterBreak(end);
            }
            // Preserve the candidate reading for one ambiguous syllable (e.g. 334 = de/dei).
            int end = raw.length() - (trailingBreak() ? 1 : 0);
            if (lockedCount() == 0 && match.position < end && spellings.containsKey(raw.substring(0, end)))
                return prefix + (trailingBreak() ? "'" : "");
            return displayTail(prefix, match.position, false);
        }
        if (isInitialWord(words[0])) return wordInitials(words[0]);
        return displayInitials();
    }

    // Several readings may share a word. Only show initials matching these keys.
    private String wordInitials(String word) {
        Readings choices = readings.get(word);
        if (choices == null) return displayInitials();
        readings:
        for (String spelling : choices) {
            String[] parts = spelling.split(" ");
            if (parts.length != digitCount) continue;
            StringJoiner letters = new StringJoiner("'");
            for (int i = 0; i < parts.length; ++i) {
                if (InitialFallback.keyOf(parts[i].charAt(0)) != raw.charAt(i)) continue readings;
                letters.add(parts[i].substring(0, 1));
            }
            return letters.toString();
        }
        return displayInitials();
    }

    /** Commit a candidate's matched prefix and retain any untouched raw keys. */
    String consumeCandidate(String word) { return consumeCandidate(word, null); }

    int rawLength() { return raw.length(); }

    int consumptionEnd(String word, ExpandedCandidates expanded) {
        if (generated.containsKey(word) || isInitialWord(word)) return raw.length();
        Integer end = expanded == null ? null : expanded.extraEnds.get(word);
        int position = end != null ? end : matchedEnd(word, null);
        return position <= 0 ? raw.length() : position;
    }

    String consumeCandidate(String word, ExpandedCandidates expanded) {
        return consumeTo(consumptionEnd(word, expanded));
    }

    String consumeTo(int position) {
        if (position <= 0 || position >= raw.length()) {
            clear();
            return "";
        }
        segmented = true;
        raw.delete(0, position); // advance() already includes a following manual break.
        int consumed = 0;
        for (Lock lock : locks) {
            if (lock.end <= position) consumed++;
            else lock.end -= position;
        }
        locks.subList(0, consumed).clear();
        if (!later.isEmpty()) {
            List<Lock> remaining = new ArrayList<>(later.tailMap(position).values());
            later.clear();
            for (Lock lock : remaining) {
                lock.end -= position;
                later.put(lock.end - 1, lock);
            }
            promoteLetters();
        }
        digitCount = 0;
        for (int i = 0; i < raw.length(); ++i)
            if (raw.charAt(i) >= '2' && raw.charAt(i) <= '9') digitCount++;
        return input();
    }

    /** Temporary display while the asynchronous lookup is pending. */
    String display() {
        if (isLiteral()) return literal.toString();
        if (inFallback()) return generated.values().iterator().next();
        return displayTail(lockedPrefix(false), tailStart(), true);
    }

    private String initialAt(int position) {
        Lock fixed = later.get(position);
        if (fixed != null) return fixed.syllable;
        char digit = raw.charAt(position);
        char letter = position == 0 && firstInitial != 0 ? firstInitial : initialFallback.firstLetter(digit);
        return String.valueOf(letter != 0 ? letter : InitialFallback.letters(digit).charAt(0));
    }

    private String displayInitials() {
        StringJoiner result = lockedPrefix(false);
        int start = tailStart();
        for (int i = start; i < raw.length(); i++) {
            if (raw.charAt(i) != '\'') result.add(initialAt(i));
        }
        return result.toString() + (start < raw.length() || trailingBreak() ? "'" : "");
    }

    private String displayTail(StringJoiner result, int position, boolean preview) {
        boolean endsInInitial = false;
        while (position < raw.length()) {
            if (raw.charAt(position) == '\'') {
                position++;
                continue;
            }
            Integer next = later.ceilingKey(position);
            if (next != null && next == position) {
                result.add(later.get(position++).syllable);
                endsInInitial = false;
                continue;
            }
            int length = Math.min(longest, (next == null ? raw.length() : next) - position);
            List<String> group = null;
            while (length > 0) {
                group = spellings.get(raw.substring(position, position + length));
                if (group != null) break;
                length--;
            }
            // With no syllable at the start of an unbroken code, preview the whole
            // code by rank. Otherwise a suffix such as 52 in 55552 would become la.
            if (preview && group == null && position == 0 && later.isEmpty() && raw.length() == digitCount) {
                // One key previews the first ordinary spelling without a fallback apostrophe.
                if (digitCount == 1 && initialFallback.firstLetter(raw.charAt(0)) != 0) {
                    List<String> choices = options();
                    if (!choices.isEmpty()) return choices.get(0).substring(0, 1);
                }
                return displayInitials();
            }
            endsInInitial = group == null;
            result.add(endsInInitial ? initialAt(position) : group.get(0));
            position += Math.max(1, length);
        }
        return result.toString() + (endsInInitial || trailingBreak() ? "'" : "");
    }

    boolean empty() { return raw.length() == 0; }

    void clear() {
        initialKey = null;
        initialWords = null;
        segmented = false;
        pending = null;
        state = State.PINYIN;
        literal.setLength(0);
        Arrays.fill(remembered, (char) 0);
        later.clear();
        resetFallback();
        raw.setLength(0);
        digitCount = 0;
        locks.clear();
    }
}
