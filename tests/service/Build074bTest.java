package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.TextPanel.Action.*;

final class Build074bTest {
    private static int passed;

    private static void verify(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS " + name);
        passed++;
    }

    private static void matches(String name, String source, String... expected) {
        List<String> actual = new ArrayList<>();
        for (ClipExtractor.Result hit : ClipExtractor.extract(source)) actual.add(hit.kind + "/" + hit.value);
        boolean ok = actual.equals(Arrays.asList(expected));
        verify(ok, ok ? name : name + " 得到 " + actual);
    }

    private static void extraction() {
        matches("混合短信按原文顺序去重，链接内数字不拆分",
                "取件码：A-12-3456，验证码 001203。查 https://t.cn/a?m=13800138000&n=2。"
                + "快递单号 SF123456789012，电话 139-1234-5678，验证码 001203",
                "取件码/A-12-3456", "验证码/001203", "链接/https://t.cn/a?m=13800138000&n=2",
                "快递单号/SF123456789012", "手机号/13912345678");
        matches("前置码、英文口令、分隔手机号和无标签运单", "123456是您的验证码，凭5-22-78取件，"
                + "OTP: 0A39，+86 138 0013 8000，YT1234567890123",
                "验证码/123456", "取件码/5-22-78", "验证码/0A39", "手机号/+8613800138000", "快递单号/YT1234567890123");
        matches("纯数字运单优先于手机，数字串不截取中间手机号", "运单号为13800138000，91390013800088，12912345678",
                "快递单号/13800138000");
        matches("单独短码保留前导零", "  005813 ", "验证码/005813");
        matches("凭码到驿站取件与中文链接", "请凭4-21-8019到小区驿站取件，详情 https://例子.中国/查询?id=13。",
                "取件码/4-21-8019", "链接/https://例子.中国/查询?id=13");
        matches("链接保留大小写和参数并去掉句尾标点", "www.sample.org/a, (https://EX.org/a?x=1#Part).",
                "链接/www.sample.org/a", "链接/https://EX.org/a?x=1#Part");
        matches("无可提取结果", "明天下午三点开会，订单总额 123.45 元。");
        matches("一万字长数字不误拆", "1".repeat(10000));
        for (String text : new String[]{"验证码为 952102", "060391 是您的动态密码", "Your verification code is 081279",
                " 032145 ", "123456" + "甲".repeat(300) + "校验码"})
            verify(ClipExtractor.sensitive(text), "遮挡敏感预览样本 " + passed);
        verify(!ClipExtractor.sensitive("取件码 A-12-3456，电话 13800138000"), "普通取件通知保留原预览");
    }

    private static void panel() {
        fresh();
        resetClipboardPanel();
        String original = "验证码 015927，取件码 3-7-882，手机 13800138000";
        ime.clipboard.copy(original, true);
        ime.clipboard.copy("午餐", false);
        verify(Keyboard.panel.results == null && !Keyboard.panel.label(1).contains("015927")
                && Keyboard.panel.text(1).equals(original), "剪贴板遮挡预览但不改历史原文");
        act(MENU, 0);
        act(EXTRACT, 0);
        verify(Keyboard.panel.results.isEmpty() && Arrays.equals(Keyboard.panel.actions(), new TextPanel.Action[]{CLOSE}),
                "空结果仅可关闭");
        act(CLOSE, 0);
        act(MENU, 1);
        verify(Keyboard.panel.results == null && Arrays.asList(Keyboard.panel.actions()).contains(EXTRACT),
                "仅长按不暴露结果");
        act(EXTRACT, 1);
        TextPanel opened = Keyboard.panel;
        verify(opened.results.size() == 3 && opened.results.get(0).value.equals("015927")
                && !opened.label(1).contains("015927") && ime.text.length() == 0, "主动提取才列出各项，预览仍遮挡且不自动提交");
        int attempts = ime.commitAttempts;
        Keyboard.actions.click(opened, INSERT, 0, 0);
        Keyboard.actions.click(opened, INSERT, 1, -1);
        Keyboard.actions.click(opened, INSERT, 1, 3);
        verify(ime.commitAttempts == attempts, "错行和越界选择都不提交");
        ime.rejectCommit = true;
        Keyboard.actions.click(opened, INSERT, 1, 0);
        ime.rejectCommit = false;
        verify(ime.text.length() == 0 && Keyboard.panel.text(0).equals("午餐"), "宿主拒绝提取内容不改变点用顺序");
        act(CLOSE, 1);
        act(MENU, 1);
        act(EXTRACT, 1);
        Keyboard.actions.click(Keyboard.panel, INSERT, 1, 1);
        verify("3-7-882".contentEquals(ime.text) && Keyboard.panel.text(0).equals(original)
                && Keyboard.panel.size() == 2 && Keyboard.panel.results == null && !Keyboard.panel.hasMenu(),
                "单击只输入所选结果，原条目置前，不新增历史");
        Keyboard.actions.click(opened, INSERT, 1, 0);
        act(MENU, 0);
        act(EXTRACT, 0);
        TextPanel stale = Keyboard.panel;
        ime.clipboard.copy("新复制", false);
        Keyboard.actions.click(stale, INSERT, 0, 0);
        verify("3-7-882".contentEquals(ime.text) && Keyboard.panel.results == null, "关闭或复制新内容后旧提取菜单失效");
        act(MENU, 1);
        act(EXTRACT, 1);
        Keyboard.actions.click(Keyboard.panel, INSERT, 1, 0);
        verify("3-7-882015927".contentEquals(ime.text) && !Keyboard.panel.label(0).contains("015927"),
                "点选验证码保留前导零并立即收起结果");
        act(SELECT, 0);
        verify(ime.text.toString().endsWith(original), "普通短按仍可提交完整原文");
        tap("剪贴板", "常用语");
        verify(!Arrays.asList(Keyboard.panel.actions()).contains(EXTRACT), "常用语不增加提取入口");
    }

    private static void pick() {
        tap("6","4");
        EngineWorker.deliver("你");
        tap("词/你");
    }

    private static void symbols() {
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        verify(InputSettings.QUICK_SYMBOLS.read(settings) && InputSettings.find("quick_symbols") == InputSettings.QUICK_SYMBOLS,
                "联想默认开启且登记为输入设置");
        fresh();
        verify(Keyboard.quickSymbols.isEmpty(), "打开键盘时不预先显示");
        birthday();
        List<String> all = Keyboard.quickSymbols;
        verify(all.size() == 15 && all.subList(0, 7).equals(Arrays.asList("，","。","？","！","、","：","；"))
                && Arrays.equals(Keyboard.suggestions, new String[]{"快乐","礼物"}), "七种标点和八个 emoji 与原接词共存");
        tap("联想/快乐");
        verify(Keyboard.suggestions.length == 0 && Keyboard.quickSymbols.equals(all), "接词上屏后无下个词也显示轻联想");
        tap("联想/🎉","联想/🎉");
        verify("生日快乐🎉".contentEquals(ime.text) && Keyboard.quickSymbols.isEmpty() && Keyboard.tools,
                "点选 emoji 完整提交一次并恢复工具栏，旧操作不重复提交");
        for (String value : all) {
            fresh();
            pick();
            tap("联想/" + value);
            verify(("你" + value).contentEquals(ime.text) && Keyboard.quickSymbols.isEmpty(),
                    "联想可单击上屏 " + value);
        }
        fresh();
        birthday();
        InputSettings.QUICK_SYMBOLS.save(settings, false);
        tap("联想/！");
        verify(Keyboard.quickSymbols.isEmpty() && Keyboard.suggestions.length == 2 && "生日".contentEquals(ime.text),
                "关闭立即移除符号并保留词语联想");
        fresh();
        pick();
        verify(Keyboard.quickSymbols.isEmpty(), "关闭后再选词也不显示轻联想");
        InputSettings.resetAll(settings, true);
        fresh();
        birthday();
        verify(Keyboard.quickSymbols.equals(all), "恢复默认后再选词可见");
        tap("5","联想/。","收起联想");
        verify("5".equals(Keyboard.raw) && Keyboard.quickSymbols.isEmpty() && "生日".contentEquals(ime.text),
                "开始输入立即让位，旧联想和收起按钮不干扰拼音");
        fresh();
        birthday();
        tap("收起联想");
        verify(Keyboard.quickSymbols.isEmpty() && Keyboard.suggestions.length == 0 && Keyboard.tools,
                "收起联想后恢复顶栏");
        fresh();
        birthday();
        ime.trailing = 1;
        tap("联想/。");
        verify(Keyboard.quickSymbols.isEmpty() && "生日".contentEquals(ime.text), "光标变化先于通知也拒绝旧符号");
        fresh();
        ime.rejectCommit = true;
        pick();
        ime.rejectCommit = false;
        verify(ime.text.length() == 0 && Keyboard.quickSymbols.isEmpty(), "选词被拒绝不显示轻联想");
        fresh();
        tap("6","4","分词","4","2","6");
        EngineWorker.deliver("你");
        tap("词/你");
        verify(Keyboard.quickSymbols.isEmpty() && "426".equals(Keyboard.raw), "选完非末段保留余码且不显示轻联想");
        EngineWorker.deliver("郝");
        tap("空格");
        verify("你郝".contentEquals(ime.text) && all.equals(Keyboard.quickSymbols), "空格选完末段整句上屏可见轻联想");
        tap("退格");
        verify(ime.text.length() == 0 && "64'426".equals(Keyboard.raw) && Keyboard.quickSymbols.isEmpty(),
                "只有轻联想时退格仍恢复整句拼音");
        fresh();
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        InputSettings.LEARNING.save(settings, true);
        data.clear();
        tap("6","4","分词","4","2","6","分词","6","4");
        EngineWorker.deliver("你");
        tap("词/你");
        EngineWorker.deliver("郝");
        tap("词/郝");
        EngineWorker.deliver("你");
        tap("词/你", "联想/！");
        settle();
        verify("你郝你！".contentEquals(ime.text) && data.size() == 2 && data.count("你郝你\t6442664") == 1
                && data.count("你郝你\tni hao ni") == 1,
                "联想标点保留整句和自动造词各一次，不额外学习符号");
        for (int type : new int[]{TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS}) {
            fresh();
            birthday();
            start(type);
            tap("联想/，","联想/😂");
            verify(Keyboard.quickSymbols.isEmpty() && "生日".contentEquals(ime.text), "直输或地址框隔离旧联想 " + type);
        }
    }

    public static void main(String[] args) {
        extraction();
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.getAssets().withoutEnglishDictionary = true;
        ime.onCreate();
        ime.onCreateInputView();
        panel();
        symbols();
        ime.onDestroy();
        System.out.println("Build074bTest passed=" + passed);
    }
}
