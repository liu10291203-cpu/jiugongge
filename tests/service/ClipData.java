package android.content;

public final class ClipData {
    private final CharSequence text;
    private final ClipDescription description;
    ClipData(CharSequence text, boolean sensitive) {
        this.text = text;
        description = new ClipDescription(sensitive);
    }
    public static ClipData newPlainText(CharSequence label, CharSequence text) {
        return new ClipData(text, false);
    }
    public ClipDescription getDescription() { return description; }
    public int getItemCount() { return 1; }
    public ClipData getItemAt(int i) { return this; }
    public CharSequence getText() { return text; }
}
