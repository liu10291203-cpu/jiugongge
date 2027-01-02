package app.jiugong.ime;

import android.util.AtomicFile;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

final class WordFrequency {
    static final String ENABLED = "learn_frequency";
    static final int LIMIT = 5000;
    private static final int[] CAPS = {LIMIT, 500, 3000, 500};
    private static final int FORMAT = 2, PERSONAL = 3, FEEDBACK = 4, VOCABULARY = 5;
    private PersonalMemory memory = new PersonalMemory();
    private java.util.function.Supplier<Set<String>> protectedWords = Collections::emptySet;

    synchronized void protect(java.util.function.Supplier<Set<String>> source) { protectedWords = source; }

    synchronized void record(PersonalMemory.Block previous, PersonalMemory.Block block) {
        memory.record(previous, block, day());
        if (memory.terms.size() > PersonalMemory.TERMS || memory.edges.size() > PersonalMemory.EDGES)
            memory.trim(protectedWords.get());
        changed();
    }

    synchronized List<PersonalMemory.Path> recall(String digits) {
        return recall(digits, "", "");
    }
    synchronized List<PersonalMemory.Path> recall(String digits, String before, String after) {
        List<PersonalMemory.Path> paths = memory.search(digits, day(), before, after);
        if (threshold > 1 && !paths.isEmpty()) paths.removeIf(path -> {
            Entry spelling = rows.get(path.key), exact = rows.get(path.word + "\t" + digits);
            return spelling != null && spelling.count < threshold || exact != null && exact.count < threshold;
        });
        return paths;
    }
    synchronized EditFeedback.Row feedback(EditFeedback.Row prior, String digits, String from,
                                            String to, String reading) {
        memory.edits.undo(prior);
        EditFeedback.Row row = memory.edits.add(digits,from,to,reading,day());
        changed();
        return row;
    }
    synchronized Map<String,Double> feedbackScores(String digits) {
        return memory.edits.scores(digits, day());
    }
    synchronized void retractFeedback(EditFeedback.Row prior) {
        memory.edits.undo(prior);
        changed();
    }
    void clearFeedback() {
        synchronized (this) { memory.edits.clear(); changed(); }
        if (onManage != null) onManage.run();
    }
    synchronized int edgeCount() { return memory.edges.size(); }
    synchronized int nodeCount() { return memory.terms.size(); }
    void clearMemory() {
        synchronized (this) {
            PersonalMemory old = memory;
            memory = new PersonalMemory();
            memory.edits.merge(old.edits, 0);
            memory.promoted.putAll(old.promoted);
            changed();
        }
        if (onManage != null) onManage.run();
    }
    private static final int MAX_WRITE_ATTEMPTS = 3;
    private static final Pattern VALID = Pattern.compile("[一-鿿]{1,6}\\t[a-z]{1,6}( [a-z]{1,6}){0,5}");
    private static final Pattern ENGLISH = Pattern.compile("[A-Za-z]{2,32}");
    private static final Pattern LEARNABLE = Pattern.compile("[a-z]{2,32}");
    private static final Pattern HAN = Pattern.compile("[一-鿿]{1,6}");
    private static final Pattern SENTENCE = Pattern.compile("[一-鿿]{1,64}");
    // One English word plus Han, or at least two adjacent English words.
    private static final Pattern WITH_ENGLISH = Pattern.compile(
            "(?=.*[A-Za-z]{2})(?=.*[一-鿿])[一-鿿A-Za-z]{3,64}|[A-Za-z]{4,64}");
    private static final Pattern EXACT = Pattern.compile("[2-9]{1," + Composition.MAX_DIGITS + "}");
    private static final Pattern CODE = Pattern.compile("[2-9]{1,36}");
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "frequency-writer");
        thread.setDaemon(true);
        return thread;
    });
    private static WordFrequency shared;
    private final AtomicFile file;
    private final LongSupplier clock;
    private final TreeMap<String, Entry> rows = new TreeMap<>();
    private final Map<String, Long> recent = new HashMap<>();
    private final int[] sizes = new int[CAPS.length];
    private Map<String, List<Entry>> byDigits;
    // The file has no settings. A startup size check can precede the first configured lookup.
    private int checkedDay = -1, threshold, version;
    private long useOrder;
    private boolean pending, writing;
    private Runnable onManage, onDataBoundary;

    static WordFrequency get(File directory) { return get(directory, System::currentTimeMillis); }

    static WordFrequency get(File directory, LongSupplier clock) {
        if (shared == null || !shared.file.getBaseFile().getParentFile().equals(directory))
            shared = new WordFrequency(directory, clock);
        return shared;
    }

    WordFrequency(File directory) { this(directory, System::currentTimeMillis); }

    WordFrequency(File directory, LongSupplier clock) {
        this.clock = clock;
        file = new AtomicFile(new File(directory, "frequency.bin"));
        try (DataInputStream data = new DataInputStream(new BufferedInputStream(file.openRead()))) {
            String first = data.readUTF();
            if (first.isEmpty()) {
                int format = data.readInt();
                if (format != FORMAT && format != PERSONAL && format != FEEDBACK && format != VOCABULARY) throw new IOException();
                readRows(data, rows, null, true);
                if (format >= PERSONAL) memory = readPersonal(data, rows);
                if (format >= FEEDBACK) memory.edits.read(data);
                if (format == VOCABULARY) {
                    int n = data.readInt();
                    if (n < 0 || n > PersonalMemory.TERMS) throw new IOException();
                    for (int i=0; i<n; i++) {
                        String word = data.readUTF(), reading = data.readUTF();
                        if (!PersonalMemory.wordEntry(word,reading) || memory.promoted.containsKey(word))
                            throw new IOException();
                        memory.addWord(word,reading);
                    }
                }
            } else {
                String key = first;
                for (;;) {
                    int last = key.lastIndexOf('\t');
                    if (last > key.indexOf('\t')) key = key.substring(0, last);
                    int count = data.readInt();
                    if (count <= 0 || rows.size() >= LIMIT || !valid(key)) throw new IOException();
                    rows.put(key, new Entry(key, Kind.TERM, count, Math.min(count, 10), day(), -1, 0, 0));
                    if (data.available() == 0) break;
                    key = data.readUTF();
                }
            }
            if (data.read() != -1) throw new IOException();
        } catch (IOException ignored) {
            rows.clear();
            memory = new PersonalMemory();
        }
        for (Entry entry : rows.values()) sizes[entry.pool()]++;
        useOrder = rows.size();
    }

    int day() { return (int) (clock.getAsLong() / 86_400_000L); }
    static boolean han(String text) { return text != null && HAN.matcher(text).matches(); }
    static boolean isEnglish(String text) { return text != null && ENGLISH.matcher(text).matches(); }
    static boolean learnableEnglish(String text) { return text != null && LEARNABLE.matcher(text).matches(); }

    static String englishDigits(String word) {
        StringBuilder code = new StringBuilder(word.length());
        for (int index = 0; index < word.length(); index++)
            code.append(InitialFallback.keyOf(Character.toLowerCase(word.charAt(index))));
        return code.toString();
    }

    // Only literal-digit TERM keys can exceed the six-character spelling and context limits.
    private static boolean validSentence(String word, String digits) {
        return word != null && word.length() <= 64
                && (SENTENCE.matcher(word).matches() || WITH_ENGLISH.matcher(word).matches())
                && digits != null && EXACT.matcher(digits).matches();
    }

    // Keep a verified old spelling whenever it represents the physical keys exactly.
    // Otherwise TERM can carry the literal digits in the same UTF field.
    static String selectionKey(String word, String digits, String spelling) {
        if (!validSentence(word, digits)) return null;
        if (spelled(spelling) && spelling.startsWith(word + "\t")
                && digits.equals(readingDigits(spelling.substring(word.length() + 1)))) return spelling;
        return word + "\t" + digits;
    }

    static boolean englishSentence(String word) { return WITH_ENGLISH.matcher(word).matches(); }

    static String readingDigits(String reading) {
        return EXACT.matcher(reading).matches() ? reading : englishDigits(reading.replace(" ", ""));
    }

    static boolean valid(String key) {
        if (key == null) return false;
        int tab = key.indexOf('\t');
        if (tab < 0) return learnableEnglish(key);
        return spelled(key) || validSentence(key.substring(0, tab), key.substring(tab + 1));
    }

    static boolean spelled(String key) {
        if (key == null || !VALID.matcher(key).matches()) return false;
        int syllables = 1;
        for (int index = 0; index < key.length(); index++) if (key.charAt(index) == ' ') syllables++;
        return syllables == key.indexOf('\t');
    }

    enum Kind {
        TERM("常用词频"), AUTO("自动造词"), PAIR("搭配联想"), DOWN("已降权");
        final String label;
        Kind(String label) { this.label = label; }
    }

    static final class Entry {
        final String key, word, reading, digits, before;
        final Kind kind;
        final int count, day, born, hits, immuneUntil;
        final double weight;
        final long lastUse;
        // Old files only have a last-use day. Split subsequent uses into daily
        // buckets so one new selection cannot renew an entire expired history.
        private Map<Integer,Integer> uses;

        private Map<Integer,Integer> days() {
            return uses == null ? Collections.singletonMap(day, count) : uses;
        }
        double active(int today) {
            if (kind == Kind.PAIR) return count;
            double value = 0;
            for (Map.Entry<Integer,Integer> bucket : days().entrySet()) {
                int age = Math.max(0, today - bucket.getKey());
                if (age < 90) value += bucket.getValue() * Math.pow(.5, age / 60.0);
            }
            return value;
        }
        Entry updated(Entry old) {
            if (old != null && (kind == Kind.AUTO || kind == Kind.TERM)) {
                uses = new TreeMap<>();
                old.days().forEach((when, n) -> { if (day - when < 90) uses.put(when, n); });
                if (count > old.count) uses.merge(day, count - old.count, Integer::sum);
                if (uses.size() == 1 && Objects.equals(uses.get(day), count)) uses = null;
            }
            return this;
        }

        Entry(String key, Kind kind, int count, double weight, int day, int born, int hits, int immuneUntil) {
            this(key, kind, count, weight, day, born, hits, immuneUntil, 0);
        }

        Entry(String key, Kind kind, int count, double weight, int day, int born, int hits, int immuneUntil, long lastUse) {
            this.lastUse = lastUse;
            this.key = key;
            this.kind = kind;
            this.count = count;
            this.weight = weight;
            this.day = day;
            this.born = born;
            this.hits = hits;
            this.immuneUntil = immuneUntil;
            int split = key.indexOf('\t');
            before = kind == Kind.PAIR ? key.substring(1, split) : null;
            if (kind == Kind.PAIR || kind == Kind.DOWN) {
                word = key.substring(split + 1);
                reading = "";
                digits = kind == Kind.DOWN ? key.substring(1, split) : "";
            } else {
                word = split < 0 ? key : key.substring(0, split);
                reading = split < 0 ? "" : key.substring(split + 1);
                digits = split < 0 ? englishDigits(word) : readingDigits(reading);
            }
        }

        boolean concerns(String text) { return text.equals(word) || text.equals(before); }
        boolean exact() { return kind == Kind.TERM && reading.equals(digits); }
        boolean english() { return kind == Kind.TERM && reading.isEmpty(); }
        boolean draft() { return born >= 0; }
        boolean counted() { return !draft() && (kind == Kind.TERM || kind == Kind.AUTO); }
        Entry shift(int days) {
            if (days == 0) return this;
            Entry result = new Entry(key, kind, count, weight, Math.max(0, day + days),
                    draft() ? Math.max(0, born + days) : -1, hits, immuneUntil == 0 ? 0 : Math.max(0, immuneUntil + days), lastUse);
            if (uses != null) {
                result.uses = new TreeMap<>();
                uses.forEach((when, n) -> result.uses.merge(Math.max(0, when + days), n, Integer::sum));
            }
            return result;
        }
        boolean same(Entry other) {
            return other != null && kind == other.kind && count == other.count && weight == other.weight
                    && days().equals(other.days()) && day == other.day && born == other.born && hits == other.hits && immuneUntil == other.immuneUntil;
        }
        int pool() { return (kind == Kind.PAIR ? 2 : 0) + (draft() ? 1 : 0); }
        double effective(int today) {
            double half = kind == Kind.DOWN || kind == Kind.PAIR ? 30 : 60;
            return weight * Math.pow(2, -Math.max(0, today - day) / half);
        }
        int tier(int today) { return (int) Math.ceil(effective(today) - 0.5); }
        Entry promoted() { return new Entry(key, kind, count, weight, day, -1, hits, immuneUntil, lastUse).updated(this); }
        String title(int today) {
            String label = kind.label + (draft() ? "·草稿" : "");
            if (kind == Kind.DOWN) return word + "  ·  " + label + (immuneUntil > today ? " · 保护中" : " " + tier(today) + " 档");
            return (before == null ? word : before + " → " + word) + "  ·  " + label + "  " + count + " 次"
                    + (reading.isEmpty() ? "" : "\n" + reading);
        }
    }

    private void remove(String key) {
        Entry old = rows.remove(key);
        if (old != null) sizes[old.pool()]--;
        recent.remove(key);
    }

    private void put(Entry entry) {
        Entry old = rows.put(entry.key, entry);
        if (old != null) sizes[old.pool()]--;
        sizes[entry.pool()]++;
    }

    private void trim(int today) {
        for (int pool = 0; pool < CAPS.length; pool++) {
            if (sizes[pool] <= CAPS[pool]) continue;
            List<Entry> excess = new ArrayList<>();
            for (Entry entry : rows.values()) if (entry.pool() == pool) excess.add(entry);
            Set<String> keep = protectedWords.get();
            excess.sort(Comparator.comparing((Entry e) -> keep.contains(e.word))
                    .thenComparingInt(e -> e.day).thenComparingLong(e -> e.lastUse));
            int amount = sizes[pool] - CAPS[pool];
            for (int index = 0; index < amount; index++) remove(excess.get(index).key);
        }
    }

    synchronized void maintain(int minimum) {
        int today = day();
        if (today == checkedDay && threshold == minimum) return;
        checkedDay = today;
        threshold = minimum;
        byDigits = null;
        boolean dirty = false;
        for (Entry entry : new ArrayList<>(rows.values())) {
            if (entry.immuneUntil > today) continue;
            if ((entry.draft() && today - entry.born >= 14) || !entry.counted() && entry.effective(today) < 0.10
                    || (entry.kind == Kind.DOWN && entry.tier(today) == 0 && entry.hits == 0)) {
                remove(entry.key);
                dirty = true;
            } else if (threshold > 0 && entry.kind == Kind.AUTO && entry.draft() && entry.count >= threshold) {
                put(entry.promoted());
                dirty = true;
            }
        }
        if (dirty) { trim(today); changed(); }
    }

    synchronized int size() { maintain(threshold); return rows.size(); }
    synchronized int count(String key) {
        maintain(threshold);
        Entry entry = rows.get(key);
        return entry == null ? 0 : entry.count;
    }

    synchronized List<Entry> entries() {
        maintain(threshold);
        List<Entry> result = new ArrayList<>(rows.values());
        result.sort(Comparator.comparingInt((Entry entry) -> entry.count).reversed());
        return result;
    }

    synchronized List<Entry> matches(Composition composition, int minimum) {
        maintain(minimum);
        if (byDigits == null) {
            byDigits = new HashMap<>();
            for (Entry entry : rows.values()) {
                if (entry.kind == Kind.DOWN || entry.kind == Kind.PAIR || entry.draft()
                        || entry.count < minimum) continue;
                byDigits.computeIfAbsent(entry.digits, ignored -> new ArrayList<>()).add(entry);
            }
        }
        String digits = composition.digits();
        List<Entry> result = new ArrayList<>(byDigits.getOrDefault(digits, Collections.emptyList()));
        for (int length = 1; length <= 6 && length < digits.length(); length++) {
            List<Entry> prefix = byDigits.get(digits.substring(0, length));
            if (prefix != null) for (Entry entry : prefix) if (!entry.exact() && entry.word.length() == 1) result.add(entry);
        }
        return result;
    }

    private boolean distinct(String key) {
        long now = clock.getAsLong();
        Long last = recent.get(key);
        if (last != null && now >= last && now - last < 600_000) return false;
        recent.put(key, now);
        return true;
    }

    synchronized Entry add(String key) { return add(key, null); }
    synchronized Entry add(String key, String whole) {
        learn(key, whole, 6, true, null, null, Math.max(1, threshold));
        return key == null ? null : rows.get(key);
    }

    // The same text may first arrive from a decoder reading and later from a
    // staged sentence, or vice versa. Reuse its TERM count in either direction.
    synchronized Map<String,String> promoted() { return new LinkedHashMap<>(memory.promoted); }
    synchronized boolean automaticWord(String key) {
        Entry row = rows.get(key);
        return row != null && row.kind == Kind.AUTO;
    }
    synchronized void removePromoted(String word) { if (memory.removeWord(word)) changed(); }
    synchronized Map<String,String> vocabulary(String digits) {
        Map<String,String> result = new LinkedHashMap<>();
        for (String word : memory.vocabulary(digits)) {
            Entry term = rows.get(word+"\t"+digits);
            if (term == null) term = rows.get(word+"\t"+memory.promoted.get(word));
            if (term != null && term.count < threshold) continue;
            if (!down(digits,word)) result.put(word,memory.promoted.get(word));
        }
        return result;
    }
    private boolean down(String digits, String word) {
        return tier(digits,word)>0 || memory.edits.scores(digits,day()).getOrDefault(word,0.0) <= -.25;
    }
    synchronized void promoteWord(String word, String reading, int minimum) {
        if (reading == null || !PersonalMemory.wordEntry(word,reading)
                || memory.promoted.containsKey(word)) return;
        String digits = readingDigits(reading);
        if (down(digits,word)) return;
        for (Entry entry : rows.subMap(word+"\t",word+"\n").values()) {
            if (entry.counted() && digits.equals(entry.digits) && entry.count >= minimum) {
                memory.addWord(word,reading);
                changed();
                return;
            }
        }
    }

    synchronized void learnSelection(String key, String whole, int position, boolean tapped,
                                     String previous, String next, int minimum) {
        if (valid(key) && key.indexOf('\t') > 0) {
            int tab = key.indexOf('\t');
            String text = key.substring(0, tab);
            String digits = readingDigits(key.substring(tab + 1));
            Entry selected = rows.get(key);
            for (Entry term : rows.subMap(text + "\t", text + "\n").values()) {
                if (term.kind != Kind.TERM || !digits.equals(term.digits)) continue;
                // AUTO has its own explicit-hit counter, even when TERM supplies the frequency.
                if (selected != null && selected.kind == Kind.AUTO && tapped && position > 1)
                    learn(selected.key, null, position, true, null, null, minimum);
                key = term.key;
                if (key.equals(whole)) whole = null;
                break;
            }
        }
        learn(key, whole, position, tapped, previous, next, minimum);
    }

    synchronized void learn(String key, String whole, int position, boolean tapped, String previous, String next, int minimum) {
        maintain(minimum);
        int today = checkedDay;
        boolean dirty = false;
        double gain = !tapped || position <= 1 ? 0.1 : position <= 5 ? 0.5 : 1;
        if (valid(key)) {
            Entry old = rows.get(key);
            // A committed TERM counts once even for space or the first candidate.
            // Leave AUTO's explicit-hit counter and English confirmation policy intact.
            boolean active = tapped && position > 1 || key.indexOf('\t') >= 0
                    && (old == null || old.kind == Kind.TERM);
            if (active || (old != null && tapped && old.day != today)) {
                int count = old == null ? 0 : old.count;
                double weight = old == null ? 0 : old.effective(today);
                boolean auto = old != null && old.kind == Kind.AUTO;
                int hits = auto ? old.hits : 0;
                if (active) {
                    if (count < Integer.MAX_VALUE) count++;
                    weight = Math.min(10, Math.max(0.25, weight + gain));
                    if (auto && !old.draft()) hits = Math.min(5, hits + 1);
                }
                put(new Entry(key, auto ? Kind.AUTO : Kind.TERM, count, weight, today,
                        auto && old.draft() && count < minimum ? old.born : -1, hits, 0, ++useOrder).updated(old));
                dirty = true;
            }
        }
        if (spelled(whole) && whole.indexOf('\t') >= 2 && distinct(whole)) {
            increment(whole, Kind.AUTO, minimum, today, gain);
            dirty = true;
        }
        if (han(previous) && han(next)) {
            String pair = "@" + previous + "\t" + next;
            if (distinct(pair)) {
                increment(pair, Kind.PAIR, "的了在是我你".contains(previous) && previous.length() == 1 ? 5 : 3, today, gain);
                List<Entry> active = pairs(previous);
                if (active.size() > 5) remove(Collections.min(active, Comparator.comparingDouble(entry -> entry.effective(today))).key);
                dirty = true;
            }
        }
        if (dirty) { trim(today); changed(); }
    }

    private void increment(String key, Kind kind, int minimum, int today, double gain) {
        Entry old = rows.get(key);
        if (old != null && old.kind == Kind.TERM && old.count >= minimum) kind = Kind.TERM;
        int count = old == null ? 1 : old.count == Integer.MAX_VALUE ? old.count : old.count + 1;
        double weight = old == null ? Math.max(0.25, gain) : Math.min(10, old.effective(today) + gain);
        int born = count >= minimum ? -1 : old == null ? today : old.born;
        put(new Entry(key, kind, count, weight, today, born, old == null ? 0 : old.hits, 0, ++useOrder).updated(old));
    }

    private List<Entry> pairs(String previous) {
        String prefix = "@" + previous + "\t";
        List<Entry> active = new ArrayList<>();
        for (Entry entry : rows.subMap(prefix, prefix + '\uffff').values()) if (!entry.draft()) active.add(entry);
        return active;
    }

    synchronized List<Entry> matchingPairs(String previous, int minimum) {
        if (!han(previous)) return Collections.emptyList();
        maintain(minimum);
        List<Entry> active = pairs(previous);
        active.removeIf(entry -> entry.count < minimum);
        return active;
    }

    synchronized Map<String, Double> associations(String previous) {
        if (!han(previous)) return Collections.emptyMap();
        maintain(threshold);
        List<Entry> active = pairs(previous);
        double total = 0;
        for (Entry entry : active) total += entry.effective(checkedDay);
        Map<String, Double> scores = new HashMap<>();
        for (Entry entry : active) {
            double weight = entry.effective(checkedDay);
            if (weight < 0.25) continue;
            double probability = (weight + 1) / (total + 5);
            scores.put(entry.word, Math.min(8, 5 * Math.log1p(weight) * probability));
        }
        return scores;
    }

    private static String penalty(String digits, String word) { return "-" + digits + "\t" + word; }

    synchronized int tier(String digits, String word) {
        Entry entry = rows.get(penalty(digits, word));
        return entry == null ? 0 : entry.tier(day());
    }

    synchronized Map<String, Integer> penalties(String digits) {
        String prefix = "-" + digits + "\t";
        Map<String, Integer> levels = new HashMap<>();
        for (Entry entry : rows.subMap(prefix, prefix + '\uffff').values()) {
            int level = entry.tier(day());
            if (level > 0) levels.put(entry.word, level);
        }
        return levels;
    }

    synchronized void correct(String digits, String word, boolean wrong) {
        if (!han(word) || !CODE.matcher(digits).matches()) return;
        maintain(threshold);
        String key = penalty(digits, word);
        if (!wrong) {
            String prefix = "-" + digits + "\t";
            for (Entry entry : new ArrayList<>(rows.subMap(prefix, prefix + '\uffff').values())) {
                if (entry.hits == 0 || entry.key.equals(key)) continue;
                if (entry.tier(checkedDay) == 0) remove(entry.key);
                else put(new Entry(entry.key, Kind.DOWN, entry.count, entry.weight, entry.day, -1, 0, 0));
                changed();
            }
        }
        Entry old = rows.get(key);
        if (old == null && !wrong || old != null && old.immuneUntil > checkedDay) return;
        int level = old == null ? 0 : old.tier(checkedDay);
        int hits = wrong ? 0 : old.hits + 1;
        int immune = hits >= 2 ? checkedDay + 30 : 0;
        level = wrong ? Math.min(3, level + 1) : immune > 0 ? 0 : Math.max(0, level - 1);
        put(new Entry(key, Kind.DOWN, level, level, checkedDay, -1, immune > 0 ? 0 : hits, immune));
        trim(checkedDay);
        changed();
    }

    synchronized void forget(String key) { deleteRows(key); }

    // Candidate actions identify the displayed text, while the store may have
    // several readings, automatic phrase rows, correction rows, and pairs for
    // that same text. Remove every learning row belonging to the text so a
    // forgotten candidate immediately behaves like an unlearned one.
    synchronized boolean hasLearning(String word) {
        maintain(threshold);
        if (word == null || word.isEmpty()) return false;
        for (Entry entry : rows.values()) if (entry.concerns(word)) return true;
        return memory.contains(word);
    }

    List<Entry> forgetWord(String word) {
        if (word == null || word.isEmpty()) return Collections.emptyList();
        List<Entry> removed = new ArrayList<>();
        synchronized (this) {
            maintain(threshold);
            for (Entry entry : rows.values()) if (entry.concerns(word)) removed.add(entry);
            PersonalMemory forgotten = memory.forget(word);
            if (removed.isEmpty() && forgotten.terms.isEmpty() && forgotten.edges.isEmpty() && forgotten.edits.size() == 0 && forgotten.promoted.isEmpty()) return removed;
            for (Entry entry : removed) remove(entry.key);
            changed();
        }
        if (onManage != null) onManage.run();
        return removed;
    }

    private static final class Deletion extends ArrayList<Entry> {
        PersonalMemory links;
    }
    private List<Entry> deleteRows(String key) {
        Deletion removed = new Deletion();
        if (key == null) return removed;
        Entry target = rows.get(key);
        if (target != null) removed.add(target);
        if (target == null || target.kind != Kind.PAIR) {
            String word = target != null ? target.word : key.split("\t")[0];
            if (target == null && memory.contains(word) || target != null && (target.counted() || target.kind == Kind.DOWN)) {
                removed.links = memory.forget(word);
            }
            for (Entry entry : rows.values()) {
                if (entry.kind == Kind.PAIR && (word.equals(entry.before) || word.equals(entry.word))) removed.add(entry);
            }
        }
        for (Entry entry : removed) remove(entry.key);
        if (!removed.isEmpty() || removed.links != null) changed();
        return removed;
    }

    void onManage(Runnable listener) { onManage = listener; }

    List<Entry> delete(String key) {
        List<Entry> removed;
        synchronized (this) { removed = deleteRows(key); }
        if (onManage != null) onManage.run();
        return removed;
    }

    void restore(Entry entry) { restore(Collections.singletonList(entry)); }

    void restore(List<Entry> removed) {
        synchronized (this) {
            for (Entry entry : removed) if (!rows.containsKey(entry.key)) put(entry);
            if (removed instanceof Deletion && ((Deletion) removed).links != null) {
                memory.restore(((Deletion) removed).links);
                memory.trim(protectedWords.get());
            }
            trim(day());
            changed();
        }
        if (onManage != null) onManage.run();
    }

    void clear() {
        synchronized (this) {
            rows.clear();
            memory = new PersonalMemory();
            recent.clear();
            Arrays.fill(sizes, 0);
            changed();
        }
        if (onManage != null) onManage.run();
    }

    private static void writeRows(DataOutputStream data, Collection<Entry> entries) throws IOException {
        data.writeInt(entries.size());
        for (Entry entry : entries) {
            data.writeUTF(entry.key);
            data.writeByte(entry.kind.ordinal());
            data.writeInt(entry.count);
            data.writeDouble(entry.weight);
            data.writeInt(entry.day);
            data.writeInt(entry.born);
            data.writeByte(entry.hits);
            data.writeInt(entry.immuneUntil);
        }
    }

    private static void readRows(DataInputStream data, Map<String, Entry> result, Boolean pairs, boolean internal) throws IOException {
        int size = data.readInt();
        if (size < 0 || size > 9000) throw new IOException();
        for (int index = 0; index < size; index++) {
            String key = data.readUTF();
            int type = data.readUnsignedByte();
            if (type >= Kind.values().length) throw new IOException();
            Kind kind = Kind.values()[type];
            if (pairs != null && pairs != (kind == Kind.PAIR)) throw new IOException("学习分区错误");
            int count = data.readInt();
            double weight = data.readDouble();
            int day = data.readInt(), born = data.readInt(), hits = data.readUnsignedByte(), immune = data.readInt();
            if (kind == Kind.PAIR ? !key.matches("@[一-鿿]{1,6}\\t[一-鿿]{1,6}") : kind == Kind.DOWN
                    ? !key.matches("-[2-9]{1,36}\\t[一-鿿]{1,6}") : !valid(key) || kind == Kind.AUTO && (!spelled(key) || key.indexOf('\t') < 2))
                throw new IOException();
            if (count < 0 || !(weight >= 0 && weight <= 10) || day < 0 || born < -1 || born > day || hits > 5
                    || immune < 0 || !internal && born >= 0 || result.containsKey(key)
                    || day > 3650000 || immune > 3650030 || kind != Kind.DOWN && count == 0
                    || born >= 0 && kind != Kind.PAIR && kind != Kind.AUTO
                    || kind == Kind.DOWN && (weight > 3 || count > 3)) throw new IOException();
            result.put(key, new Entry(key, kind, count, weight, day, born, hits, immune, pairs == null ? index + 1 : 0));
        }
    }

    private static void writePersonal(DataOutputStream out, Collection<Entry> entries, PersonalMemory links) throws IOException {
        Map<String,Entry> sorted = new TreeMap<>();
        for (Entry entry : entries) sorted.put(entry.key, entry);
        Map<String,Integer> ids = new HashMap<>();
        for (Entry e : sorted.values()) {
            ids.put(e.key, ids.size());
            if (e.uses == null) continue;
            out.writeInt(ids.get(e.key));
            out.writeByte(e.uses.size());
            for (Map.Entry<Integer,Integer> use : e.uses.entrySet()) {
                out.writeInt(use.getKey()); out.writeInt(use.getValue());
            }
        }
        out.writeInt(-1);
        links.write(out, ids);
    }

    private static PersonalMemory readPersonal(DataInputStream in, Map<String,Entry> rows) throws IOException {
        List<String> keys = new ArrayList<>(new TreeSet<>(rows.keySet()));
        int previous = -1;
        for (int id; (id = in.readInt()) != -1; previous = id) {
            if (id <= previous || id >= keys.size()) throw new IOException();
            Entry entry = rows.get(keys.get(id));
            int length = in.readUnsignedByte();
            if (length > 90 || entry.kind != Kind.TERM && entry.kind != Kind.AUTO) throw new IOException();
            entry.uses = new TreeMap<>();
            long total = 0;
            for (int i = 0; i < length; i++) {
                int when = in.readInt(), n = in.readInt();
                if (when < 0 || when > entry.day || n <= 0 || (total += n) > entry.count
                        || entry.uses.put(when, n) != null) throw new IOException();
            }
        }
        return PersonalMemory.read(in, keys);
    }

    static final class Config {
        final boolean enabled;
        final int limit, minimum;
        Config(boolean enabled, int limit, int minimum) {
            this.enabled = enabled;
            this.limit = limit;
            this.minimum = minimum;
        }
    }

    static final class Snapshot {
        final int day;
        final Config config;
        final Map<String, Entry> records = new TreeMap<>();
        PersonalMemory memory = new PersonalMemory();

        Snapshot(int day, Config config) {
            this.day = day;
            this.config = config;
        }

        byte[] extension(boolean journal) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeInt(1);
            // Preserve historical terms which older readers reject as too cold.
            List<Entry> cold = new ArrayList<>(), included = new ArrayList<>();
            for (Entry e : records.values()) {
                if (!journal && (e.draft() || !e.counted() && e.effective(day) < .25)) continue;
                if (!journal && e.effective(day) < .25) cold.add(e);
                included.add(e);
            }
            writeRows(out, cold);
            writePersonal(out, included, memory);
            return bytes.toByteArray();
        }

        void extend(byte[] bytes) throws IOException {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readInt() != 1) throw new IOException("个人词库版本无效");
            Map<String,Entry> cold = new TreeMap<>();
            readRows(in, cold, false, false);
            for (Entry e : cold.values())
                if (!e.counted() || records.putIfAbsent(e.key, e) != null) throw new IOException();
            if (counts().size() > LIMIT) throw new IOException();
            memory = readPersonal(in, records);
            if (in.read() != -1) throw new IOException();
        }

        Snapshot portable() {
            Snapshot result = new Snapshot(day, config);
            for (Entry entry : records.values()) if (!entry.draft() && entry.effective(day) >= 0.25)
                result.records.put(entry.key, entry);
            return result;
        }

        Map<String, Integer> counts() {
            Map<String, Integer> result = new TreeMap<>();
            for (Entry entry : records.values()) if (entry.counted()) result.put(entry.key, entry.count);
            return result;
        }

        void addLegacy(Map<String, Integer> counts) {
            counts.forEach((key, count) -> records.putIfAbsent(key,
                    new Entry(key, Kind.TERM, count, Math.min(count, 10), day, -1, 0, 0)));
        }

        int trimMerged(Set<String> keep) {
            int before = records.size();
            List<Entry> ranked = new ArrayList<>(records.values());
            ranked.sort(Comparator.comparing((Entry entry) -> !keep.contains(entry.word))
                    .thenComparing(Comparator.comparingInt((Entry entry) -> entry.day).reversed())
                    .thenComparing(Comparator.comparingDouble((Entry entry) -> entry.effective(day)).reversed()));
            int[] sizes = new int[CAPS.length];
            Map<String, Integer> followers = new HashMap<>();
            for (Entry entry : ranked) {
                if (entry.kind == Kind.PAIR && !entry.draft() && followers.merge(entry.before, 1, Integer::sum) > 5
                        || ++sizes[entry.pool()] > CAPS[entry.pool()]) records.remove(entry.key);
            }
            return before - records.size();
        }

        byte[] encode() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(bytes);
            data.writeUTF("schema_version"); data.writeInt(FORMAT);
            data.writeUTF("exported_day"); data.writeInt(day);
            data.writeUTF("config"); data.writeBoolean(config.enabled); data.writeInt(config.limit); data.writeInt(config.minimum);
            List<Entry> terms = new ArrayList<>(), bigrams = new ArrayList<>();
            for (Entry entry : records.values()) (entry.kind == Kind.PAIR ? bigrams : terms).add(entry);
            data.writeUTF("terms"); writeRows(data, terms);
            data.writeUTF("bigrams"); writeRows(data, bigrams);
            return bytes.toByteArray();
        }

        static Snapshot decode(byte[] bytes, boolean internal) throws IOException {
            DataInputStream data = new DataInputStream(new ByteArrayInputStream(bytes));
            if (!data.readUTF().equals("schema_version") || data.readInt() != FORMAT || !data.readUTF().equals("exported_day"))
                throw new IOException("学习版本无效");
            int day = data.readInt();
            if (day < 0 || day > 3650000 || !data.readUTF().equals("config")) throw new IOException("学习日期无效");
            int flag = data.readUnsignedByte();
            Config config = new Config(flag == 1, data.readInt(), data.readInt());
            if (flag > 1 || config.limit < 0 || config.limit > 50 || config.minimum < 1 || config.minimum > 10)
                throw new IOException("学习配置无效");
            Snapshot result = new Snapshot(day, config);
            if (!data.readUTF().equals("terms")) throw new IOException();
            readRows(data, result.records, false, internal);
            if (!data.readUTF().equals("bigrams")) throw new IOException();
            readRows(data, result.records, true, internal);
            if (data.read() != -1) throw new IOException();
            int[] sizes = new int[CAPS.length];
            for (Entry entry : result.records.values()) {
                if (++sizes[entry.pool()] > CAPS[entry.pool()] || !internal && entry.effective(day) < 0.25)
                    throw new IOException("学习条目无效");
            }
            return result;
        }

        List<Entry> at(int today) {
            List<Entry> result = new ArrayList<>();
            for (Entry entry : records.values()) result.add(entry.shift(today - day));
            return result;
        }
    }

    synchronized Snapshot snapshot(boolean enabled, int limit, int minimum) {
        maintain(minimum);
        Snapshot result = new Snapshot(checkedDay, new Config(enabled, limit, minimum));
        result.records.putAll(rows);
        result.memory = memory.copy();
        return result;
    }

    synchronized byte[] serialize(boolean enabled, int limit, int minimum) throws IOException {
        return snapshot(enabled, limit, minimum).portable().encode();
    }

    private void install(Collection<Entry> restored, int minimum) {
        rows.clear(); recent.clear(); Arrays.fill(sizes, 0);
        for (Entry entry : restored) put(entry);
        byDigits = null;
        threshold = minimum;
        checkedDay = -1;
    }

    synchronized Config deserialize(byte[] bytes) throws IOException {
        Snapshot restored = Snapshot.decode(bytes, false);
        install(restored.at(day()), restored.config.minimum);
        memory = new PersonalMemory();
        maintain(threshold);
        changed();
        return restored.config;
    }

    void replaceSync(Map<String, Integer> counts) throws IOException {
        if (counts.size() > LIMIT) throw new IOException("词频超出上限");
        for (Map.Entry<String, Integer> row : counts.entrySet())
            if (!valid(row.getKey()) || row.getValue() <= 0) throw new IOException("词频无效");
        Snapshot legacy = new Snapshot(day(), new Config(true, 5, 1));
        legacy.addLegacy(counts);
        replaceSync(legacy);
    }

    void replaceSync(Snapshot snapshot) throws IOException {
        Future<?> job = WRITER.submit(() -> {
            synchronized (this) {
                List<Entry> restored = snapshot.at(day());
                PersonalMemory next = new PersonalMemory();
                next.merge(snapshot.memory, day() - snapshot.day);
                next.index();
                write(restored, next);
                install(restored, snapshot.config.minimum);
                memory = next;
                pending = false;
                version++;
            }
            return null;
        });
        try { job.get(); }
        catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException(error);
        } catch (ExecutionException error) { throw new IOException("写入词频失败", error.getCause()); }
    }

    void onDataBoundary(Runnable listener) { onDataBoundary = listener; }

    void refreshAfterImport() {
        if (onDataBoundary != null) onDataBoundary.run();
        if (onManage != null) onManage.run();
    }

    private void changed() {
        byDigits = null;
        version++;
        if (onDataBoundary != null && rows.size() <= 2) onDataBoundary.run();
        pending = true;
        if (writing) return;
        writing = true;
        WRITER.execute(this::flush);
    }

    // Version 2 is the lossless rollback projection for pre-migration rows.
    // It deliberately omits evidence introduced after the upgrade.
    synchronized byte[] rollbackV2() throws IOException { return encoded(rows.values(), null); }

    private static byte[] encoded(Collection<Entry> snapshot, PersonalMemory links) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        if (!snapshot.isEmpty() || links != null && (!links.terms.isEmpty() || links.edits.size() > 0 || !links.promoted.isEmpty())) {
            DataOutputStream data = new DataOutputStream(buffer);
            data.writeUTF("");
            data.writeInt(links == null ? FORMAT : !links.promoted.isEmpty() ? VOCABULARY : links.edits.size() == 0 ? PERSONAL : FEEDBACK);
            // Store the last-use order of surviving aggregates without logging times
            // or changing the record format. Older files only have day precision.
            List<Entry> ordered = new ArrayList<>(snapshot);
            ordered.sort(Comparator.comparingLong(entry -> entry.lastUse));
            writeRows(data, ordered);
            if (links != null) writePersonal(data, snapshot, links);
            if (links != null && (links.edits.size() != 0 || !links.promoted.isEmpty())) links.edits.write(data);
            if (links != null && !links.promoted.isEmpty()) {
                data.writeInt(links.promoted.size());
                for (Map.Entry<String,String> row : links.promoted.entrySet()) {
                    data.writeUTF(row.getKey());
                    data.writeUTF(row.getValue());
                }
            }
        }
        return buffer.toByteArray();
    }

    private void write(Collection<Entry> snapshot, PersonalMemory links) throws IOException {
        byte[] bytes = encoded(snapshot, links);
        FileOutputStream stream = file.startWrite();
        try {
            stream.write(bytes);
            stream.getFD().sync();
            file.finishWrite(stream);
        } catch (IOException | SecurityException error) {
            file.failWrite(stream);
            throw error;
        }
        try (DataInputStream input = new DataInputStream(file.openRead())) {
            byte[] actual = new byte[bytes.length];
            input.readFully(actual);
            if (input.read() != -1 || !Arrays.equals(bytes, actual)) throw new IOException("词频写入校验失败");
        }
        if (bytes.length == 0) file.delete();
    }

    private void flush() {
        int failures = 0;
        for (;;) {
            int revision;
            List<Entry> snapshot;
            PersonalMemory links;
            synchronized (this) {
                revision = version;
                snapshot = new ArrayList<>(rows.values());
                links = memory.copy();
            }
            // No monitor held across any file operation, including sync/rename.
            boolean saved = false;
            try {
                write(snapshot, links);
                saved = true;
            } catch (IOException | SecurityException ignored) {
                // A full filesystem can prevent creating the empty replacement.
                // Only the background writer owns the file, including this fallback.
                if (snapshot.isEmpty() && links.terms.isEmpty() && links.edits.size() == 0 && links.promoted.isEmpty() && failures + 1 == MAX_WRITE_ATTEMPTS) {
                    try {
                        file.delete();
                        saved = !file.getBaseFile().exists();
                    } catch (SecurityException denied) { /* Keep pending for a later write. */ }
                }
            }
            synchronized (this) {
                if (version != revision) {
                    failures = 0;
                    continue;
                }
                pending = !saved;
                if (pending && ++failures < MAX_WRITE_ATTEMPTS) continue;
                writing = false;
                return;
            }
        }
    }

}
