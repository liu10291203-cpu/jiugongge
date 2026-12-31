package app.jiugong.ime;

import android.util.AtomicFile;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;

/** Shared by the IME and guide on the main thread. Only the writer touches disk after startup. */
final class WordFrequency {
    static final String ENABLED = "learn_frequency";
    static final int LIMIT = 5000;
    private static final Pattern VALID = Pattern.compile("[一-鿿]{1,6}\\t[a-z]{1,6}( [a-z]{1,6}){0,5}");
    private static final Pattern ENGLISH = Pattern.compile("[a-z]{2,32}");
    private static final int MAX_WRITE_ATTEMPTS = 3;
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "frequency-writer");
        thread.setDaemon(true);
        return thread;
    });
    private static WordFrequency shared;
    private final AtomicFile file;
    // Deterministic key order, independent of the order of selection.
    private final TreeMap<String, Integer> counts = new TreeMap<>();
    private Map<String, List<Entry>> byDigits;
    private int indexedThreshold;
    private boolean pending, writing;
    private int version;
    private Runnable onManage;
    private Runnable onDataBoundary;

    static WordFrequency get(File directory) {
        if (shared == null || !shared.file.getBaseFile().getParentFile().equals(directory))
            shared = new WordFrequency(directory);
        return shared;
    }

    WordFrequency(File directory) {
        file = new AtomicFile(new File(directory, "frequency.bin"));
        try (FileInputStream stream = file.openRead();
             DataInputStream data = new DataInputStream(new BufferedInputStream(stream))) {
            while (data.available() > 0) {
                String key = data.readUTF();
                int last = key.lastIndexOf('\t');
                if (last > key.indexOf('\t')) key = key.substring(0, last);
                String record = storageKey(key);
                int n = data.readInt();
                if (n <= 0 || counts.size() >= LIMIT || record == null) throw new IOException();
                counts.put(record, n);
            }
        } catch (IOException ignored) {
            counts.clear();
        }
    }

    static boolean isEnglish(String text) {
        return text != null && ENGLISH.matcher(text).matches();
    }

    static String englishDigits(String word) {
        StringBuilder code = new StringBuilder(word.length());
        for (int i = 0; i < word.length(); i++) code.append(InitialFallback.keyOf(word.charAt(i)));
        return code.toString();
    }

    static boolean valid(String key) {
        if (key == null) return false;
        if (key.indexOf('\t') < 0) return isEnglish(key);
        if (!VALID.matcher(key).matches()) return false;
        int syllables = 1;
        for (int i = 0; i < key.length(); i++) if (key.charAt(i) == ' ') syllables++;
        return syllables == key.indexOf('\t');
    }

    private static String storageKey(String key) {
        if (!valid(key)) return null;
        int split = key.indexOf('\t');
        return split < 0 ? key : key + "\t" + englishDigits(key.substring(split + 1).replace(" ", ""));
    }

    synchronized int size() { return counts.size(); }
    synchronized int count(String key) {
        String record = storageKey(key);
        return record == null ? 0 : counts.getOrDefault(record, 0);
    }

    static final class Entry {
        final String key, word, reading, digits;
        final int count;
        Entry(String record, int count) {
            int last = record.lastIndexOf('\t');
            key = last < 0 ? record : record.substring(0, last);
            int split = key.indexOf('\t');
            word = split < 0 ? key : key.substring(0, split);
            reading = split < 0 ? "" : key.substring(split + 1);
            digits = last < 0 ? englishDigits(word) : record.substring(last + 1);
            this.count = count;
        }

        boolean english() { return reading.isEmpty(); }
    }

    synchronized List<Entry> entries() {
        List<Entry> rows = new ArrayList<>(counts.size());
        counts.forEach((key, n) -> rows.add(new Entry(key, n)));
        rows.sort((a, b) -> Integer.compare(b.count, a.count));
        return rows;
    }

    synchronized List<Entry> matches(Composition c, int threshold) {
        if (byDigits == null || indexedThreshold != threshold) {
            indexedThreshold = threshold;
            byDigits = new HashMap<>();
            for (Map.Entry<String, Integer> row : counts.entrySet()) {
                if (row.getValue() < threshold) continue;
                Entry entry = new Entry(row.getKey(), row.getValue());
                byDigits.computeIfAbsent(entry.digits, ignored -> new ArrayList<>()).add(entry);
            }
        }
        String digits = c.digits();
        List<Entry> result = new ArrayList<>(byDigits.getOrDefault(digits, Collections.emptyList()));
        // VALID allows up to six letters per syllable. Only single characters
        // can match a shorter code. Never split a stored phrase into characters.
        for (int n = 1; n <= 6 && n < digits.length(); n++) {
            List<Entry> prefix = byDigits.get(digits.substring(0, n));
            if (prefix != null) for (Entry e : prefix) if (e.word.length() == 1) result.add(e);
        }
        return result;
    }

    // The final tap may count both a segment and a whole word. Undo them together once.
    static final class Receipt {
        private final String segment, whole;
        private final int version;
        private Receipt(String segment, String whole, int version) {
            this.segment = segment;
            this.whole = whole;
            this.version = version;
        }
    }

    Receipt add(String key) { return add(key, null); }

    synchronized Receipt add(String key, String whole) {
        String segment = increment(key);
        String combined = increment(whole);
        if (segment == null && combined == null) return null;
        changed();
        return new Receipt(segment, combined, version);
    }

    private String increment(String key) {
        key = storageKey(key);
        if (key == null) return null;
        int old = counts.getOrDefault(key, 0);
        if (old == Integer.MAX_VALUE) return null;
        counts.put(key, old + 1);
        if (counts.size() > LIMIT) {
            // Equal counts break by lexical key, including the new entry.
            String lowest = Collections.min(counts.entrySet(), Map.Entry.comparingByValue()).getKey();
            counts.remove(lowest);
            if (lowest.equals(key)) return null;
        }
        return key;
    }

    synchronized void undo(Receipt receipt) {
        if (receipt == null || version != receipt.version) return;
        decrement(receipt.segment);
        decrement(receipt.whole);
        changed();
    }

    private void decrement(String key) {
        if (key == null) return;
        int n = counts.getOrDefault(key, 0);
        if (n > 1) counts.put(key, n - 1);
        else counts.remove(key);
    }

    synchronized void forget(String key) {
        String record = storageKey(key);
        if (record != null && counts.remove(record) != null) changed();
    }

    void onManage(Runnable listener) { onManage = listener; }

    void onDataBoundary(Runnable listener) { onDataBoundary = listener; }

    void refreshAfterImport() {
        if (onDataBoundary != null) onDataBoundary.run();
        if (onManage != null) onManage.run();
    }

    void replaceSync(Map<String, Integer> next) throws IOException {
        Future<?> job = WRITER.submit(() -> {
            synchronized (this) {
                TreeMap<String, Integer> records = new TreeMap<>();
                for (Map.Entry<String, Integer> entry : next.entrySet()) {
                    String record = storageKey(entry.getKey());
                    if (record == null || entry.getValue() <= 0) throw new IOException("词频无效");
                    records.put(record, entry.getValue());
                }
                if (records.size() > LIMIT) throw new IOException("词频超出上限");
                write(records);
                pending = false;
                counts.clear();
                counts.putAll(records);
                byDigits = null;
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

    void delete(String key) {
        forget(key);
        if (onManage != null) onManage.run();
    }

    void restore(Entry entry) {
        synchronized (this) {
            String record = storageKey(entry.key);
            if (record == null || counts.size() >= LIMIT || counts.containsKey(record)) return;
            counts.put(record, entry.count);
            changed();
        }
        if (onManage != null) onManage.run();
    }

    void clear() {
        synchronized (this) {
            counts.clear();
            changed();
        }
        if (onManage != null) onManage.run();
    }

    private void changed() {
        byDigits = null;
        version++;
        if (onDataBoundary != null && counts.size() <= 2) onDataBoundary.run();
        pending = true;
        if (writing) return;
        writing = true;
        WRITER.execute(this::flush);
    }

    private void flush() {
        int failures = 0;
        for (;;) {
            int revision;
            Map<String, Integer> snapshot;
            synchronized (this) {
                revision = version;
                snapshot = new TreeMap<>(counts);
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

    private void write(Map<String, Integer> snapshot) throws IOException {
        FileOutputStream stream = file.startWrite();
        try {
            DataOutputStream data = new DataOutputStream(new BufferedOutputStream(stream));
            for (Map.Entry<String, Integer> row : snapshot.entrySet()) {
                data.writeUTF(row.getKey());
                data.writeInt(row.getValue());
            }
            data.flush();
            stream.getFD().sync();
            file.finishWrite(stream);
        } catch (IOException | SecurityException error) {
            file.failWrite(stream);
            throw error;
        }
        try (DataInputStream input = new DataInputStream(new BufferedInputStream(file.openRead()))) {
            for (Map.Entry<String, Integer> row : snapshot.entrySet()) {
                if (!row.getKey().equals(input.readUTF()) || row.getValue() != input.readInt()) throw new IOException();
            }
            if (input.read() != -1) throw new IOException();
        }
        if (snapshot.isEmpty()) file.delete();
    }
}
