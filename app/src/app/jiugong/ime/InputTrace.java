package app.jiugong.ime;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

final class InputTrace {
    static final long MARK_WINDOW_MS = 5L * 60L * 1000L;
    private static final int MAX_CANDIDATES = 5;
    private static final int MAX_FIELD_CHARS = 160;
    private static volatile InputTrace installed;

    private final File enabledFile;
    private final LogStore store;
    private volatile boolean enabled;
    private volatile boolean editorAllowed;
    private volatile String editorCategory = "";
    private final AtomicBoolean closed = new AtomicBoolean();

    InputTrace(File directory, LongSupplier clock) {
        enabledFile = new File(directory, "enabled.flag");
        enabled = readEnabled();
        store = new LogStore(new File(directory, "records"), () -> "# jiugong_input_trace\n# typed_content=true\n", clock);
    }

    static void install(InputTrace trace) { installed = trace; }

    static InputTrace current() { return installed; }

    boolean enabled() { return enabled; }

    synchronized void setEnabled(boolean value) {
        enabled = value;
        File parent = enabledFile.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return;
        File temporary = new File(enabledFile.getPath() + ".tmp");
        try (FileOutputStream output = new FileOutputStream(temporary)) {
            output.write(value ? '1' : '0');
            output.getFD().sync();
        } catch (IOException failure) {
            temporary.delete();
            return;
        }
        if (enabledFile.exists() && !enabledFile.delete()) {
            temporary.delete();
            return;
        }
        if (!temporary.renameTo(enabledFile)) temporary.delete();
    }

    void updateEditor(boolean allowed) {
        updateEditor(allowed, allowed ? "ordinary_text" : "");
    }

    void updateEditor(boolean allowed, String category) {
        editorCategory = allowed && category != null ? limited(category) : "";
        editorAllowed = allowed && category != null;
    }

    boolean recording() { return !closed.get() && enabled && editorAllowed; }

    void key(String key, String[] candidates, long latencyMs) {
        if (!recording()) return;
        String[] words = limited(candidates);
        String[] fields = new String[words.length + 2];
        fields[0] = editorCategory;
        fields[1] = limited(key);
        System.arraycopy(words, 0, fields, 2, words.length);
        store.detailed(Long.MAX_VALUE, "key", new long[]{Math.max(0, latencyMs)}, fields);
    }

    void candidates(String input, String[] words) {
        if (!recording()) return;
        String[] candidates = limited(words);
        String[] fields = new String[candidates.length + 2];
        fields[0] = editorCategory;
        fields[1] = limited(input);
        System.arraycopy(candidates, 0, fields, 2, candidates.length);
        store.detailed(Long.MAX_VALUE, "candidates", new long[]{candidates.length}, fields);
    }

    void exposure(long revision, boolean expanded, boolean page, int[] ranks, String[] words) {
        if (!recording() || words.length == 0 || words.length != ranks.length) return;
        String[] fields = new String[words.length + 1];
        fields[0] = editorCategory;
        for (int i=0; i<words.length; i++) fields[i+1] = ranks[i]+"="+limited(words[i]);
        store.detailed(Long.MAX_VALUE, "exposure", new long[]{revision,expanded?1:0,page?1:0}, fields);
    }

    void picked(long revision, String method, int rank, boolean page, String word) {
        if (recording()) store.detailed(Long.MAX_VALUE, "pick_method",
                new long[]{revision,rank,page?1:0}, editorCategory,method,limited(word));
    }

    void shadow(long revision, int oldRank, int newRank, int strength, boolean corrected, boolean train) {
        if (recording()) store.detailed(Long.MAX_VALUE,"shadow",
                new long[]{revision,oldRank,newRank,strength,corrected?1:0,train?1:0},editorCategory);
    }

    void selected(String text, int rank) {
        if (recording()) store.detailed(Long.MAX_VALUE, "selected", new long[]{Math.max(0, rank)}, editorCategory, limited(text));
    }

    void selectedDeleted(boolean deleted) {
        if (recording()) store.detailed(Long.MAX_VALUE, "selected_deleted", new long[]{deleted ? 1 : 0}, editorCategory);
    }

    void markProblem(long... state) {
        // Explicit marks in restricted fields contain only the numeric UI schema.
        if (recording() || state.length > 0 && enabled && !closed.get())
            store.event("problem_mark", state);
    }

    LogStore.Export export(File target, boolean confirmed) {
        return confirmed ? store.export(target) : LogStore.Export.FAILED;
    }

    LogStore.Export exportMarked(File target, boolean confirmed) {
        return confirmed ? store.exportAroundLastEvent(target, "problem_mark", MARK_WINDOW_MS) : LogStore.Export.FAILED;
    }

    boolean clear() { return store.clear(); }

    boolean flush(long timeoutMs) { return store.flush(timeoutMs); }

    void close() {
        if (closed.compareAndSet(false, true)) store.close();
    }

    private boolean readEnabled() {
        if (!enabledFile.isFile()) return true;
        try (FileInputStream input = new FileInputStream(enabledFile)) {
            return input.read() != '0';
        } catch (IOException failure) {
            return true;
        }
    }

    private static String[] limited(String[] values) {
        if (values == null || values.length == 0) return new String[0];
        int count = Math.min(MAX_CANDIDATES, values.length);
        String[] result = new String[count];
        for (int index = 0; index < count; index++) result[index] = limited(values[index]);
        return result;
    }

    private static String limited(String value) {
        if (value == null) return "";
        return value.length() <= MAX_FIELD_CHARS ? value : value.substring(0, MAX_FIELD_CHARS);
    }
}
