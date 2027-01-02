package app.jiugong.ime;

import android.os.Handler;
import android.os.Looper;
import android.view.inputmethod.InputConnection;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

final class LearningSession {
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final WordFrequency data;
    private final LongSupplier clock;
    private final Supplier<InputConnection> editor;
    private final Runnable timeout = this::confirm;
    private Runnable pending;
    private InputConnection connection;
    private int position = -1, remaining, deleting;
    private long committedAt, deletedAt;
    private String last, digits, context;
    private int retyped;

    LearningSession(WordFrequency data, LongSupplier clock, Supplier<InputConnection> editor) {
        this.data = data;
        this.clock = clock;
        this.editor = editor;
    }

    private boolean within(long since, long duration) {
        long age = clock.getAsLong() - since;
        return age >= 0 && age <= duration;
    }

    private boolean matches(String word) {
        if (connection == null || connection != editor.get() || position < word.length()
                || JiugongService.cursor(connection) != position) return false;
        try {
            CharSequence prefix = connection.getTextBeforeCursor(word.length(), 0);
            return prefix != null && word.contentEquals(prefix);
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    String previous() {
        if (context != null && (!within(committedAt, 10_000) || !matches(context))) context = null;
        return context;
    }

    private void cancel() {
        timer.removeCallbacks(timeout);
        pending = null;
    }

    void clear() {
        cancel();
        connection = null;
        position = -1;
        context = last = digits = null;
        remaining = deleting = retyped = 0;
    }

    void confirm() {
        if (pending == null) return;
        Runnable action = pending;
        cancel();
        if (matches(last)) action.run();
        else clear();
    }

    void digit(char digit) {
        confirm();
        if (digits == null) return;
        if (remaining != 0 || !within(deletedAt, 5000) || retyped >= digits.length()
                || digits.charAt(retyped) != digit) digits = null;
        else retyped++;
    }

    void committed(InputConnection target, int after, String word, String code, String key, String whole,
                   int rank, boolean tapped, boolean pinned, String previous, String next, int threshold) {
        String mistake = digits != null && digits.equals(code) && retyped == digits.length()
                && !word.equals(last) && tapped ? last : null;
        clear();
        if (after < word.length()) return;
        connection = target;
        position = after;
        committedAt = clock.getAsLong();
        context = next;
        last = word;
        remaining = word.length();
        digits = pinned ? null : code;
        pending = () -> {
            if (mistake != null) data.correct(code, mistake, true);
            if (tapped && code != null && !pinned) data.correct(code, word, false);
            data.learnSelection(key, whole, rank, tapped, previous, next, threshold);
        };
        timer.postDelayed(timeout, 4000);
    }

    void beforeDelete(int length) {
        if (remaining < length || !within(committedAt, 3500) || !matches(last.substring(0, remaining))) {
            clear();
            return;
        }
        cancel();
        context = null;
        deleting = length;
    }

    void afterDelete() {
        if (deleting == 0) return;
        int current = JiugongService.cursor(connection);
        if (current != position) selection(current, current);
    }

    void selection(int start, int end) {
        if (connection == null || start == position && end == position) return;
        if (deleting == 0 || start != end || start != position - deleting || !within(committedAt, 3500)) {
            clear();
            return;
        }
        remaining -= deleting;
        deleting = 0;
        position = start;
        if (remaining == 0) deletedAt = clock.getAsLong();
    }
}
