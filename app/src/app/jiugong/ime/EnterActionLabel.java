package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;

/** User-facing label for the editor's standard IME action. */
final class EnterActionLabel {
    private EnterActionLabel() {}

    static String text(int imeOptions) {
        if ((imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0) return "回车";
        switch (imeOptions & EditorInfo.IME_MASK_ACTION) {
            case EditorInfo.IME_ACTION_SEARCH: return "搜索";
            case EditorInfo.IME_ACTION_SEND: return "发送";
            case EditorInfo.IME_ACTION_DONE: return "完成";
            case EditorInfo.IME_ACTION_NEXT: return "下一项";
            case EditorInfo.IME_ACTION_PREVIOUS: return "上一项";
            case EditorInfo.IME_ACTION_GO: return "前往";
            default: return "回车";
        }
    }
}
