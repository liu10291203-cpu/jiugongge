package app.jiugong.ime;

import android.content.res.Configuration;
import android.view.inputmethod.EditorInfo;
import java.util.Arrays;
import java.util.GregorianCalendar;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class Build066Checks {
    public static void main(String[] args) {
        run();
        System.out.println("Build066Test passed=" + count);
    }

    static void run() {
        GregorianCalendar clock = new GregorianCalendar(2024, 11, 31, 23, 59, 59);
        ime = new JiugongService(clock::getTimeInMillis);
        ime.onCreate();
        ime.onCreateInputView();
        Configuration config = new Configuration();
        config.uiMode = 0x10;
        ime.onConfigurationChanged(config);
        check(ime.installedViews == 0, "日间配置不变不重复装入键盘");
        config.uiMode = 0x20;
        ime.onConfigurationChanged(config);
        check(ime.installedViews == 1, "存活服务切深色重建键盘视图");
        Keyboard.night = true;
        ime.onConfigurationChanged(config);
        check(ime.installedViews == 1, "深色视图已重建时不重复刷新");
        config.uiMode = 0x10;
        ime.onConfigurationChanged(config);
        Keyboard.night = false;
        check(ime.installedViews == 2, "切回浅色重新应用整套颜色");
        rotate(config);
        dates(clock);
        restarts();
        hiddenPanelClicks();
        compose(8);
        ime.onDestroy();
        check(!Keyboard.box.expanded() && Keyboard.raw.isEmpty() && EngineWorker.pending == null,
                "销毁服务清理展开组合和待查请求");
    }

    private static void rotate(Configuration config) {
        compose(8);
        int before = Keyboard.layoutCount;
        check(Keyboard.rowHeight == 58 && !Keyboard.compact, "竖屏先按默认行高和常规字号绘制");
        config.orientation = Configuration.ORIENTATION_LANDSCAPE;
        ime.onConfigurationChanged(config);
        check(Keyboard.rowHeight == 45 && Keyboard.compact && Keyboard.layoutCount == before + 1
                && ime.installedViews == 2, "主题不变转横屏，当场重排行高并改用紧凑字号");
        ime.onConfigurationChanged(config);
        check(Keyboard.layoutCount == before + 1, "相同配置重复回调不重复绘制");
        android.content.SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        InputSettings.CANDIDATE_SIZE.save(settings, 27);
        check(Keyboard.rowHeight == 45 && Keyboard.compact && Keyboard.candidateSize == 27
                && Keyboard.layoutCount == before + 2 && ime.installedViews == 2,
                "横屏改候选字号当场重排一次，保留紧凑键面");
        config.orientation = Configuration.ORIENTATION_PORTRAIT;
        ime.onConfigurationChanged(config);
        check(Keyboard.rowHeight == 58 && !Keyboard.compact && Keyboard.candidateSize == 27
                && Keyboard.layoutCount == before + 3 && ime.installedViews == 2,
                "转回竖屏只再重排一次，恢复行高和键面字号并保留新候选字号");
        check("64".equals(Keyboard.raw) && Keyboard.box.expanded() && Keyboard.expandedWords.contains("你"),
                "横竖屏往返保留输入组合和展开候选");
        // While the view is inactive the settings listener skips drawing. Exercise the configuration read separately.
        ime.onFinishInputView(false);
        int inactive = Keyboard.layoutCount;
        InputSettings.CANDIDATE_SIZE.reset(settings);
        check(Keyboard.candidateSize == 27 && Keyboard.layoutCount == inactive, "键盘未激活时恢复字号不触发重排");
        ime.onConfigurationChanged(config);
        check(Keyboard.candidateSize == 22 && Keyboard.layoutCount == inactive + 1 && ime.installedViews == 2,
                "配置回调独立重读已恢复的候选字号，只重排一次");
        fresh();
    }

    private static void hiddenPanelClicks() {
        fresh();
        resetClipboardPanel();
        ime.clipboard.copy("片段", false);
        act(TextPanel.Action.MENU, 0);
        TextPanel old = Keyboard.panel;
        TextPanel.Listener actions = Keyboard.actions;
        check(old.selected(0) && old.size() == 1 && "片段".equals(old.text(0)), "收起前剪贴板条目和删除按钮可用");
        tap("收起");
        actions.click(old, TextPanel.Action.SELECT, 0);
        actions.click(old, TextPanel.Action.DELETE, 0);
        LocalTexts.History saved = new LocalTexts.History(ime.getSharedPreferences(LocalTexts.CLIPS, 0));
        check(ime.text.length() == 0 && saved.size() == 1,
                "收起后忽略剪贴板迟到的上屏和删除，正文长度=" + ime.text.length() + "，历史条数=" + saved.size());
        fresh();
        tap("剪贴板");
        act(TextPanel.Action.SELECT, 0);
        check("片段".contentEquals(ime.text), "重新显示后剪贴板仍可正常上屏");
    }

    private static void type(String expression) {
        fresh();
        tap("数字");
        for (int index = 0; index < expression.length(); index++) tap(expression.substring(index, index + 1));
    }

    private static void choices(String... expected) {
        String[] actual = Keyboard.calculation == null ? new String[0]
                : Keyboard.calculation.choices.stream().map(choice -> choice.text).toArray(String[]::new);
        check(Arrays.equals(expected, actual), "数字页候选顺序 " + ime.text + " → " + Arrays.toString(expected)
                + "，实际 " + Arrays.toString(actual));
    }

    private static void dates(GregorianCalendar clock) {
        type("12/30");
        choices("12月30日", "2024年12月30日", "0.4", "12/30=0.4");
        tap(Keyboard.calculation.choices.get(2).action);
        check("0.4".contentEquals(ime.text), "日期后的算式结果仍可替换");
        type("12-30");
        choices("12月30日", "2024年12月30日", "-18", "12-30=-18");
        tap(Keyboard.calculation.choices.get(3).action);
        check("12-30=-18".contentEquals(ime.text), "日期后的等式仍可追加");
        type("1/5");
        choices("1月5日", "2024年1月5日", "0.2", "1/5=0.2");
        type("1-5");
        choices("1月5日", "2024年1月5日", "-4", "1-5=-4");
        type("01/05");
        choices("1月5日", "2024年1月5日", "0.2", "01/05=0.2");
        tap(Keyboard.calculation.choices.get(1).action);
        check("2024年1月5日".contentEquals(ime.text), "带前导零的输入按原串长度整体替换");
        type("04-30");
        choices("4月30日", "2024年4月30日", "-26", "04-30=-26");
        type("12/31");
        choices("12月31日", "2024年12月31日", "0.3870967742", "12/31=0.3870967742");
        type("2/29");
        choices("2月29日", "2024年2月29日", "0.0689655172", "2/29=0.0689655172");
        String leap = Keyboard.calculation.choices.get(1).action;
        clock.add(GregorianCalendar.SECOND, 1);
        tap(leap, leap);
        check("2024年2月29日".contentEquals(ime.text) && Keyboard.calculation == null,
                "闰年末生成，跨至平年仍按所见带年份文本替换一次");
        type("2/29");
        choices("0.0689655172", "2/29=0.0689655172");
        type("12-30");
        choices("12月30日", "2025年12月30日", "-18", "12-30=-18");
        tap(Keyboard.calculation.choices.get(0).action);
        check("12月30日".contentEquals(ime.text), "短横线日期点选替换");
        for (String[] pair : new String[][]{{"13/40", "0.325"}, {"2/30", "0.0666666667"}, {"4/31", "0.1290322581"},
                {"0/1", "0"}, {"3+12/30", "3.4"}, {"12/30+2", "2.4"}, {"12-30+1", "-17"},
                {"112/30", "3.7333333333"}, {"12÷30", "0.4"}, {"12−30", "-18"}}) {
            type(pair[0]);
            choices(pair[1], pair[0] + "=" + pair[1]);
        }
        for (String input : new String[]{"1/0", "a12/30", "９12-30", "2025/12/30", "12-30-2025"}) {
            type(input);
            choices();
        }
        fresh();
        ime.text.append("共：尾");
        ime.trailing = 1;
        tap("数字", "1", "2", "/", "3", "0");
        tap(Keyboard.calculation.choices.get(0).action);
        check("共：12月30日尾".contentEquals(ime.text) && ime.trailing == 1 && Keyboard.calculation == null,
                "点月日只替换识别段，不动两侧文字或再次计算");
        for (String change : new String[]{"同长改字", "光标", "选区", "连接", "左边界"}) {
            type(" 12/30");
            String action = Keyboard.calculation.choices.get(0).action;
            switch (change) {
                case "同长改字": ime.text.setCharAt(2, '1'); break;
                case "光标": ime.trailing = 1; break;
                case "选区": ime.anchor = 1; break;
                case "连接": ime.replaceConnection(); break;
                case "左边界": ime.text.setCharAt(0, 'a'); break;
            }
            String before = ime.text.toString();
            tap(action);
            check(before.contentEquals(ime.text) && Keyboard.calculation == null && ime.batchDepth == 0,
                    change + "变化拒绝旧日期动作");
        }
        type("12/30");
        String old = Keyboard.calculation.choices.get(0).action;
        tap("退格", old);
        choices("12月3日", "2025年12月3日", "4", "12/3=4");
        tap("0");
        choices("12月30日", "2025年12月30日", "0.4", "12/30=0.4");
        tap(old);
        check("12/30".contentEquals(ime.text) && Keyboard.calculation != null,
                "退格后重新输入相同的月日，旧按钮不再有效");
        String first = Keyboard.calculation.choices.get(1).action;
        tap("空格", "1", "2", "/", "3", "0", first);
        check("12/30 12/30".contentEquals(ime.text) && Keyboard.calculation != null,
                "另一处相同月日不接受前一处带年份的旧按钮");
        ime.selectFirstMatch = true;
        tap(Keyboard.calculation.choices.get(0).action);
        ime.selectFirstMatch = false;
        check("12/30 12/30".contentEquals(ime.text) && ime.focus() == 11 && ime.anchor == -1 && ime.batchDepth == 0,
                "宿主选错同文片段也不替换，光标还原到原位置");
        type("12/30");
        ime.noContext = true;
        tap(Keyboard.calculation.choices.get(1).action);
        ime.noContext = false;
        check("12/30".contentEquals(ime.text) && Keyboard.calculation == null, "带年份日期无法回读时不提交");
        for (String key : new String[]{"空格", "回车", "元"}) {
            type("12/30");
            tap(key);
            check(Keyboard.calculation == null, "日期遇到后续键消失：" + key);
        }
        for (int type : new int[]{TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS}) {
            fresh();
            start(type);
            if (Keyboard.mode != JiugongService.Mode.NUMBERS) tap("数字");
            tap("1", "2", "/", "3", "0", old);
            check(Keyboard.calculation == null && "12/30".contentEquals(ime.text), "直输框或电话框不出日期 " + type);
        }
        type("12/30");
        android.content.SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        String active = Keyboard.calculation.choices.get(1).action;
        InputSettings.AUTO_CALCULATE.save(settings, false);
        check(Keyboard.calculation == null, "关闭自动计算立即撤下当前日期");
        tap(active, "退格", "0");
        check(Keyboard.calculation == null && "12/30".contentEquals(ime.text), "关闭自动计算撤销日期并禁止重算");
        InputSettings.AUTO_CALCULATE.reset(settings);
        fresh();
        ime.text.append("12/30");
        tap("6", "4");
        check(Keyboard.calculation == null && "64".equals(Keyboard.raw), "日期不抢拼音组合候选");
    }

    private static EditorInfo editor(String name, int type, int field) {
        EditorInfo info = new EditorInfo();
        info.packageName = name;
        info.inputType = type;
        info.fieldId = field;
        return info;
    }

    private static void startEditor(EditorInfo info, boolean restart) {
        ime.onStartInput(info, restart);
        ime.onStartInputView(info, restart);
        ime.onWindowShown();
    }

    private static void compose(int field) {
        ime.text.setLength(0);
        ime.trailing = 0;
        startEditor(editor("app.test", TYPE_CLASS_TEXT, field), false);
        tap("6", "4");
        EngineWorker.deliver("你", "拟");
        tap("候选切换");
        if (!Keyboard.box.expanded() || !"64".equals(Keyboard.raw)) throw new AssertionError("重启前组合未展开");
    }

    private static boolean cleared() {
        return Keyboard.raw.isEmpty() && !Keyboard.box.expanded() && Keyboard.expandedWords.isEmpty();
    }

    private static void restarts() {
        compose(0);
        EditorInfo same = editor("app.test", TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_MULTI_LINE, 0);
        same.initialSelStart = same.initialSelEnd = 1;
        same.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        ime.text.append("前");
        ime.replaceConnection();
        ime.onStartInput(same, true);
        ime.onCreateInputView();
        ime.onStartInputView(same, true);
        check(Keyboard.expandedWords.contains("你") && Keyboard.expandedWords.contains("拟"),
                "重建首帧直接显示已就绪的展开列表，不等第二次查词");
        check("64".equals(Keyboard.raw) && Keyboard.box.expanded() && Keyboard.expandedWords.contains("你")
                && Keyboard.mode == JiugongService.Mode.PINYIN && "前".contentEquals(ime.text),
                "同一编辑器换连接、光标和标志后重建，恢复拼音和展开列表");
        tap("词/你");
        check("前你".contentEquals(ime.text) && "搜索".equals(Keyboard.enterLabel), "重建后候选可点，按新信息更新回车文案");

        compose(8);
        ime.onCreateInputView();
        check(Keyboard.box.expanded() && Keyboard.expandedWords.contains("你"), "先重建视图也显示服务持有的展开候选");
        startEditor(editor("app.test", TYPE_CLASS_TEXT, 8), true);
        check("64".equals(Keyboard.raw) && Keyboard.box.expanded(), "同编辑器重启不丢组合和展开态");
        tap("候选切换");
        startEditor(editor("app.test", TYPE_CLASS_TEXT, 8), true);
        check("64".equals(Keyboard.raw) && !Keyboard.box.expanded(), "同编辑器重启不强行展开折叠组合");
        check(Arrays.asList(Keyboard.shown).contains("你"), "重启首帧保留折叠栏候选");
        startEditor(same, true);
        check("64".equals(Keyboard.raw), "同包同类型字段编号暂缺时保留组合");
        startEditor(editor("app.test", TYPE_CLASS_TEXT, 9), true);
        check("64".equals(Keyboard.raw) && !Keyboard.box.expanded()
                && Arrays.asList(Keyboard.shown).contains("你"), "同包同类型重启不以字段编号变化丢弃组合或折叠态");

        startEditor(same, false);
        tap("数字");
        startEditor(same, true);
        ime.onCreateInputView();
        check(Keyboard.mode == JiugongService.Mode.NUMBERS, "重启保留手选数字页");
        tap("返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN, "重启保留数字页的中文回程");
        tap("英文", "大写");
        startEditor(same, true);
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.uppercase && !Keyboard.locked,
                "保留英文模式，大小写按新会话重新初始化");
        startEditor(same, false);
        check(Keyboard.mode == JiugongService.Mode.PINYIN && cleared(), "非重启恢复默认中文页，不继承英文模式");
        ime.text.setLength(0);
        tap("6", "4", "分词", "4", "2", "6", "数字");
        EngineWorker.deliver("你");
        startEditor(same, true);
        tap("返回");
        check("你".contentEquals(ime.text) && "426".equals(Keyboard.raw), "数字页重启后返回中文，恢复暂存余码");
        startEditor(same, false);
        tap("6", "4", "空格");
        ime.replaceConnection();
        startEditor(same, true);
        EngineWorker.deliver("你");
        check("你".contentEquals(ime.text) && "64".equals(Keyboard.raw), "查词途中重启保留组合，不向新连接重放旧上屏动作");

        for (EditorInfo other : new EditorInfo[]{editor("app.other", TYPE_CLASS_TEXT, 8),
                editor("app.test", TYPE_CLASS_PHONE, 8),
                editor("app.test", TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, 8),
                editor("app.test", TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 8),
                editor("app.test", TYPE_CLASS_NUMBER, 8), editor("app.test", TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI, 8),
                editor("", TYPE_CLASS_TEXT, 8), editor(null, TYPE_CLASS_TEXT, 8)}) {
            compose(8);
            startEditor(other, true);
            check(cleared(), "重启时标识不兼容清空 " + other.packageName + "/" + other.fieldId + "/" + other.inputType);
        }
        compose(0);
        startEditor(same, false);
        check(cleared(), "同包同类但不是重启时清空");
        for (String finish : new String[]{"结束输入", "结束视图", "结束视图并退出", "隐藏"}) {
            compose(0);
            if (finish.equals("结束输入")) ime.onFinishInput();
            else if (finish.equals("结束视图")) ime.onFinishInputView(false);
            else if (finish.equals("结束视图并退出")) ime.onFinishInputView(true);
            else ime.onWindowHidden();
            startEditor(same, true);
            check(cleared(), finish + "后重启不恢复旧拼音");
        }
        startEditor(same, false);
        tap("剪贴板");
        ime.clipboard.copy("本地", false);
        Keyboard.actions.click(Keyboard.panel, TextPanel.Action.MENU, 0);
        Keyboard.actions.click(Keyboard.panel, TextPanel.Action.EDIT, 0);
        Keyboard.local.text.append("稿");
        Keyboard.local.trailing = 1;
        java.util.function.Consumer<String> stale = Keyboard.finishEdit;
        tap("6", "4");
        EngineWorker.deliver("你");
        tap("候选切换");
        ime.onStartInput(same, true);
        ime.onCreateInputView();
        ime.onStartInputView(same, true);
        stale.accept("旧视图的保存");
        check(Keyboard.local != null && Keyboard.box.expanded() && "64".equals(Keyboard.raw), "内部编辑重建不误清拼音");
        tap("词/你");
        check("本地你稿".contentEquals(Keyboard.local.text) && ime.text.length() == 0,
                "内部编辑重建恢复草稿与光标，不把拼音写进宿主");
        startEditor(same, false);
        check(Keyboard.local == null && cleared(), "真实换框丢弃内部编辑草稿和组合");
    }
}
