package android.view.inputmethod;

public interface InputConnection {
    boolean beginBatchEdit();
    boolean endBatchEdit();
    boolean commitText(CharSequence text, int cursor);
    ExtractedText getExtractedText(ExtractedTextRequest request, int flags);
    CharSequence getTextBeforeCursor(int length, int flags);
    CharSequence getSelectedText(int flags);
    boolean deleteSurroundingText(int before, int after);
}
