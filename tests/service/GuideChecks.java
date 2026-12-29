package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.check;

final class GuideChecks {
    static void run() {
        GuideStatus off = GuideStatus.of(null, "other");
        GuideStatus on = GuideStatus.of("id", "other");
        GuideStatus current = GuideStatus.of("id", "id");
        check(off.enableStep() && off.switchStep() && off.label.equals("未启用"), "首页未启用展开两步");
        check(!on.enableStep() && on.switchStep() && GuideStatus.of("id", null) == on, "已启用未选中只突出切换");
        check(!current.enableStep() && !current.switchStep() && current.label.equals("使用中"), "选中收起两步");
        SharedPreferences prefs = new SharedPreferences();
        CandidatePins pins = new CandidatePins(prefs);
        PersonalWords personal = new PersonalWords(prefs);
        String a = "A", b = "B";
        String full = String.join("", Collections.nCopies(64, "A"));
        prefs.edit().putString("words_v1", "X\tx").putString(full + "f", a)
                .putString(full.substring(1), a).putString(full.substring(1) + "g", a)
                .putInt(full.replace('A','c'), 1).apply();
        personal.hide("2", "Y", pins);
        Map<String,?> original = prefs.getAll();
        pins.toggle("2", b);
        pins.toggle("2", a);
        pins.toggle("3", a);
        prefs.edit().putString(full, a).apply();
        check(pins.all().equals(new TreeSet<>(Arrays.asList(a, b))) && personal.hidden().size() == 1
                && personal.words().size() == 1, "多编码置顶按词去重，三类计数独立");
        String[] base = {"C", b, a};
        check(CandidatePins.rank(base, null, pins.load("2"))[0].equals(a), "两项置顶后候选顺序");
        pins.removeEverywhere(a);
        check(pins.load("2").equals(Collections.singletonList(b)) && pins.load("3").isEmpty()
                && pins.all().size() == 1 && !prefs.getAll().containsKey(full)
                && CandidatePins.rank(base, null, pins.load("2"))[0].equals(b), "跨编码取消一项，另一项保留");
        pins.removeEverywhere(b);
        check(prefs.getAll().equals(original) && pins.all().isEmpty()
                && Arrays.equals(base, CandidatePins.rank(base, null, pins.load("2"))),
                "清空置顶恢复原序，非哈希键、非字符串、自定义和隐藏原样保留");
        personal.restore(personal.hidden().get(0));
        personal.delete(0);
        check(personal.hidden().isEmpty() && personal.words().isEmpty(), "恢复与删除后两项计数归零");
        LocalTexts.Phrases phrases = new LocalTexts.Phrases(new SharedPreferences());
        int before = phrases.size();
        check(phrases.add(a) && phrases.edit(before, b) && phrases.size() == before + 1, "常用语新增与编辑计数");
        phrases.delete(before);
        check(phrases.size() == before, "常用语删除计数");
        SharedPreferences clips = new SharedPreferences(), symbols = new SharedPreferences();
        LocalTexts.History live = LocalTexts.History.shared(clips);
        live.add(a, false, 1);
        live.toggle(0, 2);
        RecentSymbols.save(symbols, Collections.singletonList("+"));
        check(live.size() == 1 && RecentSymbols.load(symbols).size() == 1, "确认动作前两个存储均保留");
        LocalTexts.History.shared(clips).clear();
        check(live.size() == 0 && new LocalTexts.History(clips).size() == 0 && !RecentSymbols.load(symbols).isEmpty(),
                "清除剪贴板含置顶和服务缓存，不影响最近符号");
        live.add(b, false, 3);
        RecentSymbols.clear(symbols);
        check(RecentSymbols.load(symbols).isEmpty() && new LocalTexts.History(clips).size() == 1,
                "最近符号清空，下一次复制不带回旧记录");
    }
}
