package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;

/** Keep only aggregate evidence. Train once on the earlier cohort. Freeze the
 * coefficient before comparing the two orders on subsequent, unseen picks. */
final class Calibration {
    static final int TRAIN = 100, TEST = 100;
    private static final String N = "cal_seen", FIT = "cal_fit", GAIN = "cal_gain",
            TOP = "cal_top", RECALL = "cal_recall", WRONG = "cal_wrong";
    static void reset(SharedPreferences prefs) {
        prefs.edit().remove(N).remove(FIT).remove(GAIN).remove(TOP).remove(RECALL)
                .remove(WRONG).remove(InputSettings.CALIBRATED.key).apply();
    }
    static boolean qualified(SharedPreferences prefs) {
        return prefs.getLong(N,0) >= TRAIN+TEST && prefs.getLong(GAIN,0)>0
                && prefs.getLong(TOP,0)>=0 && prefs.getLong(RECALL,0)>=0
                && prefs.getLong(WRONG,0)<=0;
    }
    static String report(SharedPreferences prefs) {
        long total = prefs.getLong(N,0);
        return "按时间先取 "+Math.min(total,TRAIN)+"/"+TRAIN+" 次调参，后取 "
                +Math.max(0,total-TRAIN)+"/"+TEST+" 次验证。名次净提升 "+prefs.getLong(GAIN,0)
                +"。"+(qualified(prefs) ? "已达标，关闭可恢复原排序。" : "尚未达标，仅作影子对照。");
    }
    static final class Trial {
        final SharedPreferences prefs;
        final int oldRank, newRank, fit, visible, strength;
        final boolean training;
        boolean settled;
        Trial(SharedPreferences prefs, int oldRank, int newRank, int fit, int visible, int strength) {
            this.prefs=prefs;
            this.oldRank=oldRank;
            this.newRank=newRank;
            this.fit=fit;
            this.visible=visible;
            this.strength=strength;
            training = prefs.getLong(N,0)<TRAIN;
        }
        private int hit(int k) { return (newRank <= k ? 1 : 0) - (oldRank <= k ? 1 : 0); }
        void settle(boolean deleted) {
            if (settled) return;
            settled = true;
            long n = prefs.getLong(N,0);
            SharedPreferences.Editor edit = prefs.edit().putLong(N,n+1);
            if (training) {
                edit.putLong(FIT,prefs.getLong(FIT,0) + fit * (deleted ? -4 : strength));
            } else if (deleted) {
                // A removed lead is a negative, never a successful selection.
                edit.putLong(WRONG,prefs.getLong(WRONG,0)+hit(1));
            } else {
                edit.putLong(GAIN,prefs.getLong(GAIN,0)+oldRank-newRank)
                        .putLong(TOP,prefs.getLong(TOP,0)+hit(1))
                        .putLong(RECALL,prefs.getLong(RECALL,0)+hit(visible));
            }
            edit.apply();
        }
    }

    final String[] original, shadow;
    private final int fixed;
    private final int[] feature;
    private final SharedPreferences prefs;
    private final Set<String> seen = new HashSet<>();
    private int firstScreen;
    boolean paged;
    final boolean active;

    Calibration(SharedPreferences prefs, String[] words, int fixed, int[] feature) {
        this.prefs = prefs;
        this.fixed = fixed;
        this.feature = feature;
        original = words;
        shadow = words.clone();
        active = qualified(prefs) && InputSettings.CALIBRATED.read(prefs);
        // Position is the prior. Fit the relative weight of complete readings
        // and correction evidence against actually observed competitors.
        long fit = prefs.getLong(FIT,0);
        double weight = prefs.getLong(N,0)<TRAIN ? 1 : Math.min(2,Math.max(0,fit/25.0));
        int best = fixed;
        for (int i=fixed+1;i<feature.length;i++)
            if (weight*(feature[i]-feature[best]) > i-best) best=i;
        if (best>fixed) {
            System.arraycopy(words,fixed,shadow,fixed+1,best-fixed);
            shadow[fixed] = words[best];
        }
    }
    String[] display() { return active ? shadow : original; }

    void expose(String[] visible, boolean page) {
        if (seen.isEmpty() && !page) firstScreen=visible.length;
        paged |= page;
        Collections.addAll(seen,visible);
    }

    Trial pick(String word, String method) {
        if (!seen.contains(word) || seen.size()<2 || firstScreen==0) return null;
        int old = Arrays.asList(original).indexOf(word), next = Arrays.asList(shadow).indexOf(word);
        if (old<fixed || next<fixed || old>=feature.length) return null;
        int fit = 0, pairs = 0;
        for (int i=fixed;i<feature.length;i++) {
            if (i==old || !seen.contains(original[i])) continue;
            fit += Integer.compare(feature[old],feature[i]);
            pairs++;
        }
        if (pairs==0) return null;
        int strength = method.equals("space") ? 1 : paged ? 4 : 2;
        return new Trial(prefs,old+1,next+1,Integer.signum(fit),firstScreen,strength);
    }
}
