package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static app.jiugong.ime.ServiceTest.ime;
import static app.jiugong.ime.ServiceTest.tap;

public final class LogStoreTest {
    private static int passed;
    private static final long DAY = 86_400_000L;
    private static final long START = Instant.parse("2027-01-02T12:30:00Z").toEpochMilli();
    private static final AtomicLong now = new AtomicLong(START), elapsed = new AtomicLong();
    private static File root;
    private static void check(boolean value, String name) {
        if (!value) throw new AssertionError(name);
        passed++;
        System.out.println("PASS 日志：" + name);
    }
    private static String read(File file) throws IOException { return Files.readString(file.toPath()); }
    private static File[] logs(File dir) {
        File[] files = dir.listFiles((d, n) -> n.matches("log-.*\\.txt"));
        return files == null ? new File[0] : files;
    }
    private static File folder() throws IOException { return Files.createTempDirectory(root.toPath(), "logs").toFile(); }
    private static DiagnosticLog create(File dir, SharedPreferences settings) {
        return new DiagnosticLog(dir, settings, "0.1.73", "测试机", "15", now::get, elapsed::get);
    }
    private static String export(DiagnosticLog log, LogStore.Export expected) throws Exception {
        File output = new File(root, "export.txt");
        if (log.export(output) != expected) throw new AssertionError("expected " + expected);
        return read(output);
    }

    private static void storage() throws Exception {
        File dir = folder();
        LogStore store = new LogStore(dir, () -> "# header\n", now::get);
        store.event("key_latency", 2);
        store.detailed(Long.MAX_VALUE, "key", null, "a|b\ntext\r\t\\");
        check(store.flush(2000), "异步批量落盘");
        File[] files = logs(dir);
        check(files.length == 1, "按天生成日志");
        String content = read(files[0]);
        check(content.contains("key_latency|2") && content.contains("D|") && content.contains("a\\|b\\ntext\\r\\t\\\\")
                && content.lines().count() == 3, "纯文本逐行与分隔符、控制符转义");
        check(content.matches("(?s).*T[0-9:.]+(Z|[-+]\\d\\d:\\d\\d)\\|key_latency.*"), "时间戳含时区");
        now.addAndGet(DAY);
        store.event("problem_mark");
        File output = new File(root, "merged.txt");
        check(store.export(output) == LogStore.Export.DETAILED && logs(dir).length == 2,
                "跨日轮转且导出自动排空缓冲");
        String merged = read(output);
        check(merged.startsWith("# jiugong_log_export\n# contains_detailed_content=true")
                && merged.indexOf("key_latency|2") >= 0 && merged.indexOf("problem_mark") > merged.indexOf("key_latency"),
                "合并多日时按文件日期顺序保留标记并识别旧详情");
        now.addAndGet(6 * DAY);
        files[0].setLastModified(now.get());
        check(store.export(output) == LogStore.Export.BASIC && !files[0].exists()
                && !read(output).contains("key_latency") && read(output).contains("problem_mark"),
                "恰满七天按事件时间过期，与文件修改时间无关");
        store.close();
        now.addAndGet(DAY);
        store = new LogStore(dir, null, now::get);
        check(store.flush(2000) && logs(dir).length == 0, "启动清理过期日志");
        String large = "汉".repeat(60_000);
        for (int i = 0; i < 32; i++) store.detailed(Long.MAX_VALUE, "large", new long[]{i}, large);
        store.detailed(Long.MAX_VALUE, "oversize", null, large.repeat(3));
        check(store.flush(5000), "多字节大批量写入");
        files = logs(dir);
        check(files.length > 1 && Arrays.stream(files).allMatch(f -> f.length() <= LogStore.MAX_FILE_BYTES),
                "按 UTF-8 真实字节含头和换行切分，单超大行不能突破上限");
        check(Arrays.stream(files).mapToLong(File::length).sum() <= LogStore.MAX_TOTAL_BYTES
                && store.export(output) == LogStore.Export.DETAILED && !read(output).contains("|large|0|")
                && read(output).contains("|large|31|"), "总量 5 MiB 超限先删最旧");
        store.event("pending");
        check(store.clear() && store.flush(2000) && logs(dir).length == 0, "清空包括未落盘缓冲");
        store.close();
        now.set(START);
    }

    private static void bounded() throws Exception {
        File dir = folder();
        CountDownLatch writing = new CountDownLatch(1), release = new CountDownLatch(1);
        LogStore store = new LogStore(dir, () -> {
            writing.countDown();
            try { release.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            return "# header\n";
        }, now::get);
        store.event("first");
        check(writing.await(2, TimeUnit.SECONDS), "模拟磁盘阻塞");
        for (int i = 0; i < LogStore.MAX_PENDING + 5; i++) store.event("queued", i);
        store.detailed(now.get() + 1, "key", null, "过期等待");
        now.incrementAndGet();
        check(!store.flush(10), "在磁盘阻塞期间可入队，带超时等待");
        release.countDown();
        check(store.flush(5000), "解除阻塞后批处理完成");
        String text = read(logs(dir)[0]);
        check(!text.contains("|queued|0\n") && text.contains("|queued|2052\n")
                && text.lines().filter(s -> s.contains("|queued|")).count() == LogStore.MAX_PENDING - 1,
                "有界队列丢最旧保留最新");
        check(!text.contains("过期等待"), "实际落盘再次检查详细期限");
        store.close();
        CountDownLatch blocked = new CountDownLatch(1), resume = new CountDownLatch(1);
        File busyDir = folder();
        LogStore busy = new LogStore(busyDir, () -> {
            blocked.countDown();
            try { resume.await(5, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
            return "# header\n";
        }, now::get);
        busy.event("before_clear");
        if (!blocked.await(2, TimeUnit.SECONDS)) throw new AssertionError("writer did not start");
        long start = System.nanoTime();
        busy.crash("BlockedWrite", null, now.get());
        long wait = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        check(wait >= 400 && wait < 1500, "磁盘卡住时崩溃等待约 500 毫秒即返回");
        busy.detailed(Long.MAX_VALUE, "key", null, "清空前的内容");
        FutureTask<Boolean> clear = new FutureTask<>(busy::clear);
        new Thread(clear).start();
        try {
            clear.get(50, TimeUnit.MILLISECONDS);
            throw new AssertionError("clear raced ahead of active batch");
        } catch (TimeoutException expected) { resume.countDown(); }
        check(clear.get(2, TimeUnit.SECONDS) && busy.flush(2000) && logs(busyDir).length == 0,
                "清空等在写批次完成，旧事件不会回流");
        busy.event("after_clear");
        check(busy.flush(2000) && read(logs(busyDir)[0]).contains("after_clear")
                && !read(logs(busyDir)[0]).contains("清空前"), "清空后同一服务可以继续写新事件");
        busy.close();
        File broken = new File(root, "not-directory");
        Files.writeString(broken.toPath(), "keep");
        LogStore failed = new LogStore(broken, null, now::get);
        failed.event("key_latency", 1);
        check(failed.flush(2000) && read(broken).equals("keep") && !failed.clear()
                && failed.export(new File(root, "invalid-export.txt")) == LogStore.Export.FAILED,
                "写入失败静默降级，目录不可读时清空和导出不报成功");
        failed.close();
        now.set(START);
    }

    private static void privacy() throws Exception {
        check(LogPolicy.canRecordContent(1, 0, "app.example")
                && LogPolicy.canRecordContent(0x28001, 0, "app.example"), "普通文本及自动纠错多行文本白名单");
        boolean blocked = true;
        for (int type = 0; type <= 0xfff; type++)
            if (type != 1) blocked &= !LogPolicy.canRecordContent(type, 0, "app.example");
        check(blocked, "穷举其余 4095 种类与变体，含密码、空类型、数字、电话、网址、网页");
        for (String name : new String[]{null, "", "android.webkit.WebView", "org.chromium.test", "com.android.chrome"})
            check(!LogPolicy.canRecordContent(1, 0, name), "包名不明或网页宿主拒绝 " + name);
        check(!LogPolicy.canRecordContent(1, 0x1000000, "app.example")
                && !LogPolicy.canRecordContent(0x80000001, 0, "app.example"), "禁止个性化学习与未知标记拒绝");
        SharedPreferences settings = new SharedPreferences();
        settings.edit().putString("clipboard", "私有剪贴板").putString("account", "私有账号")
                .putString("chinese_symbols", "私有符号").putInt("key_vibration", 55).apply();
        File dir = folder();
        DiagnosticLog log = create(dir, settings);
        log.updateEditor(true);
        log.keyLatency(10);
        log.page(2);
        log.longPress();
        log.backspace(false);
        log.deleteSwipe(false);
        log.deleteSwipe(true);
        log.candidateCalculation(7);
        log.detailedKey("secret-key-sequence");
        log.candidates("secret-input", new String[]{"secret-candidate"});
        log.selected(3);
        log.selectedDeleted(true);
        String base = export(log, LogStore.Export.BASIC);
        check(!base.contains("私有") && !base.contains("secret-") && !base.contains("D|") && base.contains("contains_detailed_content=false")
                && base.contains("detailed_enabled=false"), "默认档无按键、候选、选中或自定义设置内容");
        check(base.contains("version=0.1.73") && base.contains("model=测试机") && base.contains("android=15")
                && base.contains("key_vibration=55"), "导出文件头含版本、机型、系统、白名单设置");
        check(base.contains("|page|2") && base.contains("|long_press\n") && base.contains("|backspace|0")
                && base.contains("|delete_swipe|0") && base.contains("|delete_swipe|1") && base.contains("|candidate_calculation|7"),
                "基础事件无长按值、哈希和候选数量");
        log.setDetailed(true);
        check(log.detailedUntil() == START + DAY, "手动开启后精确 24 小时");
        log.close();
        log = create(dir, settings.snapshot());
        check(log.detailedEnabled(), "重启保留未过期详细开关");
        log.updateEditor(true);
        String[] detailedWords = new String[21];
        detailedWords[0] = "生日";
        detailedWords[1] = "升日";
        for (int i = 2; i < detailedWords.length; i++) detailedWords[i] = "词" + i;
        log.candidates("shengri", detailedWords);
        log.detailedKey("shengri");
        log.selected(23);
        log.selectedDeleted(true);
        log.selected(1);
        log.selectedDeleted(false);
        File file = new File(root, "not-directory");
        check(log.export(new File(file, "bad")) == LogStore.Export.FAILED && log.detailedEnabled(),
                "导出失败不误关");
        String text = export(log, LogStore.Export.DETAILED);
        check(!log.detailedEnabled() && text.contains("detailed_enabled=true") && text.contains("|key|1|shengri"),
                "生成成功立即关，文件记录生成时状态");
        check(text.contains("|candidates|21|shengri|生日|升日") && text.contains("|词19")
                && !text.contains("|词20") && text.contains("|selected|23\n") && text.contains("|selected|1\n"),
                "详细诊断记录候选数量和前 20 项文字及选中名次");
        check(text.contains("|selected_deleted|1") && text.contains("|selected_deleted|0"), "选后删除与保留均可追踪");
        log.detailedKey("closed-key");
        check(export(log, LogStore.Export.DETAILED).lines().filter(line -> line.contains("|key|")).count() == 1, "关闭后导出仍标出历史详情，无新文字");
        log.clear();
        check(!export(log, LogStore.Export.BASIC).contains("|candidates|"), "清空后导出无历史详情");
        log.close();
        log = create(dir, settings);
        log.updateEditor(true);
        now.set(START + DAY);
        log.detailedKey("expired-key");
        check(!log.detailedEnabled() && !settings.getBoolean(DiagnosticLog.DETAILED, false)
                && !export(log, LogStore.Export.BASIC).contains("|key|"), "到期临界写入拒绝且持久开关复位");
        log.setDetailed(true);
        elapsed.addAndGet(DAY);
        check(!log.recording(), "墙钟未走满时按单调时间封顶");
        log.setDetailed(true);
        log.detailedKey("before-reset-key");
        InputSettings.resetAll(settings, true);
        log.detailedKey("after-reset-key");
        text = export(log, LogStore.Export.DETAILED);
        check(!log.detailedEnabled() && text.lines().filter(line -> line.contains("|key|")).count() == 1,
                "恢复默认只关开关且保留旧日志");
        settings.edit().putLong(DiagnosticLog.DETAILED_UNTIL, now.get() + DAY).apply();
        check(!log.detailedEnabled(), "孤立截止时间不能打开详细诊断");
        settings.edit().putBoolean(DiagnosticLog.DETAILED, true).putLong(DiagnosticLog.DETAILED_UNTIL, now.get() + DAY + 1).apply();
        check(!log.detailedEnabled(), "超过 24 小时的异常期限拒绝");
        log.close();
        now.set(START);
        elapsed.set(0);
    }

    private static void crash() throws Exception {
        File dir = folder();
        DiagnosticLog log = create(dir, new SharedPreferences());
        Thread.UncaughtExceptionHandler saved = Thread.getDefaultUncaughtExceptionHandler();
        RuntimeException error = new IllegalArgumentException("绝密异常文本", new Exception("绝密原因"));
        error.setStackTrace(new StackTraceElement[]{new StackTraceElement("Sample", "invoke", "绝密文件", 42)});
        AtomicInteger calls = new AtomicInteger();
        try {
            Thread.setDefaultUncaughtExceptionHandler((thread, cause) -> { if (cause == error) calls.incrementAndGet(); });
            DiagnosticLog.install(log);
            DiagnosticLog.install(log);
            log.keyLatency(97);
            Thread.UncaughtExceptionHandler handler = Thread.getDefaultUncaughtExceptionHandler();
            handler.uncaughtException(Thread.currentThread(), error);
            handler.uncaughtException(Thread.currentThread(), error);
        } finally { Thread.setDefaultUncaughtExceptionHandler(saved); }
        String text = read(logs(dir)[0]);
        check(calls.get() == 2 && text.split("\\|crash\\|", -1).length == 2, "崩溃不重复落盘且每次交还原处理器");
        check(!text.contains("绝密") && text.contains("|crash|class=java.lang.IllegalArgumentException|frame=Sample.invoke:42")
                && text.contains("version=0.1.73") && text.contains("settings="), "崩溃只写类型、栈帧与元数据，无异常消息、原因或文件名");
        check(text.indexOf("|key_latency|97") >= 0 && text.indexOf("|key_latency|97") < text.indexOf("|crash|"),
                "崩溃前缓冲按序落盘");
        log.close();
    }

    private static EditorInfo editor(int type) {
        EditorInfo info = new EditorInfo();
        info.inputType = type;
        info.packageName = "test.editor";
        return info;
    }

    private static void start(EditorInfo input, EditorInfo view) {
        ime.onStartInput(input, false);
        ime.onStartInputView(view, false);
        ime.onWindowShown();
    }

    private static void service() throws Exception {
        DiagnosticLog log = create(folder(), new SharedPreferences());
        LogBridge.set(log);
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        EditorInfo plain = editor(1);
        start(plain, plain);
        tap("6", "4");
        EngineWorker.deliver("你", "尼");
        tap("词/你", "退格", "重输");
        String base = export(log, LogStore.Export.BASIC);
        check(!base.contains("你") && !base.contains("尼") && !base.contains("|key|")
                && base.contains("|key_latency|") && base.contains("|backspace|"), "真实服务按键与候选链路默认只记操作和耗时");
        start(plain, plain);
        log.clear();
        log.setDetailed(true);
        tap("6", "4");
        EngineWorker.deliver("你", "尼");
        tap("词/你", "退格", "退格");
        String text = export(log, LogStore.Export.DETAILED);
        check(text.contains("|key|1|6") && text.contains("|key|1|4")
                && text.contains("|candidates|20|64|你|") && text.contains("|尼|") && text.contains("|selected|1\n")
                && text.contains("|selected_deleted|1"), "真实服务详细诊断记录按键串、候选和选中回删链路");
        start(plain, plain);
        log.clear();
        log.setDetailed(true);
        tap("6", "4");
        EngineWorker.deliver("你", "尼");
        tap("忘记/尼", "词/你", "退格", "2");
        text = export(log, LogStore.Export.DETAILED);
        check(text.contains("|selected_deleted|0") && !text.contains("|selected_deleted|1")
                && !text.contains("|key|词/你"), "仅收起联想后继续输入不算删除，选词文字不重复计为按键");
        check(!text.contains("忘记/尼"), "详细日志不把忘记学习的候选命令记作按键");
        EditorInfo noLearn = editor(1);
        noLearn.imeOptions = 0x1000000;
        EditorInfo web = editor(0xa1);
        EditorInfo password = editor(0x81);
        EditorInfo custom = editor(1);
        custom.privateImeOptions = "webview";
        for (EditorInfo[] fields : new EditorInfo[][]{{password, password}, {plain, password}, {password, plain},
                {plain, noLearn}, {web, web}, {custom, custom}, {editor(0), editor(0)}}) {
            start(fields[0], fields[1]);
            log.clear();
            log.setDetailed(true);
            tap("数字", "2", "退格", "长按/1");
            log.candidateCalculation(4);
            log.candidates("restricted-secret-key", new String[]{"restricted-secret-candidate"});
            log.detailedKey("restricted-secret-key");
            log.selected(1);
            log.deleteSwipe(true);
            log.markProblem();
            String restricted = export(log, LogStore.Export.BASIC);
            check(restricted.contains("key_latency") && restricted.contains("candidate_calculation")
                    && !restricted.contains("restricted-secret")
                    && restricted.lines().allMatch(line -> line.startsWith("#") || line.contains("|key_latency|")
                    || line.contains("|candidate_calculation|")), "两次编辑器信息取交集，受限只记耗时 "
                    + fields[0].inputType + "/" + fields[1].inputType + "/" + fields[1].imeOptions
                    + "/" + fields[1].privateImeOptions);
        }
        start(plain, plain);
        log.clear();
        InputSettings.Tools tools = new InputSettings.Tools(ime.getSharedPreferences("settings", 0));
        tools.addFirst("标记问题");
        tools.moveShortcut("标记问题", "选择");
        check(new InputSettings.Tools(ime.getSharedPreferences("settings", 0)).visible().equals(tools.visible())
                && tools.visible().contains("标记问题"), "标记工具可加入、调序并重载");
        Keyboard.feedback = null;
        tap("快捷/标记问题");
        check("已标记问题".equals(Keyboard.feedback) && Keyboard.activeTool == null, "顶栏首次标记有键盘内反馈且不打开空白工具");
        elapsed.addAndGet(999);
        Keyboard.feedback = null;
        tap("快捷/标记问题");
        check(Keyboard.feedback == null, "标记一秒内限流");
        elapsed.incrementAndGet();
        tap("快捷/菜单", "标记问题");
        check("已标记问题".equals(Keyboard.feedback), "菜单满一秒可再次标记");
        tools.remove("标记问题");
        elapsed.addAndGet(1000);
        tap("快捷/标记问题");
        check(export(log, LogStore.Export.BASIC).split("\\|problem_mark", -1).length == 3,
                "移除后迟到点击不标记，两次有效标记可导出");
        tools.addFirst("标记问题");
        start(plain, plain);
        log.clear();
        log.setDetailed(true);
        ime.onFinishInputView(false);
        ime.onWindowHidden();
        check(!log.recording(), "收起视图期间禁止详细内容");
        ime.onStartInputView(editor(1), false);
        ime.onWindowShown();
        Keyboard.feedback = null;
        tap("快捷/标记问题", "6");
        String reopened = export(log, LogStore.Export.DETAILED);
        check("已标记问题".equals(Keyboard.feedback) && reopened.contains("|problem_mark")
                && reopened.contains("|key|1|6"), "普通框只重开视图仍可标记并记录详细按键");
        EditorInfo terminal = editor(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        terminal.packageName = "com.termux";
        start(terminal, terminal);
        log.clear();
        log.setDetailed(true);
        tap("中文", "6", "4");
        EngineWorker.deliver("你", "尼");
        tap("词/你");
        String restricted = export(log, LogStore.Export.BASIC);
        check(!log.recording() && !restricted.contains("|key|") && !restricted.contains("|candidates|")
                && !restricted.contains("你") && !restricted.contains("尼"), "终端可打中文但详细诊断不记按键和候选内容");
        EditorInfo otherHost = editor(1), otherField = editor(1);
        otherHost.packageName = "different.host";
        otherField.fieldId = plain.fieldId + 1;
        for (EditorInfo view : new EditorInfo[]{password, noLearn, otherHost, otherField}) {
            start(plain, plain);
            log.clear();
            log.setDetailed(true);
            ime.onFinishInputView(false);
            ime.onWindowHidden();
            ime.onStartInputView(view, false);
            ime.onWindowShown();
            tap("6");
            check(!log.recording() && !export(log, LogStore.Export.BASIC).contains("|key|"),
                    "重开视图重新核对类型、选项、包名、字段 " + view.inputType + "/" + view.imeOptions
                    + "/" + view.packageName + "/" + view.fieldId);
        }
        start(plain, plain);
        log.clear();
        log.setDetailed(true);
        ime.onFinishInputView(true);
        tap("2");
        check(!log.recording() && !export(log, LogStore.Export.BASIC).contains("|key|"), "结束编辑后迟到按键不记内容");
        ime.onDestroy();
        LogBridge.set(null);
        log.close();
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("jiugong-log-test").toFile();
        if (args.length > 0 && "--bench".equals(args[0])) { benchmark(); return; }
        storage();
        bounded();
        privacy();
        crash();
        service();
        System.out.println("LogStoreTest passed=" + passed);
    }

    private static void benchmark() throws Exception {
        final int rounds = 9, warmup = 3, loops = 100;
        long[][] samples = new long[3][(rounds - warmup) * loops * 4];
        String[] labels = {"off", "basic", "detailed"};
        String[] keys = {"6", "4", "退格", "退格"};
        for (int round = 0; round < rounds; round++) for (int slot = 0; slot < 3; slot++) {
            int mode = (slot + round) % 3;
            DiagnosticLog log = mode == 0 ? null : new DiagnosticLog(folder(), new SharedPreferences(),
                    "0.1.73", "host", "15", System::currentTimeMillis, () -> System.nanoTime() / 1_000_000L);
            if (mode == 2) log.setDetailed(true);
            LogBridge.set(log);
            ime = new JiugongService();
            ime.onCreate();
            ime.onCreateInputView();
            EditorInfo plain = editor(1);
            start(plain, plain);
            for (int i = 0; i < loops; i++) {
                for (int n = 0; n < keys.length; n++) {
                    long before = System.nanoTime();
                    Keyboard.dispatch.key(keys[n]);
                    long duration = System.nanoTime() - before;
                    if (round >= warmup) samples[mode][((round - warmup) * loops + i) * 4 + n] = duration;
                    if (n == 1) EngineWorker.deliver("你", "尼");
                }
            }
            ime.onDestroy();
            if (log != null) {
                String snapshot = export(log, mode == 2 ? LogStore.Export.DETAILED : LogStore.Export.BASIC);
                if (snapshot.lines().filter(s -> s.contains("|key_latency|")).count() != loops * 4)
                    throw new AssertionError("benchmark lost events");
                log.close();
            }
        }
        long base = 0;
        for (int mode = 0; mode < 3; mode++) {
            long[] data = samples[mode];
            Arrays.sort(data);
            long p95 = data[(int) Math.ceil(data.length * .95) - 1];
            if (mode == 0) base = p95;
            System.out.printf(Locale.US, "%s N=%d P95=%.6f ms delta=%+.6f ms (%+.2f%%)%n",
                    labels[mode], data.length, p95 / 1e6, (p95 - base) / 1e6, (p95 - base) * 100.0 / base);
            if (mode != 0) check(p95 - base < 2_000_000 || p95 < base * 1.05, labels[mode] + " P95 增量小于 2ms 或 5%");
        }
    }
}
