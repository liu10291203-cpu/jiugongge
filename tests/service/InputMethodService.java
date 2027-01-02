package android.inputmethodservice;

import android.view.KeyEvent;
import android.content.*;
import android.content.res.Configuration;
import android.view.View;
import android.view.inputmethod.*;
import java.io.*;

// Host-side editor boundary for exercising the production service's key dispatch.
public class InputMethodService {
    public final StringBuilder text = new StringBuilder();
    public int deletes;
    public int enters;
    public int editorActions;
    public int left, right, batchDepth, edits, trailing;
    public boolean rejectCommit;
    public boolean rejectSecondCommit;
    public int commitAttempts;
    public boolean rejectDelete;
    public boolean delayDelete;
    public int prefixLimit = Integer.MAX_VALUE, suffixLimit = Integer.MAX_VALUE, prefixReads, suffixReads;
    public int maxSuffixRequest = Integer.MAX_VALUE;
    public boolean disconnected, ignoreDelete, ignoreCommit, forceCommitEnd;
    public boolean ignoreRange, unsupportedSelection, selectFirstMatch;
    public boolean deferSelection, deferDelete;
    public String selectionSnapshot;
    public boolean handlesAction;
    public boolean hidden;
    public Intent launched;
    public void startActivity(Intent intent) { launched = intent; }
    public boolean unknownCursor;
    public int selectionLength;
    public int anchor = -1, lastAction, keyEvents, lastCode, lastMeta;
    public boolean rejectAll, rejectRange, noContext, unsupportedContext, rejectPaste;
    public int focus() { return text.length() - trailing; }
    private int low() { return anchor < 0 ? focus() : Math.min(anchor, focus()); }
    private int high() { return anchor < 0 ? focus() : Math.max(anchor, focus()); }
    private boolean removeRange() {
        if (low() == high()) return false;
        int at = low();
        text.delete(at, high());
        anchor = -1;
        trailing = text.length() - at;
        return true;
    }
    public void onWindowShown() {}
    public void onWindowHidden() {}
    public void onUpdateSelection(int oldStart, int oldEnd, int start, int end, int a, int b) {}
    public void onCreate() {}
    public int orientation = Configuration.ORIENTATION_PORTRAIT;
    public void onConfigurationChanged(Configuration configuration) { orientation = configuration.orientation; }
    public int installedViews;
    public void setInputView(View view) { installedViews++; }
    public void onDestroy() {}
    public void onStartInput(EditorInfo e, boolean restart) {}
    public void onStartInputView(EditorInfo e, boolean restart) {}
    public void onFinishInputView(boolean finishing) {}
    public void onFinishInput() {}
    public boolean onKeyDown(int code, KeyEvent event) { return false; }
    public boolean onKeyUp(int code, KeyEvent event) { return false; }
    public boolean onEvaluateFullscreenMode() { return false; }
    public void requestHideSelf(int flags) { hidden = true; }
    public View onCreateInputView() { return null; }
    public boolean sendDefaultEditorAction(boolean enter) {
        if (!enter) throw new AssertionError("expected enter key");
        editorActions++;
        return handlesAction;
    }
    public static final int MODE_PRIVATE = 0;
    private File noBackup;
    public File getNoBackupFilesDir() {
        try {
            if (noBackup == null) noBackup = java.nio.file.Files.createTempDirectory(
                    new File("build/test-output/service").toPath(), "private-").toFile();
            return noBackup;
        } catch (IOException e) { throw new AssertionError(e); }
    }
    public final ClipboardManager clipboard = new ClipboardManager();
    private final java.util.Map<String,SharedPreferences> files = new java.util.HashMap<>();
    // Only system clipboard data and saved preferences survive process death.
    public void restoreAfterRestart(InputMethodService previous) {
        clipboard.clip = previous.clipboard.clip;
        previous.files.forEach((name, file) -> files.put(name, file.snapshot()));
    }
    public SharedPreferences getSharedPreferences(String name, int mode) {
        if (mode != MODE_PRIVATE) throw new AssertionError("non-private file");
        return files.computeIfAbsent(name, k -> new SharedPreferences());
    }
    public <T> T getSystemService(Class<T> cls) {
        if (cls == ClipboardManager.class) return cls.cast(clipboard);
        throw new AssertionError("unexpected system service");
    }
    private final Assets assets = new Assets();
    public Assets getAssets() { return assets; }
    public static final class Assets {
        public final java.util.Map<String, byte[]> fixtures = new java.util.HashMap<>();
        // Replay frozen native and learned-word rankings without bundled completions.
        public boolean withoutEnglishDictionary;
        public InputStream open(String name) throws IOException {
            if (withoutEnglishDictionary && name.equals("english.tsv")) throw new FileNotFoundException(name);
            if (!fixtures.isEmpty()) {
                byte[] data = fixtures.get(name);
                if (data == null) throw new FileNotFoundException(name);
                return new ByteArrayInputStream(data);
            }
            return new FileInputStream("build/out/assets/" + name);
        }
    }
    private InputConnection connection;
    public void replaceConnection() { connection = null; }
    public InputConnection getCurrentInputConnection() {
        if (disconnected) return null;
        if (connection == null) connection = createConnection();
        return connection;
    }
    private InputConnection createConnection() {
        return new InputConnection() {
            private int pendingStart = -1, pendingEnd;
            private Runnable pendingDelete;

            public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
                if (unknownCursor) return null;
                ExtractedText result = new ExtractedText();
                result.startOffset = Math.max(0, low() - request.hintMaxChars);
                if (selectionSnapshot != null && low() < high()) {
                    result.startOffset = low();
                    result.text = selectionSnapshot.substring(0, Math.min(request.hintMaxChars, selectionSnapshot.length()));
                }
                result.selectionStart = (anchor < 0 ? focus() : anchor) - result.startOffset;
                result.selectionEnd = focus() - result.startOffset + selectionLength;
                return result;
            }
            public boolean beginBatchEdit() { batchDepth++; edits++; return true; }
            public boolean endBatchEdit() {
                if (--batchDepth == 0 && pendingDelete != null) {
                    pendingDelete.run();
                    pendingDelete = null;
                }
                if (batchDepth == 0 && pendingStart >= 0) {
                    setSelection(pendingStart, pendingEnd);
                    pendingStart = -1;
                }
                return true;
            }
            public CharSequence getTextBeforeCursor(int length, int flags) {
                prefixReads++;
                length = Math.min(length, prefixLimit);
                if (unsupportedContext) throw new UnsupportedOperationException();
                return noContext ? null : text.substring(Math.max(0, low() - length), low());
            }
            public CharSequence getTextAfterCursor(int length, int flags) {
                suffixReads++;
                if (length > maxSuffixRequest) return "";
                length = Math.min(length, suffixLimit);
                return noContext ? null : text.substring(high(), Math.min(text.length(), high() + length));
            }
            public CharSequence getSelectedText(int flags) {
                if (unsupportedSelection) throw new UnsupportedOperationException();
                if (selectionSnapshot != null) return null;
                return low() == high() ? null : text.substring(low(), high());
            }
            public boolean setSelection(int from, int to) {
                if (rejectRange || Math.min(from, to) < 0 || Math.max(from, to) > text.length()) return false;
                if (ignoreRange) return true;
                if (deferSelection && batchDepth > 0) {
                    pendingStart = from;
                    pendingEnd = to;
                    return true;
                }
                if (selectFirstMatch && from < to) {
                    to -= from;
                    from = 0;
                }
                anchor = from == to ? -1 : from;
                trailing = text.length() - to;
                return true;
            }
            public boolean performContextMenuAction(int id) {
                lastAction = id;
                switch (id) {
                    case android.R.id.selectAll: return !rejectAll && setSelection(0, text.length());
                    case android.R.id.copy: return low() != high();
                    case android.R.id.cut: return removeRange();
                    case android.R.id.paste: return !rejectPaste && commitText("X", 1);
                    default: throw new AssertionError("unexpected context action");
                }
            }
            public boolean sendKeyEvent(KeyEvent event) {
                keyEvents++;
                lastCode = event.code;
                lastMeta = event.meta;
                return true;
            }
            public boolean deleteSurroundingText(int before, int after) {
                if (rejectDelete) return false;
                if (ignoreDelete) return true;
                int end = text.length() - trailing;
                if (deferDelete && batchDepth > 0) {
                    pendingDelete = () -> {
                        text.delete(end - before, end + after);
                        trailing = text.length() - (end - before);
                    };
                    return true;
                }
                text.delete(end - before, end + after);
                return true;
            }
            public boolean commitText(CharSequence word, int cursor) {
                int attempt = commitAttempts++;
                if (rejectCommit || (rejectSecondCommit && attempt == 1)) return false;
                if (ignoreCommit) return true;
                removeRange();
                int start = text.length() - trailing;
                text.insert(start, word);
                // Positive offsets count from the end minus one. Others count from the start.
                if (forceCommitEnd) cursor = 1;
                int pos = start + (cursor > 0 ? word.length() + cursor - 1 : cursor);
                trailing = text.length() - Math.max(0, Math.min(pos, text.length()));
                return true;
            }
        };
    }
    public void sendDownUpKeyEvents(int code) {
        if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            left++;
            trailing = Math.min(text.length(), trailing + 1);
            return;
        }
        if (code == KeyEvent.KEYCODE_DPAD_RIGHT) {
            right++;
            trailing = Math.max(0, trailing - 1);
            return;
        }
        if (code == KeyEvent.KEYCODE_ENTER) {
            enters++;
            return;
        }
        if (code != KeyEvent.KEYCODE_DEL) throw new AssertionError("unexpected key " + code);
        deletes++;
        if (delayDelete) return;
        if (removeRange()) return;
        if (text.length() > trailing) text.deleteCharAt(text.length() - trailing - 1);
    }
}
