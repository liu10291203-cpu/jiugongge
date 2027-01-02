package android.content;

public final class ClipData {
    private final CharSequence text;
    private ClipData[] items;
    public static ClipData multi(CharSequence... texts) {
        ClipData all = new ClipData(null,false);
        all.items = new ClipData[texts.length];
        for (int i=0; i<texts.length; i++) all.items[i] = new ClipData(texts[i],false);
        return all;
    }
    private final ClipDescription description;
    ClipData(CharSequence text, boolean sensitive) {
        this.text = text;
        description = new ClipDescription(sensitive);
    }
    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        return new ClipData(text, false);
    }
    public ClipDescription getDescription() { return description; }
    public int getItemCount() { return items == null ? 1 : items.length; }
    public ClipData getItemAt(int i) { return items == null ? this : items[i]; }
    public CharSequence getText() { return text; }
}
