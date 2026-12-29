package app.jiugong.ime;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;

/** All Rime work, including first-use dictionary compilation, runs off the UI thread. */
final class EngineWorker {
    interface Result { void show(String[] words, ExpandedCandidates ready); }
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Context app;
    private volatile int revision;
    private boolean opened;  // accessed only on QUEUE

    EngineWorker(Context context) { app = context.getApplicationContext(); }

    void cancel() { ++revision; }

    void reset() {
        cancel();
        QUEUE.execute(() -> {
            if (opened) Rime.closeSession();
            opened = false;
        });
    }

    void query(Composition current, List<String> pins, Result callback, Consumer<ExpandedCandidates> expanded) {
        int id = ++revision;
        Composition request = new Composition(current);
        QUEUE.execute(() -> {
            if (id != revision) return;
            String[] result = null;
            try {
                if (!opened) opened = prepare();
                if (opened && id == revision)
                    result = request.filterCandidates(Rime.lookup(request.input()));
            } catch (IOException | LinkageError | RuntimeException ignored) {
                // A generic failure is shown by the keyboard. Never log a query.
            }
            final String[] words = result;
            if (id != revision) return;
            // A pinned extra must be resolved before a pending space takes the first result.
            boolean fallback = CandidatePins.needsSupplement(request, words, pins);
            if (!fallback) ui.post(() -> { if (id == revision) callback.show(words, null); });
            if (words == null || request.empty() || request.lockedCount() != 0) return;
            ExpandedCandidates supplement = null;
            try {
                supplement = ExpandedCandidates.supplement(request, words,
                        input -> id == revision ? Rime.lookup(input) : null);
            } catch (LinkageError | RuntimeException ignored) {
                // A failed supplement must not replace or replay the primary result.
            }
            final ExpandedCandidates more = supplement;
            if (id == revision && (fallback || more != null)) ui.post(() -> {
                if (id != revision) return;
                if (fallback) callback.show(words, more);
                else expanded.accept(more);
            });
        });
    }

    private boolean prepare() throws IOException {
        File root = new File(app.getNoBackupFilesDir(), "rime-1");
        File compiled = new File(root, "state/build");
        if (!compiled.isDirectory() && !compiled.mkdirs()) throw new IOException();
        File marker = new File(root, "ready");
        boolean deploy = !marker.exists();
        for (String file : new String[]{"default.yaml", "jiugong.schema.yaml",
                "jiugong.prism.bin", "pinyin_simp.table.bin", "pinyin_simp.reverse.bin"})
            deploy |= new File(compiled, file).length() == 0;
        if (deploy) {
            for (String file : new String[]{"default.yaml", "jiugong.schema.yaml", "pinyin_simp.dict.yaml"}) {
                try (InputStream in = app.getAssets().open("rime/" + file);
                     OutputStream out = new FileOutputStream(new File(root, file))) {
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
                }
            }
        }
        if (!Rime.open(root.getAbsolutePath(), deploy)) return false;
        if (Rime.lookup("64").length == 0) {
            Rime.closeSession();
            return false;
        }
        if (deploy) marker.createNewFile();
        return true;
    }
}
