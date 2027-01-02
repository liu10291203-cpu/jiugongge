package app.jiugong.ime;

import android.content.SharedPreferences;
import android.os.Build;
import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.util.*;

import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class BackupSafetyChecks {
    private static int failures, passes;
    private static BackupStore store;
    private static final List<String> cases = Arrays.asList("禁学", "搜索", "电话", "数字", "日期", "邮箱", "网址",
            "网页邮箱", "密码", "数字密码", "网页密码", "终端", "视图改禁学", "视图改网址");

    private static void verify(boolean ok, String name) {
        if (ok) {
            passes++;
            check(true, "备份安全 " + name);
        } else {
            failures++;
            System.out.println("FAIL 备份安全 " + name);
        }
    }

    private static SharedPreferences preferences(String name) { return ime.getSharedPreferences(name, 0); }

    private static void launch(boolean restart) {
        JiugongService previous = ime;
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        if (restart) ime.restoreAfterRestart(previous);
        ime.onCreate();
        ime.onCreateInputView();
        store = new BackupStore(ime.getNoBackupFilesDir(), preferences("candidate_pins"), preferences("settings"),
                preferences(LocalTexts.PHRASES), preferences(LocalTexts.CLIPS), "0.1.81");
        fresh();
    }

    private static BackupData export() throws IOException {
        File file = new File(ime.getNoBackupFilesDir(), "check.jgb");
        BackupData data = store.snapshot(true);
        data.validate(null);
        try (FileOutputStream out = new FileOutputStream(file)) {
            BackupFile.write(out, data, null, System.currentTimeMillis(), "0.1.81");
        }
        return BackupFile.read(file, null, null);
    }

    private static void restricted(String name) throws Exception {
        ime.clipboard.clip = null;
        LocalTexts.History.shared(store.clips).clear();
        fresh();
        ime.clipboard.clip = android.content.ClipData.newPlainText(null, "普通记录");
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 1);
        ime.clipboard.listener.onPrimaryClipChanged();
        EditorInfo field = new EditorInfo();
        field.packageName = "test";
        field.inputType = TYPE_CLASS_TEXT;
        boolean view = name.startsWith("视图");
        if (view) ime.onStartInput(field, false);
        switch (name) {
            case "禁学": case "视图改禁学": field.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING; break;
            case "搜索": field.privateImeOptions = InputPolicy.LEARNED_SEARCH; break;
            case "电话": field.inputType = TYPE_CLASS_PHONE; break;
            case "数字": field.inputType = TYPE_CLASS_NUMBER; break;
            case "日期": field.inputType = TYPE_CLASS_DATETIME; break;
            case "邮箱": field.inputType |= TYPE_TEXT_VARIATION_EMAIL_ADDRESS; break;
            case "网址": case "视图改网址": field.inputType |= TYPE_TEXT_VARIATION_URI; break;
            case "网页邮箱": field.inputType |= TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS; break;
            case "密码": field.inputType |= TYPE_TEXT_VARIATION_PASSWORD; break;
            case "数字密码": field.inputType = TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD; break;
            case "网页密码": field.inputType |= TYPE_TEXT_VARIATION_WEB_PASSWORD; break;
            case "终端": field.inputType = TYPE_NULL; field.packageName = "com.termux"; break;
            default: throw new AssertionError(name);
        }
        if (!view) ime.onStartInput(field, false);
        ime.onStartInputView(field, false);
        ime.onWindowShown();
        int reads = ime.clipboard.reads;
        boolean allowed = name.contains("禁学") || name.contains("邮箱") || name.contains("网址");
        ime.clipboard.copy("受限记录", false);
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + (allowed ? 1 : -1000));
        if (allowed) ime.clipboard.listener.onPrimaryClipChanged();
        if (field.inputType == TYPE_CLASS_TEXT) {
            AutoEvolveTest.type("64", "你");
            tap("词/你");
            settle();
        }
        boolean blocked = ime.clipboard.listener == null && reads == ime.clipboard.reads;
        ime.onFinishInputView(true);
        ime.onFinishInput();
        fresh();
        tap("剪贴板");
        BackupData saved = export();
        if (allowed) {
            verify(!blocked && saved.clips.size() == 2 && saved.clips.get(0).getKey().equals("受限记录")
                    && saved.learned.isEmpty() && saved.evolution.records.isEmpty(),
                    name + " 文本可收录剪贴板，仍不学习 API " + Build.VERSION.SDK_INT);
            return;
        }
        verify(blocked && saved.clips.size() == 1 && saved.clips.get(0).getKey().equals("普通记录")
                && saved.learned.isEmpty() && saved.evolution.records.isEmpty() && saved.pins.isEmpty(),
                name + " 不监听，回普通框重开面板带剪贴板导出无受限记录 API " + Build.VERSION.SDK_INT);
    }

    private static void clearHistory() throws Exception {
        launch(false);
        ime.clipboard.copy("待清除", false);
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() - 1000);
        android.content.ClipboardManager.OnPrimaryClipChangedListener stale = ime.clipboard.listener;
        tap("菜单", "清除剪贴板历史");
        verify(export().clips.isEmpty(), "清除后立即导出为空 API " + Build.VERSION.SDK_INT);
        int reads = ime.clipboard.reads;
        stale.onPrimaryClipChanged();
        verify(ime.clipboard.reads == reads && export().clips.isEmpty(),
                "菜单清空后原监听迟到不读取或补收 API " + Build.VERSION.SDK_INT);
        tap("剪贴板");
        verify(Keyboard.panel.size() == 0 && export().clips.isEmpty(), "清除后重开面板不回流 API " + Build.VERSION.SDK_INT);
        ime.onDestroy();
        launch(true);
        verify(export().clips.isEmpty(), "清除后重建服务不回流 API " + Build.VERSION.SDK_INT);
        ime.clipboard.copy("新记录", false);
        verify(export().clips.size() == 1 && export().clips.get(0).getKey().equals("新记录"),
                "清除后新复制仍收录 API " + Build.VERSION.SDK_INT);
        tap("剪贴板");
        stale = ime.clipboard.listener;
        reads = ime.clipboard.reads;
        LocalTexts.History history = LocalTexts.History.shared(store.clips);
        history.clear();
        ime.clipboard.clip.getDescription().setTimestamp(history.clearedAt());
        stale.onPrimaryClipChanged();
        verify(Keyboard.panel.size() == 0 && ime.clipboard.reads == reads && export().clips.isEmpty(),
                "设置清空同步刷新可见面板，原监听同毫秒回调无效 API " + Build.VERSION.SDK_INT);
        ime.clipboard.copy("新记录", false);
        verify(Keyboard.panel.size() == 1 && export().clips.size() == 1,
                "设置清空后重新复制同文可收录 API " + Build.VERSION.SDK_INT);
        ime.onDestroy();
    }

    private static void settingsAndLearning() throws Exception {
        launch(false);
        tap("5");
        InputSettings.CANDIDATE_SIZE.save(store.settings, 28);
        verify(Keyboard.candidateSize == 28 && "5".equals(Keyboard.raw), "改字号实时重画并保留组合");
        ime.onWindowShown();
        InputSettings.CANDIDATE_SIZE.reset(store.settings);
        verify(Keyboard.candidateSize == 22 && "5".equals(Keyboard.raw), "单项恢复字号保留组合");
        fresh();
        AutoEvolveTest.type("64", "你");
        tap("词/你");
        settle();
        verify(!export().learned.isEmpty(), "普通框确认后可导出学习");
        fresh();
        AutoEvolveTest.type("744", "是");
        tap("词/是");
        store.frequency.clear();
        settle();
        FrequencyChecks.drain();
        verify(export().evolution.records.isEmpty() && new WordFrequency(ime.getNoBackupFilesDir()).size() == 0,
                "清空学习取消待确认，排空写队列后磁盘与导出均空");
        store.frequency.add("demo");
        FrequencyChecks.drain();
        try {
            android.util.AtomicFile.failWrites = 10;
            store.frequency.clear();
            FrequencyChecks.drain();
            verify(new WordFrequency(ime.getNoBackupFilesDir()).size() == 0,
                    "学习文件不能新写但允许删除时，清空后重启无残留");
        } finally { android.util.AtomicFile.failWrites = 0; }
        ime.onDestroy();
    }

    static void run() throws Exception {
        int sdk = Build.VERSION.SDK_INT;
        try {
            settingsAndLearning();
            for (int api : new int[]{25, 35}) {
                Build.VERSION.SDK_INT = api;
                clearHistory();
                launch(false);
                for (String name : cases) restricted(name);
                ime.onDestroy();
            }
        } finally { Build.VERSION.SDK_INT = sdk; }
        if (failures != 0) throw new AssertionError("passed=" + passes + " failed=" + failures);
    }

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("BackupSafetyChecks passed=" + passes + " failed=0 skipped=0");
    }
}
