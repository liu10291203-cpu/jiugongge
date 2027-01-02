package app.jiugong.ime;

import android.app.Application;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Build;
import android.os.SystemClock;
import java.io.*;
import java.util.concurrent.*;

public final class BackupApplication extends Application {
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    BackupStore store;
    BackupReminder reminder;
    DiagnosticLog logs;
    InputTrace inputTrace;
    String version;
    private PersonalWords.Readings readings;
    private final Handler main = new Handler();
    private final Runnable observe = () -> reminder.observe(nonDefault(), System.currentTimeMillis());
    private final SharedPreferences.OnSharedPreferenceChangeListener changed = (prefs, key) -> {
        if (prefs == store.settings && InputSettings.find(key) != null) logs.setSettingSnapshot();
        scheduleObservation();
    };

    @Override public void onCreate() {
        super.onCreate();
        try { version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (android.content.pm.PackageManager.NameNotFoundException impossible) { throw new AssertionError(impossible); }
        store = new BackupStore(getNoBackupFilesDir(), getSharedPreferences("candidate_pins", MODE_PRIVATE),
                getSharedPreferences("settings", MODE_PRIVATE), getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE),
                getSharedPreferences(LocalTexts.CLIPS, MODE_PRIVATE), version);
        logs = new DiagnosticLog(new File(getNoBackupFilesDir(), "logs"), store.settings,
                version, Build.MANUFACTURER + " " + Build.MODEL, Build.VERSION.RELEASE,
                System::currentTimeMillis, SystemClock::elapsedRealtime);
        inputTrace = new InputTrace(new File(getNoBackupFilesDir(), "input-trace"), System::currentTimeMillis);
        InputTrace.install(inputTrace);
        LogBridge.set(logs);
        DiagnosticLog.install(logs);
        worker.execute(() -> LogFileProvider.clean(this));
        reminder = new BackupReminder(getSharedPreferences("backup_meta", MODE_PRIVATE));
        boolean pending = store.needsRecovery();
        Future<?> recovery = worker.submit(() -> { store.recover(pending ? readings() : null); return null; });
        if (pending) try { recovery.get(); }
        catch (InterruptedException | ExecutionException error) { throw new IllegalStateException("导入回滚未完成", error); }
        for (SharedPreferences prefs : new SharedPreferences[]{store.candidates, store.settings, store.phrases, store.clips})
            prefs.registerOnSharedPreferenceChangeListener(changed);
        store.frequency.onDataBoundary(this::scheduleObservation);
        observe.run();
    }

    private void scheduleObservation() {
        main.removeCallbacks(observe);
        main.post(observe);
    }

    private boolean nonDefault() {
        try { return hasLocalData(); }
        catch (ClassCastException invalid) { return true; }
    }

    private boolean hasLocalData() {
        if (store.frequency.size() != 0 || !store.candidates.getAll().isEmpty() || store.clips.getInt("count", 0) != 0) return true;
        for (String key : store.settings.getAll().keySet()) {
            InputSettings.Setting setting = InputSettings.find(key);
            if (setting != null && setting.modified(store.settings)) return true;
        }
        return LocalTexts.Phrases.modified(store.phrases);
    }

    PersonalWords.Readings readings() throws IOException {
        if (readings == null) try (InputStream spellings = getAssets().open("rime/spellings.tsv")) {
            readings = new PersonalWords.Readings(spellings, new ByteArrayInputStream(new byte[0]));
        }
        return readings;
    }
}
