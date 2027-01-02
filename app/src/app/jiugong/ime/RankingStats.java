package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.Locale;

/** These counters deliberately have no InputSettings entries, so no backup will export them. */
final class RankingStats {
    private static final String[] KEYS = {"rank_trials", "rank_old", "rank_new", "rank_saved", "rank_lost", "rank_deleted"};

    static synchronized void selected(SharedPreferences prefs, boolean oldHit, boolean newHit) {
        boolean[] add = {true, oldHit, newHit, !oldHit && newHit, oldHit && !newHit};
        SharedPreferences.Editor edit = prefs.edit();
        for (int i = 0; i < add.length; i++)
            if (add[i]) edit.putLong(KEYS[i], prefs.getLong(KEYS[i], 0) + 1);
        edit.apply();
    }

    static synchronized void deleted(SharedPreferences prefs) {
        prefs.edit().putLong(KEYS[5], prefs.getLong(KEYS[5], 0) + 1).apply();
    }

    static synchronized void reset(SharedPreferences prefs) {
        SharedPreferences.Editor edit = prefs.edit();
        for (String key : KEYS) edit.remove(key);
        edit.apply();
    }

    private static String rate(long hits, long total) {
        return total == 0 ? "暂无" : String.format(Locale.ROOT, "%.1f%%", 100.0 * hits / total);
    }

    static synchronized String report(SharedPreferences prefs) {
        long[] n = new long[KEYS.length];
        for (int i = 0; i < n.length; i++) n[i] = prefs.getLong(KEYS[i], 0);
        return "已对账 " + n[0] + " 次　救回 " + n[3] + " 次　带偏 " + n[4] + " 次"
                + "\n新首选命中率 " + rate(n[2], n[0]) + "　旧首选命中率 " + rate(n[1], n[0])
                + "\n选后立即删除 " + n[5] + " 次";
    }
}
