package app.jiugong.ime;

/** An immutable snapshot also identifies the buttons belonging to this particular panel. */
final class TextPanel {
    enum Action { SELECT, TOGGLE, PIN, EDIT, COPY, DELETE, CLEAR }
    interface Listener { void click(TextPanel source, Action action, int index); }

    final boolean clipboard;
    private final String[] texts;
    private final LocalTexts.History.Entry[] entries;
    private final int expanded;

    private TextPanel(TextPanel source, int index) {
        clipboard = source.clipboard;
        texts = source.texts;
        entries = source.entries;
        expanded = source.expanded == index ? -1 : index;
    }

    TextPanel toggle(int i) { return new TextPanel(this, i); }
    boolean hasExpanded() { return expanded >= 0; }
    boolean expanded(int i) { return expanded == i; }
    String label(int i) {
        String value = text(i);
        if (!clipboard) return value;
        // Bound layout work before TextView measures even a single very long line.
        if (value.length() > 256) {
            int end = Character.isHighSurrogate(value.charAt(255)) ? 255 : 256;
            value = value.substring(0, end) + "…";
        }
        return pinned(i) ? "● " + value : value;
    }
    String triangle(int i) { return expanded(i) ? "▼" : "▶"; }
    String description(int i) {
        return (pinned(i) ? "已置顶，" : "未置顶，") + (expanded(i) ? "已展开，点按收起" : "已收起，点按展开");
    }

    TextPanel(LocalTexts.History history) {
        expanded = -1;
        clipboard = true;
        texts = null;
        entries = new LocalTexts.History.Entry[history.size()];
        for (int i = 0; i < entries.length; i++) entries[i] = history.entry(i);
    }
    TextPanel(LocalTexts.Phrases phrases) {
        expanded = -1;
        clipboard = false;
        texts = new String[phrases.size()];
        entries = null;
        for (int i = 0; i < texts.length; i++) texts[i] = phrases.text(i);
    }

    int size() { return clipboard ? entries.length : texts.length; }
    LocalTexts.History.Entry entry(int i) { return entries[i]; }
    String text(int i) { return clipboard ? entry(i).text : texts[i]; }
    boolean pinned(int i) { return clipboard && entry(i).pinned; }
}
