package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.inputmethod.EditorInfo;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.InputSettings.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.TextPanel.Action.*;

final class ToolbarChecks {
    private static final List<String> DEFAULT = List.of("菜单", "剪贴板", "常用语", "选择", "收起");

    public static void main(String[] args) {
        ime = new JiugongService();
        preferences();
        editorOrder();
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        check(Keyboard.shortcuts.equals(DEFAULT), "原用户无配置时保留五个快捷入口");
        Tools tools = new Tools(settings);
        for (String name : Tools.LIBRARY) tools.add(name);
        tools.move("收起", "菜单", true);
        List<String> expected = tools.visible();
        check(Keyboard.shortcuts.equals(expected), "设置变化立即刷新键盘");
        ime.onDestroy();
        JiugongService old = ime;
        ime = new JiugongService();
        ime.restoreAfterRestart(old);
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        check(Keyboard.shortcuts.equals(expected), "服务重启后恢复自定义顺序");
        tools = new Tools(ime.getSharedPreferences("settings", 0));
        pages(tools);
        hold(tools);
        precedence(tools);
        confirm();
        drafts(tools);
        ime.onDestroy();
        System.out.println("ToolbarTest passed=" + count);
    }

    private static void preferences() {
        SharedPreferences store = new SharedPreferences();
        Tools tools = new Tools(store);
        check(tools.added().equals(DEFAULT) && tools.visible().equals(DEFAULT), "默认配置无需写盘");
        check(Tools.LIBRARY.equals(List.of("菜单", "剪贴板", "常用语", "选择", "收起", "键盘调节", "功能速览",
                "设置", "清除剪贴板历史", "清除最近符号", "标记问题")), "工具库十一项不缺不重");
        for (String name : List.of("菜单", "收起")) {
            tools.show(name, false);
            tools.remove(name);
        }
        tools.add("未知"); tools.add("选择"); tools.move("菜单", "菜单", true); tools.move("未知", "菜单", false);
        check(store.writes == 0 && tools.visible().equals(DEFAULT), "常驻不能隐藏或移除，重复和非法操作不写盘");
        tools.show("剪贴板", false);
        tools.move("收起", "菜单", true);
        check(tools.added().equals(List.of("收起", "剪贴板", "菜单", "常用语", "选择"))
                && tools.visible().equals(List.of("收起", "菜单", "常用语", "选择")), "横向移动跳过隐藏位");
        tools.move("剪贴板", "选择", false);
        tools = new Tools(store.snapshot());
        check(!tools.visible().contains("剪贴板") && tools.added().indexOf("剪贴板") == 4, "工具库可移动隐藏项，重载保留隐藏与顺序");
        tools.show("剪贴板", true);
        check(tools.visible().indexOf("剪贴板") == 4, "恢复显示沿用库内位置");
        tools.show("常用语", false);
        tools.remove("常用语");
        check(!tools.added().contains("常用语"), "移除后回到未添加");
        tools.add("常用语");
        check(tools.visible().indexOf("常用语") == 4, "重新添加到末尾且可见");
        for (String value : List.of("", "收起", "菜单", "-菜单,收起", "菜单,-收起", "菜单,收起,未知", "菜单,收起,",
                "菜单,-选择,选择,收起", "菜单,-剪贴板,收起,-未知", "菜单,收起," + "x".repeat(130))) {
            store.edit().putString(TOOLBAR, value).apply();
            check(new Tools(store).visible().equals(DEFAULT), "非法配置整体回退 " + (value.length() > 128 ? "超长" : "「" + value + "」"));
        }
        store.edit().putInt(TOOLBAR, 3).putString("other", "keep").apply();
        check(new Tools(store).visible().equals(DEFAULT), "错误数据类型回退");
        new Tools(store).remove("选择");
        int writes = store.writes;
        check(!resetAll(store, false) && store.writes == writes && !new Tools(store).added().contains("选择"), "取消重置不动设置");
        check(resetAll(store, true) && new Tools(store).visible().equals(DEFAULT)
                && store.getAll().keySet().equals(Set.of("other")), "确认重置只恢复工具栏及已知设置");
        for (String name : Tools.LIBRARY) new Tools(store).add(name);
        List<String> items = Tools.LIBRARY;
        writes = store.writes;
        for (int from = 0; from < items.size(); from++) for (int to = 0; to < items.size(); to++) {
            SharedPreferences copy = store.snapshot();
            Tools drag = new Tools(copy);
            List<String> expected = new ArrayList<>(items);
            expected.add(to, expected.remove(from));
            for (int i = 0; i < items.size(); i++)
                if (!expected.get(Tools.previewSlot(i, from, to)).equals(items.get(i))) throw new AssertionError("拖动让位");
            if (copy.writes != 0) throw new AssertionError("预览写盘");
            drag.move(items.get(from), items.get(to), true);
            if (!new Tools(copy).visible().equals(expected) || copy.writes != (from == to ? 0 : 1))
                throw new AssertionError("保存与预览不符");
        }
        check(store.writes == writes, "100 种拖放预览与保存一致，预览不写原配置");
    }

    private static void editorOrder() {
        SharedPreferences store = new SharedPreferences();
        Tools tools = new Tools(store);
        check(tools.shortcuts().equals(List.of("剪贴板", "常用语", "选择")) && store.writes == 0, "预览不含常驻项，不改默认设置");
        tools.addFirst("设置");
        check(store.writes == 1 && tools.visible().equals(List.of("菜单", "设置", "剪贴板", "常用语", "选择", "收起")), "新快捷项加在最左");
        for (String name : List.of("菜单", "收起", "设置", "选择", "未知")) tools.addFirst(name);
        check(store.writes == 1, "重复、常驻或未知项不能再加或重排");
        for (String name : tools.shortcuts()) tools.remove(name);
        check(tools.shortcuts().isEmpty() && new Tools(store.snapshot()).visible().equals(List.of("菜单", "收起")), "全部减掉仍保留两端");
        tools.addFirst("选择");
        check(store.getString(TOOLBAR, "").equals("菜单,选择,收起"), "空栏可添加，仍用原格式");

        store.edit().putString(TOOLBAR, "收起,常用语,-剪贴板,菜单,选择,-设置,功能速览").apply();
        tools = new Tools(store);
        int writes = store.writes;
        for (String name : List.of("收起", "菜单", "设置", "未知", "选择")) {
            tools.moveShortcut("选择", name);
            tools.moveShortcut(name, "选择");
        }
        check(store.writes == writes, "不可拖动常驻、隐藏、未知或原地项");
        tools.addFirst("设置");
        check(store.writes == writes + 1 && store.getString(TOOLBAR, "").equals("收起,设置,-剪贴板,菜单,常用语,选择,功能速览"),
                "恢复隐藏项时只写一次，其他隐藏项和常驻槽位不动");
        List<String> items = tools.shortcuts();
        for (int from = 0; from < items.size(); from++) for (int to = 0; to < items.size(); to++) {
            SharedPreferences copy = store.snapshot();
            Tools drag = new Tools(copy);
            List<String> expected = new ArrayList<>(tools.added());
            for (int i = 0; i < items.size(); i++) {
                String slot = items.get(Tools.previewSlot(i, from, to));
                expected.set(tools.added().indexOf(slot), items.get(i));
            }
            check(copy.writes == 0 && drag.added().equals(tools.added()), "只预览不保存 " + from + " → " + to);
            drag.moveShortcut(items.get(from), items.get(to));
            Tools reload = new Tools(copy.snapshot());
            check(reload.added().equals(expected) && !reload.visible().contains("剪贴板") && copy.writes == (from == to ? 0 : 1),
                    "左右拖动与预览一致，重载保留常驻位和隐藏位 " + from + " → " + to);
        }
    }

    private static void pages(Tools tools) {
        for (String page : List.of("中文", "英文", "数字", "符号")) {
            fresh();
            tap(page);
            JiugongService.Mode mode = Keyboard.mode;
            for (String name : List.of("菜单", "选择", "剪贴板", "常用语", "功能速览", "键盘调节")) {
                tap("快捷/" + name);
                check(name.equals(Keyboard.activeTool) && Keyboard.shortcuts.equals(tools.visible()), page + "页打开 " + name);
                tap("快捷/" + name);
                check(Keyboard.activeTool == null && Keyboard.mode == mode && ime.text.length() == 0, page + "页原位关闭 " + name);
            }
        }
        tap("快捷/键盘调节", "行高/加", "行高/返回");
        check(Keyboard.activeTool == null && Keyboard.rowHeight == ROW_HEIGHT.fallback + 2, "快捷调节返回原页而非菜单");
        tap("快捷/设置");
        check(ime.launched != null && ime.launched.target == GuideActivity.class, "设置快捷入口直达输入设置");
        ime.launched = null;
        tools.show("设置", false);
        tools.remove("常用语");
        tap("快捷/设置", "快捷/常用语", "快捷/未知");
        check(ime.launched == null && Keyboard.activeTool == null && ime.text.length() == 0, "隐藏、移除及未知快捷事件拒绝执行");
        tap("快捷/菜单", "常用语");
        check(Keyboard.panel != null && !Keyboard.panel.clipboard, "移除入口不删除菜单功能");
        tools.add("常用语"); tools.show("设置", true);
    }

    private static void hold(Tools tools) {
        fresh();
        SharedPreferences store = ime.getSharedPreferences("settings", 0);
        int writes = store.writes;
        for (String name : tools.visible()) {
            tap("调序/" + name);
            check("工具库".equals(Keyboard.activeTool) && !ime.hidden && ime.launched == null
                    && Keyboard.confirmation == null && Keyboard.panel == null && store.writes == writes,
                    "长按只进入工具库，不执行原动作或改顺序：" + name);
            tap("调序/菜单", "调序/收起");
            check("工具库".equals(Keyboard.activeTool) && Keyboard.shortcuts.equals(tools.visible()), "再次长按不关闭：" + name);
            tap("工具返回");
        }
        tools.show("常用语", false);
        tap("调序/常用语", "调序/未知");
        check(Keyboard.activeTool == null && ime.text.length() == 0, "拒绝隐藏和未知图标的迟到长按");
        tools.show("常用语", true);
        tap("快捷/菜单", "调序/菜单", "清除最近符号");
        check("工具库".equals(Keyboard.activeTool), "从菜单切入工具库后不能用旧清除动作");
        tap("快捷/设置", "快捷/清除剪贴板历史", "快捷/收起");
        check("工具库".equals(Keyboard.activeTool) && !ime.hidden && ime.launched == null && Keyboard.confirmation == null,
                "管理中拒绝迟到的设置、清除和收起入口");
        tap("工具返回", "快捷/键盘调节", "行高/加");
        int layouts = Keyboard.layoutCount;
        tap("调序/设置");
        check("工具库".equals(Keyboard.activeTool) && Keyboard.layoutCount == layouts, "从调节页长按不中断当前拖动");
        tap("工具返回");
        check(Keyboard.activeTool == null && Keyboard.layoutCount == layouts + 1, "完成后恢复已调行高的键盘");
    }

    private static void precedence(Tools tools) {
        fresh();
        tap("6", "4", "快捷/剪贴板", "调序/选择");
        EngineWorker.deliver("你");
        tools.move("菜单", "收起", true);
        tap("快捷/收起");
        check(Keyboard.shortcuts.isEmpty() && Keyboard.raw.equals("64") && Keyboard.shown[0].equals("你") && !ime.hidden,
                "拼音和候选优先，设置刷新及迟到快捷点击不吞码");
        fresh();
        birthday();
        tap("快捷/选择", "调序/菜单");
        check(Keyboard.shortcuts.isEmpty() && Keyboard.suggestions.length > 0 && Keyboard.activeTool == null, "联想优先");
        fresh();
        tap("数字", "2", "+", "2", "快捷/菜单", "调序/菜单");
        check(Keyboard.shortcuts.isEmpty() && Keyboard.calculation != null && Keyboard.activeTool == null, "算式优先");
        for (int type : new int[]{TYPE_NULL, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS}) {
            start(type);
            tap("快捷/菜单", "快捷/设置", "快捷/剪贴板", "调序/收起");
            check(Keyboard.shortcuts.isEmpty() && Keyboard.activeTool == null && ime.launched == null, "受限框拒绝快捷入口 " + type);
        }
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        info.privateImeOptions = InputPolicy.LEARNED_SEARCH;
        ime.onStartInput(info, false);
        ime.onStartInputView(info, false);
        tap("快捷/常用语");
        check(!Keyboard.tools && Keyboard.panel == null, "已学词搜索不开放本地历史工具");
    }

    private static void confirm() {
        fresh();
        tap("符号", "符号/+");
        ime.clipboard.copy("样例", false);
        SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        SharedPreferences symbols = ime.getSharedPreferences("symbols", 0);
        int cw = clips.writes, sw = symbols.writes;
        tap("符号", "调序/清除最近符号");
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        for (String action : List.of("清除剪贴板历史", "清除最近符号")) {
            new Tools(settings).remove(action);
            check(!Keyboard.shortcuts.contains(action), "减号只移除入口 " + action);
            new Tools(settings).addFirst(action);
            tap(action);
            check(new Tools(settings).shortcuts().get(0).equals(action) && Keyboard.shortcuts.contains(action)
                    && "工具库".equals(Keyboard.activeTool) && Keyboard.confirmation == null && clips.writes == cw && symbols.writes == sw,
                    "编辑中添加或收到迟到确认不清数据 " + action);
        }
        tap("工具返回");
        check(!ime.hidden && Keyboard.activeTool == null && Keyboard.mode == JiugongService.Mode.SYMBOLS, "完成回到原符号页，不收起键盘");
        for (String action : List.of("清除剪贴板历史", "清除最近符号")) {
            tap("快捷/" + action);
            check(action.equals(Keyboard.confirmation) && clips.writes == cw && symbols.writes == sw, action + "只显示确认");
            tap("工具返回", action);
            check(Keyboard.confirmation == null && clips.writes == cw && symbols.writes == sw, "取消后拒绝迟到确认 " + action);
        }
        tap("快捷/清除最近符号", "清除剪贴板历史");
        check(clips.writes == cw && symbols.writes == sw, "不同清除动作不能交叉确认");
        tap("清除最近符号");
        check(RecentSymbols.load(symbols).isEmpty() && clips.writes == cw, "确认只清最近符号");
        tap("快捷/清除剪贴板历史", "清除剪贴板历史");
        check(new LocalTexts.History(clips).size() == 0 && Keyboard.activeTool == null, "确认清除历史并退出");
    }

    private static void drafts(Tools tools) {
        fresh();
        ime.text.append("聊天草稿");
        ime.getCurrentInputConnection().setSelection(3, 1);
        ime.clipboard.copy("样例", false);
        SharedPreferences phrases = ime.getSharedPreferences(LocalTexts.PHRASES, 0);
        int writes = phrases.writes;
        tap("快捷/常用语");
        act(ADD, -1);
        tap("直输/1", "调序/常用语");
        int layouts = Keyboard.layoutCount;
        tools.move("常用语", "菜单", true);
        check(Keyboard.layoutCount == layouts && "工具库".equals(Keyboard.activeTool) && Keyboard.shortcuts.equals(tools.visible())
                && "1".contentEquals(Keyboard.local.text), "工具库排序不重建新增编辑器");
        tap("工具返回", "快捷/剪贴板");
        act(SELECT, 0);
        tap("快捷/功能速览", "快捷/选择", "选择/全选");
        check("1样例".contentEquals(Keyboard.local.text) && Keyboard.local.anchor == 0 && Keyboard.local.focus() == 3
                && ime.anchor == 3 && ime.focus() == 1 && "聊天草稿".contentEquals(ime.text) && phrases.writes == writes,
                "工具切换只改本地选区，不写聊天框或自动保存");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        int added = Keyboard.revealIndex;
        act(MENU, added);
        act(EDIT, added);
        Keyboard.focusEdit.accept(true);
        tap("d", "z", "快捷/键盘调节", "调序/选择");
        tools.show("选择", false);
        check("1样例".contentEquals(Keyboard.local.text) && "dz".contentEquals(Keyboard.abbreviation.text)
                && !Keyboard.shortcuts.contains("选择"), "编辑正文和缩写时共用设置且保留两栏");
        tap("工具返回", "快捷/收起", "快捷/设置");
        check(ime.hidden && Keyboard.local == null && ime.launched == null && phrases.writes == writes + 1,
                "收起结束草稿，隐藏后拒绝快捷操作");
        fresh();
        tap("快捷/常用语");
        act(ADD, -1);
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        check(Keyboard.local == null && Keyboard.shortcuts.isEmpty(), "换框结束编辑");
    }
}
