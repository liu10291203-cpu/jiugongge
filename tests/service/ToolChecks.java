package app.jiugong.ime;

import android.view.KeyEvent;
import java.util.Arrays;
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
            tap("菜单", "选择");
            check(open("选择") && !Keyboard.extending && Keyboard.panel == null && Keyboard.mode == page,
                    "菜单选择与工具栏选择共用面板并保留原页 " + page);
            tap("菜单", "剪贴板");
            check(open("剪贴板") && Keyboard.panel.clipboard, "菜单直达剪贴板 " + page);
            tap("菜单", "常用语");
            check(open("常用语") && !Keyboard.panel.clipboard, "菜单直达常用语 " + page);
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

    private static void selectAllBeforeNotice() {
        ime.rejectAll = true;
        try {
            editor("甲乙😀", 0);
            // The host has moved, but the panel still has the opening offset.
            ime.getCurrentInputConnection().setSelection(1, 1);
            edit("全选", "剪切");
            check(ime.text.length() == 0 && ime.focus() == 0 && !Keyboard.canCopy,
                    "光标通知前全选被拒时仍剪走全文，不留下半个表情");

            editor("甲乙丙丁", 0);
            ime.getCurrentInputConnection().setSelection(3, 1);
            edit("全选");
            check(ime.anchor == 0 && ime.focus() == 4 && Keyboard.canCopy,
                    "反选通知前全选被拒时从当前选区右端计算全文长度");

            editor("甲乙😀", 0);
            ime.getCurrentInputConnection().setSelection(1, 1);
            ime.unknownCursor = true;
            int sent = ime.keyEvents;
            edit("全选");
            check(ime.keyEvents == sent + 2 && ime.lastCode == KeyEvent.KEYCODE_A
                    && ime.lastMeta == KeyEvent.META_CTRL_ON && ime.focus() == 1 && ime.anchor == -1,
                    "全选被拒且无法回读当前位置时发 Ctrl+A，不用旧光标划选");
        } finally {
            ime.unknownCursor = false;
            ime.rejectAll = false;
        }
    }

    private static void delayedMovement() {
        editor("甲😀乙丙", 5);
        edit("选择模式", "左", "左");
        check(ime.anchor == 5 && ime.focus() == 3, "连续左扩两次已选中末尾两字");
        // 第一键的通知晚于第二次 setSelection，宿主按升序回报端点。
        ime.onUpdateSelection(5, 5, 4, 5, -1, -1);
        edit("左", "剪切");
        check("甲".contentEquals(ime.text) && ime.focus() == 1,
                "迟到的左扩通知不让第三次扩选剪掉半个表情");

        editor("甲乙😀丙", 0);
        edit("选择模式", "右", "右");
        ime.onUpdateSelection(0, 0, 0, 1, -1, -1);
        edit("右", "剪切");
        check("丙".contentEquals(ime.text) && ime.focus() == 0,
                "迟到的右扩通知不让第三次扩选剪掉半个表情");

        editor("甲乙😀丙", 0);
        edit("右", "右");
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        edit("右");
        check(ime.focus() == 4 && !Keyboard.canCopy, "普通右移遇到迟到的光标通知仍跨过完整表情");
    }

    private static void movementAfterShortcut() {
        editor("甲😀乙", 4);
        edit("选择模式");
        int sent = ime.keyEvents;
        ime.noContext = true;
        try {
            edit("左");
        } finally {
            ime.noContext = false;
        }
        check(ime.keyEvents == sent + 2 && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT
                && ime.lastMeta == KeyEvent.META_SHIFT_ON, "首次左扩交给宿主处理");
        // 宿主已处理 Shift + 左，下一键先于选区通知到达。
        ime.getCurrentInputConnection().setSelection(4, 3);
        edit("左", "剪切");
        check("甲".contentEquals(ime.text) && ime.focus() == 1,
                "宿主代为扩选后未收到通知也从新位置跨过完整表情");

        editor("甲😀乙", 0);
        sent = ime.keyEvents;
        ime.rejectRange = true;
        try {
            edit("右");
        } finally {
            ime.rejectRange = false;
        }
        check(ime.keyEvents == sent + 2 && ime.lastCode == KeyEvent.KEYCODE_DPAD_RIGHT
                && ime.lastMeta == 0, "首次普通右移被拒后交给宿主处理");
        ime.getCurrentInputConnection().setSelection(1, 1);
        edit("右");
        check(ime.focus() == 3 && !Keyboard.canCopy, "宿主代为移动后未收到通知也从新位置跨过完整表情");

        editor("甲😀乙", 0);
        edit("选择模式", "右", "选择模式", "选择模式");
        ime.onUpdateSelection(0, 0, 0, 1, -1, -1);
        edit("右", "剪切");
        check("甲乙".contentEquals(ime.text) && ime.focus() == 1,
                "重开选择模式后原选区的重复通知不翻转新锚点");
    }

    private static void delayedMovementBoundaries() {
        editor("甲😀乙丙丁戊", 7);
        edit("左", "左", "选择模式", "左", "左");
        // 进入选择模式前的光标通知迟到，宿主按升序返回当前的反向选区。
        ime.onUpdateSelection(7, 7, 6, 6, -1, -1);
        ime.getCurrentInputConnection().setSelection(3, 5);
        edit("左", "剪切");
        check("甲丁戊".contentEquals(ime.text) && ime.focus() == 1,
                "旧光标通知不改变升序回读的反向选区锚点");

        editor("甲😀乙丙", 5);
        edit("选择模式", "左", "左");
        ime.onUpdateSelection(5, 5, 4, 5, -1, -1);
        int sent = ime.keyEvents;
        ime.unknownCursor = true;
        try {
            edit("左", "左");
            check(ime.anchor == 5 && ime.focus() == 3 && ime.keyEvents == sent + 4
                    && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT && ime.lastMeta == KeyEvent.META_SHIFT_ON,
                    "迟到通知后连续两次无法核对选区都交给宿主扩选");
        } finally {
            ime.unknownCursor = false;
        }
        // 桩仅记录快捷键。恢复回读后应从真实选区继续。
        edit("左", "剪切");
        check("甲".contentEquals(ime.text), "选区回读恢复后仍从实际活动端继续扩选");

        editor("甲乙😀丙", 0);
        edit("右", "右");
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        sent = ime.keyEvents;
        ime.unknownCursor = true;
        try {
            edit("右");
            check(ime.focus() == 2 && ime.keyEvents == sent + 2
                    && ime.lastCode == KeyEvent.KEYCODE_DPAD_RIGHT && ime.lastMeta == 0,
                    "迟到通知后无法核对普通光标时发送不带 Shift 的方向键");
        } finally {
            ime.unknownCursor = false;
        }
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
            check(ime.focus() == begin && ime.anchor == begin + 3, "句首按句界反选，跳过中文逗号 " + Arrays.toString(boundary.codePoints().toArray()));
            edit("句尾");
            check(ime.focus() == end && ime.anchor == begin + 3, "句尾纳入连续标点并停在换行前，跳过英文逗号 " + Arrays.toString(boundary.codePoints().toArray()));
        }
        editor("甲，乙", 1);
        edit("句尾");
        check(ime.focus() == 3, "无句界时到全文末");
        edit("句首");
        check(ime.focus() == 0, "无句界时到全文首");
    }

    private static void clippedSelection() {
        for (String action : new String[]{"句首", "上"}) {
            editor("甲😀乙丙", 5);
            ime.prefixLimit = 3; // 宿主只返回 emoji 的后半个代理项和乙丙。
            try {
                edit("选择模式", action, "剪切");
            } finally {
                ime.prefixLimit = Integer.MAX_VALUE;
            }
            check("甲😀".contentEquals(ime.text), action + "扩选剪切不拆宿主截断的前文代理对");
        }
        String text = "甲".repeat(4095) + "😀乙";
        for (String action : new String[]{"句尾", "下"}) {
            editor(text, 0);
            edit("选择模式", action, "剪切");
            check("😀乙".contentEquals(ime.text), action + "扩选剪切不拆后文窗口末尾的代理对");
        }
    }

    private static void clippedDocumentEnd() {
        String text = "甲乙😀丙";
        for (String action : new String[]{"结尾", "全选"}) {
            editor(text, 1);
            boolean all = action.equals("全选");
            if (!all) edit("选择模式");
            int sent = ime.keyEvents;
            ime.rejectAll = all;
            ime.suffixLimit = 2; // 宿主只返回乙和表情的高代理项。
            try {
                edit(action);
            } finally {
                ime.suffixLimit = Integer.MAX_VALUE;
                ime.rejectAll = false;
            }
            // 桩只记录快捷键，不代替宿主扩选。
            edit("剪切");
            check(text.contentEquals(ime.text) && ime.focus() == 1, action + "遇截断后文不选中半个表情供剪切");
            check(ime.keyEvents == sent + 2 && ime.lastCode == (all ? KeyEvent.KEYCODE_A : KeyEvent.KEYCODE_MOVE_END)
                    && ime.lastMeta == (KeyEvent.META_CTRL_ON | (all ? 0 : KeyEvent.META_SHIFT_ON)),
                    action + "无法确认全文末尾时交给宿主处理");
        }
        editor("甲乙😀", 1);
        edit("选择模式", "结尾", "剪切");
        check("甲".contentEquals(ime.text), "后文以完整表情结束时仍可扩选到结尾并剪切");
    }

    private static void clippedCursorPrefix() {
        String text = "甲乙😀丙";
        ime.unknownCursor = true;
        ime.prefixLimit = 2; // 光标在末尾，宿主只返回表情的低代理项和丙。
        try {
            editor(text, text.length());
            int sent = ime.keyEvents;
            edit("选择模式", "左", "剪切");
            check(text.contentEquals(ime.text) && ime.focus() == text.length(),
                    "前文开头被截断时不从错误锚点扩选并剪切");
            check(ime.keyEvents == sent + 2 && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT
                    && ime.lastMeta == KeyEvent.META_SHIFT_ON, "锚点未知时交给宿主处理 Shift 左移");

            editor(text, text.length());
            sent = ime.keyEvents;
            edit("左");
            check(ime.focus() == text.length() && ime.keyEvents == sent + 2
                    && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT && ime.lastMeta == 0,
                    "截断前文不作为绝对光标位置，普通左移不带 Shift");

            editor("😀丙", 2);
            edit("选择模式", "左", "剪切");
            check("丙".contentEquals(ime.text), "前文从完整表情开始时仍可按长度定位并剪切");
        } finally {
            ime.prefixLimit = Integer.MAX_VALUE;
            ime.unknownCursor = false;
        }
    }

    private static void splitSurrogateContext() {
        ime.unknownCursor = false;
        ime.prefixLimit = 1; // 已知绝对光标，但前文窗口只返回表情的低代理项。
        try {
            String text = "甲乙😀丙";
            editor(text, text.length() - 1);
            int sent = ime.keyEvents;
            edit("选择模式", "左");
            check(ime.focus() == text.length() - 1 && ime.keyEvents == sent + 2
                    && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT
                    && ime.lastMeta == KeyEvent.META_SHIFT_ON,
                    "前文窗口只剩低代理项时扩选交给宿主处理");

            editor(text, text.length() - 1);
            sent = ime.keyEvents;
            edit("左");
            check(ime.focus() == text.length() - 1 && ime.keyEvents == sent + 2
                    && ime.lastCode == KeyEvent.KEYCODE_DPAD_LEFT && ime.lastMeta == 0,
                    "前文窗口只剩低代理项时普通左移交给宿主处理");
        } finally {
            ime.prefixLimit = Integer.MAX_VALUE;
        }
    }

    private static void unreadableFirstStep(String action, int code, int offset) {
        String text = "甲😀乙";
        editor(text, offset);
        edit("选择模式");
        int sent = ime.keyEvents;
        ime.noContext = true;
        try {
            edit(action);
        } finally {
            ime.noContext = false;
        }
        // 桩只记录方向键。首次扩选不能在宿主处理前自行选中半个表情。
        edit("剪切");
        check(text.contentEquals(ime.text) && ime.focus() == offset && !Keyboard.canCopy,
                "相邻文字不可读时首次向" + action + "扩选再剪切不拆表情");
        check(ime.keyEvents == sent + 2 && ime.lastCode == code && ime.lastMeta == KeyEvent.META_SHIFT_ON,
                "相邻文字不可读时首次扩选交给宿主处理 Shift + " + action);
    }

    private static void unreadableSelection(String action, int code, boolean fromEnd) {
        editor("甲😀乙", fromEnd ? 3 : 1);
        edit("选择模式", fromEnd ? "左" : "右");
        int sent = ime.keyEvents;
        // 两种宿主分别返回 null 和抛出不支持异常。
        ime.selectionSnapshot = fromEnd ? "" : null;
        ime.unsupportedSelection = !fromEnd;
        try {
            edit(action);
        } finally {
            ime.selectionSnapshot = null;
            ime.unsupportedSelection = false;
        }
        edit("剪切");
        // 桩只记录方向键，不代替宿主执行，原来选中的表情应完整剪走。
        check("甲乙".contentEquals(ime.text), "选区不可读时向" + action + "缩选再剪切不残留半个表情");
        check(ime.keyEvents == sent + 2 && ime.lastCode == code && ime.lastMeta == KeyEvent.META_SHIFT_ON,
                "选区不可读时交给宿主处理 Shift + " + action);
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

    private static void menuClearing() {
        fresh();
        tap("菜单", "清除剪贴板历史", "菜单", "清除最近符号", "符号", "符号/+");
        ime.clipboard.copy("测试", false);
        android.content.SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        android.content.SharedPreferences symbols = ime.getSharedPreferences("symbols", 0);
        tap("菜单", "工具返回");
        check(Keyboard.activeTool == null && new LocalTexts.History(clips).size() == 1
                && RecentSymbols.load(symbols).size() == 1, "取消清除退出菜单并保留两类记录");
        tap("菜单", "清除剪贴板历史");
        check(Keyboard.activeTool == null && new LocalTexts.History(clips).size() == 0
                && RecentSymbols.load(symbols).size() == 1, "菜单确认清除剪贴板不影响最近符号并退出面板");
        ime.clipboard.copy("另一条", false);
        tap("菜单", "清除最近符号");
        check(Keyboard.activeTool == null && RecentSymbols.load(symbols).isEmpty()
                && new LocalTexts.History(clips).size() == 1, "菜单确认清除最近符号不影响剪贴板并退出面板");
    }

    private static void menuSettings() {
        fresh();
        ime.launched = null;
        tap("设置", "键盘调节", "行高/加", "行高/7");
        check(ime.launched == null && ime.text.length() == 0, "过期菜单和调节动作不启动设置也不写入宿主");
        tap("菜单", "设置");
        android.content.Intent intent = ime.launched;
        check(intent != null && intent.target == GuideActivity.class
                && (intent.flags & android.content.Intent.FLAG_ACTIVITY_NEW_TASK) != 0
                && android.content.Intent.ACTION_APPLICATION_PREFERENCES.equals(intent.action),
                "菜单设置从服务显式启动应用输入设置页并创建任务");
        ime.launched = null;
        fresh();
        android.content.SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        InputSettings.Size height = InputSettings.ROW_HEIGHT;
        height.reset(settings);
        for (Mode page : Mode.values()) {
            fresh();
            if (page == Mode.LETTERS) tap("英文");
            if (page == Mode.NUMBERS) tap("数字");
            if (page == Mode.SYMBOLS) tap("符号");
            tap("菜单", "键盘调节", "行高/加");
            check(open("菜单") && Keyboard.rowHeight == 60 && "60".equals(Keyboard.heightText)
                    && height.read(settings) == 60, "按加即时预览并保留菜单高亮 " + page);
            tap("行高/减", "行高/减", "行高/返回", "菜单");
            check(Keyboard.mode == page && Keyboard.rowHeight == 56 && Keyboard.activeTool == null,
                    "调节返回网格再收起，原页行高同步 " + page);
            InputSettings.ROW_HEIGHT.editHeight(settings, "58", false);
            check(Keyboard.rowHeight == 58 && Keyboard.mode == page, "设置页有效输入不重开就刷新 " + page);
        }
        fresh();
        tap("菜单", "键盘调节");
        Keyboard.repeat.down(Keyboard.repeat);
        Keyboard.repeat.longPress(Keyboard.repeat, "行高/加");
        Keyboard.tick();
        check(Keyboard.rowHeight == 62 && Keyboard.next != null, "长按加号复用连发且重测高度不中断");
        Keyboard.repeat.stop();
        tap("行高/填写", "行高/7");
        check(Keyboard.fillingHeight && "7".equals(Keyboard.heightText) && Keyboard.rowHeight == 62,
                "填写一位中间值不改高度");
        tap("行高/1");
        check(Keyboard.rowHeight == 71 && height.read(settings) == 71 && Keyboard.fillingHeight,
                "面板填入有效奇数行高立即生效且不退出输入");
        tap("行高/删除", "行高/删除");
        check(Keyboard.rowHeight == 71 && height.read(settings) == 71, "删空保留最后有效行高");
        tap("行高/9", "行高/9");
        check(Keyboard.rowHeight == 71, "上越界草稿暂不应用");
        tap("行高/完成", "行高/加");
        check(Keyboard.rowHeight == 78 && !Keyboard.fillingHeight && "78".equals(Keyboard.heightText),
                "完成时上界钳到 78，继续加不越界且显示实际值");
        tap("行高/填写", "行高/4", "行高/完成", "行高/减");
        check(Keyboard.rowHeight == 50 && "50".equals(Keyboard.heightText), "下界钳到 50 且继续减不越界");
        tap("行高/默认");
        check(Keyboard.rowHeight == 58 && !height.modified(settings) && !settings.getAll().containsKey(height.key),
                "面板恢复默认 58，复用单项恢复移除原偏好");
        tap("行高/填写", "行高/6", "行高/7", "菜单");
        check(Keyboard.activeTool == null && Keyboard.rowHeight == 67 && ime.text.length() == 0,
                "边填边预览后同钮收起，不向宿主发送数字");
        tap("菜单", "键盘调节", "行高/填写", "行高/8", "选择");
        check(open("选择") && Keyboard.rowHeight == 50, "填写中切换其他工具也收尾钳制并同步键盘");
        tap("选择");
        start(android.text.InputType.TYPE_CLASS_NUMBER);
        int writes = settings.writes;
        for (String input : new String[]{"", "6", "49", "79", "999999999999", "bad"})
            InputSettings.ROW_HEIGHT.editHeight(settings, input, false);
        check(settings.writes == writes && Keyboard.rowHeight == 50, "设置页空值、越界及无效草稿不写偏好");
        InputSettings.ROW_HEIGHT.editHeight(settings, "73", false);
        check(Keyboard.rowHeight == 73 && Keyboard.mode == Mode.NUMBERS && !Keyboard.tools,
                "设置页数字框当前键盘实时变高且仍为直输模式");
        InputSettings.ROW_HEIGHT.editHeight(settings, "7", false);
        check(InputSettings.ROW_HEIGHT.editHeight(settings, "7", true) == 50 && Keyboard.rowHeight == 50,
                "设置页结束填写钳到下限并回显");
        check(InputSettings.ROW_HEIGHT.editHeight(settings, "999999999999", true) == 78 && Keyboard.rowHeight == 78,
                "设置页超长数字结束填写钳到上限并回显");
        fresh();
        tap("菜单", "键盘调节");
        check("78".equals(Keyboard.heightText), "输入会话重开后面板与设置页读取同一行高");
        tap("行高/默认", "菜单");
    }

    static void run() {
        panels();
        menuClearing();
        menuSettings();
        movement();
        selectAllBeforeNotice();
        delayedMovement();
        movementAfterShortcut();
        delayedMovementBoundaries();
        linesAndSentences();
        clippedSelection();
        clippedDocumentEnd();
        clippedCursorPrefix();
        splitSurrogateContext();
        unreadableFirstStep("左", KeyEvent.KEYCODE_DPAD_LEFT, 3);
        unreadableFirstStep("右", KeyEvent.KEYCODE_DPAD_RIGHT, 1);
        unreadableFirstStep("上", KeyEvent.KEYCODE_DPAD_UP, 3);
        unreadableFirstStep("下", KeyEvent.KEYCODE_DPAD_DOWN, 1);
        unreadableSelection("左", KeyEvent.KEYCODE_DPAD_LEFT, false);
        unreadableSelection("右", KeyEvent.KEYCODE_DPAD_RIGHT, true);
        unreadableSelection("上", KeyEvent.KEYCODE_DPAD_UP, false);
        unreadableSelection("下", KeyEvent.KEYCODE_DPAD_DOWN, true);
        hostAndRepeat();
    }
}
