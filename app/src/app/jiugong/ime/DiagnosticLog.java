package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/** Shared by the activity and IME. Only the writer formats or touches log files. */
final class DiagnosticLog implements LogSink {
    static final String DETAILED = "log_detailed";
    static final String DETAILED_UNTIL = "log_detailed_until";
    static final long DETAIL_LIMIT = 24L * 60L * 60L * 1000L;
    private static final int MAX_CANDIDATE_TEXT = 20;
    private final SharedPreferences settings;
    private final LogStore store;
    private final LongSupplier clock, elapsed;
    private final String version, model, android;
    private final AtomicBoolean crashed = new AtomicBoolean();
    private long lastMark = -1;
    private volatile boolean ordinary;
    private long selectedUntil;
    private long elapsedLimit;

    DiagnosticLog(File directory, SharedPreferences settings, String version, String model, String android,
                  LongSupplier clock, LongSupplier elapsed) {
        this.settings = settings;
        this.version = version;
        this.model = model;
        this.android = android;
        this.clock = clock;
        this.elapsed = elapsed;
        elapsedLimit = elapsed.getAsLong() + DETAIL_LIMIT;
        long existing = detailedUntil();
        if (existing > 0) elapsedLimit = elapsed.getAsLong() + Math.max(0, existing - clock.getAsLong());
        store = new LogStore(directory, this::header, clock);
        store.event("version");
    }

    private String header() {
        long until = detailedUntil();
        return "# jiugong_log\n# version=" + LogStore.escape(version)
                + "\n# model=" + LogStore.escape(model) + "\n# android=" + LogStore.escape(android)
                + "\n# detailed_enabled=" + (until > 0) + "\n# detailed_until=" + until
                + "\n# settings=" + LogStore.escape(settingsSnapshot()) + "\n";
    }

    private String settingsSnapshot() {
        StringBuilder out = new StringBuilder();
        for (InputSettings.Flag flag : new InputSettings.Flag[]{InputSettings.UPPER, InputSettings.ENGLISH,
                InputSettings.RESTORE_PINYIN, InputSettings.DELETE_SWIPE, InputSettings.AUTO_CALCULATE,
                InputSettings.SOUND, InputSettings.LEARNING})
            appendSetting(out, flag.key, flag.read(settings));
        for (InputSettings.Size size : new InputSettings.Size[]{InputSettings.PROMOTIONS, InputSettings.THRESHOLD,
                InputSettings.VIBRATION, InputSettings.ROW_HEIGHT, InputSettings.CANDIDATE_HEIGHT, InputSettings.CANDIDATE_SIZE})
            appendSetting(out, size.key, size.read(settings));
        return out.toString();
    }

    private static void appendSetting(StringBuilder out, String name, Object value) {
        if (out.length() != 0) out.append(',');
        out.append(name).append('=').append(value);
    }

    synchronized long detailedUntil() {
        try {
            long until = settings.getLong(DETAILED_UNTIL, 0);
            boolean enabled = settings.getBoolean(DETAILED, false);
            if (!enabled && until == 0) return 0;
            long now = clock.getAsLong();
            if (enabled && until > now && until <= now + DETAIL_LIMIT && elapsed.getAsLong() < elapsedLimit)
                return until;
        } catch (ClassCastException invalid) { /* fail closed */ }
        setDetailed(false);
        return 0;
    }

    boolean detailedEnabled() { return detailedUntil() != 0; }

    synchronized void setDetailed(boolean enabled) {
        selectedUntil = 0;
        if (enabled) {
            elapsedLimit = elapsed.getAsLong() + DETAIL_LIMIT;
            settings.edit().putBoolean(DETAILED, true)
                    .putLong(DETAILED_UNTIL, clock.getAsLong() + DETAIL_LIMIT).apply();
        } else settings.edit().remove(DETAILED).remove(DETAILED_UNTIL).apply();
    }

    @Override public synchronized void updateEditor(boolean allowed) {
        selectedDeleted(false);
        ordinary = allowed;
    }

    private long deadline() { return ordinary ? detailedUntil() : 0; }
    @Override public boolean recording() { return deadline() != 0; }

    @Override public void keyLatency(long milliseconds) { store.event("key_latency", Math.max(0, milliseconds)); }
    @Override public void page(int mode) { if (ordinary) store.event("page", mode); }
    @Override public void backspace(boolean repeating) { if (ordinary) store.event("backspace", repeating ? 1 : 0); }
    @Override public void longPress() { if (ordinary) store.event("long_press"); }
    @Override public void deleteSwipe(boolean undo) { if (ordinary) store.event("delete_swipe", undo ? 1 : 0); }
    @Override public void candidateCalculation(long milliseconds) {
        store.event("candidate_calculation", Math.max(0, milliseconds));
    }
    @Override public void candidates(String input, String[] words) {
        long until = deadline();
        if (until == 0) return;
        int count = words == null ? 0 : words.length;
        int saved = Math.min(count, MAX_CANDIDATE_TEXT);
        String[] fields = new String[saved + 1];
        fields[0] = input;
        if (saved > 0) System.arraycopy(words, 0, fields, 1, saved);
        store.detailed(until, "candidates", new long[]{count}, fields);
    }
    @Override public void detailedKey(String key) {
        long until = deadline();
        if (until != 0) store.detailed(until, "key", new long[]{1}, key);
    }
    @Override public synchronized void selected(int rank) {
        selectedDeleted(false);
        selectedUntil = deadline();
        if (selectedUntil != 0) store.detailed(selectedUntil, "selected", new long[]{rank});
    }
    @Override public synchronized void selectedDeleted(boolean deleted) {
        if (selectedUntil != 0 && selectedUntil == deadline())
            store.detailed(selectedUntil, "selected_deleted", new long[]{deleted ? 1 : 0});
        selectedUntil = 0;
    }

    @Override public synchronized boolean markProblem(long... state) {
        long now = elapsed.getAsLong();
        if ((!ordinary && state.length == 0) || (lastMark >= 0 && now - lastMark < 1000)) return false;
        lastMark = now;
        store.event("problem_mark", state);
        return true;
    }

    void setSettingSnapshot() { store.event("settings_snapshot"); }

    LogStore.Export export(File target) {
        LogStore.Export result = store.export(target);
        if (result != LogStore.Export.FAILED) setDetailed(false);
        return result;
    }

    boolean clear() {
        synchronized (this) { selectedUntil = 0; }
        return store.clear();
    }

    void crash(Throwable throwable) {
        if (!crashed.compareAndSet(false, true)) return;
        String type = throwable == null ? "unknown" : throwable.getClass().getName();
        store.crash(type, throwable == null ? null : throwable.getStackTrace(), clock.getAsLong());
    }

    void close() { store.close(); }

    static void install(DiagnosticLog log) {
        Thread.UncaughtExceptionHandler original = Thread.getDefaultUncaughtExceptionHandler();
        if (log == null || original == null || original instanceof LoggingHandler) return;
        Thread.setDefaultUncaughtExceptionHandler(new LoggingHandler(log, original));
    }

    private static final class LoggingHandler implements Thread.UncaughtExceptionHandler {
        private final DiagnosticLog log;
        private final Thread.UncaughtExceptionHandler original;
        LoggingHandler(DiagnosticLog log, Thread.UncaughtExceptionHandler original) {
            this.log = log; this.original = original;
        }
        @Override public void uncaughtException(Thread thread, Throwable error) {
            try { log.crash(error); } catch (Throwable ignored) {}
            finally { original.uncaughtException(thread, error); }
        }
    }
}
