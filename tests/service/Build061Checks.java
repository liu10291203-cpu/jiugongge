package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static android.text.InputType.TYPE_CLASS_TEXT;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.finishLookup;

final class Build061Checks {
    private static final String[] BASE = {"干嘛", "干吗", "号码", "好吗"};
    private static final String[] CONTEXT = {"号码", "干嘛", "干吗", "好吗"};

    private static void type(String digits) {
        for (char digit : digits.toCharArray()) tap(String.valueOf(digit));
    }

    private static void phone() {
        fresh();
        type("746854");
        EngineWorker.deliver("手机");
        tap("词/手机");
    }

    private static void query() {
        type("42662");
        EngineWorker.deliver(BASE);
    }

    private static boolean order(String... expected) {
        // These full Chinese matches now also have shorter English actions after them.
        List<String> words = new ArrayList<>(Arrays.asList(expected));
        if ("42662".equals(Keyboard.raw)) Collections.addAll(words, "IBM", "ibm", "Ibm", "icon", "ha", "ham");
        if ("945426".equals(Keyboard.raw)) words.add("wiki");
        return Arrays.asList(Keyboard.shown).equals(words);
    }

    static void run() {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        query();
        check(order(BASE), "无前词逐项保留原候选顺序");
        phone();
        ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        query();
        check(order(CONTEXT), "点选手机后号码升首选，其他候选不变");
        EngineWorker.deliverMore(Rime::lookup);
        tap("候选切换");
        check(Keyboard.shown[0].equals("号码") && Keyboard.expandedWords.get(0).equals("号码"),
                "异步补查后折叠与展开首选一致");
        tap("候选切换", "空格");
        check("手机号码".contentEquals(ime.text), "空格上屏上下文首选");
        phone();
        type("42662");
        finishLookup();
        check(Keyboard.shown[0].equals("号码"), "真实 Rime 手机后输入 42662 首选号码");
        fresh();
        type("468624746854");
        EngineWorker.deliver("购买手机");
        tap("空格");
        query();
        check(order(CONTEXT), "整句购买手机按末词手机匹配");
        fresh();
        type("74685442662");
        EngineWorker.deliver("手机");
        tap("词/手机");
        EngineWorker.deliver(BASE);
        check(ime.text.length() == 0 && order(CONTEXT), "分段后余码沿用刚选词的上下文排序");
        fresh();
        type("9446364");
        EngineWorker.deliver("智能");
        tap("词/智能", "联想/手机");
        query();
        check("智能手机".contentEquals(ime.text) && order(CONTEXT), "点联想后缀以新上屏的手机作为前词");
        phone();
        tap("重输");
        query();
        check(order(CONTEXT), "只收起联想未动光标，前词仍可用于排序");
        phone();
        tap("，");
        query();
        check(order(BASE), "标点上屏清上下文");
        phone();
        start(TYPE_CLASS_TEXT);
        query();
        check(order(BASE), "同一连接切换普通输入框也清上下文");
        phone();
        query();
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        check(order(BASE), "候选已显示后移光标立即撤销上下文排序");
        phone();
        type("42662");
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        EngineWorker.deliver(BASE);
        check(order(BASE), "异步候选未返回时移光标，旧前词不参与回调排序");
        phone();
        ime.onUpdateSelection(2, 2, 0, 2, -1, -1);
        ime.onUpdateSelection(0, 2, 2, 2, -1, -1);
        query();
        check(order(BASE), "选区恢复原位置不复活前词");
        phone();
        tap("退格", "退格", "退格");
        query();
        check(ime.text.length() == 0 && order(BASE), "删除至句首不再使用前词");
        phone();
        ime.replaceConnection();
        query();
        check(order(BASE), "输入连接替换不沿用前词");
        phone();
        tap(SpaceSwipe.LEFT, SpaceSwipe.RIGHT);
        query();
        check(order(BASE), "键盘左右移回原位也不复活前词");
        phone();
        ime.unknownCursor = true;
        query();
        ime.unknownCursor = false;
        check(order(BASE), "光标位置不可核实不重排");
        phone();
        ime.noContext = true;
        query();
        ime.noContext = false;
        check(order(BASE), "编辑器拒绝核对前词时保留原顺序");
        phone();
        ime.unsupportedContext = true;
        query();
        ime.unsupportedContext = false;
        check(order(BASE), "编辑器不支持读取光标前文本时安全回到自然序");
        phone();
        ime.text.replace(0, 2, "购买");
        query();
        check(order(BASE), "编辑器原位替换前词不沿用旧信号");
        fresh();
        type("746854");
        EngineWorker.deliver("手机");
        ime.rejectCommit = true;
        tap("词/手机");
        ime.rejectCommit = false;
        for (int count = 0; count < 6; count++) tap("退格");
        query();
        check(ime.text.length() == 0 && order(BASE), "上屏失败不记前词");
        fresh();
        type("4266");
        EngineWorker.deliver(BASE);
        String[] noContext = Keyboard.shown.clone();
        phone();
        type("4266");
        EngineWorker.deliver(BASE);
        check(order(noContext) && Arrays.asList(noContext).containsAll(Arrays.asList(BASE))
                && EngineWorker.request.isInitialWord("号码") && !EngineWorker.request.fullWord("号码"),
                "hao'm 自然命中号码，前词不改变未完整拼音的排序");
        phone();
        tap("4", "2", "6", "分词", "6");
        EngineWorker.deliver(BASE);
        check(order(BASE), "手动分词后未输完整音节，号码不凭前词抢首选");
        phone();
        type("42662");
        EngineWorker.deliver("好吗", "干嘛", "干吗");
        check(order("好吗", "干嘛", "干吗"), "联想后缀不在候选中不新增也不改序");
        fresh();
        type("43736");
        EngineWorker.deliver("个人");
        tap("词/个人");
        type("945426");
        EngineWorker.deliver("一起", "资料", "意见");
        check(order("一起", "资料", "意见"), "个人资料与个人意见同码双命中不改序");
        priorities();
        missingKey();
    }

    private static void missingKey() {
        String shortened = "5426844664936";
        CorrectionServiceChecks.lookup(shortened);
        check(EngineWorker.primary.length > 0 && EngineWorker.primary[0].equals(Keyboard.shown[0])
                && !Arrays.asList(Keyboard.shown).contains("简体中文"), "长码补位不抢精确首选、不插入折叠栏");
        tap("候选切换");
        int index = Keyboard.expandedWords.indexOf("简体中文");
        check(index >= 0 && index == Keyboard.expandedWords.lastIndexOf("简体中文"), "长码漏打词只在展开栏出现一次");
        tap(Keyboard.expandedItems.get(index).action());
        check("简体中文".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开长码补位词一次消费全部原码");
        tap("退格");
        check(ime.text.length() == 0 && shortened.equals(Keyboard.raw), "长码补位词撤销恢复漏打原码而非纠正码");
        check(EngineWorker.request.lastWord("无法切分的组合句") == null, "无法核实末词时不将整句保留为上文");
    }

    private static void priorities() {
        SharedPreferences custom = ime.getSharedPreferences("candidate_pins", 0);
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        phone();
        query();
        tap("置顶/好吗");
        check(order("好吗", "号码", "干嘛", "干吗"), "置顶先于上下文，仍只重排");
        tap("置顶/好吗", "隐藏/号码");
        check(order("干嘛", "干吗", "好吗"), "上下文不能召回隐藏词");
        custom.edit().clear().putString("words_v1", "好嘛\thao ma").apply();
        phone();
        query();
        check(order("好嘛", "号码", "干嘛", "干吗", "好吗"), "全拼自定义词先于上下文");
        custom.edit().clear().apply();
        settings.edit().putBoolean(WordFrequency.ENABLED, true).apply();
        for (int repeat = 0; repeat < 3; repeat++) data.add("好吗\thao ma");
        phone();
        query();
        check(order("好吗", "号码", "干嘛", "干吗"), "已学词先于上下文，未学部分沿用上下文顺序");
        data.clear();
        for (int repeat = 0; repeat < 3; repeat++) data.add("干嘛\tgan ma");
        phone();
        query();
        check(order("干嘛", "号码", "干吗", "好吗"), "已达到学习门槛的自然首选不被上下文覆盖");
        data.clear();
        phone();
        query();
        tap("词/号码");
        settle();
        check(data.count("手机\tshou ji") == 1 && data.count("号码\thao ma") == 1,
                "上下文升首后分开上屏的两个词各计一次");
        data.clear();
        settings.edit().putBoolean(WordFrequency.ENABLED, false).apply();
    }
}
