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
    private Runnable pending, deletion;
    private PersonalMemory.Block lastBlock;
    private int generation;

    void breakSequence() {
        generation++;
        lastBlock = null;
        deletion = null;
    }

    PersonalMemory.Block previousBlock() {
        return lastBlock != null && last != null && matches(last) ? lastBlock : null;
    }
    private InputConnection connection;
    private int position = -1, remaining, deleting;
    private int unreportedDeleteFrom = -1;
    private boolean awaitingCommit;
    private int correctionFrom = -1;
    private boolean awaitingOriginalCommit;
    private long committedAt, deletedAt;
    private String last, digits, context;
    private int retyped;
    private String lastCode, pronunciation, erased, erasedCode, erasedReading;
    private boolean first, restored;
    private EditFeedback.Row negative;
    private int erasedKeys;
    private java.util.function.Consumer<Boolean> onImmediate;
    void restored() { restored = remaining == 0 && erased != null; }

    private void forgetEdit() {
        erased = erasedCode = erasedReading = null;
        erasedKeys = 0;
        restored = false;
    }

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
        } catch (RuntimeException ignored) {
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
        correctionFrom = -1;
        awaitingOriginalCommit = false;
    }

    void clear() {
        breakSequence();
        cancel();
        connection = null;
        position = -1;
        unreportedDeleteFrom = -1;
        awaitingCommit = false;
        context = last = digits = null;
        remaining = deleting = retyped = 0;
        lastCode = pronunciation = null;
        negative = null;
        onImmediate = null;
        forgetEdit();
    }

    void confirm() {
        if (pending == null) return;
        Runnable action = pending;
        cancel();
        if (matches(last)) action.run();
        else clear();
    }

    void promoteAfterConfirmation(String word, String reading, int minimum) {
        if (pending == null) return;
        Runnable accept = pending;
        pending = () -> {
            accept.run();
            data.promoteWord(word, reading, minimum);
        };
    }

    void digit(char digit) {
        confirm();
        if (erased != null) {
            if (restored || !within(deletedAt, 5000) || erasedKeys >= erasedCode.length()
                    || erasedCode.charAt(erasedKeys) != digit) forgetEdit();
            else erasedKeys++;
        }
        if (digits == null) return;
        if (remaining != 0 || !within(deletedAt, 5000) || retyped >= digits.length()
                || digits.charAt(retyped) != digit) digits = null;
        else retyped++;
    }

    void committed(InputConnection target, int after, String word, String code, String key, String whole,
                   int rank, boolean tapped, boolean pinned, String previous, String next, int threshold) {
        committed(target, after, word, code, key, whole, rank, tapped, pinned, previous, next,
                threshold, null, null, null, true);
    }

    void committed(InputConnection target, int after, String word, String code, String key, String whole,
                   int rank, boolean tapped, boolean pinned, String previous, String next, int threshold,
                   PersonalMemory.Block before, PersonalMemory.Block block, Runnable onDelete, boolean learnWord) {
        committed(target, after, word, code, key, whole, rank, tapped, pinned, previous, next, threshold,
                before, block, onDelete, learnWord, null, null, null);
    }

    void committed(InputConnection target, int after, String word, String code, String key, String whole,
                   int rank, boolean tapped, boolean pinned, String previous, String next, int threshold,
                   PersonalMemory.Block before, PersonalMemory.Block block, Runnable onDelete, boolean learnWord,
                   String input, String spelling, java.util.function.Consumer<Boolean> onImmediate) {
        boolean adjacent = target == connection && after - word.length() == position && within(deletedAt, 5000);
        String wrong = adjacent && erased != null
                && !word.equals(erased) && erasedCode.equals(input)
                && (restored || erasedKeys == input.length()) && erasedReading.equals(spelling) ? erased : null;
        EditFeedback.Row removed = adjacent ? negative : null;
        String mistake = adjacent && (pronunciation == null || pronunciation.equals(spelling))
                && digits != null && digits.equals(code) && retyped == digits.length()
                && !word.equals(last) && tapped ? last : null;
        int outstanding = mistake == null ? -1 : unreportedDeleteFrom;
        boolean originalPending = awaitingCommit;
        clear();
        if (after < word.length()) return;
        correctionFrom = outstanding;
        awaitingOriginalCommit = outstanding >= 0 && originalPending;
        connection = target;
        position = after;
        awaitingCommit = true;
        committedAt = clock.getAsLong();
        context = next;
        last = word;
        this.onImmediate = onImmediate;
        first = rank == 1;
        if (!pinned && input != null && spelling != null && PersonalMemory.valid(word+"\t"+spelling)) {
            lastCode = input;
            pronunciation = spelling;
        }
        remaining = word.length();
        digits = pinned ? null : code;
        int sequence = generation;
        deletion = onDelete;
        pending = () -> {
            if (onImmediate != null) { onImmediate.accept(false); this.onImmediate = null; }
            if (wrong != null) data.feedback(removed, input, wrong, word, spelling);
            // An accepted unrelated rewrite or reselection resolves the tentative
            // deletion without blaming the original word. Leave older events intact.
            else if (removed != null) data.retractFeedback(removed);
            if (mistake != null) data.correct(code, mistake, true);
            if (tapped && code != null && !pinned) data.correct(code, word, false);
            if (learnWord)
                data.learnSelection(key, whole, rank, tapped, previous, next, threshold);
            if (block != null && generation == sequence) {
                data.record(before, block);
                lastBlock = block;
            }
        };
        timer.postDelayed(timeout, 4000);
    }

    // The replacement is already in the editor. Consume only the outstanding
    // prefix of its notification stream: original insert, then verified deletes.
    boolean lateCorrection(int oldStart, int oldEnd, int start, int end) {
        if (correctionFrom < 0) return false;
        int base = position - last.length();
        // The editor may batch the original insert with some or all deletes.
        boolean original = awaitingOriginalCommit && oldStart == base && start >= base && start <= correctionFrom;
        boolean deletion = oldStart == correctionFrom && start >= base && start < oldStart;
        awaitingOriginalCommit = false;
        if (oldStart != oldEnd || start != end || !(original || deletion)) {
            correctionFrom = -1;
            return false;
        }
        if (!matches(last)) {
            clear();
            return false;
        }
        correctionFrom = start == base ? -1 : start;
        return true;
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
        if (current != position) {
            if (unreportedDeleteFrom < 0) unreportedDeleteFrom = position;
            applySelection(current, current);
        }
    }

    void selection(int oldStart, int oldEnd, int start, int end, boolean lateInsert) {
        // Synchronous readback can already have confirmed several backspaces.
        // Only accept their intermediate callbacks while still at the verified end.
        // Undo may be disabled or already cleared by retyping. The original
        // commit's notification can still be ahead of those backspaces.
        boolean insertion = awaitingCommit && oldStart == position - remaining
                && start > position && start <= unreportedDeleteFrom;
        // Undo can also recognize this insert. Account for any batched
        // backspaces before retyping, but leave unrelated inserts alone.
        if (lateInsert && !insertion) return;
        boolean intermediate = oldStart == unreportedDeleteFrom && start < oldStart;
        awaitingCommit = false;
        if (unreportedDeleteFrom >= 0 && oldStart == oldEnd && (insertion || intermediate)
                && start == end && start > position && connection == editor.get()
                && JiugongService.cursor(connection) == position) {
            unreportedDeleteFrom = start;
            return;
        }
        unreportedDeleteFrom = -1;
        applySelection(start, end);
    }

    private void applySelection(int start, int end) {
        if (connection == null || start == position && end == position) return;
        if (deleting == 0 || start != end || start != position - deleting || !within(committedAt, 3500)) {
            clear();
            return;
        }
        if (connection != editor.get() || JiugongService.cursor(connection) != start) { clear(); return; }
        if (deletion != null) deletion.run();
        if (onImmediate != null) { onImmediate.accept(true); onImmediate = null; }
        breakSequence();
        remaining -= deleting;
        deleting = 0;
        position = start;
        deletedAt = clock.getAsLong();
        if (lastCode == null) return;
        // A prefix is never blamed for an erased suffix. Only derive its code
        // when all physical boundaries can be proved from this pronunciation.
        if (remaining > 0 && !matches(last.substring(0, remaining))) { clear(); return; }
        if (remaining > 0 && !WordFrequency.readingDigits(pronunciation).equals(lastCode)) return;
        erased = last.substring(remaining);
        String[] parts = pronunciation.split(" ");
        erasedReading = String.join(" ", java.util.Arrays.copyOfRange(parts, remaining, parts.length));
        erasedCode = remaining == 0 ? lastCode : WordFrequency.readingDigits(erasedReading);
        erasedKeys = 0;
        if (first) negative = data.feedback(negative, erasedCode, erased, "", erasedReading);
    }
}
