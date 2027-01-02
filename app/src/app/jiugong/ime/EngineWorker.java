package app.jiugong.ime;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.*;
import java.util.HashMap;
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
    // The UI only passes the reference from one query to the next. All reads and
    // writes of the batch contents happen in order on QUEUE.
    private Batch last;

    private static final class Batch {
        private String code;
        private final HashMap<String, String[]> rows = new HashMap<>();

        // Fixed dictionary, no Rime learning. Reuse raw rows only, never a
        // filtered, personalised or ranked result. Keep no chain of batches.
        String[] lookup(String input, Batch previous) {
            if (code == null) return Rime.lookup(input);
            String[] row = previous != null && previous.code != null
                    && code.length() == previous.code.length() + 1 && code.startsWith(previous.code)
                    ? previous.rows.get(input) : null;
            if (row == null) row = Rime.lookup(input);
            // On append, short deletions and syllables with an explicit tail
            // won't match. Keep plain syllables and edits near the end.
            int n = code.length();
            if (rows.size() < 64 && input.length() >= n && input.indexOf('\'') < 0
                    && (input.charAt(0) >= 'a' || n <= 2 || input.regionMatches(0, code, 0, n - 2)))
                rows.put(input, row);
            return row;
        }
    }

    EngineWorker(Context context) { app = context.getApplicationContext(); }

    void cancel() {
        ++revision;
        last = null;
        QUEUE.execute(() -> { BeamSearch.clear(false); NeuralRank.clearSession(); });
    }

    void reset() {
        cancel();
        QUEUE.execute(() -> {
            BeamSearch.clear(true);
            NeuralRank.release();
            if (opened) Rime.closeSession();
            opened = false;
        });
    }

    void score(NeuralRank request, Consumer<Integer> done) {
        int id = revision;
        QUEUE.execute(() -> {
            if (id != revision) return;
            int winner = NeuralRank.score(request, () -> app.getAssets().open(NeuralRank.ASSET));
            if (id == revision) ui.post(() -> { if (id == revision) done.accept(winner); });
        });
    }

    void query(Composition current, List<String> pins, boolean beam, boolean neural,
               Result callback, Consumer<ExpandedCandidates> expanded) {
        int id = ++revision;
        Composition request = new Composition(current);
        Batch previous = last;
        Batch batch = last = new Batch();
        QUEUE.execute(() -> {
            if (id != revision) return;
            String[] result = null;
            try {
                if (!opened) opened = prepare();
                if (opened && id == revision) {
                    String code = request.decoderInput();
                    if (!code.isEmpty() && request.lockedCount() == 0 && code.indexOf('\'') < 0)
                        batch.code = code;
                    result = request.filterCandidates(batch.lookup(code, previous));
                }
            } catch (IOException | LinkageError | RuntimeException ignored) {
                // A generic failure is shown by the keyboard. Never log a query.
            }
            final String[] words = result;
            if (id != revision) return;
            // A pinned extra must be resolved before a pending space takes the first result.
            // Publish once for long full spellings. Do not move a visible third choice under a tap.
            boolean useBeam = beam && words != null && request.beamEligible();
            if (!useBeam) BeamSearch.clear(!beam);
            // Wait for the definitive bar when a sentence might move. Never
            // reorder a published primary result under the user's tap.
            boolean waitForRank = neural && words != null && words.length > 1
                    && request.neuralEligible() && request.assembled(words[0], null);
            boolean fallback = useBeam || waitForRank || CandidatePins.needsSupplement(request, words, pins);
            if (!fallback) ui.post(() -> { if (id == revision) callback.show(words, null); });
            if (words == null || request.empty() || request.lockedCount() != 0) return;
            ExpandedCandidates supplement = null;
            try {
                supplement = ExpandedCandidates.supplement(request, words,
                        input -> id == revision ? batch.lookup(input, previous) : null);
            } catch (LinkageError | RuntimeException ignored) {
                // A failed supplement must not replace or replay the primary result.
            }
            if (useBeam && id == revision)
                BeamSearch.supplement(request, supplement, () -> app.getAssets().open("beam.bin"));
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
        RimeDeployment deployment = new RimeDeployment(root);
        boolean deploy = deployment.needsDeploy();
        if (deploy) {
            deployment.begin();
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
        if ((deploy && !deployment.complete()) || Rime.lookup("64").length == 0) {
            Rime.closeSession();
            return false;
        }
        if (deploy) deployment.markReady();
        return true;
    }
}
