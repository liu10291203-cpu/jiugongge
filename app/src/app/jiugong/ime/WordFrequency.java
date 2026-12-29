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
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "frequency-writer");
        thread.setDaemon(true);
        return thread;
    });
    private static WordFrequency shared;
    private final AtomicFile file;
    // Deterministic key order, independent of the order of selection.
    private final TreeMap<String, Integer> counts = new TreeMap<>();
    private boolean pending;
    private int version;
    private Runnable onManage;

    static WordFrequency get(File directory) {
        if (shared == null || !shared.file.getBaseFile().getParentFile().equals(directory))
            shared = new WordFrequency(directory);
        return shared;
    }

    WordFrequency(File directory) {
        file = new AtomicFile(new File(directory, "frequency.bin"));
        // Each record is one modified UTF-8 pair and an int, at most 66 bytes.
        try (FileInputStream stream = file.openRead();
             DataInputStream data = new DataInputStream(new BufferedInputStream(stream))) {
            while (data.available() > 0) {
                String key = data.readUTF();
                int n = data.readInt();
                if (n <= 0 || counts.size() >= LIMIT || !valid(key)) throw new IOException();
                counts.put(key, n);
            }
        } catch (IOException ignored) {
            counts.clear();
        }
    }

    private static boolean valid(String key) {
        if (key == null || !VALID.matcher(key).matches()) return false;
        int syllables = 1;
        for (int i = 0; i < key.length(); i++) if (key.charAt(i) == ' ') syllables++;
        return syllables == key.indexOf('\t');
    }

    synchronized int size() { return counts.size(); }
    synchronized int count(String key) { return key == null ? 0 : counts.getOrDefault(key, 0); }

    static final class Entry {
        final String key, word, reading;
        final int count;
        Entry(String key, int count) {
            this.key = key;
            int split = key.indexOf('\t');
            word = key.substring(0, split);
            reading = key.substring(split + 1);
            this.count = count;
        }
    }

    synchronized List<Entry> entries() {
        List<Entry> rows = new ArrayList<>(counts.size());
        counts.forEach((key, n) -> rows.add(new Entry(key, n)));
        rows.sort((a, b) -> Integer.compare(b.count, a.count));
        return rows;
    }

    // A receipt is transient and only valid until the next mutation. Never persist it.
    static final class Receipt {
        private final String key;
        private final int version;
        private Receipt(String key, int version) { this.key = key; this.version = version; }
    }

    synchronized Receipt add(String key) {
        if (!valid(key)) return null;
        int old = count(key);
        if (old == Integer.MAX_VALUE) return null;
        counts.put(key, old + 1);
        if (counts.size() > LIMIT) {
            // Equal counts break by lexical key, including the new entry.
            String lowest = Collections.min(counts.entrySet(), Map.Entry.comparingByValue()).getKey();
            counts.remove(lowest);
            if (lowest.equals(key)) return null;
        }
        changed();
        return new Receipt(key, version);
    }

    synchronized void undo(Receipt receipt) {
        if (receipt == null || version != receipt.version) return;
        int n = count(receipt.key);
        if (n > 1) counts.put(receipt.key, n - 1);
        else counts.remove(receipt.key);
        changed();
    }

    synchronized void forget(String key) {
        if (key != null && counts.remove(key) != null) changed();
    }

    void onManage(Runnable listener) { onManage = listener; }

    void delete(String key) {
        forget(key);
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
        version++;
        if (pending) return;
        pending = true;
        WRITER.execute(this::flush);
    }

    private void flush() {
        for (;;) {
            int writing;
            Map<String, Integer> snapshot;
            synchronized (this) {
                writing = version;
                snapshot = new TreeMap<>(counts);
            }
            // No monitor held across any file operation, including sync/rename.
            FileOutputStream stream = null;
            try {
                if (snapshot.isEmpty()) file.delete();
                else {
                    stream = file.startWrite();
                    DataOutputStream data = new DataOutputStream(new BufferedOutputStream(stream));
                    for (Map.Entry<String, Integer> row : snapshot.entrySet()) {
                        data.writeUTF(row.getKey());
                        data.writeInt(row.getValue());
                    }
                    data.flush();
                    file.finishWrite(stream);
                }
            } catch (IOException ignored) {
                if (stream != null) file.failWrite(stream);
            }
            synchronized (this) {
                if (version == writing) {
                    pending = false;
                    return;
                }
            }
        }
    }
}
