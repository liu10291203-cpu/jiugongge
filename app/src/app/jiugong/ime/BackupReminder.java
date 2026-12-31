package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

final class BackupReminder {
    private static final long MONTH = 30L * 86400000;
    private final SharedPreferences meta;

    BackupReminder(SharedPreferences meta) { this.meta = meta; }

    void observe(boolean nonDefault, long now) {
        if (meta.getLong("last", 0) != 0) return;
        long since = meta.getLong("since", 0);
        if (nonDefault && since == 0) meta.edit().putLong("since", now).apply();
        if (!nonDefault && since != 0) meta.edit().remove("since").apply();
    }

    boolean deliver(File copy, OutputStream destination) throws IOException {
        if (destination == null) throw new IOException("无法打开目标文件");
        try (OutputStream output = destination; InputStream input = new FileInputStream(copy)) {
            byte[] buffer = new byte[16384];
            int count;
            while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
            output.flush();
        }
        return exported(System.currentTimeMillis());
    }

    boolean exported(long now) {
        long previous = meta.getLong("last", 0);
        if (meta.edit().putLong("last", now).commit()) return true;
        meta.edit().putLong("last", previous).commit();
        return false;
    }

    String status() { return text(System.currentTimeMillis(), meta.getLong("last", 0), meta.getLong("since", 0)); }

    static String date(long time, String pattern) {
        return new SimpleDateFormat(pattern, Locale.CHINA).format(new Date(time));
    }

    static String text(long now, long last, long since) {
        String label = last == 0 ? "从未导出" : "上次导出 " + date(last, "yyyy-MM-dd");
        if (now < last || now < since) return label + " · 系统时间异常";
        if (last == 0) return label + (since > 0 && now - since >= MONTH ? " · 建议首次导出" : "");
        return label + (now - last > MONTH ? " · 建议再次导出" : "");
    }
}
