package app.jiugong.ime;

import java.util.Locale;

/** Privacy gate kept independent from Android classes so it can be exhaustively tested. */
final class LogPolicy {
    static final int TYPE_MASK_CLASS = 0x0000000f;
    static final int TYPE_CLASS_TEXT = 0x00000001;
    static final int TYPE_MASK_VARIATION = 0x00000ff0;
    static final int TYPE_TEXT_VARIATION_NORMAL = 0x00000000;
    // Capitalization, auto-correction and multiline hints only.
    private static final int TEXT_FLAGS = 0x0000f000 | 0x00020000 | 0x00040000;
    static final int IME_FLAG_NO_PERSONALIZED_LEARNING = 0x1000000;

    static boolean canRecordContent(int type, int options, String packageName) {
        if ((options & IME_FLAG_NO_PERSONALIZED_LEARNING) != 0) return false;
        if ((type & TYPE_MASK_CLASS) != TYPE_CLASS_TEXT) return false;
        if ((type & ~(TYPE_MASK_CLASS | TYPE_MASK_VARIATION | TEXT_FLAGS)) != 0) return false;
        if ((type & TYPE_MASK_VARIATION) != TYPE_TEXT_VARIATION_NORMAL) return false;
        if (packageName == null || packageName.trim().isEmpty()) return false;
        return !web(type, packageName);
    }

    static boolean web(int type, String packageName) {
        if ((type & TYPE_MASK_VARIATION) == 0xa0) return true; // TYPE_TEXT_VARIATION_WEB_EDIT_TEXT
        if (packageName == null) return false;
        String name = packageName.toLowerCase(Locale.US);
        return name.contains("webview") || name.contains("chromium")
                || name.contains("chrome") || name.contains("browser");
    }
}
