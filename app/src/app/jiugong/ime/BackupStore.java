package app.jiugong.ime;

import android.content.SharedPreferences;
import android.util.AtomicFile;
import java.io.*;
import java.util.*;

final class BackupStore {
    final WordFrequency frequency;
    final SharedPreferences candidates, settings, phrases, clips;
    private final File journal, undoJournal, undo;
    private final AtomicFile stage;
    private final String version;

    BackupStore(File directory, SharedPreferences candidates, SharedPreferences settings,
                SharedPreferences phrases, SharedPreferences clips, String version) {
        this.candidates = candidates;
        this.settings = settings;
        this.phrases = phrases;
        this.clips = clips;
        this.version = version;
        frequency = WordFrequency.get(directory);
        journal = new File(directory, "import.pending");
        undoJournal = new File(directory, "import.reverting");
        undo = new File(directory, "import.undo");
        stage = new AtomicFile(new File(directory, "import.stage"));
    }

    BackupData snapshot(boolean includeClips) throws IOException {
        try { return readSnapshot(includeClips); }
        catch (ClassCastException error) { throw new IOException("本机数据类型异常，无法备份或合并", error); }
    }

    private static int textCount(SharedPreferences store, int limit) throws IOException {
        Object value = store.getAll().get("count");
        if (value == null) return -1;
        int count = (Integer) value;
        BackupData.bound(count, limit);
        return count;
    }

    private BackupData readSnapshot(boolean includeClips) throws IOException {
        BackupData data = new BackupData();
        data.evolution = frequency.snapshot(InputSettings.LEARNING.read(settings), InputSettings.limit(settings),
                InputSettings.THRESHOLD.read(settings));
        data.learned.putAll(data.evolution.counts());
        candidates.getAll().forEach((key, value) -> {
            if (PersonalWords.WORDS.equals(key)) data.words.addAll(lines(value));
            else if (PersonalWords.HIDDEN.equals(key)) data.hidden.addAll(lines(value));
            else if (BackupData.HASH.matcher(key).matches()) data.pins.put(key, lines(value));
        });
        settings.getAll().forEach((key, value) -> { if (InputSettings.find(key) != null) data.settings.put(key, value); });
        int count = textCount(phrases, LocalTexts.Phrases.LIMIT);
        if (count >= 0) {
            data.phrases = new ArrayList<>();
            Map<String, ?> stored = phrases.getAll();
            for (int index = 0; index < count; index++) data.phrases.add(BackupData.phrase(
                    (String) stored.get("text" + index), LocalTexts.Phrases.storedAbbreviation(stored.get("abbr" + index))));
        }
        int size = includeClips ? textCount(clips, LocalTexts.History.LIMIT) : -1;
        if (size >= 0) {
            data.clips = new ArrayList<>();
            for (int index = 0; index < size; index++)
                data.addClip(clips.getString("text" + index, ""), clips.getBoolean("pin" + index, false));
        }
        return data;
    }

    private static List<String> lines(Object value) { return Arrays.asList(((String) value).split("\n", -1)); }

    boolean hasUndo() { return undo.isFile(); }
    boolean needsRecovery() { return journal.isFile() || undoJournal.isFile(); }
    BackupData previous(PersonalWords.Readings table) throws IOException { return BackupFile.readJournal(undo, table); }

    void validateTarget(BackupData target, PersonalWords.Readings table) throws IOException {
        target.validate(table);
        BackupFile.checkSnapshotSize(target, version);
    }

    void prepare(BackupData before, BackupData target, PersonalWords.Readings table) throws IOException {
        if (needsRecovery()) throw new IOException("上次导入未恢复，请重新启动");
        before.validate(table);
        validateTarget(target, table);
        stage.delete();
        FileOutputStream stream = stage.startWrite();
        try {
            BackupFile.writeJournal(stream, before, version);
            stream.getFD().sync();
            stage.finishWrite(stream);
        } catch (IOException | RuntimeException error) {
            stage.failWrite(stream);
            throw error;
        }
        if (!BackupFile.readJournal(stage.getBaseFile(), table).same(before)) throw new IOException("导入前快照校验失败");
    }

    void commit(BackupData before, BackupData target, boolean reverting) throws IOException {
        if (!snapshot(true).same(before)) {
            stage.getBaseFile().delete();
            throw new IOException("本机数据已变化，请重新预览");
        }
        File pending = reverting ? undoJournal : journal;
        if (reverting && !hasUndo()) throw new IOException("没有可撤销的导入");
        if (needsRecovery() || !stage.getBaseFile().renameTo(pending)) throw new IOException("无法写入提交日志");
        try {
            install(target);
            if (reverting) {
                if (!undo.delete()) throw new IOException("无法完成撤销");
            } else if (!journal.renameTo(undo)) throw new IOException("无法保存撤销快照");
        } catch (IOException | RuntimeException failure) {
            try { rollback(before, pending); }
            catch (IOException | RuntimeException rollback) { throw new IOException("恢复未完成，请释放空间并重新启动", rollback); }
            throw new IOException("写入失败，已回退到导入前", failure);
        }
        if (reverting) undoJournal.delete();
        frequency.refreshAfterImport();
    }

    void recover(PersonalWords.Readings table) throws IOException {
        stage.delete();
        if (journal.isFile()) rollback(BackupFile.readJournal(journal, table), journal);
        if (undoJournal.isFile()) {
            if (hasUndo()) rollback(BackupFile.readJournal(undoJournal, table), undoJournal);
            else if (!undoJournal.delete()) throw new IOException("无法清除撤销日志");
        }
    }

    private void rollback(BackupData before, File pending) throws IOException {
        install(before);
        if (!pending.delete()) throw new IOException("无法清除提交日志");
        frequency.refreshAfterImport();
    }

    private void install(BackupData data) throws IOException {
        if (data.evolution == null) frequency.replaceSync(data.learned);
        else frequency.replaceSync(data.evolution);
        SharedPreferences.Editor pins = candidates.edit();
        for (String key : candidates.getAll().keySet())
            if (BackupData.HASH.matcher(key).matches() || key.equals(PersonalWords.WORDS) || key.equals(PersonalWords.HIDDEN)) pins.remove(key);
        if (!data.words.isEmpty()) pins.putString(PersonalWords.WORDS, String.join("\n", data.words));
        if (!data.hidden.isEmpty()) pins.putString(PersonalWords.HIDDEN, String.join("\n", data.hidden));
        data.pins.forEach((hash, group) -> pins.putString(hash, String.join("\n", group)));
        save(pins);
        SharedPreferences.Editor prefs = settings.edit();
        for (String key : settings.getAll().keySet()) if (InputSettings.find(key) != null) prefs.remove(key);
        data.settings.forEach((key, value) -> {
            if (value instanceof Boolean) prefs.putBoolean(key, (Boolean) value);
            else if (value instanceof Integer) prefs.putInt(key, (Integer) value);
            else prefs.putString(key, (String) value);
        });
        save(prefs);
        SharedPreferences.Editor texts = resetTexts(phrases, false);
        if (data.phrases != null) {
            texts.putInt("count", data.phrases.size());
            for (int index = 0; index < data.phrases.size(); index++) {
                Map.Entry<String, String> phrase = data.phrases.get(index);
                texts.putString("text" + index, phrase.getKey());
                if (!phrase.getValue().isEmpty()) texts.putString("abbr" + index, phrase.getValue());
            }
        }
        save(texts);
        SharedPreferences.Editor history = resetTexts(clips, true);
        if (data.clips != null) {
            history.putInt("count", data.clips.size());
            int index = 0;
            for (Map.Entry<String, Boolean> row : data.clips) {
                history.putString("text" + index, row.getKey()).putBoolean("pin" + index, row.getValue());
                index++;
            }
        }
        save(history);
        LocalTexts.History.shared(clips).reload();
    }

    private static SharedPreferences.Editor resetTexts(SharedPreferences store, boolean history) {
        SharedPreferences.Editor editor = store.edit().remove("count");
        int count = history ? store.getInt("count", 0) : LocalTexts.Phrases.LIMIT;
        for (int index = 0; index < count; index++) {
            editor.remove("text" + index);
            if (history) editor.remove("pin" + index);
            else editor.remove("abbr" + index);
        }
        return editor;
    }

    private static void save(SharedPreferences.Editor editor) throws IOException {
        if (!editor.commit()) throw new IOException("无法保存本机数据");
    }
}
