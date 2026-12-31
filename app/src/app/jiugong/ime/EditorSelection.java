package app.jiugong.ime;

import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputConnection;

/** Only offsets survive a keystroke. Android selection offsets are UTF-16 units. */
final class EditorSelection {
    private static final int WINDOW = 4096;
    private static final int END_WINDOW = 65536;
    private int start = -1, end = -1, anchor = -1;
    private boolean extending, rangeWithoutOffsets, splitContext;
    private boolean verifyOnMove;

    void update(int start, int end) {
        // A callback may describe an earlier key in a run of moves.
        verifyOnMove |= this.start != start || this.end != end;
        remember(start, end);
    }

    private void remember(int start, int end) {
        rangeWithoutOffsets = false;
        // Re-entering selection mode can make the existing focus the new anchor.
        if (this.start == start && this.end == end) return;
        // A sorted range can follow a stale callback that did not include the anchor.
        if (extending && anchor >= 0 && end == anchor) {
            this.start = end;
            this.end = start;
        } else {
            this.start = start;
            this.end = end;
        }
    }

    void stop() { extending = false; anchor = -1; }
    boolean extending() { return extending; }
    boolean selected() { return rangeWithoutOffsets || (start >= 0 && end >= 0 && start != end); }

    static ExtractedText offsets(InputConnection ic) {
        return offsets(ic, 1);
    }

    static ExtractedText offsets(InputConnection ic, int hintMaxChars) {
        ExtractedTextRequest request = new ExtractedTextRequest();
        request.hintMaxChars = hintMaxChars;
        request.hintMaxLines = 1;
        try {
            ExtractedText t = ic.getExtractedText(request, 0);
            if (t != null && t.startOffset >= 0 && t.selectionStart >= 0 && t.selectionEnd >= 0)
                return t;
        } catch (UnsupportedOperationException ignored) {}
        return null;
    }

    static boolean movedOrSelected(InputConnection ic, int position) {
        ExtractedText t = offsets(ic);
        if (t == null) return selectedLength(ic) > 0;
        return t.selectionStart != t.selectionEnd
                || (position >= 0 && t.startOffset + t.selectionStart != position);
    }

    private boolean readOffsets(InputConnection ic) {
        ExtractedText t = offsets(ic);
        if (t == null) return false;
        remember(t.startOffset + t.selectionStart, t.startOffset + t.selectionEnd);
        verifyOnMove = false;
        return true;
    }

    private static int selectedLength(InputConnection ic) {
        try {
            CharSequence selected = ic.getSelectedText(0);
            return selected == null ? 0 : selected.length();
        } catch (UnsupportedOperationException ignored) {
            return 0;
        }
    }

    void sync(InputConnection ic) {
        if (ic == null) {
            remember(-1, -1);
            return;
        }
        if (!readOffsets(ic) && (start < 0 || end < 0)) {
            int length = selectedLength(ic);
            rangeWithoutOffsets = length > 0;
            try {
                CharSequence before = ic.getTextBeforeCursor(END_WINDOW, 0);
                // A full window or a leading low surrogate cannot establish the document start.
                if (before != null && before.length() < END_WINDOW
                        && (before.length() == 0 || !Character.isLowSurrogate(before.charAt(0)))) {
                    remember(before.length(), before.length() + length);
                    verifyOnMove = false;
                }
            } catch (UnsupportedOperationException ignored) {}
        }
    }

    private boolean set(InputConnection ic, int from, int to) {
        if (from < 0 || to < 0) return false;
        try {
            if (!ic.setSelection(from, to)) return false;
            remember(from, to);
            return true;
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static boolean menu(InputConnection ic, int id) {
        try {
            return ic.performContextMenuAction(id);
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    void action(InputConnection ic, String action) {
        if (ic == null) return;
        switch (action) {
            case "选择模式":
                if (extending) stop();
                else {
                    sync(ic);
                    anchor = end;
                    extending = true;
                }
                return;
            case "全选":
                stop();
                if (menu(ic, android.R.id.selectAll)) update(-1, -1);
                // The suffix starts at the host's current range, which may have moved before notification.
                else if (!readOffsets(ic) || !set(ic, 0, documentEnd(ic)))
                    shortcut(ic, KeyEvent.KEYCODE_A, KeyEvent.META_CTRL_ON);
                sync(ic);
                return;
            case "复制":
            case "剪切":
                sync(ic);
                if (!selected()) return;
                if ("复制".equals(action)) {
                    menu(ic, android.R.id.copy);
                    sync(ic);
                    return;
                }
                if (menu(ic, android.R.id.cut)) edited(ic);
                return;
            case "粘贴":
                if (menu(ic, android.R.id.paste)) edited(ic);
                return;
            default:
                move(ic, action);
        }
    }

    void edited(InputConnection ic) {
        stop();
        update(-1, -1);
        sync(ic);
    }

    private int documentEnd(InputConnection ic) {
        if (start < 0 || end < 0) return -1;
        try {
            CharSequence after = ic.getTextAfterCursor(END_WINDOW, 0);
            if (after != null && after.length() < END_WINDOW) {
                // Even a short reply can stop halfway through a surrogate pair.
                int length = after.length();
                if (length > 0 && Character.isHighSurrogate(after.charAt(length - 1))) return -1;
                return Math.max(start, end) + length;
            }
        } catch (UnsupportedOperationException ignored) {}
        return -1;
    }

    private String context(InputConnection ic, boolean before, int at, int limit) {
        splitContext = false;
        String text = readContext(ic, before, at, limit);
        if (text == null || text.isEmpty()) return text;
        // The host or our UTF-16 limit can split a surrogate pair at the far edge.
        if (before && Character.isLowSurrogate(text.charAt(0))) {
            if (text.length() == 1) { splitContext = true; return null; }
            return text.substring(1);
        }
        if (!before && Character.isHighSurrogate(text.charAt(text.length() - 1))) {
            if (text.length() == 1) { splitContext = true; return null; }
            return text.substring(0, text.length() - 1);
        }
        return text;
    }

    // The before/after APIs exclude the selection. Include its near edge when
    // crossing back towards the anchor, without changing the editor's selection.
    private String readContext(InputConnection ic, boolean before, int at, int limit) {
        int low = Math.min(start, end), high = Math.max(start, end);
        int inside = before ? at - low : high - at;
        try {
            String part = "";
            if (inside > 0) {
                CharSequence range = ic.getSelectedText(0);
                if (range == null || range.length() != high - low) return null;
                int n = Math.min(inside, limit);
                part = (before ? range.subSequence(inside - n, inside) : range.subSequence(0, n)).toString();
            }
            int need = limit - part.length();
            if (need == 0 || (before && low == 0)) return part;
            CharSequence rest = before ? ic.getTextBeforeCursor(need, 0) : ic.getTextAfterCursor(need, 0);
            if (rest == null) return part.isEmpty() ? null : part;
            return before ? rest + part : part + rest;
        } catch (UnsupportedOperationException ignored) {
            return null;
        }
    }

    private int adjacent(String text, int at, boolean back) {
        if (text == null) {
            // Even the first step from a collapsed anchor can split a surrogate pair.
            if (extending || selected()) return -1;
            return back ? Math.max(0, at - 1) : at + 1;
        }
        if (text.isEmpty()) return at;
        return back ? at - Character.charCount(text.codePointBefore(text.length()))
                : at + Character.charCount(text.codePointAt(0));
    }

    private static boolean newline(char ch) { return ch == '\n' || ch == '\r'; }

    private static int lineStart(String text, int end) {
        while (end > 0 && !newline(text.charAt(end - 1))) end--;
        return end;
    }

    private static int lineEnd(String text, int start) {
        while (start < text.length() && !newline(text.charAt(start))) start++;
        return start;
    }

    private static int column(String text, int from, int to, int column) {
        return text.offsetByCodePoints(from, Math.min(column, text.codePointCount(from, to)));
    }

    private int vertical(InputConnection ic, int at, boolean up) {
        String before = context(ic, true, at, WINDOW);
        boolean splitBefore = splitContext;
        if (before == null) {
            String after = up ? null : context(ic, false, at, 2);
            if (splitBefore || splitContext) return -1;
            return adjacent(after, at, up);
        }
        int row = lineStart(before, before.length());
        int col = before.codePointCount(row, before.length());
        if (up) {
            if (row == 0) return at - before.length();
            int last = row - 1;
            if (last > 0 && before.charAt(last) == '\n' && before.charAt(last - 1) == '\r') last--;
            return at - before.length() + column(before, lineStart(before, last), last, col);
        }
        String after = context(ic, false, at, WINDOW);
        if (after == null) return splitContext ? -1 : adjacent(null, at, false);
        int next = lineEnd(after, 0);
        if (next == after.length()) return at + next;
        if (after.charAt(next++) == '\r' && next < after.length() && after.charAt(next) == '\n') next++;
        return at + column(after, next, lineEnd(after, next), col);
    }

    private static boolean boundary(char ch) { return "。！？；…".indexOf(ch) >= 0; }

    private int sentence(InputConnection ic, int at, boolean back) {
        String text = context(ic, back, at, WINDOW);
        if (text == null) return -1;
        if (back) {
            int i = text.length();
            while (i > 0 && !boundary(text.charAt(i - 1)) && !newline(text.charAt(i - 1))) i--;
            return at - (text.length() - i);
        }
        int i = 0;
        while (i < text.length() && !boundary(text.charAt(i)) && !newline(text.charAt(i))) i++;
        while (i < text.length() && boundary(text.charAt(i))) i++;
        return at + i;
    }

    private void move(InputConnection ic, String action) {
        // Never mix unconfirmed offsets with context from the current selection.
        if (verifyOnMove && !readOffsets(ic)) remember(-1, -1);
        int at = end, target = -1, fallback, meta = 0;
        switch (action) {
            case "左":
            case "右":
                boolean left = "左".equals(action);
                fallback = left ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT;
                if (!extending && selected()) target = left ? Math.min(start, end) : Math.max(start, end);
                else if (at >= 0) {
                    String adjacentText = context(ic, left, at, 2);
                    target = splitContext ? -1 : adjacent(adjacentText, at, left);
                }
                break;
            case "上":
            case "下":
                boolean up = "上".equals(action);
                fallback = up ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN;
                if (at >= 0) target = vertical(ic, at, up);
                break;
            case "开头":
            case "结尾":
                boolean first = "开头".equals(action);
                fallback = first ? KeyEvent.KEYCODE_MOVE_HOME : KeyEvent.KEYCODE_MOVE_END;
                meta = KeyEvent.META_CTRL_ON;
                target = first ? 0 : documentEnd(ic);
                break;
            case "句首":
            case "句尾":
                boolean back = "句首".equals(action);
                fallback = back ? KeyEvent.KEYCODE_MOVE_HOME : KeyEvent.KEYCODE_MOVE_END;
                if (at >= 0) target = sentence(ic, at, back);
                break;
            default: return;
        }
        if (!set(ic, extending ? anchor : target, target)) {
            shortcut(ic, fallback, meta | (extending ? KeyEvent.META_SHIFT_ON : 0));
            // The host may move before its callback arrives. Only infer button state.
            verifyOnMove = true;
            remember(-1, -1);
            if (extending) rangeWithoutOffsets = selectedLength(ic) > 0;
        }
    }

    private static void shortcut(InputConnection ic, int code, int meta) {
        long now = SystemClock.uptimeMillis();
        try {
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta));
            ic.sendKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta));
        } catch (UnsupportedOperationException ignored) {}
    }
}
