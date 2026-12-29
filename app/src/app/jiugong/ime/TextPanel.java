package app.jiugong.ime;

/** An immutable snapshot also identifies the buttons belonging to this particular panel. */
final class TextPanel {
    enum Action { SELECT, PIN, DELETE, CLEAR, BACK }
    interface Listener { void click(TextPanel source, Action action, int index); }

    final boolean clipboard;
    private final String[] texts;
    private final boolean[] pins;

    TextPanel(LocalTexts.History history) {
        clipboard = true;
        texts = new String[history.size()];
        pins = new boolean[texts.length];
        for (int i = 0; i < texts.length; i++) {
            texts[i] = history.text(i);
            pins[i] = history.pinned(i);
        }
    }
    TextPanel(LocalTexts.Phrases phrases) {
        clipboard = false;
        texts = new String[phrases.size()];
        pins = null;
        for (int i = 0; i < texts.length; i++) texts[i] = phrases.text(i);
    }

    int size() { return texts.length; }
    String text(int i) { return texts[i]; }
    boolean pinned(int i) { return clipboard && pins[i]; }
}
