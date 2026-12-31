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
        if (history.peek() != null && history.peek().position != position) history.clear();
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
            checkPosition(end);
            if (end == 0) return;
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

    boolean deleteAll(InputConnection editor, Composition composition) {
        finish(editor);
        if (editor == null || before != null) return false;
        editor.beginBatchEdit();
        try {
            int position = cursor(editor);
            checkPosition(position);
            if (!history.canPush(position) || (position == 0 && composition == null)) return false;
            CharSequence prefix = editor.getTextBeforeCursor(DeleteHistory.LIMIT + 1, 0);
            if (prefix == null || prefix.length() != position || !collapsed(editor, position)) return false;
            String text = prefix.toString();
            Composition saved = composition == null ? null : new Composition(composition);
            if (position > 0 && (!editor.deleteSurroundingText(position, 0) || cursor(editor) != 0)) return false;
            owner = editor;
            history.push(0, text, saved);
            return true;
        } catch (UnsupportedOperationException unsupported) {
            return false;
        } finally {
            editor.endBatchEdit();
        }
    }

    DeleteHistory.Step undo(InputConnection editor) {
        finish(editor);
        DeleteHistory.Step step = history.peek();
        if (editor == null || step == null || before != null) return null;
        editor.beginBatchEdit();
        try {
            if (!collapsed(editor, step.position)) {
                clear();
                return null;
            }
            if (!step.text.isEmpty() && (!editor.commitText(step.text, 1)
                    || cursor(editor) != step.position + step.text.length())) return null;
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
