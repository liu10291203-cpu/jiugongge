package app.jiugong.ime;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.inputmethod.EditorInfo;
import java.util.Arrays;
import java.util.Collections;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.TextPanel.Action.*;

final class Build072Checks {
    private static SharedPreferences settings;
    private static WordFrequency data;

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("Build072Checks passed=" + count);
    }

    static void run() throws Exception {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.getAssets().withoutEnglishDictionary = true;
        settings = ime.getSharedPreferences("settings", 0);
        ime.onCreate();
        ime.onCreateInputView();
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        open(7, false);
        menus();
        sentences();
        boundaries();
        learning();
        ime.onDestroy();
    }

    private static void open(int field, boolean restart) {
        EditorInfo info = new EditorInfo();
        info.packageName = "test.fields";
        info.inputType = TYPE_CLASS_TEXT;
        info.fieldId = field;
        ime.onStartInput(info, restart);
        ime.onStartInputView(info, restart);
        ime.onWindowShown();
    }

    private static void menus() {
        TextPanel.Press press = new TextPanel.Press();
        press.down(5, 6);
        press.move(8, 10, 5);
        check(press.consume() && !press.consume(), "长按识别消耗唯一触摸，抬手不能再短按");
        press.down(0, 0);
        press.move(5, 5, 6);
        press.move(0, 0, 6);
        check(!press.consume() && !press.consume(), "超过触摸阈值后移回也不弹菜单或上屏");
        press.down(1, 1);
        press.cancel();
        check(!press.consume(), "滚动拦截或多点取消后不提交");
        press.down(2, 2);
        check(press.consume(), "新一轮短按仅提交一次");
        SharedPreferences store = ime.getSharedPreferences(LocalTexts.PHRASES, 0);
        store.edit().clear().putInt("count", 3).putString("text0", "同文").putString("abbr0", "aa")
                .putString("text1", "中间").putString("text2", "同文").putString("abbr2", "bb").apply();
        tap("常用语");
        act(MENU, 2);
        TextPanel old = Keyboard.panel;
        LocalTexts.Phrases.Entry item = old.phrase(2);
        check(Arrays.equals(old.actions(), new TextPanel.Action[]{EDIT, UP, DOWN, DELETE})
                && old.enabled(UP) && !old.enabled(DOWN), "常用语四项菜单末条禁用下移");
        int writes = store.writes;
        act(DOWN, 2);
        act(UP, 2);
        check(Keyboard.panel.selected(1) && Keyboard.panel.phrase(1) == item && store.writes == writes + 1
                && new LocalTexts.Phrases(store).abbr(1).equals("bb"), "一次上移一位且落盘，越界不写入");
        Keyboard.actions.click(old, UP, 2);
        act(UP, 1);
        act(UP, 0);
        check(Keyboard.panel.selected(0) && !Keyboard.panel.enabled(UP) && Keyboard.panel.enabled(DOWN)
                && Keyboard.panel.phrase(0) == item && store.writes == writes + 2, "连移至首条菜单跟随身份且首条禁用上移");
        act(DOWN, 0);
        act(DOWN, 1);
        check(Keyboard.panel.selected(2) && Keyboard.panel.phrase(2) == item && !Keyboard.panel.enabled(DOWN)
                && new LocalTexts.Phrases(store).abbr(2).equals("bb"), "连续下移回末位，重载仍保留缩写和顺序");
        act(CLOSE, 2);
        act(SELECT, 2);
        check("同文".contentEquals(ime.text) && Keyboard.panel.phrase(2) == item && store.writes == writes + 4,
                "关闭菜单短按上屏，常用语不按使用排序");
        act(MENU, 2);
        act(UP, 2);
        act(EDIT, 1);
        Keyboard.finishEdit.accept("编辑后");
        check("编辑后".equals(Keyboard.panel.text(1)) && "同文".equals(Keyboard.panel.text(0)),
                "同文条目移动后编辑命中原对象");
        tap("常用语");
    }

    private static void begin() {
        ime.text.setLength(0);
        open(7, false);
        tap("6", "4", "分词", "4", "2", "6");
        EngineWorker.deliver("你", "你好");
        tap("词/你");
    }

    private static void ready() {
        begin();
        EngineWorker.deliver("好", "郝");
        tap("词/郝");
    }

    private static void sentences() {
        int commits = ime.commitAttempts;
        begin();
        check("你".equals(Keyboard.staged) && "426".equals(Keyboard.raw) && ime.commitAttempts == commits,
                "首段暂存不请求宿主，余码继续查询");
        EngineWorker.deliver("郝");
        tap("空格");
        check("你郝".contentEquals(ime.text) && Keyboard.staged.isEmpty()
                && ime.commitAttempts == commits + 1 && data.size() == 0,
                "空格选完末段立即上屏一次，学习仍等回删窗口结束");
        tap("退格");
        check(ime.text.length() == 0 && "64'426".equals(Keyboard.raw) && data.size() == 0, "无联想时上屏后立即退格恢复原码并撤销整句学习");
        begin();
        tap("退格");
        check(Keyboard.staged.isEmpty() && "64'426".equals(Keyboard.raw), "退完恢复分词符和原始按键");
        EngineWorker.deliver("你好");
        tap("词/你好");
        check("你好".contentEquals(ime.text) && ime.commitAttempts == commits + 2, "一次选完仍直接上屏一次");
        begin();
        tap("清空");
        check(Keyboard.staged.isEmpty() && Keyboard.raw.isEmpty() && ime.text.length() == 0, "仍有余码时可以清空已选段");
        begin();
        tap("6", "4");
        check("42664".equals(Keyboard.raw) && "你".equals(Keyboard.staged), "待选余码继续接收九键数字");
        tap("。");
        EngineWorker.deliver("好");
        check(ime.text.length() == 0 && "你好".equals(Keyboard.staged) && "64".equals(Keyboard.raw),
                "标点异步补齐中间段时没有提前上屏");
        EngineWorker.deliver("你");
        check("你好你。".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.staged.isEmpty(),
                "标点按首选补齐所有剩余段再提交整句和标点");
        check(data.count("你好你\t6442664") == 1 && data.count("你\tni") == 0, "标点补齐只学整句一次，标点和前段不单记");
        data.clear();
        ready();
        tap("，");
        check("你郝，".contentEquals(ime.text) && data.count("你郝\t64426") == 1, "自动上屏后按标点只追加标点并确认学习");
        data.clear();
        ime.rejectCommit = true;
        ready();
        ime.rejectCommit = false;
        check("你郝".equals(Keyboard.staged) && ime.text.length() == 0 && data.size() == 0, "宿主拒收整句仍允许重试");
        tap("词/你郝", "退格");
        check(ime.text.length() == 0 && "64'426".equals(Keyboard.raw) && data.size() == 0, "上屏后立即恢复整句原拼音且撤销待确认学习");
    }

    private static void boundaries() {
        begin();
        ime.onWindowHidden();
        ime.onFinishInputView(false);
        tap("词/好", "空格");
        check(ime.text.length() == 0, "隐藏期间残留选词事件不执行");
        open(7, true);
        check("你".equals(Keyboard.staged) && "426".equals(Keyboard.raw), "同框暂时隐藏再开保留已选段和余码");
        EngineWorker.deliver("好", "郝");
        tap("词/郝");
        Configuration config = new Configuration();
        config.orientation = Configuration.ORIENTATION_LANDSCAPE;
        ime.onConfigurationChanged(config);
        ime.onCreateInputView();
        open(7, true);
        check("你郝".contentEquals(ime.text) && Keyboard.staged.isEmpty(), "旋转并重建视图不重提已上屏整句");
        int commits = ime.commitAttempts;
        open(8, true);
        check("你郝".contentEquals(ime.text) && ime.commitAttempts == commits && Keyboard.staged.isEmpty(),
                "同包不同字段切换不重提旧整句，新框组合为空");
        begin();
        open(8, false);
        check(ime.text.length() == 0 && Keyboard.staged.isEmpty() && Keyboard.raw.isEmpty(),
                "切换输入框取消不完整分段");
        ready();
        ime.onFinishInputView(true);
        ime.onFinishInput();
        check("你郝".contentEquals(ime.text), "结束视图及结束输入连续回调只提交一次");
        begin();
        ime.onFinishInput();
        check(ime.text.length() == 0, "单独结束输入丢弃未完成组合");
        ready();
        ime.onFinishInput();
        check("你郝".contentEquals(ime.text), "单独结束输入不重提已完成整句");
        ime.rejectCommit = true;
        ready();
        ime.onFinishInput();
        ime.rejectCommit = false;
        check(ime.text.length() == 0 && Keyboard.feedback.contains("未接收整句"), "结束时旧框拒收会提示且不改投新框");
        data.clear();
    }

    private static void learning() throws Exception {
        check(InputSettings.THRESHOLD.read(settings) == 1, "新安装默认门槛一");
        begin();
        settle();
        check(data.size() == 0 && ime.text.length() == 0, "余码未选完超过四秒仍不计");
        EngineWorker.deliver("好", "郝");
        tap("词/郝");
        settle();
        String key = "你郝\t64426";
        check(data.count(key) == 1 && data.count("你\tni") == 0 && data.count("郝\thao") == 0,
                "末段点选后整句同码计一次且不拆段");
        beginLookup();
        EngineWorker.deliver("你好", "你");
        check(Keyboard.shown[1].equals("你郝") && Collections.frequency(Arrays.asList(Keyboard.shown), "你郝") == 1,
                "一次学习同码词靠前，自动造词与词频只占一个位置");
        tap("候选切换");
        check(Collections.frequency(Keyboard.expandedWords, "你郝") == 1, "整句在展开候选中去重");
        beginLookup();
        EngineWorker.deliver();
        check(Keyboard.shown[0].equals("你郝"), "引擎未返回任何词仍可召回整句");
        tap("空格");
        settle();
        check(data.count(key) == 2, "引擎外召回的整句再次上屏沿用同码计数");
        byte[] saved = data.serialize(true, 5, 1);
        data.clear();
        data.deserialize(saved);
        check(data.count(key) == 2, "整句计数随学习分区恢复");
        data.clear();
        data.add("你郝\tni hao");
        ready();
        settle();
        check(data.count("你郝\tni hao") == 2 && data.size() == 1, "同码整句复用旧拼音词频，不拆分或双计");
        data.clear();
        beginLookup();
        EngineWorker.deliver("你好");
        tap("空格");
        settle();
        check(data.count("你好\tni hao") == 1 && data.size() == 1, "一次空格直出完整首选也记录一次");
        data.clear();
        open(7, false);
        ime.text.setLength(0);
        composeLong(new String[]{"海鸥核问题", "海鸥"});
        tap("词/海鸥核问题");
        settle();
        check("海鸥核问题".contentEquals(ime.text) && data.size() == 1
                && data.entries().get(0).digits.equals("424684393684"), "一次选完长候选按原键记录一条");
        data.clear();
        longSentences();
        check(WordFrequency.selectionKey("你郝", "6".repeat(96), null) != null
                && WordFrequency.selectionKey("你郝", "6".repeat(97), null) == null
                && !WordFrequency.valid("你郝\t" + "6".repeat(97)), "整句学习和存储校验都以九十六键为限");
        begin();
        for (int i = 0; i < 100; i++) tap("6");
        check(Keyboard.raw.length() == 94, "分段后按累计九十六键限制组合");
        tap("清空");
        InputSettings.THRESHOLD.save(settings, "7");
        open(7, false);
        check(InputSettings.THRESHOLD.read(settings) == 7, "已设置的学习门槛跨输入会话保留");
    }

    private static void longSentences() {
        String sentence = "我想知道你今天到底吃了没有";
        String digits = "96942649443266454684263263424453634968";
        String key = sentence + "\t" + digits;
        CorrectionServiceChecks.enter(digits);
        int commits = ime.commitAttempts;
        EngineWorker.deliver("我");
        tap("词/我");
        EngineWorker.deliver(sentence.substring(1));
        tap("空格");
        check(sentence.contentEquals(ime.text) && Keyboard.staged.isEmpty()
                && ime.commitAttempts == commits + 1 && data.size() == 0,
                "十三字分段选完立即上屏一次，未提前计数");
        settle();
        check(sentence.contentEquals(ime.text) && ime.commitAttempts == commits + 1,
                "十三字分段整句只提交宿主一次");
        check(data.size() == 1 && data.count(key) == 1, "十三字按原键记一次，不拆词、不另造词");
        CorrectionServiceChecks.enter(digits);
        EngineWorker.deliver("我", "窝");
        check(Keyboard.shown.length >= 3 && "我".equals(Keyboard.shown[0]) && sentence.equals(Keyboard.shown[1]),
                "一次上屏后同码补入十三字整句，保留原首选并排在第二位");
        tap("词/" + sentence);
        settle();
        check(sentence.contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.count(key) == 2,
                "召回的长句再次上屏消费完整原码并沿用计数");
        data.clear();
        for (int n : new int[]{64, 65}) {
            String word = "啊".repeat(n), code = "2".repeat(n);
            CorrectionServiceChecks.enter(code);
            EngineWorker.deliver(word);
            tap("词/" + word);
            settle();
            check(word.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "一次选完直接上屏全文 #" + n);
            if (n == 64) {
                check(data.size() == 1 && data.count(word + "\t" + code) == 1, "六十四字直接上屏计一次");
                CorrectionServiceChecks.enter(code);
                EngineWorker.deliver();
                check(Keyboard.shown.length == 1 && word.equals(Keyboard.shown[0]), "引擎无候选时同码召回六十四字整句");
                tap("清空");
                data.clear();
            } else {
                check(data.size() == 0 && !WordFrequency.valid(word + "\t" + code), "六十五字不学习也不截断存储");
            }
        }
    }

    private static void beginLookup() {
        open(7, false);
        tap("6", "4", "4", "2", "6");
    }
}
