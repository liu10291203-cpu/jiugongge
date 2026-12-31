package app.jiugong.ime;

import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.InputConnection;
import static app.jiugong.ime.JiugongService.cursor;

final class DeleteEdits {
    private final DeleteHistory history = new DeleteHistory();
    private InputConnection owner;
    private String before, after;
    private int original;
    private boolean holding;

    void clear() {
        history.clear();
        owner = null;
        before = after = null;
        holding = false;
    }

    void connected(InputConnection editor) {
        if (owner != null && owner != editor) clear();
    }

    private void checkPosition(int position) {
        DeleteHistory.Step step = history.peek();
        // 整段删除后的光标在零位，保存的原位置只用于撤回。
        if (step != null && (step.whole ? 0 : step.position) != position) history.clear();
    }

    void selection(InputConnection editor, int start, int end) {
        connected(editor);
        if (owner == null) return;
        if (start < 0 || start != end) clear();
        else if (before == null) checkPosition(start);
        else if (!holding) finish(editor);
    }

    void begin(InputConnection editor, boolean repeating) {
        connected(editor);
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
        if (editor == null || before != null) return false;
        editor.beginBatchEdit();
        int restore = -1;
        try {
            int position = cursor(editor);
            checkPosition(position);
            if (position < 0 || position > DeleteHistory.LIMIT || !collapsed(editor, position)) return false;
            CharSequence suffix = editor.getTextAfterCursor(DeleteHistory.LIMIT - position + 1, 0);
            if (suffix == null) return false;
            int end = position + suffix.length();
            if (!history.canPush(end) || (end == 0 && composition == null)) return false;
            // 宿主可能只返回一部分后文。先核对末尾，再从末尾取完整快照。
            if (end != position) {
                restore = position;
                if (!editor.setSelection(end, end) || !collapsed(editor, end)) return false;
                CharSequence rest = editor.getTextAfterCursor(1, 0);
                if (rest == null || rest.length() != 0) return false;
            }
            CharSequence all = editor.getTextBeforeCursor(end + 1, 0);
            if (all == null || all.length() != end) return false;
            String text = all.toString();
            Composition saved = composition == null ? null : new Composition(composition);
            if (end > 0 && !editor.deleteSurroundingText(end, 0)) return false;
            if (!empty(editor)) return false;
            restore = -1;
            owner = editor;
            history.push(position, text, saved, true);
            return true;
        } catch (UnsupportedOperationException unsupported) {
            return false;
        } finally {
            try {
                if (restore >= 0) editor.setSelection(restore, restore);
            } catch (UnsupportedOperationException ignored) {
            } finally {
                editor.endBatchEdit();
            }
        }
    }

    DeleteHistory.Step undo(InputConnection editor) {
        finish(editor);
        DeleteHistory.Step step = history.peek();
        if (editor == null || step == null || before != null) return null;
        editor.beginBatchEdit();
        try {
            if (step.whole && !empty(editor) || !step.whole && !collapsed(editor, step.position)) {
                clear();
                return null;
            }
            if (!step.text.isEmpty() && (!editor.commitText(step.text, 1)
                    || (step.whole && step.position != step.text.length()
                        && !editor.setSelection(step.position, step.position))
                    || cursor(editor) != step.position + (step.whole ? 0 : step.text.length()))) return null;
            history.pop();
            return step;
        } catch (UnsupportedOperationException unsupported) {
            clear();
            return null;
        } finally {
            editor.endBatchEdit();
        }
    }
}
