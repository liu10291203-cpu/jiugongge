package app.jiugong.ime;

import static android.text.InputType.*;

final class InputPolicy {
    static final String LEARNED_SEARCH = "app.jiugong.ime.learnedSearch";

    static boolean phone(int type) { return (type & TYPE_MASK_CLASS) == TYPE_CLASS_PHONE; }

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
