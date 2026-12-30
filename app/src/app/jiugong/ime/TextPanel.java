package app.jiugong.ime;

/** An immutable snapshot also identifies the buttons belonging to this particular panel. */
final class TextPanel {
    enum Action { SELECT, TOGGLE, PIN, DELETE, CLEAR }
    interface Listener { void click(TextPanel source, Action action, int index); }

    final boolean clipboard;
    private final String[] texts;
    private final boolean[] pins;
    private final int expanded;

    private TextPanel(TextPanel source, int index) {
        clipboard = source.clipboard;
        texts = source.texts;
        pins = source.pins;
        expanded = source.expanded == index ? -1 : index;
    }

    TextPanel toggle(int i) { return new TextPanel(this, i); }
    boolean expanded(int i) { return expanded == i; }
    String label(int i) { return pinned(i) ? "● " + text(i) : text(i); }
    String triangle(int i) { return expanded(i) ? "▼" : "▶"; }
    String description(int i) {
        return (pinned(i) ? "已置顶，" : "未置顶，") + (expanded(i) ? "已展开，点按收起" : "已收起，点按展开");
    }

    TextPanel(LocalTexts.History history) {
        expanded = -1;
        clipboard = true;
        texts = new String[history.size()];
        pins = new boolean[texts.length];
        for (int i = 0; i < texts.length; i++) {
            texts[i] = history.text(i);
            pins[i] = history.pinned(i);
        }
    }
    TextPanel(LocalTexts.Phrases phrases) {
        expanded = -1;
        clipboard = false;
        texts = new String[phrases.size()];
        pins = null;
        for (int i = 0; i < texts.length; i++) texts[i] = phrases.text(i);
    }

    int size() { return texts.length; }
    String text(int i) { return texts[i]; }
    boolean pinned(int i) { return clipboard && pins[i]; }
}
