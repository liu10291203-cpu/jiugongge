package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.inputmethod.EditorInfo;
import java.io.*;
import java.nio.file.*;
import java.util.*;

import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;
import static app.jiugong.ime.Build058Checks.choose;

final class Build059Checks {
    private static WordFrequency data;
    private static SharedPreferences settings, personal;

    static void run() throws Exception {
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        settings = ime.getSharedPreferences("settings", 0);
        personal = ime.getSharedPreferences("candidate_pins", 0);
        enable(true);
        customThreshold();
        InputSettings.THRESHOLD.save(settings, "3");
        threshold();
        privacy();
        manage();
        validation();
        competition();
        upgrade();
        fresh();
        data.clear();
        personal.edit().clear().apply();
        settings.edit().remove(InputSettings.LIMIT).apply();
        enable(false);
    }

    private static void enable(boolean enabled) {
        settings.edit().putBoolean(WordFrequency.ENABLED, enabled).apply();
    }

    private static List<String> bar() { return Arrays.asList(Keyboard.shown); }

    private static void prefix() {
        lookup("94374486536");
        choose("zhe");
        choose("shi");
        tap("词/这是");
        finishLookup();
    }

    private static void spell() {
        choose("t");
        choose("o");
        choose("ken");
    }

    private static void customThreshold() {
        InputSettings.THRESHOLD.save(settings, "1");
        for (int count = 1; count <= 10; count++) {
            lookup("86536");
            spell();
            tap("回车");
            settle();
            lookup("86536");
            check(data.count("token") == count && bar().indexOf("token") == (count == 1 || count == 10 ? 0 : -1),
                    "英文实际确认按一至十次门槛判断 #" + count);
            if (count == 1) {
                InputSettings.THRESHOLD.save(settings, "10");
                check(!bar().contains("token"), "已有英文计数调高到十次立即退出");
            }
        }
        InputSettings.PROMOTIONS.save(settings, "0");
        InputSettings.THRESHOLD.reset(settings);
        check(!bar().contains("token") && data.count("token") == 10,
                "恢复默认门槛不改变零名额和英文累计次数");
        InputSettings.PROMOTIONS.reset(settings);
        check(bar().indexOf("token") == 0, "恢复名额后立即按默认门槛补入英文词");
        data.clear();
    }

    private static void threshold() {
        lookup("86536");
        String[] original = Keyboard.shown;
        tap("空格");
        check(!"token".contentEquals(ime.text), "未学时空格不选 token");
        for (int n = 1; n <= 3; n++) {
            if (n == 2) prefix();
            else lookup("86536");
            spell();
            tap("回车");
            settle();
            check((n == 2 ? "这是token" : "token").contentEquals(ime.text)
                    && data.size() == 1 && data.count("token") == n,
                    "完整与部分选字后回车只学 token 一次 #" + n);
            lookup("86536");
            check(n < 3 ? Arrays.equals(original, Keyboard.shown)
                    : bar().indexOf("token") == 0 && original[0].equals(Keyboard.shown[1]),
                    "86536 满三次才成为首选 #" + n);
        }
        tap("空格");
        check("token".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.count("token") == 3,
                "达标英文第一，空格上屏并消费完整键位");
        lookup("86536");
        tap("置顶/token");
        check(bar().indexOf("token") == 0 && Keyboard.pins.isEmpty(), "单独学得的英文仍不能手工置顶");
        ime.rejectCommit = true;
        tap("词/token");
        ime.rejectCommit = false;
        check(ime.text.length() == 0 && "86536".equals(Keyboard.raw), "英文候选被拒保留余码");
        tap("词/token");
        check("token".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.suggestions.length == 0
                && data.count("token") == 3, "点英文消费全部按键，不联想、不自我强化");
        tap("退格");
        check("toke".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "点英文后退格只删一字母");
        prefix();
        tap("候选切换");
        check(Keyboard.expandedWords.indexOf("token") == 0
                && Collections.frequency(Keyboard.expandedWords, "token") == 1
                && Keyboard.expandedItems.get(0).end == 5, "部分上屏后展开同序、去重、完整消费五键");
        tap(Keyboard.expandedItems.get(0).action());
        check("这是token".contentEquals(ime.text) && Keyboard.raw.isEmpty() && !Keyboard.box.expanded()
                && Keyboard.suggestions.length == 0 && data.size() == 1 && data.count("token") == 3,
                "展开点英文保留前段不学混合词");
        tap("退格");
        check("这是toke".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开点英文无选字恢复");
        for (String code : new String[]{"8653", "865362", "85"}) {
            lookup(code);
            check(!bar().contains("token"), "英文不按前缀、超串或简拼补入 " + code);
        }
        for (int n = 0; n < 3; n++) {
            lookup("64426");
            tap("回车");
            settle();
        }
        lookup("64426");
        check("你好".equals(Keyboard.shown[1]) && bar().indexOf("nihao") == 0 && data.count("nihao") == 3,
                "纯拼音 nihao 也按字面学习");
        lookup("64");
        check(!bar().contains("nihao"), "简拼 64 不触发英文 nihao");
        lookup("64'426");
        tap("候选切换");
        CandidatePanel.Item english = Keyboard.expandedItems.stream().filter(e -> e.word.equals("nihao"))
                .findFirst().orElseThrow();
        tap(english.action());
        check(english.end == 6 && "nihao".contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && data.count("nihao") == 3, "完整键位分词后展开点选连同分隔符一次消费");
    }

    private static void privacy() {
        lookup("64426");
        enable(false);
        check(!bar().contains("nihao"), "关闭学习立即移除英文候选");
        tap("回车");
        settle();
        enable(true);
        lookup("64426");
        check(data.count("nihao") == 3 && bar().contains("nihao"), "关闭不记，重开保留并显示英文");
        for (int type : new int[]{TYPE_CLASS_TEXT, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_NUMBER}) {
            EditorInfo e = new EditorInfo();
            e.inputType = type;
            if (type == TYPE_CLASS_TEXT) e.imeOptions = EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
            ime.onStartInput(e, false);
            ime.onStartInputView(e, false);
            tap("中文", "6", "4", "4", "2", "6");
            if (Keyboard.mode == JiugongService.Mode.PINYIN) finishLookup();
            boolean blocked = !bar().contains("nihao");
            tap("回车");
            settle();
            check(blocked && data.count("nihao") == 3 && data.size() == 2, "受限会话不记不补英文 #" + type);
        }
        fresh();
        ime.clipboard.copy("测试", false);
        tap("剪贴板");
        act(TextPanel.Action.MENU, 0);
        act(TextPanel.Action.EDIT, 0);
        tap("6", "4", "4", "2", "6");
        finishLookup();
        boolean hidden = !bar().contains("nihao");
        tap("回车");
        settle();
        check(hidden && Keyboard.local.text.toString().endsWith("nihao") && data.count("nihao") == 3,
                "本地剪贴板编辑不应用英文学习");
        Keyboard.finishEdit.accept(null);
    }

    private static void manage() {
        lookup("86536");
        data.delete("token");
        check(!bar().contains("token") && data.count("token") == 0 && data.count("nihao") == 3,
                "单删英文立即撤出并清零，保留其他词");
        lookup("86536");
        spell();
        tap("回车");
        settle();
        WordFrequency.Entry entry = data.entries().get(1);
        check("token".equals(entry.word) && entry.count == 1 && entry.reading.isEmpty(),
                "管理列表显示未满三次的英文词与次数");
        data.delete(entry.key);
        check(data.count("token") == 0, "未满三次可单删");
        for (int i = 1; i <= 3; i++) {
            lookup("86536");
            if (bar().contains("token")) throw new AssertionError("单删后提前注入");
            spell();
            tap("回车");
            settle();
        }
        lookup("86536");
        check(bar().indexOf("token") == 0, "单删后重新学习满三次才靠前");
        tap("候选切换", "隐藏/token");
        check(data.count("token") == 0 && !bar().contains("token") && !Keyboard.expandedWords.contains("token"),
                "展开隐藏立即清除学习记录及两栏候选");
        for (int n = 0; n < 3; n++) {
            lookup("86536");
            spell();
            tap("回车");
            settle();
        }
        lookup("86536");
        check(data.count("token") == 0 && !bar().contains("token")
                && new PersonalWords(personal).hidden().size() == 1, "数字编码隐藏后锁音回车三次也不复活");
        PersonalWords words = new PersonalWords(personal);
        words.restore(words.hidden().get(0));
        spell();
        tap("回车");
        settle();
        check(data.count("token") == 1, "手动恢复隐藏后从一次重新计数");
        lookup("64426");
        tap("音/ni", "音/hao", "回车");
        settle();
        check(data.count("nihao") == 4, "补查前按栏内字母计次");
        lookup("64426");
        tap("隐藏/nihao");
        enter("64'426");
        tap("音/ni", "音/hao", "回车");
        settle();
        check(data.count("nihao") == 0, "折叠隐藏后带分词和锁音的即时回车也不计数");
        data.add("米\tmi");
        data.clear();
        check(data.size() == 0 && data.count("token") == 0 && data.count("米\tmi") == 0, "全清同时删除英文和中文");
        personal.edit().clear().apply();
    }

    private static void validation() {
        lookup("86536");
        spell();
        tap("清空");
        lookup("86536");
        spell();
        ime.rejectCommit = true;
        tap("回车");
        settle();
        ime.rejectCommit = false;
        check(data.size() == 0 && "t'o'ken".equals(Keyboard.raw), "取消和拒收回车均不计数");
        tap("回车");
        settle();
        check(data.size() == 1 && data.count("token") == 1, "拒收重试只记成功一次");
        data.clear();
        fresh();
        tap("长按/a", "回车", "长按/A", "长按/b", "回车", "长按/2", "长按/a", "回车");
        settle();
        check(data.size() == 0 && "aAb2a".contentEquals(ime.text), "单字母、大小写混排、带数字回车均不学");
        for (String invalid : new String[]{"", "a", "abc1", "a-b", "a.b", "a b", "Ab", "a\tb", "éa", "a".repeat(33)})
            if (data.add(invalid) != null) throw new AssertionError("误收 " + invalid);
        check(data.size() == 0, "存储层拒绝大小写、数字、符号、空格、非 ASCII 与非法长度");
        for (int n : new int[]{2, 32, 33}) {
            fresh();
            for (int i = 0; i < n; i++) tap("长按/a");
            tap("回车");
            settle();
            check("a".repeat(n).contentEquals(ime.text) && data.count("a".repeat(n)) == (n <= 32 ? 1 : 0),
                    "真实回车英文长度边界 #" + n);
        }
        learn("kjlkj", 3);
        lookup("5555");
        check(!bar().contains("kjlkj"), "中文简拼兜底不按缩短的英文串注入");
        lookup("55555");
        check(bar().indexOf("kjlkj") == 0, "中文只有兜底词时仍按英文实际五键精确匹配");
        data.clear();
    }

    private static void learn(String key, int n) {
        for (int i = 0; i < n; i++) data.add(key);
    }

    private static void competition() {
        learn("nihao", 8);
        learn("你\tni", 7);
        learn("米好\tmi hao", 9);
        learn("mihao", 6);
        learn("nihan", 5);
        learn("米\tmi", 4);
        enter("64426");
        EngineWorker.deliver("你好", "吗");
        List<String> expected = List.of("米好", "nihao", "你", "mihao", "nihan", "米", "你好", "吗");
        check(bar().equals(expected), "中英文整词与单字同池，六条全部排在原生之前");
        tap("候选切换");
        check(Keyboard.expandedWords.subList(0, 6).equals(bar().subList(0, 6))
                && Keyboard.expandedWords.contains("米"), "展开与折叠共享六个已学词和次序");
        InputSettings.saveLimit(settings, "1");
        check(bar().equals(expected) && Keyboard.expandedWords.subList(0, 6).equals(expected.subList(0, 6)),
                "旧设置填一仍显示全部达标词");
        InputSettings.saveLimit(settings, "0");
        check(bar().equals(Arrays.asList("你好", "吗")) && !Keyboard.expandedWords.contains("nihao"),
                "零名额两栏均不补英文或中文");
        tap("回车");
        settle();
        check(data.count("nihao") == 9, "零名额回车仍计英文");
        learn("nihao", 1);
        InputSettings.saveLimit(settings, "1");
        enter("64426");
        EngineWorker.deliver("你好", "你");
        check(bar().equals(List.of("nihao", "米好", "你", "mihao", "nihan", "米", "你好")), "英文次数更高时第一");
        personal.edit().putString("words_v1", "nihao\tni hao").apply();
        enter("64426");
        EngineWorker.deliver("你好", "你");
        tap("候选切换");
        check(bar().get(0).equals("nihao") && bar().get(1).equals("米好")
                && Collections.frequency(bar(), "nihao") == 1 && Collections.frequency(Keyboard.expandedWords, "nihao") == 1,
                "同文自定义保留原身份，两栏去重且不重复补入");
        tap("隐藏/nihao");
        check(!bar().contains("nihao") && data.count("nihao") == 0, "隐藏同文自定义词不会露出学习副本");
        personal.edit().clear().apply();
        learn("nihao", 10);
        enter("64426");
        EngineWorker.deliver("你好", "你", "好");
        tap("置顶/你");
        check(bar().get(0).equals("你") && bar().get(1).equals("nihao"), "置顶受保护，英文不抢首选");
        Composition c = EngineWorker.request;
        String[] base = {"你好", "拟好", "米高", "你"};
        ExpandedCandidates more = ExpandedCandidates.exactGroups(c, base, code -> Associations.EMPTY);
        more.corrections = new String[]{"拟好", "米高"};
        FrequencyRanking ranking = new FrequencyRanking(data, c, more, Collections.emptyList(), base,
                Collections.emptySet(), 1);
        check(Arrays.equals(ranking.folded(), new String[]{"nihao", "米好", "你", "mihao", "nihan", "米", "你好", "拟好", "米高"}),
                "已学全在前，普通和纠错保持相对顺序");
        data.clear();
    }

    private static void upgrade() throws Exception {
        Path dir = Files.createTempDirectory(Path.of("build/test-output/service"), "old-frequency-");
        try (DataOutputStream file = new DataOutputStream(Files.newOutputStream(dir.resolve("frequency.bin")))) {
            file.writeUTF("你\tni"); file.writeInt(13);
            file.writeUTF("你好\tni hao"); file.writeInt(21);
        }
        WordFrequency upgraded = new WordFrequency(dir.toFile());
        upgraded.add("token");
        FrequencyChecks.drain();
        WordFrequency reopened = new WordFrequency(dir.toFile());
        check(reopened.size() == 3 && reopened.count("你\tni") == 13 && reopened.count("你好\tni hao") == 21
                && reopened.count("token") == 1, "旧格式读入、加入英文并原子写回后重开，旧词音与次数不损");
    }
}
