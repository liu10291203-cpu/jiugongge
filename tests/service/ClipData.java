package android.content;

public final class ClipData {
    private final String text;
    private final ClipDescription description;
    ClipData(String text, boolean sensitive) {
        this.text = text;
        description = new ClipDescription(sensitive);
    }
    public ClipDescription getDescription() { return description; }
    public int getItemCount() { return 1; }
    public ClipData getItemAt(int i) { return this; }
    public CharSequence getText() {
        if (description.sensitive) throw new AssertionError("sensitive text accessed");
        return text;
    }
}
