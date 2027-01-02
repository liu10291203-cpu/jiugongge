package app.jiugong.ime;

import java.util.List;

/** An immutable snapshot also identifies the buttons belonging to this particular panel. */
final class TextPanel {
    enum Action {
        SELECT(""), MENU(""), CLOSE("取消"), ADD(""), EDIT("编辑"), UP("上移"), DOWN("下移"),
        EXTRACT("智能提取"), INSERT(""), DELETE("删除"), CONFIRM_DELETE("确认删除");
        final String title;
        Action(String title) { this.title = title; }
    }

    // One gesture has at most one outcome. A cancelled drag cannot become a tap on return.
    static final class Press {
        private float x, y;
        private boolean active;
        void down(float x, float y) { this.x = x; this.y = y; active = true; }
        void move(float x, float y, int slop) {
            if (Math.hypot(x - this.x, y - this.y) > slop) cancel();
        }
        boolean active() { return active; }
        void cancel() { active = false; }
        boolean consume() {
            boolean result = active;
            cancel();
            return result;
        }
    }
    interface Listener {
        void click(TextPanel source, Action action, int index, int result);
        default void click(TextPanel source, Action action, int index) {
            click(source, action, index, -1);
        }
    }

    final boolean clipboard, confirmingDelete;
    // Non-null only in the second popup, after an explicit extraction request.
    final List<ClipExtractor.Result> results;
    private final LocalTexts.Phrases.Entry[] phrases;
    private final LocalTexts.History.Entry[] entries;
    private final int selected;

    private TextPanel(TextPanel source, int index, boolean confirmingDelete, List<ClipExtractor.Result> results) {
        clipboard = source.clipboard;
        phrases = source.phrases;
        entries = source.entries;
        selected = index;
        this.confirmingDelete = confirmingDelete;
        this.results = results;
    }

    TextPanel menu(int i) { return new TextPanel(this, i, false, null); }
    TextPanel confirmDelete() { return new TextPanel(this, selected, true, null); }
    TextPanel extract() { return new TextPanel(this, selected, false, ClipExtractor.extract(text(selected))); }
    boolean hasMenu() { return selected >= 0; }
    boolean selected(int i) { return selected == i; }
    String label(int i) {
        String value = text(i);
        if (!clipboard) return value;
        if (ClipExtractor.sensitive(value)) return "可能含验证码，内容已隐藏";
        // Bound layout work before TextView measures even a single very long line.
        if (value.length() > 256) {
            int end = Character.isHighSurrogate(value.charAt(255)) ? 255 : 256;
            value = value.substring(0, end) + "…";
        }
        return value;
    }

    Action[] actions() {
        if (confirmingDelete) return new Action[]{Action.CONFIRM_DELETE, Action.CLOSE};
        if (results != null) return new Action[]{Action.CLOSE};
        if (clipboard) return new Action[]{Action.EXTRACT, Action.EDIT, Action.DELETE};
        return new Action[]{Action.EDIT, Action.UP, Action.DOWN, Action.DELETE};
    }

    boolean enabled(Action action) {
        if (!hasMenu()) return false;
        if (action == Action.UP) return !clipboard && selected > 0;
        if (action == Action.DOWN) return !clipboard && selected < size() - 1;
        return true;
    }

    TextPanel(LocalTexts.History history) {
        results = null;
        selected = -1;
        confirmingDelete = false;
        clipboard = true;
        phrases = null;
        entries = new LocalTexts.History.Entry[history.size()];
        for (int i = 0; i < entries.length; i++) entries[i] = history.entry(i);
    }
    TextPanel(LocalTexts.Phrases phrases) {
        results = null;
        selected = -1;
        confirmingDelete = false;
        clipboard = false;
        this.phrases = new LocalTexts.Phrases.Entry[phrases.size()];
        entries = null;
        for (int i = 0; i < this.phrases.length; i++) this.phrases[i] = phrases.entry(i);
    }

    int size() { return clipboard ? entries.length : phrases.length; }
    LocalTexts.History.Entry entry(int i) { return entries[i]; }
    LocalTexts.Phrases.Entry phrase(int i) { return phrases[i]; }
    String text(int i) { return clipboard ? entry(i).text : phrase(i).text; }
}
