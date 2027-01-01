package app.jiugong.ime;

import android.content.SharedPreferences;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class DeleteSwipeChecks {
    private static final String UP = DeleteSwipe.DELETE, DOWN = DeleteSwipe.UNDO;

    public static void main(String[] args) {
        run();
        System.out.println("DeleteSwipeTest passed=" + count);
    }

    static void run() {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        gestures();
        history();
        allBefore();
        emptyLargeSuffix();
        clearAtBatchEnd();
        ignoredClearAfterBackspace();
        restoreSelectionAtBatchEnd();
        filteredUndoAtStart();
        undoAtStartWithoutSelection();
        undoAtStartWhenCommitEndsAtTail();
        repeatedDeleteAll();
        delayedClearAfterRestore();
        ordinary();
        delayedSelection();
        backspaceBeforeDeleteAll();
        selectedBackspaceBeforeDeleteAll();
        edgeCases();
        invalidation();
        settings();
        ime.onDestroy();
    }

    private static DeleteSwipe press(int slop) {
        DeleteSwipe swipe = new DeleteSwipe(slop, 24, 8);
        swipe.start(30, 30, 60, 60);
        return swipe;
    }

    private static void gestures() {
        DeleteSwipe swipe = press(5);
        swipe.move(33, 34);
        check("退格".equals(swipe.finish(30, 30)), "等于 slop 的抖动仍点删");
        check(swipe.finish(30, 0) == null, "一次手势只提交一次");
        swipe = press(5);
        swipe.move(30, 24);
        check(swipe.face().equals("↑") && !swipe.longPress() && swipe.finish(30, 30) == null,
                "滑出 slop 显方向，回到原点也不改判长按或点按");
        swipe = press(5);
        swipe.move(46, 6);
        check(swipe.face().contains("删") && UP.equals(swipe.finish(46, 6)), "24dp 和 1.5 倍边界均接受");
        check(press(5).finish(47, 6) == null && press(5).finish(30, 7) == null, "斜滑或垂直未达标取消");
        check(press(14).finish(30, 57) == null && DOWN.equals(press(14).finish(30, 58)), "取两倍系统 slop 与 24dp 的较大值");
        check(UP.equals(press(5).finish(30, -8)) && UP.equals(press(5).finish(30, -40)),
                "上滑达标后滑出键外松手仍删除");
        swipe = press(5);
        swipe.move(30, 2);
        swipe.move(30, -60);
        check(swipe.face().contains("删") && UP.equals(swipe.finish(30, -60)),
                "达标锁定后滑远键面保持↑删");
        swipe = press(5);
        swipe.move(30, 2);
        check(swipe.finish(30, 20) == null, "达标后滑回起点附近解除锁定不删除");
        swipe = press(5);
        swipe.start(-1, 30, 60, 60);
        check(swipe.finish(5, 60) == null, "键外按下无效");
        swipe = press(5);
        check(swipe.longPress() && swipe.finish(30, 60) == null, "连删启动后不改判滑动");
        swipe = press(5);
        swipe.cancel();
        check(!swipe.longPress() && swipe.finish(30, 6) == null, "取消后不再响应长按或抬手");
        swipe = press(5);
        swipe.move(30, 55);
        check(swipe.face().contains("撤") && swipe.finish(30, 15) == null, "下滑达标后退回未达标区不提交");
        check(DOWN.equals(press(5).finish(30, 68)) && DOWN.equals(press(5).finish(30, 110)),
                "下滑达标后滑出键外松手仍撤回");
        swipe = press(5);
        swipe.start(2, 30, 60, 60);
        swipe.move(-1, 30);
        check(!swipe.longPress(), "指尖已出键但尚在 slop 内不能启动连删");
    }

    private static void history() {
        DeleteHistory stack = new DeleteHistory();
        check(stack.peek() == null, "撤回空栈安全");
        for (int index = 0; index <= 20; index++) stack.push(0, String.valueOf(index), null);
        boolean ordered = true;
        for (int index = 20; index > 0; index--) {
            ordered &= stack.peek().text.equals(String.valueOf(index));
            stack.pop();
        }
        check(ordered && stack.peek() == null, "最多保留 20 步，连撤顺序正确");
        stack.push(0, "正文", null);
        stack.clear();
        check(stack.peek() == null, "清栈后不留记录");
        String limit = "a".repeat(200000);
        stack.push(0, limit, null);
        stack.push(0, limit, null);
        check(!stack.canPush(1) && !stack.canPush(200001), "栈总长与单步双重上限");
    }

    private static void allBefore() {
        fresh();
        ime.text.append("前😀\n后");
        ime.trailing = 1;
        tap("6", "4", "分词", "4", "2", "6");
        String original = Keyboard.raw;
        tap(UP);
        check(ime.text.length() == 0 && ime.trailing == 0 && Keyboard.raw.isEmpty()
                        && EngineWorker.pending == null,
                "上滑清除光标前后全部正文与组合");
        ime.onUpdateSelection(4, 4, 0, 0, -1, -1);
        tap(DOWN);
        check("前😀\n后".contentEquals(ime.text) && ime.trailing == 1 && original.equals(Keyboard.raw)
                && original.equals(EngineWorker.input), "收到光标归零回调后下滑一次恢复全部正文、光标和含分词组合");
        tap(UP, DOWN);
        check(original.equals(Keyboard.raw) && ime.focus() == 4, "撤回后再上滑是新的删除步");
        fresh();
        ime.text.append("甲乙丙丁");
        ime.trailing = 4;
        tap(UP);
        check(ime.text.length() == 0 && ime.focus() == 0, "光标在开头也能上滑清空整段");
        tap(DOWN);
        check("甲乙丙丁".contentEquals(ime.text) && ime.focus() == 0, "下滑恢复整段及开头的光标");
        ime.trailing = 3;
        ime.suffixLimit = 1;
        tap(UP);
        ime.suffixLimit = Integer.MAX_VALUE;
        check("甲乙丙丁".contentEquals(ime.text) && ime.focus() == 1, "宿主截短后文不部分删除，光标还原");
        ime.rejectRange = true;
        tap(UP);
        ime.rejectRange = false;
        check("甲乙丙丁".contentEquals(ime.text) && ime.focus() == 1, "无法核实末尾时整次取消");
        fresh();
        tap("6", "4", UP, DOWN);
        check(Keyboard.raw.equals("64") && ime.text.length() == 0, "光标在开头可单独删恢复组合");
        ime.text.append("不能部分删");
        ime.prefixLimit = 2;
        Keyboard.deleteHint = null;
        tap(UP);
        check(ime.text.length() == 5 && Keyboard.raw.equals("64") && Keyboard.deleteHint != null,
                "宿主暗中截短快照，正文和组合均保留并反馈");
        ime.prefixLimit = Integer.MAX_VALUE;
        ime.noContext = true;
        tap(UP);
        ime.noContext = false;
        ime.unsupportedContext = true;
        tap(UP);
        ime.unsupportedContext = false;
        ime.unknownCursor = true;
        tap(UP);
        ime.unknownCursor = false;
        check(ime.text.length() == 5 && Keyboard.raw.equals("64"), "空值、接口不支持或未知偏移整次取消");
        ime.anchor = 1;
        tap(UP);
        check(ime.anchor == 1 && ime.text.length() == 5 && Keyboard.raw.equals("64"), "选区不删、不猜端点");
        ime.anchor = -1;
        ime.rejectDelete = true;
        tap(UP);
        ime.rejectDelete = false;
        check(ime.text.length() == 5 && Keyboard.raw.equals("64"), "宿主拒删也保留组合");
        ime.ignoreDelete = true;
        tap(UP);
        ime.ignoreDelete = false;
        check(ime.text.length() == 5 && Keyboard.raw.equals("64"), "宿主接收请求但没有删除时不误清组合");
        fresh();
        ime.text.append("a".repeat(200001));
        tap(UP);
        check(ime.text.length() == 200001, "请求上限整次取消");
        ime.text.setLength(200000);
        tap(UP);
        check(ime.text.length() == 0, "恰好二十万字符可删");
        ime.rejectCommit = true;
        tap(DOWN);
        ime.rejectCommit = false;
        tap(DOWN);
        check(ime.focus() == 200000, "拒绝回填不丢步骤，可重试");
    }

    private static void emptyLargeSuffix() {
        fresh();
        ime.text.append("甲😀尾");
        ime.trailing = 1;
        ime.maxSuffixRequest = 4096;
        tap("6", "4");
        Keyboard.deleteHint = null;
        tap(UP);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3 && "64".equals(Keyboard.raw)
                        && Keyboard.deleteHint != null && ime.batchDepth == 0,
                "大请求返回空串但短读仍有后文时，上滑不删前半段，保留光标与拼音");
        int attempts = ime.commitAttempts;
        tap(DOWN);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3 && ime.commitAttempts == attempts,
                "上滑未确认末尾，不产生撤回步");

        fresh();
        ime.text.append("甲乙尾");
        ime.trailing = 1;
        tap("退格", UP, DOWN);
        check("甲乙尾".contentEquals(ime.text) && ime.focus() == 2,
                "大请求误报文末取消上滑后，仍能撤回之前的点删");

        fresh();
        ime.text.append("甲😀尾");
        tap("6", "4", UP);
        check(ime.text.length() == 0 && Keyboard.raw.isEmpty(), "限制大请求的宿主在真实文末仍能上滑清空");
        tap(DOWN);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 4 && "64".equals(Keyboard.raw)
                && ime.batchDepth == 0, "真实文末下滑恢复正文、光标和拼音");
        ime.maxSuffixRequest = Integer.MAX_VALUE;
    }

    private static void clearAtBatchEnd() {
        String sample = "甲😀尾";
        for (int position : new int[]{4, 3, 0}) {
            fresh();
            ime.text.append(sample);
            ime.trailing = sample.length() - position;
            tap("6", "4");
            Keyboard.deleteHint = null;
            ime.deferDelete = true;
            tap(UP);
            ime.deferDelete = false;
            check(ime.text.length() == 0 && ime.focus() == 0 && ime.batchDepth == 0,
                    "宿主在上滑批末已实际清空正文，原光标=" + position);
            check(Keyboard.raw.isEmpty() && EngineWorker.pending == null && Keyboard.deleteHint == null,
                    "批末删除生效时同步清空拼音且不误报失败，原光标=" + position);
            ime.onUpdateSelection(position, position, 0, 0, -1, -1);
            tap(DOWN);
            check(sample.contentEquals(ime.text) && ime.focus() == position && "64".equals(Keyboard.raw)
                            && "64".equals(EngineWorker.input) && EngineWorker.pending != null
                            && Keyboard.deleteHint == null && ime.batchDepth == 0,
                    "批末清空后下滑一次恢复正文、原光标和拼音，原光标=" + position);
        }

        fresh();
        ime.text.append(sample);
        ime.trailing = 1;
        tap("6", "4");
        Keyboard.deleteHint = null;
        ime.ignoreDelete = true;
        tap(UP);
        ime.ignoreDelete = false;
        check(sample.contentEquals(ime.text) && ime.focus() == 3 && "64".equals(Keyboard.raw)
                        && Keyboard.deleteHint != null && ime.batchDepth == 0,
                "批末仍未删除时还原临时移到末尾的光标并保留拼音");
    }

    private static void ignoredClearAfterBackspace() {
        for (String notice : new String[]{"临时移到文末", "真实移动", "位置未知", "起点不符", "重复通知"}) {
            fresh();
            ime.text.append("甲😀乙尾");
            ime.trailing = 1;
            tap("退格");
            ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
            ime.ignoreDelete = true;
            Keyboard.deleteHint = null;
            tap(UP);
            ime.ignoreDelete = false;
            check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3 && ime.batchDepth == 0
                            && Keyboard.deleteHint != null, "上滑未生效且光标已复位，" + notice);

            if (notice.equals("真实移动")) ime.trailing = 0;
            ime.unknownCursor = notice.equals("位置未知");
            int from = notice.equals("起点不符") ? 2 : 3;
            ime.onUpdateSelection(from, from, 4, 4, -1, -1);
            ime.unknownCursor = false;
            ime.trailing = 1;
            ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
            if (notice.equals("重复通知")) {
                ime.onUpdateSelection(3, 3, 4, 4, -1, -1);
                ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
            }
            Keyboard.deleteHint = null;
            tap(DOWN);
            boolean restore = notice.equals("临时移到文末");
            check((restore ? "甲😀乙尾" : "甲😀尾").contentEquals(ime.text) && ime.focus() == (restore ? 4 : 3)
                            && (Keyboard.deleteHint == null) == restore, "未删成后仅匹配临时移位时可撤回点删，" + notice);
        }
    }

    private static void restoreSelectionAtBatchEnd() {
        fresh();
        ime.text.append("甲😀乙");
        ime.trailing = 1;
        tap("6", "4", UP);
        check(ime.text.length() == 0 && Keyboard.raw.isEmpty(), "批末定位前已清空正文和拼音");
        Keyboard.deleteHint = null;
        ime.deferSelection = true;
        tap(DOWN);
        ime.deferSelection = false;
        check("甲😀乙".contentEquals(ime.text) && ime.focus() == 3 && ime.batchDepth == 0,
                "宿主批末才移动光标时正文和原位置均已恢复");
        check("64".equals(Keyboard.raw) && "64".equals(EngineWorker.input) && Keyboard.deleteHint == null,
                "批末定位成功后同一次下滑还应恢复拼音并重新查词");

        fresh();
        ime.text.append("甲乙");
        ime.trailing = 1;
        tap("6", "4", UP);
        Keyboard.deleteHint = null;
        ime.ignoreRange = true;
        tap(DOWN);
        ime.ignoreRange = false;
        check(ime.focus() == 2 && ime.batchDepth == 0 && Keyboard.deleteHint != null && Keyboard.raw.isEmpty(),
                "批末仍未回到原位置时不在错误光标处恢复拼音");
    }

    private static void filteredUndoAtStart() {
        fresh();
        ime.text.append("😀乙");
        ime.trailing = ime.text.length();
        tap("6", "4", UP);
        check(ime.text.length() == 0 && ime.focus() == 0 && Keyboard.raw.isEmpty(),
                "文首上滑已清空正文和拼音");
        int attempts = ime.commitAttempts;
        Keyboard.deleteHint = null;
        ime.ignoreCommit = true;
        tap(DOWN);
        ime.ignoreCommit = false;
        check(ime.commitAttempts == attempts + 1 && ime.text.length() == 0 && ime.focus() == 0
                        && ime.batchDepth == 0 && Keyboard.raw.isEmpty() && Keyboard.deleteHint != null,
                "文首下滑回填被全部过滤时提示失败，不提前恢复拼音");
        Keyboard.deleteHint = null;
        tap(DOWN);
        check("😀乙".contentEquals(ime.text) && ime.focus() == 0 && ime.batchDepth == 0
                        && "64".equals(Keyboard.raw) && "64".equals(EngineWorker.input) && Keyboard.deleteHint == null,
                "过滤解除后再次下滑恢复原正文、文首光标和拼音");
    }

    private static void undoAtStartWithoutSelection() {
        for (boolean reject : new boolean[]{true, false}) {
            String host = reject ? "拒绝定位" : "忽略定位";
            fresh();
            String text = "😀乙";
            ime.text.append(text);
            ime.trailing = text.length();
            tap("6", "4", "分词", "4", "2", "6");
            String raw = Keyboard.raw;
            tap(UP);
            check(ime.text.length() == 0 && Keyboard.raw.isEmpty(), "文首上滑已清空，回填时宿主" + host);
            int attempts = ime.commitAttempts;
            Keyboard.deleteHint = null;
            ime.rejectRange = reject;
            ime.ignoreRange = !reject;
            tap(DOWN);
            ime.rejectRange = ime.ignoreRange = false;
            check(text.contentEquals(ime.text) && ime.commitAttempts == attempts + 1 && ime.batchDepth == 0,
                    "回填时宿主" + host + "，正文已写入一次");
            check(ime.focus() == 0 && ime.anchor == -1 && raw.equals(Keyboard.raw)
                            && raw.equals(EngineWorker.input) && Keyboard.deleteHint == null,
                    "回填时宿主" + host + "，下滑一次仍应恢复文首光标和分词拼音");
        }
        fresh();
        ime.text.append("甲尾");
        ime.trailing = 1;
        tap("退格", DOWN);
        check("甲尾".contentEquals(ime.text) && ime.focus() == 1, "普通退格删到文首后撤回，光标仍在回填文字之后");
    }

    private static void undoAtStartWhenCommitEndsAtTail() {
        for (String move : new String[]{"立即定位", "批末定位", "拒绝定位"}) {
            fresh();
            String text = "😀乙";
            ime.text.append(text);
            ime.trailing = text.length();
            tap("6", "4", UP);
            int attempts = ime.commitAttempts;
            Keyboard.deleteHint = null;
            ime.forceCommitEnd = true;
            ime.deferSelection = move.equals("批末定位");
            ime.rejectRange = move.equals("拒绝定位");
            tap(DOWN);
            ime.forceCommitEnd = ime.deferSelection = ime.rejectRange = false;
            check(text.contentEquals(ime.text) && ime.commitAttempts == attempts + 1 && ime.batchDepth == 0,
                    "宿主回填固定在文末，" + move + "时正文只写入一次");
            if (move.equals("拒绝定位")) {
                check(ime.focus() == text.length() && Keyboard.raw.isEmpty() && Keyboard.deleteHint != null,
                        "回填固定在文末且拒绝定位，不在错误位置恢复拼音");
            } else {
                check(ime.focus() == 0 && "64".equals(Keyboard.raw) && "64".equals(EngineWorker.input)
                                && Keyboard.deleteHint == null,
                        "回填固定在文末时通过" + move + "恢复文首光标和拼音");
            }
            tap(DOWN);
            check(text.contentEquals(ime.text) && ime.commitAttempts == attempts + 1,
                    "回填固定在文末，" + move + "后再下滑不重复回填");
        }
    }

    private static void repeatedDeleteAll() {
        fresh();
        ime.text.append("甲😀尾");
        ime.trailing = 1;
        tap("6", "4", UP);
        ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
        tap(DOWN);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3 && Keyboard.raw.equals("64"),
                "首次下滑已恢复正文、光标和拼音，光标通知尚未送达");
        tap(UP);
        check(ime.text.length() == 0 && ime.focus() == 0 && Keyboard.raw.isEmpty(), "通知前再次上滑已清空");
        ime.onUpdateSelection(0, 0, 3, 3, -1, -1);
        ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
        tap(DOWN);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3 && Keyboard.raw.equals("64"),
                "前次整段撤回的通知迟到不丢第二次上滑记录");

        fresh();
        ime.text.append("甲乙丙");
        tap("退格", UP, DOWN, UP, DOWN, UP);
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        for (int i = 0; i < 2; i++) {
            ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
            ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        }
        ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
        tap(DOWN, DOWN);
        check("甲乙丙".contentEquals(ime.text) && ime.focus() == 3, "多轮整段撤回通知补齐后仍能撤回先前点删");

        for (String change : new String[]{"未撤回", "已通知", "未知光标", "新增正文"}) {
            fresh();
            ime.text.append("甲乙");
            tap(UP);
            ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
            if (!change.equals("未撤回")) {
                tap(DOWN);
                if (change.equals("已通知")) ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
                tap(UP);
            }
            ime.unknownCursor = change.equals("未知光标");
            if (change.equals("新增正文")) {
                ime.text.append("丙丁");
                ime.trailing = 2;
            }
            ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
            ime.unknownCursor = false;
            ime.text.setLength(0);
            ime.trailing = 0;
            ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
            tap(DOWN);
            check(ime.text.length() == 0, "不能误认成迟到的整段撤回通知：" + change);
        }
    }

    private static void delayedClearAfterRestore() {
        for (boolean early : new boolean[]{false, true}) {
            fresh();
            ime.text.append("甲😀乙尾");
            ime.trailing = 1;
            tap("退格");
            ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
            tap(UP);
            if (early) ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
            tap(DOWN, UP);
            if (early) tap(DOWN);
            else ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
            ime.onUpdateSelection(0, 0, 3, 3, -1, -1);
            if (!early) tap(DOWN);
            check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3, "归零通知前已恢复第二次清空，提前撤回=" + early);
            ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
            ime.onUpdateSelection(0, 0, 3, 3, -1, -1);
            tap(DOWN);
            check("甲😀乙尾".contentEquals(ime.text) && ime.focus() == 4, "第二次归零通知迟到仍能撤回点删，提前撤回=" + early);
        }

        fresh();
        ime.text.append("甲乙丙");
        tap("退格", UP);
        ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
        tap(DOWN, UP, DOWN);
        ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        ime.trailing = 2;
        ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
        ime.trailing = 0;
        ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        tap(DOWN);
        check("甲乙".contentEquals(ime.text), "第二次撤回后光标确实移到文首再返回仍清栈");
    }

    private static void ordinary() {
        fresh();
        ime.text.append("甲乙丙丁尾");
        ime.trailing = 1;
        tap("退格");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.repeat.stop();
        check("甲尾".contentEquals(ime.text), "点按一字及两次连续退格保持原行为");
        tap(DOWN);
        check("甲乙丙尾".contentEquals(ime.text) && ime.trailing == 1, "长按按实际删除内容合为一步");
        tap(DOWN);
        check("甲乙丙丁尾".contentEquals(ime.text), "再撤一步恢复单次点删");
        Keyboard.deleteHint = null;
        tap(DOWN);
        check(Keyboard.deleteHint != null && ime.focus() == 4, "空栈只提示不改正文");
        fresh();
        tap("6", "4", "退格");
        String after = Keyboard.raw;
        tap(DOWN);
        check(after.equals(Keyboard.raw) && ime.text.length() == 0, "组合内退格不入栈");
    }

    private static void delayedSelection() {
        fresh();
        ime.text.append("甲乙丙丁尾");
        ime.trailing = 1;
        tap("退格", "退格");
        check("甲乙尾".contentEquals(ime.text) && ime.focus() == 2, "连续点删已生效，宿主尚未通知选区");
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        tap(DOWN);
        check("甲乙丙尾".contentEquals(ime.text) && ime.focus() == 3, "较早的光标通知不应清掉第二次点删");
        tap(DOWN);
        check("甲乙丙丁尾".contentEquals(ime.text) && ime.focus() == 4, "两次快速点删仍可按原顺序逐步撤回");

        fresh();
        ime.text.append("甲乙丙");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.tick();
        Keyboard.repeat.stop();
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 0, 0, -1, -1);
        tap(DOWN);
        check("甲乙丙".contentEquals(ime.text) && ime.focus() == 3, "长按松手后才收到中间位置仍可整步撤回");

        fresh();
        String many = "甲乙丙丁戊己庚辛壬癸甲乙丙丁戊己庚辛壬癸尾";
        ime.text.append(many);
        for (int i = 0; i < many.length(); i++) tap("退格");
        for (int i = many.length(); i > 0; i--) ime.onUpdateSelection(i, i, i - 1, i - 1, -1, -1);
        for (int i = 0; i < many.length(); i++) tap(DOWN);
        check(many.substring(0, 20).contentEquals(ime.text), "首步已淘汰时旧通知不影响最近 20 步撤回");

        fresh();
        ime.text.append("甲乙尾");
        ime.trailing = 1;
        tap("退格", "退格", DOWN);
        check("甲尾".contentEquals(ime.text), "退格通知未到时能先撤回一步");
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 0, 0, -1, -1);
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        tap(DOWN);
        check("甲乙尾".contentEquals(ime.text) && ime.focus() == 2, "撤回前的退格通知补齐后仍能继续撤回");

        fresh();
        ime.text.append("甲乙丙丁");
        tap("退格", "退格");
        Keyboard.holdErase();
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        Keyboard.tick();
        Keyboard.repeat.stop();
        for (int i = 3; i > 0; i--) ime.onUpdateSelection(i, i, i - 1, i - 1, -1, -1);
        tap(DOWN);
        check("甲乙".contentEquals(ime.text), "部分点删通知在长按期间到达，松手仍能整步撤回连删");
        tap(DOWN, DOWN);
        check("甲乙丙丁".contentEquals(ime.text), "长按之前的两次点删仍能逐步撤回");

        fresh();
        ime.text.append("甲乙丙");
        tap("退格", "退格", "退格");
        ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
        tap(DOWN, DOWN);
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 2, 2, -1, -1);
        tap(DOWN);
        check("甲乙丙".contentEquals(ime.text), "快速连撤的中间通知不清掉剩余一步");

        fresh();
        ime.text.append("甲乙丙丁尾");
        ime.trailing = 1;
        tap("退格", "退格");
        ime.onUpdateSelection(2, 2, 3, 3, -1, -1);
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        tap(DOWN);
        check("甲乙尾".contentEquals(ime.text), "向右移走又返回的通知不能当成延迟退格");

        for (boolean unknown : new boolean[]{false, true}) {
            fresh();
            ime.text.append("甲乙丙丁尾");
            ime.trailing = 1;
            tap("退格", "退格");
            ime.unknownCursor = unknown;
            if (!unknown) ime.trailing = 0;
            ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
            ime.unknownCursor = false;
            ime.trailing = 1;
            ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
            tap(DOWN);
            check("甲乙尾".contentEquals(ime.text), unknown
                    ? "无法回读光标时不猜测通知已过期" : "光标确实移到中间位置后再返回也清栈");
        }
    }

    private static void backspaceBeforeDeleteAll() {
        fresh();
        ime.text.append("甲乙丙丁尾");
        ime.trailing = 1;
        tap("退格", UP);
        check(ime.text.length() == 0 && ime.focus() == 0, "点删后上滑已清空光标两侧");
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        ime.onUpdateSelection(3, 3, 0, 0, -1, -1);
        tap(DOWN);
        check("甲乙丙尾".contentEquals(ime.text) && ime.focus() == 3, "上滑后才收到点删通知仍能撤回整段");
        tap(DOWN);
        check("甲乙丙丁尾".contentEquals(ime.text) && ime.focus() == 4, "整段撤回后还能单独撤回先前的点删");

        fresh();
        ime.text.append("甲乙丙丁");
        tap("退格", "退格", UP, DOWN);
        ime.onUpdateSelection(4, 4, 2, 2, -1, -1);
        ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
        ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        tap(DOWN, DOWN);
        check("甲乙丙丁".contentEquals(ime.text) && ime.focus() == 4, "先撤回整段再收到归零通知仍保留两次点删");

        fresh();
        ime.text.append("甲乙丙");
        tap("退格", UP);
        ime.unknownCursor = true;
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        ime.unknownCursor = false;
        ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
        tap(DOWN);
        check(ime.text.length() == 0, "上滑后无法回读零位时不把非零通知当成过期点删");
    }

    private static void selectedBackspaceBeforeDeleteAll() {
        for (boolean reversed : new boolean[]{false, true}) {
            fresh();
            ime.text.append("甲😀尾");
            int from = reversed ? 3 : 1, to = reversed ? 1 : 3;
            ime.anchor = from;
            ime.trailing = ime.text.length() - to;
            ime.onUpdateSelection(0, 0, from, to, -1, -1);
            tap("退格", UP);
            if (reversed) tap(DOWN);
            ime.onUpdateSelection(from, to, 1, 1, -1, -1);
            ime.onUpdateSelection(1, 1, 0, 0, -1, -1);
            if (!reversed) tap(DOWN);
            check("甲尾".contentEquals(ime.text) && ime.focus() == 1,
                    "选区退格通知迟到仍能撤回整段，反选=" + reversed);
            ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
            tap(DOWN);
            check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3,
                    "整段撤回后仍能恢复选中的表情，反选=" + reversed);
        }

        fresh();
        ime.text.append("甲乙丙尾");
        ime.anchor = 1;
        ime.trailing = 1;
        tap("退格", UP);
        ime.onUpdateSelection(2, 3, 1, 1, -1, -1);
        ime.onUpdateSelection(1, 1, 0, 0, -1, -1);
        tap(DOWN);
        check(ime.text.length() == 0, "旧选区只匹配末端时不把通知当成已知退格");
    }

    private static void invalidation() {
        for (String choice : new String[]{"L", "5", "l"}) {
            fresh();
            ime.text.append("甲乙");
            tap("6", "4", UP, "长按/" + choice);
            check(ime.text.length() == 0 && choice.equals(Keyboard.raw), "上滑清空后长按开始新组合 " + choice);
            tap(DOWN);
            check(ime.text.length() == 0 && choice.equals(Keyboard.raw), "下滑不能用旧正文和拼音覆盖长按新组合 " + choice);
        }
        for (String action : new String[]{"空格", "回车", "。", SpaceSwipe.LEFT}) {
            fresh();
            ime.text.append("甲乙");
            tap("退格", action);
            String after = ime.text.toString();
            tap(DOWN);
            check(after.contentEquals(ime.text), "非删除输入或光标移动清栈：" + action);
        }
        fresh();
        ime.text.append("甲乙");
        tap("退格");
        ime.onUpdateSelection(1, 1, 0, 0, -1, -1);
        ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
        tap(DOWN);
        check(ime.focus() == 1, "光标移走又回来也不能撤回");
        tap(UP);
        ime.replaceConnection();
        tap(DOWN);
        check(ime.text.length() == 0, "更换连接不跨框撤回");
        ime.text.append("甲");
        tap(UP);
        ime.onWindowHidden();
        ime.onWindowShown();
        tap(DOWN);
        check(ime.text.length() == 0, "无组合时隐藏再显示也清栈");
        ime.text.append("甲");
        tap(UP);
        start(TYPE_CLASS_PHONE);
        tap(DOWN);
        check(ime.text.length() == 0, "切换输入框清栈");
        fresh();
        ime.text.append("甲");
        tap(UP);
        ime.disconnected = true;
        tap(DOWN);
        ime.disconnected = false;
        tap(DOWN);
        check(ime.text.length() == 0, "输入连接短暂失效也须丢弃记录");
        ime.text.append("甲");
        tap(UP, "选择", "选择/右", "选择", DOWN);
        check(ime.text.length() == 0, "选择工具即使在边界无法移动也清栈");
        ime.text.append("甲");
        tap(UP);
        ime.onFinishInputView(false);
        ime.onStartInputView(new android.view.inputmethod.EditorInfo(), false);
        tap(DOWN);
        check(ime.text.length() == 0, "结束输入视图清栈，不依赖下一次 startInput");
        fresh();
        ime.text.append("甲");
        tap(UP);
        ime.onFinishInput();
        tap(DOWN);
        check(ime.text.length() == 0, "结束输入后过期撤回无效");
    }

    private static void edgeCases() {
        fresh();
        ime.text.append("甲");
        tap(UP, "退格", DOWN);
        check("甲".contentEquals(ime.text), "行首空退格不遮住上一笔可撤回的删除");
        fresh();
        ime.text.append("甲😀尾");
        ime.trailing = 1;
        ime.delayDelete = true;
        tap("退格");
        ime.delayDelete = false;
        ime.text.delete(1, 3);
        ime.onUpdateSelection(3, 3, 1, 1, -1, -1);
        tap(DOWN);
        check("甲😀尾".contentEquals(ime.text) && ime.focus() == 3, "异步退格按宿主实际删除的 UTF-16 长度恢复");
        fresh();
        birthday();
        tap("退格", DOWN);
        check("生日".contentEquals(ime.text) && Keyboard.suggestions.length == 0, "仅收起关联字不产生撤回步");
        fresh();
        pickPair();
        tap("退格", DOWN);
        check(ime.text.length() == 0 && Keyboard.raw.equals("64426"), "删错恢复拼音不额外产生正文撤回步");
        fresh();
        tap("数字", "2", "+", "2", "+", "退格");
        check(Keyboard.calculation != null && Keyboard.calculation.equation().equals("2+2=4"), "普通退格仍触发算式重算");
        tap(DOWN);
        check(Keyboard.calculation == null && "2+2+".contentEquals(ime.text), "撤回算式退格后同步更新候选");
        fresh();
        ime.text.append("甲乙");
        tap("退格", "菜单", UP, DOWN, "键盘调节", UP, DOWN);
        check("甲".contentEquals(ime.text), "菜单和调高状态拦截两个滑动动作");
        fresh();
        ime.text.append("甲乙丙");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.repeat.move(Keyboard.repeat, 10, 1, 10, 10);
        tap(DOWN);
        check("甲乙丙".contentEquals(ime.text) && Keyboard.next == null, "移出键外结束连删仍可整步撤回");
        fresh();
        ime.text.append("甲乙丙");
        tap("退格", UP, DOWN, DOWN);
        check("甲乙丙".contentEquals(ime.text), "点删和上滑交错可连续撤回");
        fresh();
        ime.text.append("甲乙丙丁");
        ime.anchor = 1;
        ime.trailing = 1;
        tap("退格", DOWN);
        check("甲乙丙丁".contentEquals(ime.text) && ime.focus() == 3, "普通退格删选区后仅恢复被删文字，不动两侧");
        fresh();
        ime.text.append("甲乙");
        tap(UP, "6", "4");
        EngineWorker.deliver("你");
        tap("词/你", DOWN);
        check("你".contentEquals(ime.text), "新组合选词后不恢复旧输入");
        fresh();
        ime.text.append("甲乙");
        tap("退格");
        ime.trailing = 1;
        tap(DOWN);
        ime.trailing = 0;
        tap(DOWN);
        check("甲".contentEquals(ime.text), "即使漏掉选区回调也不在新位置回填");
    }

    private static void settings() {
        for (int type : new int[]{TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI}) {
            start(type);
            ime.text.append("123");
            tap(UP);
            boolean cleared = ime.text.length() == 0;
            tap(DOWN);
            check(Keyboard.swipeEnabled && cleared && "123".contentEquals(ime.text), "非密码直输框和电话框生效 " + type);
            ime.text.setLength(0);
        }
        for (int type : new int[]{TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD | TYPE_TEXT_FLAG_MULTI_LINE,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD}) {
            start(type);
            ime.text.append("abc");
            int reads = ime.prefixReads;
            tap(UP, "退格", DOWN);
            check(!Keyboard.swipeEnabled && ime.prefixReads == reads && "ab".contentEquals(ime.text),
                    "密码框不读快照，上下滑禁用，普通退格保留 " + type
                    + "，手势启用=" + Keyboard.swipeEnabled + "，前文读取次数=" + (ime.prefixReads - reads));
            ime.text.setLength(0);
        }
        fresh();
        SharedPreferences values = ime.getSharedPreferences("settings", 0);
        InputSettings.Flag flag = InputSettings.DELETE_SWIPE;
        ime.text.append("甲乙");
        tap("退格");
        flag.save(values, false);
        int reads = ime.prefixReads;
        tap(UP, DOWN, "退格");
        check(!Keyboard.swipeEnabled && ime.prefixReads == reads && ime.text.length() == 0, "关闭后不接滑动、不抓快照");
        ime.text.append("123");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.repeat.stop();
        check("1".contentEquals(ime.text) && ime.prefixReads == reads, "关闭后仍按 72ms 连删且不采集快照");
        ime.text.setLength(0);
        flag.reset(values);
        tap(DOWN);
        check(Keyboard.swipeEnabled && flag.read(values) && ime.text.length() == 0, "单项恢复默认开且无旧记录");
        flag.save(values, false);
        InputSettings.resetAll(values, true);
        check(Keyboard.swipeEnabled && flag.read(values), "全局恢复默认包含删除键上下滑");
    }
}
