package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.check;

final class GuideChecks {
    static void run() {
        GuideStatus off = GuideStatus.of(null, "other");
        GuideStatus on = GuideStatus.of("id", "other");
        GuideStatus current = GuideStatus.of("id", "id");
        check(off.enableStep() && off.switchStep() && off.label.equals("未启用"), "启用与切换入口显示未启用状态");
        check(!on.enableStep() && on.switchStep() && GuideStatus.of("id", null) == on
                && on.label.equals("已启用，未选中"), "已启用未选中状态不含步骤数字");
        check(!current.enableStep() && !current.switchStep() && current.label.equals("使用中"), "选中后入口状态为使用中");
        undoManagement();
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
        settingsChecks(prefs);
        Runnable undoWord = personal.delete(0);
        check(personal.words().isEmpty(), "单条我的词语直接删除");
        undoWord.run();
        check(personal.words().get(0).word.equals("X") && personal.words().get(0).reading.equals("x"),
                "撤销我的词语删除保留原读音");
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
        String middle = phrases.text(1);
        Runnable undoPhrase = phrases.delete(1);
        check(phrases.size() == before - 1, "单条常用语直接删除");
        undoPhrase.run();
        check(phrases.size() == before && middle.equals(phrases.text(1)), "撤销删除在原位置恢复常用语");
        SharedPreferences clips = new SharedPreferences(), symbols = new SharedPreferences();
        LocalTexts.History live = LocalTexts.History.shared(clips);
        live.add(a);
        live.toggle(0);
        RecentSymbols.save(symbols, Collections.singletonList("+"));
        check(live.size() == 1 && RecentSymbols.load(symbols).size() == 1, "确认动作前两个存储均保留");
        LocalTexts.History.shared(clips).clear();
        check(live.size() == 0 && new LocalTexts.History(clips).size() == 0 && !RecentSymbols.load(symbols).isEmpty(),
                "清除剪贴板含置顶和服务缓存，不影响最近符号");
        live.add(b);
        RecentSymbols.clear(symbols);
        check(RecentSymbols.load(symbols).isEmpty() && new LocalTexts.History(clips).size() == 1,
                "最近符号清空，下一次复制不带回旧记录");
    }

    private static void undoManagement() {
        SharedPreferences store = new SharedPreferences();
        CandidatePins pins = new CandidatePins(store);
        PersonalWords words = new PersonalWords(store);
        words.hide("24", "同", pins);
        words.hide("25", "同", pins);
        words.hide("26", "另", pins);
        pins.toggle("23", "后");
        pins.toggle("23", "词");
        pins.toggle("23", "前");
        pins.toggle("2'3", "词");
        Map<String, ?> original = store.getAll();
        Runnable undoHidden = words.restore(words.hidden().get(1));
        check(words.hidden().size() == 2 && words.hiddenFor("24").contains("同")
                && !words.hiddenFor("25").contains("同"), "恢复隐藏词只针对所选编码");
        undoHidden.run();
        check(store.getAll().equals(original) && words.hiddenFor("25").contains("同"),
                "撤销恢复隐藏词保留原顺序、其他同词编码和置顶");
        int before = store.writes;
        Runnable undoPins = pins.removeEverywhere("词");
        check(store.writes == before + 1 && pins.load("23").equals(Arrays.asList("前", "后"))
                && pins.load("2'3").isEmpty(), "一次写入取消同词跨编码置顶");
        undoPins.run();
        check(store.writes == before + 2 && store.getAll().equals(original),
                "一次撤销恢复全部编码、列表中间位置和单独置顶项");
        Runnable again = pins.removeEverywhere("词");
        pins.toggle("23", "新增");
        words.hide("27", "其他", pins);
        again.run();
        check(pins.load("23").containsAll(Arrays.asList("前", "后", "词", "新增"))
                && words.hiddenFor("27").contains("其他"), "撤销置顶变动不覆盖后续新增内容");
    }

    private static void settingsChecks(SharedPreferences candidates) {
        SharedPreferences settings = new SharedPreferences();
        InputSettings.Setting itemHeight = InputSettings.find("candidate_height");
        check(itemHeight instanceof InputSettings.Size, "候选栏高度是可单独和全局恢复的数值设置");
        InputSettings.Size bar = (InputSettings.Size) itemHeight;
        check(bar.read(settings) == 50 && bar.min == 40 && bar.max == 80, "候选栏默认 50dp，允许 40–80dp");
        InputSettings.Setting[] items = {InputSettings.UPPER, InputSettings.ENGLISH, InputSettings.RESTORE_PINYIN, InputSettings.AUTO_CALCULATE,
                InputSettings.ROW_HEIGHT, bar, InputSettings.CANDIDATE_SIZE, InputSettings.LEARNING,
                InputSettings.PROMOTIONS, InputSettings.THRESHOLD};
        for (InputSettings.Setting item : items)
            check(!item.modified(settings), "出厂状态无单项入口：" + item.key);
        InputSettings.Size threshold = InputSettings.THRESHOLD;
        check(threshold.save(settings, "0") && threshold.read(settings) == 1, "生效次数下界钳制为一");
        check(threshold.save(settings, "99999999999999999999") && threshold.read(settings) == 10,
                "生效次数超长数字安全钳制为十");
        check(!threshold.save(settings, "") && !threshold.save(settings, "3.5")
                && !threshold.save(settings, "5 ") && threshold.read(settings) == 10, "生效次数拒绝非整数原文且不写入");
        threshold.save(settings, "3");
        InputSettings.UPPER.save(settings, true);
        check(!threshold.modified(settings) && !InputSettings.UPPER.modified(settings), "显式保存默认值也不显示恢复入口");
        settings.edit().putString("unrelated", "keep").apply();
        InputSettings.UPPER.save(settings, false);
        InputSettings.ENGLISH.save(settings, false);
        InputSettings.RESTORE_PINYIN.save(settings, false);
        InputSettings.AUTO_CALCULATE.save(settings, false);
        InputSettings.LEARNING.save(settings, false);
        InputSettings.ROW_HEIGHT.save(settings, "70");
        bar.save(settings, "64");
        InputSettings.CANDIDATE_SIZE.save(settings, "19");
        InputSettings.PROMOTIONS.save(settings, "0");
        threshold.save(settings, "7");
        settings.edit().putString(InputSettings.LAYOUT + "pinyin", "draft")
                .putString(InputSettings.LAYOUT + "symbols", "custom").apply();
        Map<String, ?> changed = settings.getAll();
        int writes = settings.writes;
        InputSettings.resetAll(settings, false);
        check(settings.writes == writes && settings.getAll().equals(changed), "取消恢复零写入、所有原值和其他键不变");
        for (InputSettings.Setting item : items) {
            Map<String, ?> expected = settings.getAll();
            expected.remove(item.key);
            check(item.modified(settings), "非默认显示行内恢复：" + item.key);
            item.reset(settings);
            check(!item.modified(settings) && settings.getAll().equals(expected), "单项恢复只移除本键并收起入口：" + item.key);
            Object prior = changed.get(item.key);
            if (prior instanceof Integer) settings.edit().putInt(item.key, (Integer) prior).apply();
            else settings.edit().putBoolean(item.key, (Boolean) prior).apply();
        }
        SharedPreferences phrases = new SharedPreferences(), clips = new SharedPreferences(), symbols = new SharedPreferences();
        new LocalTexts.Phrases(phrases).add("保留");
        LocalTexts.History history = new LocalTexts.History(clips);
        history.add("测试");
        history.toggle(0);
        RecentSymbols.save(symbols, Collections.singletonList("+"));
        List<SharedPreferences> stores = Arrays.asList(candidates, phrases, clips, symbols);
        List<Map<String, ?>> snapshots = new ArrayList<>();
        for (SharedPreferences store : stores) snapshots.add(store.getAll());
        settings.edit().putString(InputSettings.CHINESE_SYMBOLS.key, "。\n，")
                .putString(InputSettings.NUMBER_SYMBOLS.key, "/\n÷").apply();
        check(InputSettings.CHINESE_SYMBOLS.modified(settings) && InputSettings.NUMBER_SYMBOLS.modified(settings),
                "全局恢复前两列自定义与原七项设置共存");
        writes = settings.writes;
        InputSettings.resetAll(settings, true);
        check(settings.getAll().keySet().stream().noneMatch(key -> key.startsWith(InputSettings.LAYOUT)),
                "全局恢复同步清除多页自定义布局");
        check(settings.writes == writes + 1 && settings.getAll().equals(Collections.singletonMap("unrelated", "keep")),
                "全局恢复用一次写入移除全部设置键，保留未知键");
        check(Arrays.equals(InputSettings.CHINESE_SYMBOLS.read(settings), Punctuation.items())
                && Arrays.equals(InputSettings.NUMBER_SYMBOLS.read(settings), KeyboardGrid.numberSide(false)),
                "同一次全局恢复后两列读回完整出厂顺序");
        check(InputSettings.UPPER.read(settings) && InputSettings.ENGLISH.read(settings) && InputSettings.RESTORE_PINYIN.read(settings) && InputSettings.AUTO_CALCULATE.read(settings)
                && InputSettings.LEARNING.read(settings) && InputSettings.ROW_HEIGHT.read(settings) == 58
                && bar.read(settings) == 50 && InputSettings.CANDIDATE_SIZE.read(settings) == 22 && InputSettings.limit(settings) == 5
                && threshold.read(settings) == 3, "全局恢复后全部读数与出厂默认一致");
        for (int index = 0; index < stores.size(); index++)
            check(!snapshots.get(index).isEmpty() && stores.get(index).getAll().equals(snapshots.get(index)),
                    "全局恢复完整保留" + Arrays.asList("我的词语、隐藏和多编码置顶", "常用语", "剪贴板及置顶", "最近符号").get(index));
    }
}
