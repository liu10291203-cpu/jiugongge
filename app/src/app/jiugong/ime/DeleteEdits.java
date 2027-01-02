package app.jiugong.ime;

import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.InputConnection;
import static app.jiugong.ime.JiugongService.cursor;

final class DeleteEdits {
    private final DeleteHistory history = new DeleteHistory();
    private InputConnection owner;
    private String before, after;
    private int original, pendingFrom, pendingTo, pendingRangeStart = -1;
    private int pendingProbeEnd = -1;
    private int restorePosition, pendingRestores;
    private int inserted, insertEnd = -1;
    private int restoredFrom = -1;
    private boolean awaitingRestoredInsert;
    private boolean holding, pendingWhole;

    void clear() {
        history.clear();
        owner = null;
        before = after = null;
        pendingFrom = pendingTo = 0;
        pendingRestores = 0;
        inserted = 0;
        insertEnd = -1;
        restoredFrom = -1;
        awaitingRestoredInsert = false;
        pendingRangeStart = pendingProbeEnd = -1;
        holding = pendingWhole = false;
    }

    void connected(InputConnection editor) {
        if (owner != null && owner != editor) clear();
    }

    void composing() {
        // Entering pinyin invalidates undo, but doesn't move the editor cursor.
        if (before != null || history.peek() != null) clear();
    }

    // Track only the length of consecutive unacknowledged inserts. Plain keys
    // don't read the cursor, so anchor them at the next verified edit.
    void committed(InputConnection editor, int length, int end) {
        int previous = editor == owner && (insertEnd < 0 || end < 0 || insertEnd == end - length)
                ? inserted : 0;
        int restore = editor == owner && inserted == 0 && insertEnd == end - length ? restoredFrom : -1;
        boolean awaiting = awaitingRestoredInsert;
        clear();
        owner = editor;
        inserted = Math.min(DeleteHistory.LIMIT, previous + length);
        insertEnd = end;
        restoredFrom = restore;
        awaitingRestoredInsert = restore >= 0 && awaiting;
    }

    // Restoring pinyin deletes a whole commit in one verified edit. A direct
    // re-pick can land at the same base before the editor reports that edit.
    void restored(InputConnection editor, int from, int base) {
        boolean awaiting = editor == owner && inserted > 0 && insertEnd == from;
        clear();
        owner = editor;
        restoredFrom = from;
        awaitingRestoredInsert = awaiting;
        insertEnd = base;
    }

    boolean lateRestore(InputConnection editor, int oldStart, int oldEnd, int start, int end,
                        String word, int position) {
        if (restoredFrom < 0) return false;
        int base = insertEnd - inserted;
        int from = restoredFrom;
        boolean first = awaitingRestoredInsert && oldStart == base;
        boolean original = first && start == from;
        boolean removed = (first || oldStart == from) && start == base;
        restoredFrom = -1;
        awaitingRestoredInsert = false;
        if (oldStart != oldEnd || start != end || !(original || removed) || editor != owner) return false;
        if (inserted == 0) {
            if (!original || cursor(editor) != base) return false;
        } else {
            if (word == null || position != insertEnd || word.length() != inserted || cursor(editor) != position)
                return false;
            try {
                CharSequence prefix = editor.getTextBeforeCursor(word.length(), 0);
                if (prefix == null || !word.contentEquals(prefix)) return false;
            } catch (UnsupportedOperationException ignored) {
                return false;
            }
        }
        if (original) restoredFrom = from;
        return true;
    }

    boolean lateInsert(InputConnection editor, int oldStart, int oldEnd, int start, int end) {
        if (inserted == 0) return false;
        // The first acknowledgement can arrive after several plain keys, but
        // before backspace. Keep the length of just the unreported suffix.
        if (insertEnd < 0 && editor == owner && oldStart >= 0 && oldStart == oldEnd
                && start == end && start > oldStart && start - oldStart < inserted) {
            inserted -= start - oldStart;
            return false;
        }
        int from = insertEnd - inserted;
        inserted = 0;
        if (editor == null || editor != owner || from < 0 || oldStart != from || oldEnd != from
                || start != end || start <= from || start > insertEnd) return false;
        DeleteHistory.Step step = history.peek();
        if (step == null && start == insertEnd) return false;
        int actual = step == null ? insertEnd : step.whole ? 0 : step.position;
        if (cursor(editor) != actual) return false;
        inserted = insertEnd - start;
        return true;
    }

    private void checkPosition(int position) {
        DeleteHistory.Step step = history.peek();
        // 整段删除后的光标在零位，保存的原位置只用于撤回。
        if (step != null && (step.whole ? 0 : step.position) != position) {
            history.clear();
            pendingRestores = 0;
        }
    }

    private boolean pendingSelection(InputConnection editor, int from, int to) {
        DeleteHistory.Step step = history.peek();
        if (step == null) return false;
        // 退格通知尚未到齐时可能已经撤回。退格终点与当前栈顶不一定相同。
        boolean deleting = pendingFrom >= from && from > to && to >= pendingTo;
        if (step.whole) return deleting && cursor(editor) == 0;
        // 上滑只会从退格终点直接归零，也可能与之前的退格合并通知。
        boolean clearing = pendingWhole && to == 0 && from >= pendingTo && from <= pendingFrom;
        boolean undoing = pendingTo <= from && from < to && to < step.position;
        return (deleting || clearing || undoing) && (to == step.position || cursor(editor) == step.position);
    }

    void selection(InputConnection editor, int oldStart, int oldEnd, int start, int end) {
        connected(editor);
        if (owner == null) return;
        if (start < 0 || start != end) {
            clear();
            return;
        }
        // 上滑未删成时，批末的文末通知可能在光标已复位后才送达。
        if (pendingProbeEnd >= 0) {
            int probeEnd = pendingProbeEnd;
            pendingProbeEnd = -1;
            DeleteHistory.Step step = history.peek();
            if (start == probeEnd && oldStart == oldEnd && step != null && !step.whole
                    && oldStart == step.position && cursor(editor) == oldStart) return;
        }
        // 连续上下滑时，上次整段撤回的 0 → 原光标通知可能晚于下一次清空。
        if (pendingRestores > 0 && oldStart == 0 && oldEnd == 0 && start == restorePosition) {
            pendingRestores--;
            DeleteHistory.Step step = history.peek();
            if (step != null && step.position == start) {
                try {
                    // 后一轮可能已清空，甚至也已撤回。保留紧随其后的原光标 → 0，
                    // 等归零通知到达时再由 pendingSelection 核对实际光标。
                    if (step.whole ? empty(editor) : pendingRestores > 0 && cursor(editor) == start) {
                        pendingFrom = pendingTo = start;
                        pendingWhole = true;
                        return;
                    }
                } catch (UnsupportedOperationException ignored) {
                }
            }
        }
        // 选区退格从较大端点向左删除。只接纳与实际删除的两个端点都吻合的通知。
        int from = Math.max(oldStart, oldEnd);
        boolean rangeDelete = pendingRangeStart >= 0 && Math.min(oldStart, oldEnd) == pendingRangeStart
                && from == pendingFrom && start <= pendingRangeStart;
        pendingRangeStart = -1;
        if (before != null) {
            if (holding) return;
            finish(editor);
        } else if ((oldStart == oldEnd || rangeDelete) && pendingSelection(editor, from, start)) {
            if (from > start && start > (pendingWhole ? 0 : pendingTo)) {
                pendingFrom = start;
                return;
            }
        } else checkPosition(start);
        // 删除已到终点，后续只接受向撤回落点靠近的通知。
        pendingFrom = 0;
        pendingTo = start;
        pendingWhole = false;
    }

    void begin(InputConnection editor, boolean repeating) {
        connected(editor);
        pendingProbeEnd = -1;
        pendingRestores = 0;
        if (editor == null || (holding && repeating)) return;
        finish(editor);
        try {
            ExtractedText offsets = EditorSelection.offsets(editor);
            if (offsets == null) {
                clear();
                return;
            }
            int start = offsets.startOffset + Math.min(offsets.selectionStart, offsets.selectionEnd);
            int end = offsets.startOffset + Math.max(offsets.selectionStart, offsets.selectionEnd);
            if (end == 0) return;
            checkPosition(end);
            int selected = end - start;
            if (selected > DeleteHistory.LIMIT) {
                clear();
                return;
            }
            int count = Math.min(start, DeleteHistory.LIMIT - selected);
            if (!repeating) count = selected == 0 ? Math.min(count, 128) : 0;
            CharSequence range = selected == 0 ? "" : editor.getSelectedText(0);
            CharSequence prefix = count > 0 ? editor.getTextBeforeCursor(count, 0) : "";
            if (range == null || range.length() != selected || prefix == null || prefix.length() > count) {
                clear();
                return;
            }
            owner = editor;
            before = prefix.toString() + range;
            after = stringAfter(editor);
            original = end;
            if (selected > 0) {
                pendingRangeStart = start;
                pendingFrom = end;
            }
            holding = repeating;
        } catch (UnsupportedOperationException unsupported) {
            clear();
        }
    }

    void finish(InputConnection editor) {
        connected(editor);
        holding = false;
        if (before == null) return;
        try {
            int position = cursor(editor);
            if (position == original) return;
            int count = original - position;
            if (position < 0 || count < 0 || count > before.length() || !history.canPush(count)
                    || (after != null && !after.equals(stringAfter(editor)))) {
                clear();
                return;
            }
            // 首步可能已被 20 步上限淘汰，单独保留这批退格的起点直到收到最终通知。
            if (history.peek() == null || pendingFrom < original) pendingFrom = original;
            if (insertEnd < 0) insertEnd = original;
            pendingTo = position;
            pendingWhole = false;
            history.push(position, before.substring(before.length() - count), null);
            before = after = null;
        } catch (UnsupportedOperationException unsupported) {
            clear();
        }
    }

    private static String stringAfter(InputConnection editor) {
        CharSequence suffix = editor.getTextAfterCursor(16, 0);
        return suffix == null ? null : suffix.toString();
    }

    private static boolean collapsed(InputConnection editor, int position) {
        CharSequence range = editor.getSelectedText(0);
        return (range == null || range.length() == 0) && cursor(editor) == position;
    }

    private static boolean empty(InputConnection editor) {
        CharSequence before = editor.getTextBeforeCursor(1, 0);
        CharSequence after = editor.getTextAfterCursor(1, 0);
        return before != null && after != null && before.length() == 0 && after.length() == 0
                && cursor(editor) == 0;
    }

    boolean deleteAll(InputConnection editor, Composition composition) {
        finish(editor);
        pendingProbeEnd = -1;
        if (editor == null || before != null) return false;
        editor.beginBatchEdit();
        int restore = -1;
        boolean batchOpen = true;
        try {
            int position = cursor(editor);
            checkPosition(position);
            if (position < 0 || position > DeleteHistory.LIMIT || !collapsed(editor, position)) return false;
            CharSequence suffix = editor.getTextAfterCursor(DeleteHistory.LIMIT - position + 1, 0);
            if (suffix == null) return false;
            int end = position + suffix.length();
            if (!history.canPush(end) || (end == 0 && composition == null)) return false;
            if (end != position) {
                restore = position;
                if (!editor.setSelection(end, end) || !collapsed(editor, end)) return false;
            }
            // 大范围读取可能被截成空串，即使没移动光标也要在删除前复核末尾。
            CharSequence rest = editor.getTextAfterCursor(1, 0);
            if (rest == null || rest.length() != 0) return false;
            CharSequence all = editor.getTextBeforeCursor(end + 1, 0);
            if (all == null || all.length() != end) return false;
            String text = all.toString();
            Composition saved = composition == null ? null : new Composition(composition);
            if (end > 0 && !editor.deleteSurroundingText(end, 0)) return false;
            // 有些宿主在批末才执行删除，此前读到的仍是原文。
            batchOpen = false;
            editor.endBatchEdit();
            if (!empty(editor)) {
                if (restore >= 0 && history.peek() != null && cursor(editor) == end) pendingProbeEnd = end;
                return false;
            }
            restore = -1;
            owner = editor;
            pendingFrom = Math.max(pendingFrom, position);
            if (insertEnd < 0) insertEnd = position;
            pendingTo = position;
            pendingWhole = position > 0;
            history.push(position, text, saved, true);
            return true;
        } catch (UnsupportedOperationException unsupported) {
            return false;
        } finally {
            try {
                if (restore >= 0) editor.setSelection(restore, restore);
            } catch (UnsupportedOperationException ignored) {
            } finally {
                if (batchOpen) editor.endBatchEdit();
            }
        }
    }

    private static void ensureStart(InputConnection editor, int length) {
        try {
            CharSequence suffix = editor.getTextAfterCursor(1, 0);
            if (suffix == null || suffix.length() != 0) return;
            // 宿主可能固定落在文末，或仍在等批末写入。把补定位排在同一批内。
            int position = cursor(editor);
            if (position == length || position == 0) editor.setSelection(0, 0);
        } catch (UnsupportedOperationException ignored) {
            // 补定位不可用时仍以批末实际光标和正文为准。
        }
    }

    DeleteHistory.Step undo(InputConnection editor) {
        finish(editor);
        pendingProbeEnd = -1;
        DeleteHistory.Step step = history.peek();
        if (editor == null || step == null || before != null) return null;
        editor.beginBatchEdit();
        try {
            if (step.whole && !empty(editor) || !step.whole && !collapsed(editor, step.position)) {
                clear();
                return null;
            }
            if (!step.text.isEmpty()) {
                boolean atStart = step.whole && step.position == 0;
                if (!editor.commitText(step.text, atStart ? 0 : 1)) return null;
                if (atStart) ensureStart(editor, step.text.length());
                else if (step.whole && step.position != step.text.length()
                        && !editor.setSelection(step.position, step.position)) return null;
            }
        } catch (UnsupportedOperationException unsupported) {
            clear();
            return null;
        } finally {
            editor.endBatchEdit();
        }
        // Some editors apply setSelection only when the batch ends.
        int expected = step.whole ? step.position : step.position + step.text.length();
        if (!step.text.isEmpty()) {
            if (cursor(editor) != expected) return null;
            // 文首回填被宿主全部过滤时光标仍在零位，须确认批末已有正文。
            if (expected == 0) {
                try {
                    CharSequence suffix = editor.getTextAfterCursor(1, 0);
                    if (suffix == null || suffix.length() == 0) return null;
                } catch (UnsupportedOperationException unsupported) {
                    return null;
                }
            }
        }
        if (history.peek() != step) return null;
        history.pop();
        if (step.whole && expected > 0) {
            if (restorePosition != expected) pendingRestores = 0;
            restorePosition = expected;
            pendingRestores++;
        } else pendingRestores = 0;
        return step;
    }
}
