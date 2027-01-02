package app.jiugong.ime;

import java.io.File;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;

final class InputTraceTest {
    private static int passed;
    private static int failed;

    private static void check(boolean condition, String name) {
        if (condition) {
            passed++;
            System.out.println("PASS " + name);
        }
        else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }

    private static File folder(String name) throws Exception {
        return Files.createTempDirectory("jiugong-trace-" + name).toFile();
    }

    private static String read(File file) throws Exception {
        return Files.readString(file.toPath());
    }

    private static void delete(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) delete(child);
        }
        file.delete();
    }

    private static String repeated(String value, int count) {
        StringBuilder result = new StringBuilder(value.length() * count);
        for (int index = 0; index < count; index++) result.append(value);
        return result.toString();
    }

    private static void switchesAndConsent() throws Exception {
        File root = folder("switch");
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        InputTrace trace = new InputTrace(root, now::get);
        try {
            check(trace.enabled(), "默认开启按键流水");
            trace.updateEditor(true);
            trace.key("trace-key-before-off", new String[]{"trace-candidate-before-off"}, 7);
            trace.selected("trace-selected", 2);
            trace.selectedDeleted(true);
            File unconfirmed = new File(root, "unconfirmed.txt");
            check(trace.export(unconfirmed, false) == LogStore.Export.FAILED && !unconfirmed.exists(),
                    "未确认时不生成含输入内容的导出");
            trace.setEnabled(false);
            trace.key("trace-key-while-off", new String[]{"trace-candidate-while-off"}, 9);
            File all = new File(root, "all.txt");
            check(trace.export(all, true) == LogStore.Export.DETAILED, "流水导出标记为含详细内容");
            String content = read(all);
            check(content.contains("trace-key-before-off") && content.contains("trace-selected")
                    && content.contains("trace-candidate-before-off") && content.contains("trace-key-while-off") == false,
                    "关闭后立即停记但保留已有流水");
            trace.close();
            trace = new InputTrace(root, now::get);
            check(!trace.enabled(), "关闭状态跨进程启动保留");
            trace.updateEditor(true);
            trace.setEnabled(true);
            trace.key("trace-key-after-on", new String[0], 3);
            File afterOn = new File(root, "after-on.txt");
            trace.export(afterOn, true);
            check(read(afterOn).contains("trace-key-after-on"), "重新开启后继续记流水");
            check(trace.clear(), "单独清空流水成功");
            File cleared = new File(root, "cleared.txt");
            trace.export(cleared, true);
            check(!read(cleared).contains("trace-key-before-off")
                    && !read(cleared).contains("trace-key-after-on"), "清空后不再导出历史流水");
        } finally {
            trace.close();
            delete(root);
        }
    }

    private static void retentionAndMarkedWindow() throws Exception {
        File root = folder("window");
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        InputTrace trace = new InputTrace(root, now::get);
        try {
            trace.updateEditor(true);
            trace.key("trace-expired-eight-days", new String[0], 1);
            now.addAndGet(8L * 24 * 60 * 60 * 1000);
            trace.key("trace-retained", new String[0], 2);
            long mark = now.get();
            now.set(mark - 6 * 60 * 1000L);
            trace.key("trace-outside-before", new String[0], 3);
            now.set(mark - 5 * 60 * 1000L);
            trace.key("trace-window-before-edge", new String[0], 4);
            now.set(mark);
            trace.markProblem();
            now.set(mark + 5 * 60 * 1000L);
            trace.key("trace-window-after-edge", new String[0], 5);
            now.set(mark + 6 * 60 * 1000L);
            trace.key("trace-outside-after", new String[0], 6);
            File all = new File(root, "retained.txt");
            trace.export(all, true);
            String allText = read(all);
            check(!allText.contains("trace-expired-eight-days") && allText.contains("trace-retained"),
                    "超过七天的流水自动淘汰");
            trace.close();
            trace = new InputTrace(root, now::get);
            File marked = new File(root, "marked.txt");
            check(trace.exportMarked(marked, true) == LogStore.Export.DETAILED,
                    "标记窗口可独立导出且包含输入内容");
            String markedText = read(marked);
            check(markedText.contains("trace-window-before-edge") && markedText.contains("trace-window-after-edge")
                    && markedText.contains("problem_mark"), "标记前后五分钟含边界和标记事件");
            check(!markedText.contains("trace-outside-before") && !markedText.contains("trace-outside-after"),
                    "标记导出排除五分钟窗口外事件");
        } finally {
            trace.close();
            delete(root);
        }
    }

    private static void exactRetentionBoundary() throws Exception {
        File root = folder("retention-boundary");
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        InputTrace trace = new InputTrace(root, now::get);
        try {
            trace.updateEditor(true);
            trace.key("trace-younger-than-seven-days", new String[0], 1);
            now.addAndGet(7L * 24 * 60 * 60 * 1000 - 1);
            trace.key("trace-at-seven-days-minus-one-ms", new String[0], 2);
            File before = new File(root, "before-expiry.txt");
            trace.export(before, true);
            check(read(before).contains("trace-younger-than-seven-days"), "未满七天的流水保留到毫秒边界");
            now.incrementAndGet();
            trace.key("trace-at-seven-day-boundary", new String[0], 3);
            File exact = new File(root, "exact-expiry.txt");
            trace.export(exact, true);
            check(!read(exact).contains("trace-younger-than-seven-days")
                    && read(exact).contains("trace-at-seven-day-boundary"), "恰满七天淘汰旧流水但保留当前流水");
            now.incrementAndGet();
            trace.key("trace-after-seven-day-boundary", new String[0], 3);
            File after = new File(root, "after-expiry.txt");
            trace.export(after, true);
            check(!read(after).contains("trace-younger-than-seven-days")
                    && read(after).contains("trace-after-seven-day-boundary"), "满七天后精确淘汰旧流水");
        } finally {
            trace.close();
            delete(root);
        }
    }

    private static void capacityAndEditorGate() throws Exception {
        File root = folder("capacity");
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        InputTrace trace = new InputTrace(root, now::get);
        try {
            trace.updateEditor(false);
            trace.key("trace-private-editor", new String[0], 1);
            trace.updateEditor(true);
            String[] candidates = new String[5];
            for (int index = 0; index < candidates.length; index++) candidates[index] = repeated("候", 100);
            for (int index = 0; index < 10000; index++) {
                trace.key(String.format(java.util.Locale.US, "capacity-%05d", index), candidates, index);
                if ((index + 1) % 500 == 0) trace.flush(5000);
            }
            File all = new File(root, "capacity.txt");
            trace.export(all, true);
            File records = new File(root, "records");
            File[] files = records.listFiles((directory, name) -> name.endsWith(".txt"));
            long bytes = 0;
            if (files != null) for (File file : files) bytes += file.length();
            String content = read(all);
            check(bytes <= LogStore.MAX_TOTAL_BYTES, "流水总容量不超过五 MB");
            check(!content.contains("trace-private-editor") && !content.contains("capacity-00000")
                    && content.contains("capacity-09999"), "隐私门控有效且超容量淘汰最旧流水");
        } finally {
            trace.close();
            delete(root);
        }
    }

    private static void backupExcludesTrace() throws Exception {
        File root = folder("backup");
        File noBackup = new File(root, "no-backup");
        AtomicLong now = new AtomicLong(1_800_000_000_000L);
        InputTrace trace = new InputTrace(new File(noBackup, "input-trace"), now::get);
        try {
            trace.updateEditor(true);
            trace.key("trace-private-backup-secret", new String[0], 2);
            trace.flush(5000);
            android.content.SharedPreferences candidates = new android.content.SharedPreferences();
            android.content.SharedPreferences settings = new android.content.SharedPreferences();
            android.content.SharedPreferences phrases = new android.content.SharedPreferences();
            android.content.SharedPreferences clips = new android.content.SharedPreferences();
            BackupStore store = new BackupStore(noBackup, candidates, settings, phrases, clips, "0.1.89");
            File archive = new File(root, "backup.jg");
            try (java.io.FileOutputStream output = new java.io.FileOutputStream(archive)) {
                BackupFile.write(output, store.snapshot(true), null, now.get(), "0.1.89");
            }
            PersonalWords.Readings readings = new PersonalWords.Readings(
                    new java.io.ByteArrayInputStream(new byte[0]), new java.io.ByteArrayInputStream(new byte[0]));
            BackupData restored = BackupFile.read(archive, null, readings);
            check(restored.learned.isEmpty() && restored.evolution.memory.terms.isEmpty()
                    && !restored.settings.containsKey("input_trace_enabled"), "本机按键流水与开关均不进应用备份");
        } finally {
            trace.close();
            delete(root);
        }
    }

    private static long benchmark(InputTrace trace, boolean enabled, int iterations) {
        trace.setEnabled(enabled);
        trace.updateEditor(true);
        String[] candidates = {"候选一", "候选二", "候选三"};
        for (int index = 0; index < 1000; index++) trace.key("6", candidates, 1);
        trace.flush(5000);
        long[] samples = new long[5];
        for (int sample = 0; sample < samples.length; sample++) {
            long started = System.nanoTime();
            for (int index = 0; index < iterations; index++) trace.key("6", candidates, 1);
            samples[sample] = (System.nanoTime() - started) / iterations;
            trace.flush(5000);
        }
        java.util.Arrays.sort(samples);
        return samples[samples.length / 2];
    }

    public static void main(String[] args) throws Exception {
        switchesAndConsent();
        retentionAndMarkedWindow();
        exactRetentionBoundary();
        capacityAndEditorGate();
        backupExcludesTrace();
        File root = folder("latency");
        InputTrace trace = new InputTrace(root, System::currentTimeMillis);
        long enabled = benchmark(trace, true, 5000);
        long disabled = benchmark(trace, false, 5000);
        check(enabled < disabled + 1_000_000L, "异步流水单键入队额外开销低于 1 ms");
        trace.close();
        delete(root);
        System.out.println("InputTraceTiming ns_per_key enabled=" + enabled + " disabled=" + disabled);
        System.out.println("InputTraceTest passed=" + passed + " failed=" + failed + " skipped=0");
        if (failed != 0) System.exit(1);
    }
}
