package app.jiugong.ime;

import static android.text.InputType.*;

final class InputPolicy {
    static final String LEARNED_SEARCH = "app.jiugong.ime.learnedSearch";

    static boolean phone(int type) { return (type & TYPE_MASK_CLASS) == TYPE_CLASS_PHONE; }

    // TerminalView can omit the class bits. Neither NO_SUGGESTIONS nor a visible
    // password alone identifies a terminal in an arbitrary editor.
    static boolean terminal(int type, String packageName) {
        if (!"com.termux".equals(packageName)) return false;
        if (type == TYPE_NULL || type == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) return true;
        int cls = type & TYPE_MASK_CLASS, variant = type & TYPE_MASK_VARIATION;
        return (type & TYPE_TEXT_FLAG_NO_SUGGESTIONS) != 0
                && (cls == TYPE_NULL || cls == TYPE_CLASS_TEXT)
                && (variant == TYPE_TEXT_VARIATION_NORMAL || variant == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
    }

    static boolean hidden(int type) {
        int cls = type & TYPE_MASK_CLASS, variant = type & TYPE_MASK_VARIATION;
        if (cls == TYPE_CLASS_NUMBER) return variant == TYPE_NUMBER_VARIATION_PASSWORD;
        return cls == TYPE_CLASS_TEXT && (variant == TYPE_TEXT_VARIATION_PASSWORD
                || variant == TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variant == TYPE_TEXT_VARIATION_WEB_PASSWORD);
    }

    static boolean compatible(int previous, int next) {
        return (previous & TYPE_MASK_CLASS) == (next & TYPE_MASK_CLASS)
                && chineseAllowed(previous) == chineseAllowed(next) && address(previous) == address(next);
    }

    static boolean numeric(int type) {
        int cls = type & TYPE_MASK_CLASS;
        return cls == TYPE_CLASS_NUMBER || cls == TYPE_CLASS_PHONE || cls == TYPE_CLASS_DATETIME;
    }

    static boolean address(int type) {
        if ((type & TYPE_MASK_CLASS) != TYPE_CLASS_TEXT) return false;
        int variant = type & TYPE_MASK_VARIATION;
        return variant == TYPE_TEXT_VARIATION_EMAIL_ADDRESS
                || variant == TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS
                || variant == TYPE_TEXT_VARIATION_URI;
    }

    static boolean chineseAllowed(int type) {
        if ((type & TYPE_MASK_CLASS) != TYPE_CLASS_TEXT) return false;
        int variant = type & TYPE_MASK_VARIATION;
        return variant != TYPE_TEXT_VARIATION_PASSWORD
                && variant != TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && variant != TYPE_TEXT_VARIATION_WEB_PASSWORD;
    }
}
