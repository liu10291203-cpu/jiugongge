package app.jiugong.ime;

import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import static android.text.InputType.TYPE_CLASS_TEXT;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.JiugongService.Mode;

/** Synthetic editor fixtures only. Assertion labels never include editor text. */
final class ToolChecks {
    private static void edit(String... actions) {
        for (String action : actions) tap("选择/" + action);
    }

    private static boolean open(String name) {
        return Keyboard.tools && name.equals(Keyboard.activeTool) && Keyboard.suggestions.length == 0;
    }

    private static void editor(String text, int offset) {
        fresh();
        ime.text.append(text);
        ime.trailing = text.length() - offset;
        tap("选择");
    }

    private static void panels() {
        for (Mode page : Mode.values()) {
            fresh();
            if (page == Mode.LETTERS) tap("英文");
            if (page == Mode.NUMBERS) tap("数字");
            if (page == Mode.SYMBOLS) tap("英文", "符号", "符号分类/中");
            for (String name : new String[]{"剪贴板", "常用语", "选择", "菜单"}) {
                tap(name);
                check(open(name) && Keyboard.mode == page, "原页上打开并高亮工具 " + page + name);
                tap(name);
                check(Keyboard.tools && Keyboard.activeTool == null && Keyboard.mode == page,
                        "同钮收起保留键盘页 " + page + name);
            }
            tap("菜单", "功能速览", "常用语");
            check(open("常用语") && !Keyboard.panel.clipboard, "菜单速览保留工具栏可直切常用语 " + page);
            tap("选择");
            edit("选择模式", "剪贴板");
            check(open("剪贴板") && Keyboard.panel.clipboard, "选择直切剪贴板 " + page);
            tap("选择");
            check(open("选择") && !Keyboard.extending && Keyboard.panel == null, "工具切换清除旧面板与锚点 " + page);
            tap("选择");
            if (page == Mode.SYMBOLS) tap("符号返回");
            if (page == Mode.NUMBERS) tap("返回");
            check(Keyboard.mode == (page == Mode.SYMBOLS ? Mode.LETTERS : page == Mode.NUMBERS ? Mode.PINYIN : page),
                    "保留数字及符号页的返回路径 " + page);
        }
        fresh();
        ime.clipboard.copy("生日", false);
        tap("剪贴板");
        act(TextPanel.Action.SELECT, 0);
        act(TextPanel.Action.SELECT, 0);
        tap("联想/快乐");
        EngineWorker.deliver();
        check(open("剪贴板") && Keyboard.panel.clipboard && ime.text.length() == 4,
                "连续提交联想种子后旧联想和异步查询不顶工具栏");
        tap("常用语");
        int length = Keyboard.panel.text(0).length();
        act(TextPanel.Action.SELECT, 0);
        act(TextPanel.Action.SELECT, 0);
        check(open("常用语") && ime.text.length() == 4 + 2 * length, "常用语条目可连续上屏");
        tap("选择", "收起");
        check(ime.hidden && ime.clipboard.listener == null, "工具打开时收起键仍生效");
        int lengthBefore = ime.text.length();
        edit("粘贴", "退格");
        check(ime.text.length() == lengthBefore && ime.lastAction != android.R.id.paste, "隐藏后不执行过期面板操作");
        fresh();
        edit("上", "右", "复制", "空格", "选择模式");
        check(ime.text.length() == 0 && Keyboard.raw.isEmpty(), "切换输入框后旧面板事件不作为正文提交");
        tap("长按/2","选择");
        check(Keyboard.activeTool == null && !Keyboard.raw.isEmpty(), "原文组合不被选择工具丢弃");
        tap("空格","选择");
        check(open("选择") && ime.text.length() == 1, "组合正常上屏后可开选择");
    }

    private static void movement() {
        editor("甲乙丙丁", 2);
        ime.lastAction = 0;
        edit("复制","剪切");
        check(!Keyboard.canCopy && ime.lastAction == 0, "无选区复制剪切灰态且不下发");
        edit("选择模式","左","左");
        check(Keyboard.extending && Keyboard.canCopy && ime.anchor == 2 && ime.focus() == 0,
                "中心选择以当前光标为锚向左扩展");
        ime.onUpdateSelection(2, 0, 0, 2, -1, -1);
        edit("右","右","右");
        check(ime.anchor == 2 && ime.focus() == 3, "宿主回报排序端点仍可反向跨锚");
        edit("结尾");
        check(ime.anchor == 2 && ime.focus() == 4, "结尾保持锚点");
        edit("开头","选择模式");
        check(!Keyboard.extending && Keyboard.canCopy && ime.anchor == 2 && ime.focus() == 0,
                "开头反选再退出保留选区");
        edit("复制");
        check(ime.lastAction == android.R.id.copy && open("选择"), "复制走宿主且保留工具");
        edit("剪切");
        check(ime.lastAction == android.R.id.cut && !Keyboard.canCopy && ime.text.length() == 2,
                "宿主剪切之后灰态恢复");
        int reads = ime.clipboard.reads;
        ime.rejectPaste = true;
        edit("粘贴");
        check(ime.lastAction == android.R.id.paste && ime.text.length() == 2 && open("选择"), "宿主可拒绝粘贴");
        ime.rejectPaste = false;
        edit("粘贴","粘贴");
        check(ime.text.length() == 4 && ime.clipboard.reads == reads, "连续粘贴只发宿主动作且不读剪贴板");
        edit("全选");
        check(ime.lastAction == android.R.id.selectAll && Keyboard.canCopy && ime.anchor == 0 && ime.focus() == 4,
                "宿主全选后启用复制剪切");
        edit("左");
        check(ime.focus() == 0 && !Keyboard.canCopy, "退出选择模式后方向键折叠选区");
        ime.rejectAll = true;
        edit("全选");
        check(ime.anchor == 0 && ime.focus() == 4, "拒绝全选动作时用全文范围兜底");
        ime.rejectAll = false;
        edit("空格","退格");
        check(ime.text.length() == 0 && open("选择"), "空格替换选区后继续退格");
        ime.onUpdateSelection(0, 0, 3, 1, -1, -1);
        check(Keyboard.canCopy, "编辑器主动选中更新复制剪切状态");
        ime.onUpdateSelection(3, 1, 1, 1, -1, -1);
        check(!Keyboard.canCopy, "编辑器主动折叠更新灰态");
        editor("a😀b", 3);
        edit("左");
        check(ime.focus() == 1, "左移不拆代理对");
        edit("选择模式","右","左","右");
        check(ime.focus() == 3 && ime.anchor == 1, "选区双向按码点移动");
        edit("选择模式","选择模式","右");
        check(ime.anchor == 3 && ime.focus() == 4, "保留选区后重启选择以当前光标为新锚点");
    }

    private static void linesAndSentences() {
        editor("abcde\nxy\n12345", 12);
        edit("上");
        check(ime.focus() == 8, "上一行不足同列停在行尾");
        edit("选择模式","上");
        check(ime.anchor == 8 && ime.focus() == 2, "上移同列扩选");
        edit("下","下");
        check(ime.anchor == 8 && ime.focus() == 11, "下移同列跨锚扩选");
        editor("a😀c\r\n123", 8);
        edit("上");
        check(ime.focus() == 3, "回车换行算一个行界且同列不拆代理对");
        edit("下");
        check(ime.focus() == 8, "回车换行下移同列");
        for (String boundary : new String[]{"。","！","？","；","……","！？","\n","\r\n"}) {
            String text = "甲" + boundary + "乙，丙,丁" + boundary + "戊";
            int begin = 1 + boundary.length(), end = begin + 5 + (boundary.startsWith("\n")
                    || boundary.startsWith("\r") ? 0 : boundary.length());
            editor(text, begin + 3);
            edit("选择模式","句首");
            check(ime.focus() == begin && ime.anchor == begin + 3, "句首按句界反选，跳过中文逗号");
            edit("句尾");
            check(ime.focus() == end && ime.anchor == begin + 3, "句尾纳入连续标点并停在换行前，跳过英文逗号");
        }
        editor("甲，乙", 1);
        edit("句尾");
        check(ime.focus() == 3, "无句界时到全文末");
        edit("句首");
        check(ime.focus() == 0, "无句界时到全文首");
    }

    private static void hostAndRepeat() {
        editor("abcde", 3);
        ime.noContext = true;
        edit("上");
        check(ime.focus() == 2, "宿主缺少前文时上移逐字兜底");
        edit("下");
        check(ime.focus() == 3, "宿主缺少后文时下移逐字兜底");
        ime.noContext = false;
        ime.rejectRange = true;
        int sent = ime.keyEvents;
        edit("选择模式","右");
        check(ime.keyEvents == sent + 2 && ime.lastCode == KeyEvent.KEYCODE_DPAD_RIGHT
                && ime.lastMeta == KeyEvent.META_SHIFT_ON, "拒绝设置范围时发送成对 Shift 方向键");
        ime.rejectRange = false;
        edit("选择模式");
        ime.unknownCursor = true;
        tap("选择");
        fresh();
        ime.text.append("abcdef");
        ime.trailing = 3;
        tap("选择");
        edit("选择模式","右");
        check(Keyboard.canCopy && ime.anchor == 3 && ime.focus() == 4, "不支持提取位置时使用前文长度定位");
        ime.noContext = true;
        edit("全选", "复制");
        check(Keyboard.canCopy && ime.lastAction == android.R.id.copy, "只能获取选中文本时仍允许复制");
        edit("剪切");
        check(!Keyboard.canCopy && ime.text.length() == 0, "无绝对位置时剪切后不沿用旧选区");
        ime.noContext = false;
        ime.unknownCursor = false;
        editor("abcde", 3);
        BackspaceRepeat repeat = Keyboard.repeat;
        repeat.down(repeat);
        repeat.longPress(repeat, "选择/左");
        Keyboard.tick();
        check(ime.focus() == 1 && Keyboard.next != null, "按住方向键连续移动");
        tap("常用语");
        check(Keyboard.next == null, "切换工具终止方向连发");
        tap("选择");
        edit("结尾");
        repeat.down(repeat);
        repeat.longPress(repeat, "选择/退格");
        Keyboard.tick();
        repeat.stop();
        check(ime.text.length() == 3 && open("选择"), "选择面板退格连续删除");
        int actions = ime.editorActions, enters = ime.enters;
        ime.handlesAction = true;
        edit("回车");
        check(ime.editorActions == actions + 1 && ime.enters == enters, "选择面板回车优先宿主动作");
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        info.imeOptions = EditorInfo.IME_FLAG_NO_ENTER_ACTION | EditorInfo.IME_ACTION_SEND;
        ime.onStartInput(info, false);
        ime.onStartInputView(info, false);
        tap("选择");
        edit("回车");
        check(ime.editorActions == actions + 1 && ime.enters == enters + 1, "禁止编辑动作时发送普通回车");
        ime.handlesAction = false;
        fresh();
    }

    static void run() {
        panels();
        movement();
        linesAndSentences();
        hostAndRepeat();
    }
}
