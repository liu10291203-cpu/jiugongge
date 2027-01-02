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
    private static final int FORMAT = 2;
    private static final int MAX_WRITE_ATTEMPTS = 3;
    private static final Pattern VALID = Pattern.compile("[一-鿿]{1,6}\\t[a-z]{1,6}( [a-z]{1,6}){0,5}");
    private static final Pattern ENGLISH = Pattern.compile("[A-Za-z]{2,32}");
    private static final Pattern LEARNABLE = Pattern.compile("[a-z]{2,32}");
    private static final Pattern HAN = Pattern.compile("[一-鿿]{1,6}");
    private static final Pattern SENTENCE = Pattern.compile("[一-鿿]{1,64}");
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
    private int checkedDay = -1, threshold = 1, version;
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
                if (data.readInt() != FORMAT) throw new IOException();
                readRows(data, rows, null, true);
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
        }
        for (Entry entry : rows.values()) sizes[entry.pool()]++;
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
        return word != null && SENTENCE.matcher(word).matches()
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

        Entry(String key, Kind kind, int count, double weight, int day, int born, int hits, int immuneUntil) {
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
            return days == 0 ? this : new Entry(key, kind, count, weight, Math.max(0, day + days),
                    draft() ? Math.max(0, born + days) : -1, hits, immuneUntil == 0 ? 0 : Math.max(0, immuneUntil + days));
        }
        boolean same(Entry other) {
            return other != null && kind == other.kind && count == other.count && weight == other.weight
                    && day == other.day && born == other.born && hits == other.hits && immuneUntil == other.immuneUntil;
        }
        int pool() { return (kind == Kind.PAIR ? 2 : 0) + (draft() ? 1 : 0); }
        double effective(int today) {
            double half = kind == Kind.DOWN || kind == Kind.PAIR ? 30 : 60;
            return weight * Math.pow(2, -Math.max(0, today - day) / half);
        }
        int tier(int today) { return (int) Math.ceil(effective(today) - 0.5); }
        Entry promoted() { return new Entry(key, kind, count, weight, day, -1, hits, immuneUntil); }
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
            excess.sort(Comparator.comparingDouble(entry -> entry.effective(today)));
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
            if ((entry.draft() && today - entry.born >= 14) || entry.effective(today) < 0.10
                    || (entry.kind == Kind.DOWN && entry.tier(today) == 0 && entry.hits == 0)) {
                remove(entry.key);
                dirty = true;
            } else if (entry.kind == Kind.AUTO && entry.draft() && entry.count >= threshold) {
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
                        || entry.count < minimum || entry.effective(checkedDay) < 0.25) continue;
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
        learn(key, whole, 6, true, null, null, threshold);
        return key == null ? null : rows.get(key);
    }

    // The same text may first arrive from a decoder reading and later from a
    // staged sentence, or vice versa. Reuse its TERM count in either direction.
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
                        auto && old.draft() && count < minimum ? old.born : -1, hits, 0));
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
        put(new Entry(key, kind, count, weight, today, born, old == null ? 0 : old.hits, 0));
    }

    private List<Entry> pairs(String previous) {
        String prefix = "@" + previous + "\t";
        List<Entry> active = new ArrayList<>();
        for (Entry entry : rows.subMap(prefix, prefix + '\uffff').values()) if (!entry.draft()) active.add(entry);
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
        return false;
    }

    List<Entry> forgetWord(String word) {
        if (word == null || word.isEmpty()) return Collections.emptyList();
        List<Entry> removed = new ArrayList<>();
        synchronized (this) {
            maintain(threshold);
            for (Entry entry : rows.values()) if (entry.concerns(word)) removed.add(entry);
            if (removed.isEmpty()) return removed;
            for (Entry entry : removed) remove(entry.key);
            changed();
        }
        if (onManage != null) onManage.run();
        return removed;
    }

    private List<Entry> deleteRows(String key) {
        List<Entry> removed = new ArrayList<>();
        if (key == null) return removed;
        Entry target = rows.get(key);
        if (target != null) removed.add(target);
        if (target == null || target.kind != Kind.PAIR) {
            String word = target != null ? target.word : key.split("\t")[0];
            for (Entry entry : rows.values()) {
                if (entry.kind == Kind.PAIR && (word.equals(entry.before) || word.equals(entry.word))) removed.add(entry);
            }
        }
        for (Entry entry : removed) remove(entry.key);
        if (!removed.isEmpty()) changed();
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
            trim(day());
            changed();
        }
        if (onManage != null) onManage.run();
    }

    void clear() {
        synchronized (this) {
            rows.clear();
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
            result.put(key, new Entry(key, kind, count, weight, day, born, hits, immune));
        }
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

        Snapshot(int day, Config config) {
            this.day = day;
            this.config = config;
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

        int trimMerged() {
            int before = records.size();
            List<Entry> ranked = new ArrayList<>(records.values());
            ranked.sort(Comparator.comparingDouble((Entry entry) -> entry.effective(day)).reversed());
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
                write(restored);
                install(restored, snapshot.config.minimum);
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

    private void write(Collection<Entry> snapshot) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        if (!snapshot.isEmpty()) {
            DataOutputStream data = new DataOutputStream(buffer);
            data.writeUTF("");
            data.writeInt(FORMAT);
            writeRows(data, snapshot);
        }
        byte[] bytes = buffer.toByteArray();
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
        if (snapshot.isEmpty()) file.delete();
    }

    private void flush() {
        int failures = 0;
        for (;;) {
            int revision;
            List<Entry> snapshot;
            synchronized (this) {
                revision = version;
                snapshot = new ArrayList<>(rows.values());
            }
            // No monitor held across any file operation, including sync/rename.
            boolean saved = false;
            try {
                write(snapshot);
                saved = true;
            } catch (IOException | SecurityException ignored) { }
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
