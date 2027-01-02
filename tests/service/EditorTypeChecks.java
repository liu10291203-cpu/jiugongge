package app.jiugong.ime;

import android.view.inputmethod.EditorInfo;
import java.util.Arrays;
import static android.text.InputType.*;
import static android.view.inputmethod.EditorInfo.*;
import static app.jiugong.ime.JiugongService.Mode;
import static app.jiugong.ime.JiugongService.Mode.*;
import static app.jiugong.ime.ServiceTest.*;

/** Editor callbacks, the language key exposed by layout(), real Rime and confirmed learning. */
final class EditorTypeChecks {
    private static final String HOST = "test.editor", TERMUX = "com.termux";
    private static final int TEXT = TYPE_CLASS_TEXT, NO = TYPE_TEXT_FLAG_NO_SUGGESTIONS;
    private static final int VISIBLE = TYPE_TEXT_VARIATION_VISIBLE_PASSWORD;
    private static final int NO_FULLSCREEN = 0x02000000; // EditorInfo.IME_FLAG_NO_FULLSCREEN
    private static final String KEY = "米\tmi";
    private static WordFrequency data;
    private static int failures;

    private static EditorInfo editor(String host, int type, int options) {
        EditorInfo e = new EditorInfo();
        e.packageName = host;
        e.inputType = type;
        e.imeOptions = options;
        return e;
    }

    private static void startEditor(EditorInfo e, boolean restart) {
        ime.onStartInput(e, restart);
        ime.onStartInputView(e, restart);
        ime.onWindowShown();
    }

    private static void require(boolean ok, String step) {
        if (!ok) throw new AssertionError(step + " mode=" + Keyboard.mode + " chinese=" + Keyboard.chineseAllowed);
    }

    private static void test(String name, Runnable replay) {
        ime.onFinishInput();
        ime.text.setLength(0);
        data.clear();
        data.add(KEY);
        try {
            replay.run();
            check(true, "输入框 " + name);
        } catch (AssertionError failure) {
            failures++;
            System.out.println("FAIL 输入框 " + name + " " + failure.getMessage());
        }
    }

    private static void row(String name, EditorInfo e, Mode first, boolean chinese, boolean learn) {
        test(name, () -> {
            startEditor(e, false);
            require(Keyboard.mode == first && Keyboard.shown.length == 0, "默认页");
            boolean allowed = chinese && !InputPolicy.address(e.inputType)
                    && (e.imeOptions & IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
            require(Keyboard.tools == allowed, "普通与终端空闲有工具，直输及禁学无工具");
            for (boolean wide : new boolean[]{false, true}) {
                int height = Keyboard.tools ? KeyboardGrid.toolbarDp(wide, CandidateBox.COLLAPSED_HEIGHT_DP) : 0;
                require(height == (allowed ? wide ? 50 : 66 : 0), "横竖屏默认空闲行高");
            }
            if (first == NUMBERS) tap("返回");
            if (first == PINYIN) tap("英文");
            require(Keyboard.mode == LETTERS && Keyboard.chineseAllowed == chinese, "英文页中英键");
            int queries = EngineWorker.queries;
            tap("a");
            require("a".contentEquals(ime.text) && Keyboard.shown.length == 0
                    && EngineWorker.queries == queries, "英文直输");
            tap("中文"); // Also attempt a stale or custom action in direct-only editors.
            if (chinese) {
                require(Keyboard.mode == PINYIN, "切中文");
                tap("6", "4");
                require(EngineWorker.pending != null && "64".equals(Keyboard.raw), "中文查询");
                CorrectionServiceChecks.finishLookup();
                require(!Keyboard.tools && Arrays.asList(Keyboard.shown).contains("米")
                        && (learn ? "米" : "你").equals(Keyboard.shown[0]), "候选及已学顺序");
                tap("候选切换");
                require(Keyboard.expandedWords.contains("米"), "展开候选");
                tap("词/米");
                require("a米".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "选词上屏");
                settle();
                tap("英文");
                require(Keyboard.mode == LETTERS && Keyboard.shown.length == 0, "回英文");
            } else {
                tap("6", "4", "词/米");
                require(Keyboard.mode == LETTERS && "a64".contentEquals(ime.text)
                        && Keyboard.shown.length == 0 && Keyboard.raw.isEmpty()
                        && EngineWorker.queries == queries, "拒绝中文及旧候选");
                settle();
            }
            require(data.size() == 1 && data.count(KEY) == (learn ? 2 : 1), "确认后词频");
        });
    }

    private static void rows() {
        row("普通", editor(HOST, TEXT, 0), PINYIN, true, true);
        row("搜索", editor(HOST, TEXT, IME_ACTION_SEARCH), PINYIN, true, true);
        row("短消息", editor(HOST, TEXT | TYPE_TEXT_VARIATION_SHORT_MESSAGE, IME_ACTION_SEND), PINYIN, true, true);
        row("过滤", editor(HOST, TEXT | TYPE_TEXT_VARIATION_FILTER, 0), PINYIN, true, true);
        row("无建议", editor(HOST, TEXT | NO, 0), PINYIN, true, true);
        row("代码多行", editor(HOST, TEXT | NO | TYPE_TEXT_FLAG_MULTI_LINE, IME_FLAG_NO_ENTER_ACTION), PINYIN, true, true);
        row("无建议禁学", editor(HOST, TEXT | NO, IME_FLAG_NO_PERSONALIZED_LEARNING), PINYIN, true, false);
        row("邮箱", editor(HOST, TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, 0), LETTERS, true, false);
        row("网页邮箱", editor(HOST, TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, 0), LETTERS, true, false);
        row("网址", editor(HOST, TEXT | TYPE_TEXT_VARIATION_URI | NO, IME_ACTION_GO), LETTERS, true, false);
        row("数字", editor(HOST, TYPE_CLASS_NUMBER, 0), NUMBERS, false, false);
        row("电话", editor(HOST, TYPE_CLASS_PHONE, 0), NUMBERS, false, false);
        row("日期时间", editor(HOST, TYPE_CLASS_DATETIME, 0), NUMBERS, false, false);
        row("密码", editor(HOST, TEXT | TYPE_TEXT_VARIATION_PASSWORD, 0), LETTERS, false, false);
        row("网页密码", editor(HOST, TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD, 0), LETTERS, false, false);
        row("数字密码", editor(HOST, TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD, 0), NUMBERS, false, false);
        row("可见密码", editor(HOST, TEXT | VISIBLE, 0), LETTERS, false, false);
        row("可见密码无建议", editor(HOST, TEXT | VISIBLE | NO, NO_FULLSCREEN), LETTERS, false, false);
        row("其他应用空类型", editor(HOST, TYPE_NULL, 0), LETTERS, false, false);
        row("相似包名", editor(TERMUX + ".other", VISIBLE | NO, NO_FULLSCREEN), LETTERS, false, false);
        row("缺包名", editor(null, TEXT | VISIBLE | NO, NO_FULLSCREEN), LETTERS, false, false);
        row("Termux 无类别可见无建议", editor(TERMUX, VISIBLE | NO, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 文本可见无建议", editor(TERMUX, TEXT | VISIBLE | NO, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 无类别仅可见", editor(TERMUX, VISIBLE, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 空类型", editor(TERMUX, TYPE_NULL, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 无类别无建议", editor(TERMUX, NO, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 文本无建议", editor(TERMUX, TEXT | NO, NO_FULLSCREEN), LETTERS, true, false);
        row("Termux 禁学", editor(TERMUX, TEXT | VISIBLE | NO, IME_FLAG_NO_PERSONALIZED_LEARNING), LETTERS, true, false);
        row("Termux 密码", editor(TERMUX, TEXT | TYPE_TEXT_VARIATION_PASSWORD | NO, NO_FULLSCREEN), LETTERS, false, false);
        row("Termux 网页密码", editor(TERMUX, TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD | NO, NO_FULLSCREEN), LETTERS, false, false);
        row("Termux 数字密码", editor(TERMUX, TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD, NO_FULLSCREEN), NUMBERS, false, false);
        row("Termux 标准可见密码", editor(TERMUX, TEXT | VISIBLE, NO_FULLSCREEN), LETTERS, false, false);
        row("Termux 无类别密码", editor(TERMUX, TYPE_TEXT_VARIATION_PASSWORD | NO, NO_FULLSCREEN), LETTERS, false, false);
    }

    private static void boundaries() {
        EditorInfo terminal = editor(TERMUX, TEXT | VISIBLE | NO, NO_FULLSCREEN);
        EditorInfo password = editor(TERMUX, TEXT | TYPE_TEXT_VARIATION_PASSWORD | NO, NO_FULLSCREEN);
        test("终端重启及切密码", () -> {
            startEditor(terminal, false);
            require(Keyboard.tools && ime.clipboard.listener == null && !Keyboard.uppercase, "终端空闲显示工具栏但不监听");
            tap("中文", "6", "4");
            startEditor(terminal, true);
            require(Keyboard.mode == PINYIN && "64".equals(Keyboard.raw), "同框重启保留中文");
            CorrectionServiceChecks.finishLookup();
            startEditor(password, true);
            require(EngineWorker.pending == null && Keyboard.shown.length == 0 && Keyboard.raw.isEmpty(), "清空候选");
            tap("中文", "6", "4", "词/米");
            require(Keyboard.mode == LETTERS && "64".contentEquals(ime.text), "重启转密码直输");
        });
        test("终端切英文后连续输入", () -> {
            startEditor(terminal, false);
            tap("中文");
            require(Keyboard.mode == PINYIN, "先切中文");
            tap("英文", "a", "空格", ".");
            require(Keyboard.mode == LETTERS && !Keyboard.uppercase && "a .".contentEquals(ime.text), "避免命令中途自动切换");
        });
        test("终端无建议不学习", () -> {
            startEditor(editor(TERMUX, TEXT | NO, NO_FULLSCREEN), false);
            tap("中文", "6", "4");
            CorrectionServiceChecks.finishLookup();
            tap("词/米");
            settle();
            require("米".contentEquals(ime.text) && data.count(KEY) == 1 && data.nodeCount() == 0
                    && data.edgeCount() == 0, "终端不写入词频、块或边");
            require(Keyboard.tools && ime.clipboard.listener == null, "终端上屏后恢复工具栏、不监听");
        });
        test("终端转同包可见密码", () -> {
            startEditor(terminal, false);
            tap("中文", "6", "4");
            startEditor(editor(TERMUX, TEXT | VISIBLE, NO_FULLSCREEN), true);
            tap("中文", "6", "4");
            require(Keyboard.mode == LETTERS && "64".contentEquals(ime.text)
                    && EngineWorker.pending == null, "去掉终端标志后恢复直输");
        });
        test("视图单独改报密码", () -> {
            startEditor(editor(TERMUX, TEXT, 0), false);
            tap("6", "4");
            ime.onStartInputView(password, true);
            int queries = EngineWorker.queries;
            tap("中文", "6", "4", "词/米");
            require(Keyboard.mode == LETTERS && !Keyboard.chineseAllowed && Keyboard.shown.length == 0
                    && EngineWorker.queries == queries && "64".contentEquals(ime.text), "新密码视图拒绝旧中文状态");
        });
        test("视图单独改报数字密码", () -> {
            startEditor(editor(HOST, TEXT, 0), false);
            tap("6", "4");
            ime.onStartInputView(editor(HOST, TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD, 0), true);
            tap("6", "4");
            require(Keyboard.mode == NUMBERS && !Keyboard.chineseAllowed && EngineWorker.pending == null
                    && "64".contentEquals(ime.text), "数字密码视图拒绝旧中文状态");
        });
        test("按键流水仅记录普通文本框", () -> {
            java.io.File root;
            try { root = java.nio.file.Files.createTempDirectory("jiugong-trace-editor").toFile(); }
            catch (java.io.IOException failure) { throw new AssertionError(failure); }
            InputTrace trace = new InputTrace(root, System::currentTimeMillis);
            DiagnosticLog diagnostic = new DiagnosticLog(new java.io.File(root, "diagnostic"),
                    new android.content.SharedPreferences(), "0.1.89", "test", "test",
                    System::currentTimeMillis, System::currentTimeMillis);
            LogBridge.set(diagnostic);
            InputTrace.install(trace);
            try {
                startEditor(editor(HOST, TEXT, 0), false);
                require(trace.recording(), "普通文本框允许流水");
                tap("菜单", "标记问题");
                require("已标记问题".equals(Keyboard.feedback), "工具菜单未确认标记问题");
                java.io.File marked = new java.io.File(root, "marked.txt");
                trace.exportMarked(marked, true);
                require(readTrace(marked).contains("problem_mark"), "服务标记问题进入流水并可导出窗口");
                tap("6");
                java.io.File ordinary = new java.io.File(root, "ordinary.txt");
                trace.export(ordinary, true);
                require(readTrace(ordinary).contains("|key|") && readTrace(ordinary).contains("|ordinary_text|6"),
                        "普通文本框记录按键");
                trace.clear();
                startEditor(editor(HOST, TYPE_CLASS_NUMBER, 0), false);
                tap("1");
                java.io.File direct = new java.io.File(root, "direct.txt");
                trace.export(direct, true);
                require(!trace.recording() && !readTrace(direct).contains("|key|"), "直输框零流水");
                trace.clear();
                startEditor(editor(TERMUX, TEXT | VISIBLE | NO, NO_FULLSCREEN), false);
                tap("中文", "6", "4");
                java.io.File terminalFile = new java.io.File(root, "terminal.txt");
                trace.export(terminalFile, true);
                require(!trace.recording() && !readTrace(terminalFile).contains("|key|"), "终端不记录按键内容");
            } catch (java.io.IOException failure) {
                throw new AssertionError(failure);
            } finally {
                InputTrace.install(null);
                trace.close();
                LogBridge.set(null);
                diagnostic.close();
                deleteTrace(root);
            }
        });
    }

    private static String readTrace(java.io.File file) throws java.io.IOException {
        return new String(java.nio.file.Files.readAllBytes(file.toPath()), java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void deleteTrace(java.io.File file) {
        if (file.isDirectory()) {
            java.io.File[] children = file.listFiles();
            if (children != null) for (java.io.File child : children) deleteTrace(child);
        }
        file.delete();
    }

    static void run() {
        failures = 0;
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.onCreate();
        ime.onCreateInputView();
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        try {
            rows();
            boundaries();
        } finally {
            ime.onDestroy();
        }
        if (failures > 0) throw new AssertionError("输入框回放失败 " + failures);
    }
}
