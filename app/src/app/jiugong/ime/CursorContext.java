package app.jiugong.ime;

import android.view.inputmethod.InputConnection;
import java.util.*;

/** Session-only context. Never pass the window to a trace or a persistence API. */
final class CursorContext {
    static final int WINDOW = 128, RIGHT = 8;

    static void read(Composition c, InputConnection ic, boolean allowed, int window) {
        c.before = c.after = "";
        if (!allowed || ic == null || c.isLiteral() || c.empty()) return;
        try {
            CharSequence left = ic.getTextBeforeCursor(window, 0);
            if (left != null) c.before = left.subSequence(Math.max(0, left.length()-window), left.length()).toString();
        } catch (RuntimeException ignored) { }
        try {
            CharSequence right = ic.getTextAfterCursor(RIGHT, 0);
            if (right != null) c.after = right.subSequence(0, Math.min(RIGHT, right.length())).toString();
        } catch (RuntimeException ignored) { }
        if (c.hasPending()) {
            String prefix = c.before + c.pendingText();
            c.before = prefix.substring(Math.max(0, prefix.length()-window));
        }
    }

    static String[] rank(String before, String after, Associations table, String[] words, int fixed) {
        if (table == null || before.isEmpty() && after.isEmpty() || fixed+1 >= words.length) return words;
        int end = Math.min(fixed+16, words.length);
        double[] score = new double[end];
        // Use exact adjacent phrases and weaker repeated topical cues farther back.
        for (int stop = before.length(); stop > 0; stop--) {
            if ("。，！？；\n\r".indexOf(before.charAt(stop-1)) >= 0) break;
            for (int n = Math.min(4, stop); n > 0; n--) {
                String[] row = table.lookup(before.substring(stop-n, stop));
                if (row.length == 0) continue;
                int exact = 0;
                for (int i=fixed; i<end; i++)
                    for (String suffix : row) if (words[i].equals(suffix)) exact++;
                if (exact > 1) break;
                for (int i = fixed; i < end; i++) for (int j = 0; j < row.length; j++) {
                    if (!words[i].startsWith(row[j])) continue;
                    double bonus = (1 + n*.25) / ((1 + j*.15) * (1 + (before.length()-stop)*.08));
                    score[i] = Math.max(score[i], bonus);
                    break;
                }
                break;
            }
        }
        int best = fixed;
        for (int i = fixed; i < end; i++) {
            if (!after.isEmpty()) for (String suffix : table.lookup(words[i])) {
                if (after.startsWith(suffix)) { score[i] += 1; break; }
            }
            score[i] -= (i-fixed)*.06;
            if (score[i] > score[best]) best = i;
        }
        if (fixed == best) return words;
        String[] result = words.clone();
        System.arraycopy(words, fixed, result, fixed+1, best-fixed);
        result[fixed] = words[best];
        return result;
    }
}
