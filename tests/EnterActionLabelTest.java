package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;

public final class EnterActionLabelTest {
    static int count;
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        count++;
        System.out.println("PASS " + name);
    }
    public static void main(String[] args) {
        check("搜索".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_SEARCH)), "搜索动作文字");
        check("发送".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_SEND)), "发送动作文字");
        check("完成".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_DONE)), "完成动作文字");
        check("下一项".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_NEXT)), "下一项动作文字");
        check("上一项".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_PREVIOUS)), "上一项动作文字");
        check("回车".equals(EnterActionLabel.text(EditorInfo.IME_FLAG_NO_ENTER_ACTION
                | EditorInfo.IME_ACTION_SEND)), "禁止回车动作时直接显示回车");
        check("前往".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_GO)), "前往动作文字");
        check("回车".equals(EnterActionLabel.text(0))
                && "回车".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_NONE)),
                "无动作和未知动作显示回车");
        check("搜索".equals(EnterActionLabel.text(EditorInfo.IME_ACTION_SEARCH | 0x80000000)),
                "仅使用 imeOptions 动作位");
        System.out.println("EnterActionLabelTest passed=" + count);
    }
}
