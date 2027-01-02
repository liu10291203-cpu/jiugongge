package app.jiugong.ime;

import android.view.KeyEvent;
import android.view.inputmethod.EditorInfo;
import java.util.Arrays;
import static android.text.InputType.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;
import static app.jiugong.ime.ServiceTest.*;

/** Check the actual reading, the consumed range, and effects on the editor independently. */
final class Build058Checks {
    static void run() {
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, true).apply();
        readings();
        syllableOrder();
        stripDigits();
        uppercaseLetters();
        uppercasePinyin();
        token(false);
        token(true);
        String alphabet = "abcdefghijklmnopqrstuvwxyz";
        enter("22233344455566677778889999");
        for (char ch : alphabet.toCharArray()) {
            if (!Keyboard.syllables.contains(String.valueOf(ch))) throw new AssertionError("缺字母 " + ch);
            tap("音/" + ch);
        }
        check(Keyboard.allLocked && Keyboard.locks == 26, "26 个字母逐位可选，各消费原码一键");
        confirm(alphabet, "逐个选单字母无需词典或候选，回车原样输入");
        check(data.count(alphabet) == 1 && data.count("token") == 2 && data.count("这是\tzhe shi") == 0,
                "回车只学实际字母段，点首选「这是」不计");
        data.add("token");
        lookup("86536");
        check(Arrays.asList(Keyboard.shown).contains("token"), "原键串可召回已学英文");
        choose("8");
        check(!Arrays.asList(Keyboard.shown).contains("token"), "数字锁占用一键，原整串学习词不能覆盖它");
        data.clear();
        remaining(data);
        actions();
        data.clear();
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, false).apply();
        fresh();
    }

    private static void confirm(String expected, String name) {
        int actions = ime.editorActions, enters = ime.enters, queries = EngineWorker.queries;
        tap("回车");
        settle();
        check(expected.contentEquals(ime.text) && ime.editorActions == actions && ime.enters == enters
                && queries == EngineWorker.queries && EngineWorker.pending == null
                && Keyboard.raw.isEmpty() && Keyboard.display.isEmpty() && Keyboard.locks == 0
                && Keyboard.shown.length == 0 && Keyboard.suggestions.length == 0 && !Keyboard.box.expanded(), name);
    }

    private static void syllableOrder() {
        for (boolean expanded : new boolean[]{false, true}) {
            lookup("644262");
            choose("ni");
            choose("hao");
            if (expanded) tap("候选切换");
            String letters = "a b c 2 A B C";
            String matched = "ai bi ci " + letters;
            check(Keyboard.box.expanded() == expanded && "ni'hao'a".equals(Keyboard.display)
                    && letters.equals(String.join(" ", Keyboard.syllables)), "末段 2 有两组字母和中间的 2，展开=" + expanded);
            choose("a");
            check(Keyboard.allLocked && "ni'hao'a".equals(Keyboard.display), "末段可锁 a，展开=" + expanded);
            tap("解锁/2");
            finishLookup();
            check("ni'hao'2".equals(Keyboard.raw) && letters.equals(String.join(" ", Keyboard.syllables)),
                    "解锁 a 恢复单键字母和数字，展开=" + expanded);
            tap("4");
            finishLookup();
            check("ni'hao'24".equals(Keyboard.raw) && matched.equals(String.join(" ", Keyboard.syllables)),
                    "续输 4 才出现 ai、bi、ci，展开=" + expanded);
            choose("ai");
            check(Keyboard.allLocked && "ni'hao'ai".equals(Keyboard.display), "末段 24 可锁 ai，展开=" + expanded);
            tap("解锁/2");
            finishLookup();
            check("ni'hao'24".equals(Keyboard.raw) && matched.equals(String.join(" ", Keyboard.syllables)),
                    "解锁 ai 恢复 24 的九项，展开=" + expanded);
            lookup("24");
            if (expanded) tap("候选切换");
            tap("退格");
            finishLookup();
            check("2".equals(Keyboard.raw) && letters.equals(String.join(" ", Keyboard.syllables)),
                    "无锁的 24 删回 2 只剩字母和数字，展开=" + expanded);
        }
        for (String[] sample : new String[][]{
                {"64", "你", "ni", "mi ni", "m n o 6 M N O"},
                {"744", "是", "shi", "shi pi qi ri si", "p q r s 7 P Q R S"},
                {"746", "亲", "qin", "pin qin pi qi ri si", "p q r s 7 P Q R S"},
                {"24", "比", "bi", "ai bi ci", "a b c 2 A B C"},
                {"9434", "这", "zhe", "xie zhe xi yi zi zhei", "w x y z 9 W X Y Z"}}) {
            lookup(sample[0]);
            String expected = sample[3] + " " + sample[4];
            check(expected.equals(String.join(" ", Keyboard.syllables)),
                    sample[0] + " 折叠左列完整音节、大小写和数字顺序");
            tap("候选切换");
            check(Keyboard.box.expanded() && sample[1].equals(Keyboard.shown[0])
                    && sample[2].equals(Keyboard.display), sample[0] + " 展开保留原首选和主读音");
            check(expected.equals(String.join(" ", Keyboard.syllables)),
                    sample[0] + " 展开左列完整顺序与折叠时相同");
            tap("空格");
            check(Keyboard.raw.isEmpty() ? sample[1].contentEquals(ime.text) : sample[1].equals(Keyboard.staged) && ime.text.length() == 0, sample[0] + " 空格仍选原首选");
        }
        lookup("64");
        check(Arrays.asList(Keyboard.shown).containsAll(Arrays.asList("那个", "嗯")), "64 折叠候选保留那个和嗯");
        tap("词/那个");
        check("那个".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "64 简拼那个消耗两键");
        lookup("64");
        tap("词/嗯");
        check(ime.text.length() == 0 && "嗯".equals(Keyboard.staged) && "4".equals(Keyboard.raw), "64 折叠点嗯仍按 n 消耗一键");
        lookup("64");
        tap("候选切换");
        CandidatePanel.Item ng = Keyboard.expandedItems.stream()
                .filter(item -> "嗯".equals(item.word) && item.end == 2).findFirst()
                .orElseThrow(() -> new AssertionError("64 展开缺少两键的嗯"));
        tap(ng.action());
        check("嗯".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "64 展开点 ng 的嗯仍消耗两键");
    }

    static void stripDigits() {
        lookup("46");
        for (boolean expanded : new boolean[]{false, true}) {
            if (expanded) tap("候选切换");
            check(Keyboard.box.expanded() == expanded && Keyboard.syllables.equals(stripItems("g h i 4 G H I"))
                    && EngineWorker.request.expansionOptions().contains("hm"), "46 左列隐藏 hm，补查保留，展开=" + expanded);
        }
        for (char ch = '2'; ch <= '9'; ch++) {
            String digit = String.valueOf(ch);
            lookup(digit);
            if (ch % 2 == 1) tap("候选切换");
            String letters = InitialFallback.letters(ch);
            java.util.List<String> expected = Arrays.asList((letters + ch + letters.toUpperCase(java.util.Locale.ROOT)).split(""));
            check(Keyboard.syllables.equals(expected), "单键只列小写、本键数字和大写 " + digit);
            choose(digit);
            check(Keyboard.allLocked && digit.equals(Keyboard.display) && Keyboard.shown.length == 0
                    && Keyboard.syllables.equals(Arrays.asList(digit)) && ime.text.length() == 0,
                    "左列逐位锁数字，不把数字当拼音查询 " + digit);
            tap("解锁/0");
            check(digit.equals(Keyboard.raw) && Keyboard.locks == 0 && Keyboard.syllables.equals(expected),
                    "数字锁按原位解锁 " + digit);
        }
        lookup("5");
        choose("5");
        confirm("5", "单键点 5 并确认，只上屏数字 5");
        lookup("7234567892");
        choose("P");
        for (String digit : "23456789".split("")) choose(digit);
        choose("b");
        check(Keyboard.allLocked && Keyboard.locks == 10, "大小写与本键数字各耗一位");
        ime.rejectCommit = true;
        tap("回车");
        ime.rejectCommit = false;
        check(Keyboard.locks == 10 && ime.text.length() == 0, "宿主拒收数字混输保留组合");
        confirm("P23456789b", "确认只去掉分隔符，大小写和数字原样上屏一次");

        lookup("8");
        choose("8");
        tap("6","4","4","2","6");
        finishLookup();
        check("8'ni'hao".equals(Keyboard.display) && "你好".equals(Keyboard.shown[0]),
                "锁数字 8 再打 64426，首选及读音正常");
        tap("空格");
        check("8你好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "空格一次提交数字与首选");

        lookup("864426");
        choose("8");
        tap("0");
        check("8你好0".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "右列 0 触发首选上屏时保留左列数字锁");

        lookup("778644267");
        tap("候选切换");
        choose("P");
        choose("7");
        choose("8");
        check("P'7'8'644267".equals(Keyboard.raw) && Keyboard.locks == 3
                && Arrays.asList(Keyboard.shown).contains("你好"), "展开连续混锁后按余码出候选");
        tap("词/你好");
        check(ime.text.length() == 0 && "P78你好".equals(Keyboard.staged) && "7".equals(Keyboard.raw) && Keyboard.locks == 0,
                "数字与大写按锁定次序随词暂存，保留未消费尾键");

        lookup("649426");
        choose("ni");
        choose("9");
        check("ni'9'hao".equals(Keyboard.display) && Arrays.asList(Keyboard.shown).contains("你好"),
                "已锁音节和后续拼音之间插入数字仍可选词");
        tap("词/你好");
        check("你9好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "数字按原位置上屏");
        lookup("649426");
        choose("ni");
        choose("9");
        tap("词/你");
        check(ime.text.length() == 0 && "你".equals(Keyboard.staged) && "9'426".equals(Keyboard.raw) && Keyboard.locks == 1,
                "先选前一个字时，后面的数字锁留在组合中");
        finishLookup();
        tap("词/好");
        check("你9好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "余码选词时数字只提交一次");
    }

    private static void uppercaseLetters() {
        enter("7");
        tap("音/A", "锁字母/PP");
        check("7".equals(Keyboard.raw) && Keyboard.locks == 0, "拒绝异键大写和多字符锁");
        tap("音/P");
        check(Keyboard.allLocked && "P".equals(Keyboard.display)
                && Keyboard.syllables.equals(Arrays.asList("P")), "点大写只锁一位，显示原字母供解锁");
        tap("解锁/0");
        check("7".equals(Keyboard.raw) && Keyboard.locks == 0, "大写解锁恢复原键");
        choose("S");
        confirm("S", "大写经真实查询和确认后原样上屏");

        lookup("746");
        tap("候选切换");
        choose("P");
        check("P'46".equals(Keyboard.raw) && Keyboard.locks == 1 && ime.text.length() == 0
                && Keyboard.syllables.contains("I"), "展开点大写保留余码并切换到下一键的字母列");
        choose("i");
        choose("N");
        check(Keyboard.allLocked && Keyboard.syllables.equals(Arrays.asList("P", "i", "N")),
                "全锁保留大小写和位置顺序");
        confirm("PiN", "混合大小写确认只去分隔符");

        lookup("55555");
        choose("K");
        check("K'5555".equals(Keyboard.raw) && Keyboard.locks == 1, "兜底点大写锁首位并保留四位");
        tap("重输");
    }

    private static void uppercasePinyin() {
        lookup("7");
        choose("P");
        tap("6", "4", "4", "2", "6");
        finishLookup();
        check("P'ni'hao".equals(Keyboard.display) && Keyboard.shown.length > 0
                && "你好".equals(Keyboard.shown[0]), "锁 P 后续打 64426 保留前缀，首选你好");
        tap("词/你好");
        check("P你好".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.locks == 0,
                "点你好连同 P 一起上屏并消费全部原码和锁");
        lookup("7");
        choose("P");
        tap("6", "4", "4", "2", "6", "7");
        finishLookup();
        tap("词/你好");
        check(ime.text.length() == 0 && "P你好".equals(Keyboard.staged) && "7".equals(Keyboard.raw) && Keyboard.locks == 0,
                "锁 P 选中文候选后只消费匹配前缀，余码仍可继续输入");
    }

    private static void readings() {
        lookup("64426");
        check("ni'hao".equals(Keyboard.display) && "你好".equals(Keyboard.shown[0]), "纯拼音完整首选仍为你好");
        confirm("nihao", "回车整串拼音去分隔符，不选首选也不重查");
        tap("退格");
        check("niha".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "纯字母后退格删一位且无恢复");
        lookup("64426");
        tap("空格");
        check("你好".contentEquals(ime.text), "同一整串空格仍选首选");
        lookup("99");
        check("现在".equals(Keyboard.shown[0]) && "x'z".equals(Keyboard.display), "简拼词按实际读音显示首字母");
        confirm("xz", "简拼回车保留首字母");
        lookup("6455");
        check("你看看".equals(Keyboard.shown[0]) && "ni'k'k".equals(Keyboard.display),
                "混拼整词优先于只消费两键的单字");
        confirm("nikk", "混拼回车保留实际输入的全音节和首字母");
        lookup("6455");
        tap("空格");
        check("你看看".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "混拼空格上屏消费四键");
        lookup("6455");
        tap("候选切换");
        check("你看看".equals(Keyboard.expandedWords.get(0)), "混拼展开首项与折叠一致");
        tap("词/你看看");
        check("你看看".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "混拼展开点选整词不留尾码");
        lookup("6455");
        tap("词/你");
        check(ime.text.length() == 0 && "你".equals(Keyboard.staged) && "55".equals(Keyboard.raw), "同码短候选保留未消费的尾码");
        lookup("776946");
        check("拼音".equals(Keyboard.shown[0]) && "q'po'xin".equals(Keyboard.display), "容错保留原串切分");
        confirm("qpoxin", "容错回车不改成纠正词读音");
        lookup("55555");
        tap("音/k");
        confirm("kllll", "兜底改声母后回车去尾撇");
        lookup("55555");
        tap("锁字母/k", "音/j", "音/l", "音/k", "音/j");
        confirm("kjlkj", "兜底长按锁住首字母后可逐位选择");
        enter("7");
        tap("音/shi", "分词", "6", "4", "音/mi", "分词");
        check(Keyboard.locks == 2 && "shi'mi'".equals(Keyboard.display), "补全锁音和手动分词保留栏内原文");
        confirm("shimi", "锁定音节按显示全长上屏，不按数字长度截断");
        enter("86536");
        check("t'o'l'd'o'".equals(Keyboard.display), "回调前显示临时切分");
        confirm("toldo", "回车直接取当时屏幕上的切分，取消晚到的查询");
        lookup("86536");
        confirm("tnken", "未锁定歧义取已显示的默认切分");
        enter("64'426");
        EngineWorker.deliver("你");
        confirm("nihao", "首选只覆盖前缀时仍一次上屏完整显示串");
        enter("64'426");
        EngineWorker.pending.show(null, null);
        confirm("nihao", "加载失败没有候选仍可上屏拼音");
        enter("64'426");
        ime.rejectCommit = true;
        tap("回车");
        ime.rejectCommit = false;
        check("64'426".equals(Keyboard.raw) && ime.text.length() == 0, "拒收字母不清空分词和余码");
        confirm("nihao", "重试确认只提交一次");
    }

    static void choose(String value) {
        if (Keyboard.allLocked || !Keyboard.syllables.contains(value))
            throw new AssertionError("左列没有可选的 " + value + " " + Keyboard.syllables);
        tap("音/" + value);
        finishLookup();
    }

    private static void token(boolean mixed) {
        String prefix = mixed ? "这是" : "";
        lookup(mixed ? "94374486536" : "86536");
        if (mixed) {
            choose("zhe");
            choose("shi");
            check("这是".equals(Keyboard.shown[0]), "94374486536 锁定前段后真实候选有「这是」");
            tap("词/这是");
            check(ime.text.length() == 0 && prefix.equals(Keyboard.staged) && "86536".equals(Keyboard.raw) && Keyboard.locks == 0,
                    "点选「这是」暂存汉字，只消费前六键");
            finishLookup();
        }
        check("t'n'ken".equals(Keyboard.display) && Keyboard.syllables.equals(stripItems("t u v 8 T U V")),
                prefix + "86536 正常切分和左列字母、数字");
        if (!mixed) tap("候选切换");
        choose("t");
        choose("o");
        choose("ken");
        check(Keyboard.allLocked && "t'o'ken".equals(Keyboard.display) && ime.text.length() == 0 && prefix.equals(Keyboard.staged),
                prefix + "token 三段全锁且选音未提交");
        confirm(prefix + "token", prefix + "token 精确上屏且状态清空");
        tap("退格");
        check((prefix + "toke").contentEquals(ime.text) && Keyboard.raw.isEmpty(), prefix + "token 退格只删 n");
    }

    private static void remaining(WordFrequency data) {
        lookup("64426");
        tap("词/米");
        check("426".equals(Keyboard.raw) && data.count("米\tmi") == 0, "点选非首选米先待确认");
        tap("退格");
        check(ime.text.length() == 0 && "64426".equals(Keyboard.raw) && data.size() == 0,
                "选字后退格还原整串及原词频");
        finishLookup();
        tap("词/米", "退格", "退格", "6");
        finishLookup();
        tap("词/米");
        settle();
        finishLookup();
        confirm("米hao", "退格重输再选汉字，回车只取未消费的 hao");
        tap("退格");
        check("米ha".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.size() == 1
                && data.count("米\tmi") == 0 && data.count("hao") == 1,
                "回车独立记余段 hao，不学混合词、不重复记米、不恢复选字");
        enter("64'426");
        tap("音/ni", "音/hao", "退格", "音/gao");
        confirm("nigao", "退格解锁重选只保留新音节");
        enter("64'426");
        tap("音/ni", "音/gao");
        EngineWorker.deliver("你");
        tap("词/你");
        check("gao".equals(Keyboard.raw) && Keyboard.allLocked && Keyboard.locks == 1,
                "分词前缀已提交，后段音节锁偏移随前缀和分隔符一起前移");
        confirm("你gao", "部分选字后保留已锁定的后段，不重新按 426 取 hao");
        enter("86536");
        tap("音/t", "重输", "6", "4");
        confirm("ni", "重输丢弃原字母锁和切分");
        enter("64'426");
        tap("空格", "回车");
        EngineWorker.deliver("你");
        check("你hao".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "排队空格部分上屏后回车只取余段");
        enter("64");
        int actions = ime.editorActions, enters = ime.enters;
        tap("空格", "回车");
        EngineWorker.deliver("你");
        check("你".contentEquals(ime.text) && actions == ime.editorActions && enters == ime.enters,
                "回车按下时有组合，排队空格恰好选完也不误发");
    }

    private static void actions() {
        for (int action : new int[]{EditorInfo.IME_FLAG_NO_ENTER_ACTION,
                EditorInfo.IME_ACTION_SEND, EditorInfo.IME_ACTION_SEARCH}) {
            fresh();
            EditorInfo info = new EditorInfo();
            info.inputType = TYPE_CLASS_TEXT;
            info.imeOptions = action;
            ime.onStartInput(info, false);
            ime.onStartInputView(info, false);
            ime.handlesAction = true;
            int actions = ime.editorActions, enters = ime.enters;
            tap("6", "4", "回车", "回车");
            boolean newline = action == EditorInfo.IME_FLAG_NO_ENTER_ACTION;
            check("ni".contentEquals(ime.text) && ime.editorActions == actions + (newline ? 0 : 1)
                    && ime.enters == enters + (newline ? 1 : 0), "连按两次只确认一次、只执行一次宿主动作 " + action);
        }
        fresh();
        birthday();
        check(Keyboard.suggestions.length > 0, "联想透传用例确有候选");
        int actions = ime.editorActions;
        tap("回车");
        check("生日".contentEquals(ime.text) && ime.editorActions == actions + 1
                && Keyboard.suggestions.length == 0, "仅联想时回车照常透传");
        for (int code : new int[]{KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER}) {
            enter("64426");
            actions = ime.editorActions;
            int enters = ime.enters;
            boolean consumed = true;
            for (int i = 0; i < 12; i++)
                consumed &= ime.onKeyDown(code, new KeyEvent(1, i+1, KeyEvent.ACTION_DOWN, code, i, 0));
            consumed &= ime.onKeyUp(code, new KeyEvent(1, 20, KeyEvent.ACTION_UP, code, 0, 0));
            check(consumed && "nihao".contentEquals(ime.text) && actions == ime.editorActions && enters == ime.enters,
                    "长按含 11 个重复事件和松开只确认一次 " + code);
            check(!ime.onKeyDown(code, new KeyEvent(21, 21, KeyEvent.ACTION_DOWN, code, 0, 0))
                    && !ime.onKeyUp(code, new KeyEvent(21, 22, KeyEvent.ACTION_UP, code, 0, 0)),
                    "松开后新按键无组合交回宿主 " + code);
        }
        fresh();
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD);
        actions = ime.editorActions;
        int queries = EngineWorker.queries;
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        int size = data.size();
        tap("中文", "a", "音/t", "锁字母/t", "回车");
        check("a".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.shown.length == 0
                && ime.editorActions == actions + 1 && EngineWorker.queries == queries && data.size() == size,
                "密码直输框忽略选音和锁字母，英文直接输入、回车走宿主、不学习");
        ime.handlesAction = false;
    }
}
