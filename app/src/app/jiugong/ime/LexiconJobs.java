package app.jiugong.ime;

import java.io.*;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class LexiconJobs implements AutoCloseable {
    interface Assets {
        InputStream open(String name) throws IOException;
    }

    private final ScheduledThreadPoolExecutor worker = new ScheduledThreadPoolExecutor(1);
    private final Executor main;
    private volatile int generation;
    private Future<?> pending;

    LexiconJobs(Executor main) {
        this.main = main;
        worker.setRemoveOnCancelPolicy(true);
    }

    void load(Assets assets, Consumer<Lexicon> show) {
        submit(0, () -> {
            try (InputStream dictionary = assets.open("rime/pinyin_simp.dict.yaml");
                 InputStream idioms = assets.open("rime/idioms.txt")) {
                return Lexicon.read(dictionary, idioms);
            } catch (IOException unavailable) {
                return null;
            }
        }, show);
    }

    void search(Lexicon index, String query, Consumer<List<Lexicon.Entry>> show) {
        submit(220, () -> index.search(query), show);
    }

    private <Result> void submit(int delay, Supplier<Result> work, Consumer<Result> show) {
        cancel();
        int request = generation;
        pending = worker.schedule(() -> {
            Result result = work.get();
            if (request != generation) return;
            main.execute(() -> {
                if (request == generation) show.accept(result);
            });
        }, delay, TimeUnit.MILLISECONDS);
    }

    void cancel() {
        generation++;
        if (pending != null) pending.cancel(true);
        pending = null;
    }

    @Override public void close() {
        cancel();
        worker.shutdownNow();
    }
}
