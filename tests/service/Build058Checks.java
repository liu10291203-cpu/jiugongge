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
            check(prefix.contentEquals(ime.text) && "86536".equals(Keyboard.raw) && Keyboard.locks == 0,
                    "点选「这是」已提交汉字，只消费前六键");
            finishLookup();
        }
        check("t'n'ken".equals(Keyboard.display) && Keyboard.syllables.equals(Arrays.asList("t","u","v")),
                prefix + "86536 正常切分和左列字母");
        if (!mixed) tap("候选切换");
        choose("t");
        choose("o");
        choose("ken");
        check(Keyboard.allLocked && "t'o'ken".equals(Keyboard.display) && prefix.contentEquals(ime.text),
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
        check("米ha".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.size() == 2
                && data.count("米\tmi") == 1 && data.count("hao") == 1,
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
