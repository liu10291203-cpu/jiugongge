package app.jiugong.ime;

import java.io.*;
import java.text.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import java.util.regex.*;

/** Small, best-effort, single-writer text log store. Input paths only enqueue values. */
final class LogStore {
    static final long MAX_TOTAL_BYTES = 5L * 1024L * 1024L;
    static final long MAX_FILE_BYTES = 512L * 1024L;
    static final int DAYS = 7;
    static final int MAX_PENDING = 2048;
    private static final Pattern FILE = Pattern.compile("log-(\\d{4}-\\d{2}-\\d{2})-(\\d{3,9})\\.txt");
    private static final String[] EMPTY = new String[0];

    interface Header { String text(); }
    enum Export { FAILED, BASIC, DETAILED }
    private static final long[] NONE = new long[0];

    private static final class Pending {
        final long time;
        final String event;
        final long[] numbers;
        final String[] fields;
        final long deadline;

        Pending(long time, String event, long[] numbers, String[] fields, long deadline) {
            this.time = time;
            this.event = event;
            this.numbers = numbers;
            this.fields = fields;
            this.deadline = deadline;
        }
    }

    private final File directory;
    private final Header header;
    private final LongSupplier clock;
    private final ExecutorService worker;
    private ArrayDeque<Pending> pending = new ArrayDeque<>();
    private final Object gate = new Object();
    private boolean scheduled;
    private volatile boolean closed;

    LogStore(File directory, Header header) {
        this(directory, header, System::currentTimeMillis);
    }

    LogStore(File directory, Header header, LongSupplier clock) {
        this.directory = directory;
        this.header = header == null ? () -> "# jiugong_log\n" : header;
        this.clock = clock == null ? System::currentTimeMillis : clock;
        this.worker = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "jiugong-log-writer");
            thread.setDaemon(true);
            return thread;
        });
        worker.execute(() -> cleanup(this.clock.getAsLong()));
    }

    void event(String name, long... values) {
        enqueue(name, values, EMPTY, 0);
    }

    void detailed(long deadline, String name, long[] numbers, String... values) {
        if (deadline <= 0) return;
        enqueue(name, numbers == null ? NONE : numbers, values, deadline);
    }

    private void enqueue(String name, long[] numbers, String[] fields, long deadline) {
        if (closed) return;
        long time = clock.getAsLong();
        if (deadline != 0 && time >= deadline) return;
        Pending item = new Pending(time, name, numbers, fields, deadline);
        synchronized (gate) {
            if (closed) return;
            if (pending.size() >= MAX_PENDING) pending.removeFirst();
            pending.addLast(item);
            if (!scheduled) {
                scheduled = true;
                worker.execute(this::drain);
            }
        }
    }

    // Only swap queues under the input lock. Even a blocked disk must not block a tap.
    private void drain() {
        ArrayDeque<Pending> batch;
        synchronized (gate) {
            batch = pending;
            pending = new ArrayDeque<>();
            scheduled = false;
        }
        if (batch.isEmpty()) return;
        try (Batch output = new Batch()) {
            for (Pending item : batch) {
                if (item.deadline != 0 && clock.getAsLong() >= item.deadline) continue;
                boolean snapshot = item.event.equals("settings_snapshot") || item.event.equals("version");
                output.append(item.time, line(item), snapshot);
            }
        } catch (IOException | RuntimeException ignored) {
            // A later batch may succeed after space becomes available.
        } finally {
            cleanup(clock.getAsLong());
        }
    }

    /** Track actual UTF-8 bytes including buffered writes, headers and newlines. */
    private final class Batch implements Closeable {
        String date;
        int sequence;
        long size;
        OutputStream stream;

        void append(long time, String line, boolean snapshot) throws IOException {
            byte[] bytes = (line + "\n").getBytes(UTF_8);
            String today = day(time);
            if (!today.equals(date)) {
                close();
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException();
                date = today;
                sequence = 0;
                for (File file : logFiles()) {
                    if (file.getName().startsWith("log-" + date + "-"))
                        sequence = Math.max(sequence, sequence(file));
                }
                size = file().length();
            }
            byte[] metadata = size == 0 || snapshot ? header.text().getBytes(UTF_8) : null;
            if (size + bytes.length + (metadata == null ? 0 : metadata.length) > MAX_FILE_BYTES) {
                if (metadata == null) metadata = header.text().getBytes(UTF_8);
                if (metadata.length + bytes.length > MAX_FILE_BYTES) return;
                close();
                sequence++;
                size = 0;
            }
            if (stream == null) stream = new BufferedOutputStream(new FileOutputStream(file(), true));
            if (metadata != null) {
                stream.write(metadata);
                size += metadata.length;
            }
            stream.write(bytes);
            size += bytes.length;
        }

        File file() {
            return new File(directory, "log-" + date + "-" + String.format(Locale.US, "%03d", sequence) + ".txt");
        }

        @Override public void close() throws IOException {
            if (stream != null) stream.close();
            stream = null;
        }
    }

    private static int sequence(File file) {
        Matcher match = FILE.matcher(file.getName());
        return match.matches() ? Integer.parseInt(match.group(2)) : 0;
    }

    private String line(Pending item) {
        StringBuilder result = new StringBuilder();
        if (item.deadline != 0) result.append("D|");
        result.append(timestamp(item.time)).append('|').append(escape(item.event));
        for (long value : item.numbers) result.append('|').append(value);
        for (String field : item.fields) result.append('|').append(escape(field));
        return result.toString();
    }

    static String escape(String value) {
        if (value == null) return "";
        StringBuilder result = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\\') result.append("\\\\");
            else if (c == '|') result.append("\\|");
            else if (c == '\n') result.append("\\n");
            else if (c == '\r') result.append("\\r");
            else if (c == '\t') result.append("\\t");
            else result.append(c);
        }
        return result.toString();
    }

    // Confined to the writer, including crash, cleanup and export operations.
    private final SimpleDateFormat timestampFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSXXX", Locale.US);
    private final SimpleDateFormat dayFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.US);

    private String timestamp(long time) { return timestampFormat.format(new Date(time)); }
    private String day(long time) { return dayFormat.format(new Date(time)); }

    private File[] logFiles() {
        File[] files = directory.listFiles((dir, name) -> FILE.matcher(name).matches());
        if (files == null) {
            if (directory.exists()) throw new IllegalStateException("Cannot list logs");
            return new File[0];
        }
        Arrays.sort(files, Comparator.comparing((File file) -> file.getName().substring(4, 14))
                .thenComparingInt(LogStore::sequence));
        return files;
    }

    private boolean cleanup(long now) {
        try {
            long cutoff = now - DAYS * 24L * 60L * 60L * 1000L;
            String latest = day(now);
            String earliest = day(cutoff);
            long total = 0;
            File[] files = logFiles();
            for (File file : files) {
                String date = file.getName().substring(4, 14);
                if (date.compareTo(earliest) < 0 || date.compareTo(latest) > 0) {
                    if (!file.delete()) return false;
                    continue;
                }
                if (date.equals(earliest) && !pruneExpired(file, cutoff)) return false;
                if (file.isFile()) total += file.length();
            }
            for (File file : files) {
                if (total <= MAX_TOTAL_BYTES) break;
                long length = file.length();
                if (file.exists()) {
                    if (length > 0 && !file.delete()) return false;
                    total -= length;
                }
            }
            return true;
        } catch (RuntimeException ignored) { return false; }
    }

    private boolean pruneExpired(File file, long cutoff) {
        List<String> retained = new ArrayList<>();
        boolean expired = false;
        boolean hasEntries = false;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#")) {
                    retained.add(line);
                    continue;
                }
                Entry item = entry(line);
                if (item != null && item.time > cutoff) {
                    retained.add(line);
                    hasEntries = true;
                } else expired = true;
            }
        } catch (IOException failure) { return false; }
        if (!expired && hasEntries) return true;
        if (!hasEntries) return !file.exists() || file.delete();
        File temporary = new File(file.getPath() + ".tmp");
        try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(temporary), UTF_8))) {
            for (String line : retained) {
                writer.write(line);
                writer.newLine();
            }
        } catch (IOException failure) {
            temporary.delete();
            return false;
        }
        if (!temporary.renameTo(file)) {
            temporary.delete();
            return false;
        }
        return true;
    }

    // Submitted after any pending drain, so these operations see one stable snapshot.
    private <T> T onWriter(Callable<T> task, T failure, long timeoutMs) {
        try {
            Future<T> result = worker.submit(task);
            return timeoutMs > 0 ? result.get(timeoutMs, TimeUnit.MILLISECONDS) : result.get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | TimeoutException | RejectedExecutionException ignored) {}
        return failure;
    }

    boolean flush(long timeoutMs) {
        return onWriter(() -> true, false, Math.max(1, timeoutMs));
    }

    Export export(File target) {
        if (target == null) return Export.FAILED;
        return onWriter(() -> {
            if (!cleanup(clock.getAsLong())) return Export.FAILED;
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return Export.FAILED;
            File[] files = logFiles();
            boolean detailed = false;
            for (File file : files) if (containsDetailed(file)) { detailed = true; break; }
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(target), UTF_8))) {
                writer.write("# jiugong_log_export\n# contains_detailed_content=" + detailed + "\n");
                writer.write(header.text());
                for (File file : files) {
                    try (Reader reader = new InputStreamReader(new FileInputStream(file), UTF_8)) {
                        char[] buffer = new char[8192];
                        int count;
                        while ((count = reader.read(buffer)) != -1) writer.write(buffer, 0, count);
                    }
                }
            }
            return detailed ? Export.DETAILED : Export.BASIC;
        }, Export.FAILED, 0);
    }

    Export exportAroundLastEvent(File target, String event, long radiusMs) {
        if (target == null || event == null || event.isEmpty() || radiusMs < 0) return Export.FAILED;
        return onWriter(() -> {
            if (!cleanup(clock.getAsLong())) return Export.FAILED;
            long mark = lastEventTime(event);
            if (mark < 0) return Export.FAILED;
            long start = mark < Long.MIN_VALUE + radiusMs ? Long.MIN_VALUE : mark - radiusMs;
            long end = mark > Long.MAX_VALUE - radiusMs ? Long.MAX_VALUE : mark + radiusMs;
            File parent = target.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return Export.FAILED;
            File[] files = logFiles();
            boolean detailed = false;
            for (File file : files) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        Entry entry = entry(line);
                        if (entry != null && entry.time >= start && entry.time <= end && entry.detailed) detailed = true;
                    }
                }
            }
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(target), UTF_8))) {
                writer.write("# jiugong_log_export\n# contains_detailed_content=" + detailed
                        + "\n# event_window_ms=" + radiusMs + "\n");
                writer.write(header.text());
                for (File file : files) {
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) {
                            Entry entry = entry(line);
                            if (entry != null && entry.time >= start && entry.time <= end) {
                                writer.write(line);
                                writer.newLine();
                            }
                        }
                    }
                }
            }
            return detailed ? Export.DETAILED : Export.BASIC;
        }, Export.FAILED, 0);
    }

    private long lastEventTime(String event) throws IOException {
        long latest = -1;
        for (File file : logFiles()) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    Entry entry = entry(line);
                    if (entry != null && event.equals(entry.name)) latest = Math.max(latest, entry.time);
                }
            }
        }
        return latest;
    }

    private static final class Entry {
        final long time;
        final String name;
        final boolean detailed;
        Entry(long time, String name, boolean detailed) {
            this.time = time;
            this.name = name;
            this.detailed = detailed;
        }
    }

    private Entry entry(String line) {
        boolean detailed = line.startsWith("D|");
        int start = detailed ? 2 : 0;
        int first = line.indexOf('|', start);
        if (first < 0) return null;
        int second = line.indexOf('|', first + 1);
        String name = line.substring(first + 1, second < 0 ? line.length() : second);
        try {
            return new Entry(timestampFormat.parse(line.substring(start, first)).getTime(), name, detailed);
        } catch (ParseException invalid) {
            return null;
        }
    }

    private static boolean containsDetailed(File file) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(file), UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) if (line.startsWith("D|")) return true;
        }
        return false;
    }

    // The FIFO drains earlier events first. Bound the entire wait, including the crash write.
    void crash(String exceptionClass, StackTraceElement[] trace, long time) {
        onWriter(() -> {
            StringBuilder line = new StringBuilder(timestamp(time)).append("|crash|class=").append(escape(exceptionClass));
            int count = 0;
            if (trace != null) for (StackTraceElement frame : trace) {
                if (count++ >= 80) break;
                line.append("|frame=").append(escape(frame.getClassName())).append('.')
                        .append(escape(frame.getMethodName())).append(':').append(frame.getLineNumber());
            }
            try (Batch output = new Batch()) { output.append(time, line.toString(), true); }
            return cleanup(time);
        }, false, 500);
    }

    boolean clear() {
        synchronized (gate) { pending.clear(); }
        return onWriter(() -> {
            boolean success = true;
            for (File file : logFiles()) success &= file.delete();
            return success;
        }, false, 0);
    }

    void close() {
        synchronized (gate) { closed = true; }
        flush(1000);
        worker.shutdown();
    }
}
