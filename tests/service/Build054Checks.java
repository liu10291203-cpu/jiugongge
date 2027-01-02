package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

final class Build054Checks {
    private static final String CODE = "2426426", WORD = "长按", KEY = WORD + "\tchang an";
    private static SharedPreferences settings, personal;
    private static WordFrequency data;

    static void run() {
        settings = ime.getSharedPreferences("settings", 0);
        personal = ime.getSharedPreferences("candidate_pins", 0);
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        preferences();
        erasing();
        InputSettings.THRESHOLD.save(settings, "3");
        enable(true);
        receipts();
        segments();
        limits();
        data.clear();
        enable(false);
        settings.edit().remove(InputSettings.RESTORE).remove(InputSettings.LIMIT).apply();
        personal.edit().clear().apply();
        fresh();
    }

    private static void enable(boolean yes) {
        settings.edit().putBoolean(WordFrequency.ENABLED, yes).apply();
    }

    private static void preferences() {
        check(InputSettings.limit(settings) == 5 && settings.getBoolean(InputSettings.RESTORE, true),
                "新设置默认恢复开启、靠前五词");
        for (String value : new String[]{"0","50","05","17"}) {
            check(InputSettings.saveLimit(settings, value)
                    && InputSettings.limit(ime.getSharedPreferences("settings", 0)) == Integer.parseInt(value),
                    "数量保存后从设置重新读取 " + value);
        }
        int before = settings.writes;
        for (String bad : new String[]{"", "-1", "51", "1.5", "1a", " 3", "5 ", "+2", "9999999999999999"})
            if (InputSettings.saveLimit(settings, bad)) throw new AssertionError("数量未拦截非法值");
        check(settings.writes == before && InputSettings.limit(settings) == 17, "非法数字不写入、不改变已有值");
        settings.edit().putString(InputSettings.LIMIT, "5").apply();
        check(InputSettings.limit(settings) == 5, "存储类型异常回退默认值");
        settings.edit().putInt(InputSettings.LIMIT, -1).apply();
        check(InputSettings.limit(settings) == 5, "存储下界异常回退默认值");
        settings.edit().putInt(InputSettings.LIMIT, 51).apply();
        check(InputSettings.limit(settings) == 5, "存储上界异常回退默认值");
        settings.edit().remove(InputSettings.LIMIT).apply();
    }

    private static void erasing() {
        for (boolean restore : new boolean[]{false, true}) {
            settings.edit().putBoolean(InputSettings.RESTORE, restore).apply();
            String name = restore ? "开" : "关";
            fresh();
            birthday();
            int before = ime.deletes;
            tap("退格");
            check(Keyboard.suggestions.length == 0 && ime.deletes == before && ime.text.length() == 2
                    && Keyboard.raw.isEmpty(), name + " 有关联字首次退格只收起");
            tap("退格");
            check(ime.deletes == before + 1 && ime.text.length() == 1 && Keyboard.raw.isEmpty(),
                    name + " 有关联字第二次退格普通删除");
            fresh();
            pickPair();
            tap("退格");
            check(restore ? "64426".equals(Keyboard.raw) && ime.text.length() == 0 :
                    Keyboard.raw.isEmpty() && ime.text.length() == 1, name + " 无关联字首次退格按设置处理");
            tap("退格");
            check((restore ? "6442" : "").equals(Keyboard.raw) && ime.text.length() == 0,
                    name + " 无关联字第二次退格只删一位");
            fresh();
            birthday();
            tap("重输");
            check(Keyboard.suggestions.length == 0 && ime.text.length() == 2 && Keyboard.raw.isEmpty(),
                    name + " 重输只收起关联字");
            tap("退格");
            check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), name + " 重输后恢复已作废");
            fresh();
            pickPair();
            tap("重输", "退格");
            check(restore == !Keyboard.raw.isEmpty(), name + " 无组合无关联字重输不影响恢复");
            fresh();
            birthday();
            Keyboard.holdErase();
            check(Keyboard.suggestions.length == 0 && ime.text.length() == 2, name + " 长按首帧只收起");
            Keyboard.tick();
            check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), name + " 长按第二帧只删一次");
            Keyboard.tick();
            Keyboard.repeat.stop();
            check(ime.text.length() == 0 && Keyboard.next == null, name + " 长按第三帧继续删除，松手停止");
            enter("7436474");
            before = ime.deletes;
            tap("空格", "退格", "退格");
            EngineWorker.deliver("生日");
            check(ime.text.length() == 0 && ime.deletes == before + 2 && Keyboard.suggestions.length == 0
                    && Keyboard.raw.isEmpty(), name + " 迟到关联字不吞两个排队退格");
        }
    }

    private static void receipts() {
        String key = "生日\tsheng ri";
        fresh();
        birthday();
        tap("退格", "退格");
        check(data.count(key) == 0, "收起关联字后普通删字丢弃待确认学习");
        fresh();
        birthday();
        tap("重输", "退格");
        check(data.count(key) == 0, "重输取消关联字后删字仍不记");
        data.clear();
        settings.edit().putBoolean(InputSettings.RESTORE, false).apply();
        enter("746946");
        EngineWorker.deliver("拼", "拼音");
        tap("词/拼音", "退格");
        check(ime.text.length() == 1 && Keyboard.raw.isEmpty() && data.count("拼音\tpin yin") == 0,
                "恢复开关关时普通删除也不计数");
        settings.edit().putBoolean(InputSettings.RESTORE, true).apply();
        data.clear();
        for (int i = 0; i < 3; i++) {
            enter("746946");
            EngineWorker.deliver("拼", "拼音");
            tap("词/拼音");
            settle();
            int before = ime.deletes;
            if (i == 0) ime.text.setCharAt(0, '字');
            if (i == 1) ime.onUpdateSelection(2, 2, 0, 0, -1, -1);
            if (i == 2) ime.replaceConnection();
            tap("退格");
            check(ime.deletes == before + 1 && ime.text.length() == 1 && Keyboard.raw.isEmpty()
                    && ime.batchDepth == 0 && data.count("拼音\tpin yin") == i + 1, "恢复失败降级一次且不减计数 #" + i);
            tap("退格");
            check(ime.text.length() == 0 && ime.deletes == before + 2, "失效记录不重试 #" + i);
        }
        data.clear();
        enter("64426");
        EngineWorker.deliver("你好", "你");
        tap("词/你");
        EngineWorker.deliver("好", "郝");
        tap("词/郝");
        check("你郝".contentEquals(ime.text) && Keyboard.staged.isEmpty() && data.size() == 0,
                "分段选完立即写宿主，学习仍可撤销");
        tap("退格");
        check("64426".equals(Keyboard.raw) && Keyboard.staged.isEmpty() && ime.text.length() == 0
                && data.size() == 0, "自动上屏后退格恢复整句原码并取消学习");
        EngineWorker.deliver("你好", "你");
        tap("词/你", "退格");
        check("64426".equals(Keyboard.raw) && ime.text.length() == 0 && data.size() == 0, "还有余码时退格恢复已选段");
        data.clear();
    }

    private static void first(String action) {
        enter(CODE);
        EngineWorker.deliver("长","长安");
        tap(action);
        if (!Keyboard.raw.equals("26")) throw new AssertionError("首段未保留余码");
    }

    private static void finish(String action) {
        EngineWorker.deliver("按","安");
        tap(action);
        settle();
    }

    private static void segments() {
        for (int n = 1; n <= 3; n++) {
            first(n == 3 ? "空格" : "词/长");
            finish(n == 2 ? "空格" : "词/按");
            check(data.count(WORD + "\t" + CODE) == n && data.count(KEY) == n && WORD.contentEquals(ime.text),
                    "同串分段含首选且至少一次点选，整词计数 #" + n);
            enter(CODE);
            EngineWorker.deliver("长安", "长");
            check(Arrays.asList(Keyboard.shown).indexOf(WORD) == (n == 3 ? 1 : -1)
                    && Keyboard.shown[0].equals("长安"), "下次连打第三次起补入且不抢首选 #" + n);
        }
        tap("空格");
        check("长安".contentEquals(ime.text), "补入整词不改变空格结果");
        lookup(CODE);
        check(Arrays.asList(Keyboard.shown).indexOf(WORD) == 1, "实际引擎同码连打可见已学整词");
        tap("候选切换");
        check(Collections.frequency(Keyboard.expandedWords, WORD) == 1 && Keyboard.expandedWords.indexOf(WORD) == 1,
                "展开与折叠共享整词排序且去重");
        tap("词/" + WORD);
        check(WORD.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开点选引擎外整词消费完整拼音");
        data.clear();

        first("空格"); finish("空格");
        first("词/长"); finish("，");
        enter("24264"); EngineWorker.deliver("长"); tap("词/长","2","6"); finish("词/按");
        check(data.count(KEY) == 0, "全程空格、标点带出、分开两串上屏不记整词");
        data.clear();
        first("词/长"); tap("退格","6"); finish("词/按");
        first("词/长"); tap("重输","2","6"); finish("词/按");
        first("词/长"); ime.onUpdateSelection(1,1,0,0,-1,-1); ime.onUpdateSelection(0,0,1,1,-1,-1); finish("词/按");
        first("词/长"); ime.replaceConnection(); finish("词/按");
        first("词/长"); enter("26"); finish("词/按");
        first("词/长"); EngineWorker.deliver("按"); tap("英文","中文","2","6"); finish("词/按");
        check(data.count(KEY) == 0, "删改、重输、移光标再折返、换连接、换框、切模式均中断自动造词");
        data.clear();
        first("词/长"); ime.rejectCommit = true; finish("词/按"); ime.rejectCommit = false;
        check(data.size() == 0 && ime.text.length() == 0 && WORD.equals(Keyboard.staged), "整句拒收时保留待上屏且不计数");
        tap("清空");
        enable(false); first("词/长"); enable(true); finish("词/按");
        first("词/长"); enable(false); enable(true); finish("词/按");
        check(data.count(KEY) == 0, "关闭学习时不暂存造词，中途关闭再开不接续");
        data.clear();
        enter("2426464"); EngineWorker.deliver("长"); tap("词/长"); EngineWorker.deliver("你好"); tap("词/你好");
        check(data.size() == 0, "简拼不拼入整词");
        tap("清空");
        enter("242642"); EngineWorker.deliver("长"); tap("词/长"); EngineWorker.deliver("按"); tap("词/按");
        settle();
        check(data.count("长按\t242642") == 1 && data.size() == 1 && "长按".contentEquals(ime.text),
                "混拼自动上屏只记整句原码，不拆记前段或补全词");
        tap("清空");
        data.clear();
        enter("24264746646");
        EngineWorker.deliver("长"); tap("词/长");
        EngineWorker.deliver("贫民");
        EngineWorker.deliverMore(k -> "746946".equals(k) ? new String[]{"拼音"} : Associations.EMPTY);
        tap("候选切换", "词/拼音");
        settle();
        check("长拼音".contentEquals(ime.text) && data.count("长拼音\tchang pin yin") == 1
                && data.count("拼音\tpin yin") == 0 && data.count("长拼音\t24264746646") == 1, "纠正末段只计原码整句，造词沿用完整读音");
        data.clear();
        for (int n : new int[]{7,6}) {
            enter("24264".repeat(n));
            for (int i = 0; i < n; i++) {
                EngineWorker.deliver("长");
                tap("词/长");
            }
            settle();
            String word = "长".repeat(n);
            check(ime.text.length() == n && data.count(word + "\t" + "24264".repeat(n)) == 1,
                    "跨过六字仍按原码学习整句 #" + n);
            check(data.count(word + "\t" + "chang ".repeat(n - 1) + "chang") == (n == 6 ? 1 : 0),
                    "分段自动造词仍限六字 #" + n);
        }
        data.clear();
        first("词/长"); EngineWorker.deliver("安","按"); tap("置顶/按", "词/按");
        settle();
        check(data.count(KEY) == 1 && data.count(WORD + "\t" + CODE) == 1, "全拼可靠的置顶段参与整词，不另学置顶词");
        personal.edit().clear().apply();
        personal.edit().putString("words_v1", "按\tan").apply();
        first("词/长"); EngineWorker.deliver("安"); tap("词/按");
        settle();
        check(data.count(KEY) == 2 && data.count(WORD + "\t" + CODE) == 2, "自定义全拼段按显式读音参与整词");
        personal.edit().putString("words_v1", "按\tan\n按\tbo").apply();
        first("词/长"); EngineWorker.deliver("安"); tap("词/按");
        check(data.count(KEY) == 2 && data.count(WORD + "\t" + CODE) == 2 && WORD.contentEquals(ime.text),
                "同码自定义多读音无法唯一确认，照常提交但不拼词");
        personal.edit().clear().apply();
        data.clear();
    }

    private static void learn(String word, String reading, int count) {
        for (int i = 0; i < count; i++) data.add(word + "\t" + reading);
    }

    private static void limits() {
        String[] phrases = new String[52];
        for (int i = 0; i < phrases.length; i++) {
            phrases[i] = "" + "长常厂唱场昌尝畅".charAt(i / 7) + "安按案岸暗俺鞍".charAt(i % 7);
            learn(phrases[i], "chang an", 56 - i);
        }
        enter(CODE);
        EngineWorker.deliver("长", "厂", phrases[51]);
        List<String> expected = new ArrayList<>(Arrays.asList(phrases).subList(0, 5));
        expected.add(3, "厂");
        check(Keyboard.shown.length == 8 && Arrays.asList(Keyboard.shown).subList(1, 7)
                .equals(expected) && Keyboard.shown[7].equals(phrases[51]),
                "默认五个名额，前三学习位后留原生次选，余两位从第六开始");
        tap("候选切换");
        check(Keyboard.expandedWords.size() == 8 && Keyboard.expandedWords.subList(1, 7)
                .equals(expected), "展开不再分配第二份五词额度");
        InputSettings.saveLimit(settings, "50");
        check(Keyboard.shown.length == 53 && Keyboard.expandedWords.size() == 53
                && !Keyboard.expandedWords.contains(phrases[50])
                && Arrays.asList(Keyboard.shown).subList(5,52).equals(Arrays.asList(phrases).subList(3,50)),
                "同一组合改为五十立即重排，两视图均截断第五十一项");
        InputSettings.saveLimit(settings, "0");
        check(Keyboard.shown.length == 3 && Keyboard.expandedWords.size() == 3 && data.size() == 52,
                "零额度即时取消靠前和注入，保留全部记录");
        first("词/长"); finish("词/按");
        check(data.count(KEY) == 56, "零额度仍正常分段计数");
        InputSettings.saveLimit(settings, "1");
        learn("常", "chang", 54);
        enter(CODE);
        String[] base = {"长", "厂", "场", "常", "长安", "长按"};
        EngineWorker.deliver(base);
        check(Keyboard.shown.length == base.length && Keyboard.shown[1].equals("长安")
                && Keyboard.shown[4].equals("常") && Keyboard.shown[5].equals("长按"),
                "同次整词保持原序，高频整词占用唯一名额，已有词去重");
        InputSettings.saveLimit(settings, "2");
        tap("置顶/长安");
        check(Arrays.asList(Keyboard.shown).subList(0,3).equals(Arrays.asList("长安","长按","长案"))
                && Collections.frequency(Arrays.asList(Keyboard.shown), "长安") == 1,
                "置顶重合优先且不占两个学习名额");
        tap("置顶/长安");
        personal.edit().putString("words_v1","长安\tchang an").apply();
        enter(CODE);
        EngineWorker.deliver("长", "常");
        tap("候选切换");
        check(Keyboard.shown[0].equals("长安") && Keyboard.shown[1].equals("长按") && Keyboard.shown[2].equals("长案")
                && Keyboard.more.customExact.contains("长安") && Collections.frequency(Keyboard.expandedWords, "长安") == 1,
                "自定义重合保留身份，补词在保护项后，展开去重");
        personal.edit().clear().apply();
        enter(CODE);
        Composition c = EngineWorker.request;
        ExpandedCandidates more = ExpandedCandidates.exactGroups(c, base, k -> Associations.EMPTY);
        more.corrections = new String[]{"长安"};
        String[] protectedBase = {"长", "长安", "厂", "常"};
        FrequencyRanking order = new FrequencyRanking(data, c, more, Collections.emptyList(),
                protectedBase, Collections.emptySet(), 2);
        check(Arrays.equals(order.folded(), new String[]{"长","长安","长按","长案","厂","常"})
                && order.expanded().corrections[0].equals("长安"), "容错重合保持原位置与身份且不占名额");
        check(new FrequencyRanking(data, c, null, Collections.emptyList(), new String[0],
                Collections.emptySet(), 50).folded().length > 0, "原结果为空时仍能召回同码学习词");
        String[] ordinary = {"长","厂","场","常"};
        data.clear();
        learn(WORD, "chang an", 3);
        learn("常", "chang", 6);
        EngineWorker.deliver(ordinary);
        check(Keyboard.shown[1].equals("常") && Keyboard.shown[2].equals(WORD), "两名额按次数降序包含原单字和整词");
        InputSettings.saveLimit(settings,"1");
        check(Keyboard.shown[1].equals("常") && !Arrays.asList(Keyboard.shown).contains(WORD),
                "缩至一名额时高频单字优先于低频整词");
        InputSettings.saveLimit(settings, "2");
        tap("置顶/" + WORD);
        check(Keyboard.shown[0].equals(WORD) && Keyboard.pins.contains(WORD), "引擎外整词可手动置顶");
        tap("置顶/" + WORD, "隐藏/" + WORD);
        check(!Arrays.asList(Keyboard.shown).contains(WORD) && data.count(KEY) == 0, "隐藏注入词移除关联词音计数");
        personal.edit().clear().apply();
        data.clear();
        learn(WORD,"chang an",3);
        enter("24264'26"); EngineWorker.deliver("长安","长");
        check(Arrays.asList(Keyboard.shown).contains(WORD), "全拼与正确手动分词可命中同一整词");
        enter("2426'426"); EngineWorker.deliver("长安","长");
        check(Arrays.asList(Keyboard.shown).indexOf(WORD) == 1, "数字串相同则手动异切分也注入整词");
    }
}
