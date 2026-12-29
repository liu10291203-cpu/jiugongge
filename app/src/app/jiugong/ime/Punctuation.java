package app.jiugong.ime;

/** Deterministic, offline punctuation data used by the Chinese side column. */
final class Punctuation {
    private static final String[] ITEMS = {
            "，", "。", "？", "！", "、", "：", "；", "…", "—",
            "「", "」", "『", "』", "《", "》", "“", "”", "‘", "’", "·", "～", "（", "）", "%", "¥"
    };

    private Punctuation() {}

    static String[] items() { return ITEMS.clone(); }

    // Long presses expose the missing full-width brackets without replacing any of the 25 taps.
    static String alternate(String key) {
        switch (key) {
            case "「": return "（";
            case "」": return "）";
            case "『": return "【";
            case "』": return "】";
            default: return null;
        }
    }

    static String closing(String key) {
        switch (key) {
            case "（": return "）";
            case "《": return "》";
            case "“": return "”";
            case "【": return "】";
            case "『": return "』";
            default: return null;
        }
    }

    static String values() {
        StringBuilder result = new StringBuilder();
        for (String item : ITEMS) result.append(item);
        return result.toString();
    }

    static String scroll(int current, int delta) {
        int index = current + delta;
        if (index < 0) index = 0;
        if (index >= ITEMS.length) index = ITEMS.length - 1;
        return ITEMS[index];
    }
}
