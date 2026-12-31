package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class AbbreviationChecks {
    private static final String BLOCK = "合成甲，\n第二行！\r\n末行。";

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("AbbreviationTest passed=" + count);
    }

    private static void fresh(String... keys) {
        ime.text.setLength(0);
        start(TYPE_CLASS_TEXT);
        tap(keys);
    }

    private static boolean matched() {
        return !Keyboard.abbreviations.isEmpty();
    }

    static void run() throws Exception {
        ime = new JiugongService();
        Map<String,byte[]> assets = ime.getAssets().fixtures;
        assets.put("rime/spellings.tsv", "2\ta\n33\tde\n36\ten\n94\tyi\n".getBytes(UTF_8));
        assets.put("rime/pinyin_simp.dict.yaml", "啊\ta\t5\n恩\ten\t4\n".getBytes(UTF_8));
        byte[] common = new byte[(0xa000 - 0x4e00) / 8];
        Arrays.fill(common, (byte) 0xff);
        assets.put("rime/common-han.bin", common);
        assets.put("associations.tsv", "啊\t合成\n".getBytes(UTF_8));
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, true).apply();
        SharedPreferences store = ime.getSharedPreferences(LocalTexts.PHRASES, 0);
        store.edit().putInt("count", 1).putString("text0", "旧条目").apply();
        ime.onCreate();
        ime.onCreateInputView();
        fresh("3", "9");
        EngineWorker.deliver("原", "次");
        check(!matched() && Arrays.equals(Keyboard.shown, new String[]{"原", "次"}), "无缩写时正常候选逐项不变");
        LocalTexts.Phrases editor = new LocalTexts.Phrases(store);
        editor.add(BLOCK, "dz");
        editor.add("合成乙", "dy");
        editor.add("合成丙", "dz");
        editor.add("sample", "en");
        fresh("3");
        check(!matched(), "缩写只打一半不匹配");
        tap("9");
        check(Keyboard.abbreviations.size() == 3 && Keyboard.abbreviations.get(0).text.equals(BLOCK)
                && Keyboard.abbreviations.get(1).text.equals("合成乙") && Keyboard.abbreviations.get(2).text.equals("合成丙"),
                "管理页修改后重开即时生效，39 同缩写及同按键多条按管理顺序出现");
        LocalTexts.Phrases.Entry old = Keyboard.abbreviations.get(0);
        tap("2");
        Keyboard.chooseAbbreviation.accept(old);
        check(!matched() && ime.text.length() == 0, "打过头消失，过期点选不提交");
        tap("退格");
        check(Keyboard.abbreviations.size() == 3, "退格回到精确长度重现缩写");
        EngineWorker.deliver("原", "次");
        check(Arrays.equals(Keyboard.shown, new String[]{"原", "次"}), "缩写独立于正常候选与排序");
        tap("空格");
        check("原".contentEquals(ime.text), "空格仍只提交正常首选");
        fresh("3", "9", "空格");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        EngineWorker.deliver("原");
        check("原".contentEquals(ime.text) && !matched(), "排队的空格优先提交正常首选，后到的缩写点击无效");
        fresh("3", "9", "，");
        EngineWorker.deliver("原");
        check("原，".contentEquals(ime.text), "等待查询期间标点只带正常首选");
        fresh("3", "9");
        EngineWorker.deliver("原");
        tap("候选切换", "。");
        check("原。".contentEquals(ime.text) && !matched(), "展开时标点仍只带正常首选");
        fresh("3", "9");
        String raw = Keyboard.display.replace("'", "");
        tap("回车");
        check(raw.contentEquals(ime.text) && !matched(), "查询中回车仍只确认拼音原文");
        fresh("3", "9");
        EngineWorker.deliver("原");
        String reading = Keyboard.display.replace("'", "");
        int enter = KeyEvent.KEYCODE_ENTER;
        check(ime.onKeyDown(enter, new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, enter, 0, 0))
                && ime.onKeyUp(enter, new KeyEvent(0, 0, KeyEvent.ACTION_UP, enter, 0, 0))
                && reading.contentEquals(ime.text) && !matched(), "实体回车只确认拼音原文，不取缩写");
        fresh("3", "9");
        EngineWorker.deliver();
        tap("空格", "，");
        check(ime.text.length() == 0 && matched(), "没有正常候选时空格和标点不上屏缩写");
        tap("候选切换");
        check(Keyboard.box.expanded() && Keyboard.expandedWords.isEmpty() && Keyboard.abbreviations.size() == 3,
                "仅缩写也可展开，不混入普通展开候选");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(1));
        check("合成乙".contentEquals(ime.text) && !Keyboard.box.expanded(), "展开点选指定条目并收起");
        fresh("2");
        EngineWorker.deliver("啊");
        tap("词/啊", "3", "9");
        Field context = JiugongService.class.getDeclaredField("previousWord");
        context.setAccessible(true);
        check("啊".equals(context.get(ime)), "缩写出现不改写原前文");
        WordFrequency learned = WordFrequency.get(ime.getNoBackupFilesDir());
        int entries = learned.size(), writes = store.writes;
        LocalTexts.Phrases.Entry selected = Keyboard.abbreviations.get(0);
        Keyboard.chooseAbbreviation.accept(selected);
        Keyboard.chooseAbbreviation.accept(selected);
        check(("啊" + BLOCK).contentEquals(ime.text) && Keyboard.raw.isEmpty() && !matched()
                && EngineWorker.pending == null, "点选多行和标点原样上屏一次，清空组合与异步查询");
        check(context.get(ime) == null && learned.size() == entries && store.writes == writes
                && Keyboard.suggestions.length == 0, "点选不写词频或使用记录，清空前文且无联想");
        fresh("3", "6");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        check(android.os.Handler.pending == null, "缩写上屏不创建自动进化延迟确认");
        settle();
        check("sample".contentEquals(ime.text) && learned.count("sample") == 0,
                "开启学习时，符合英文学习规则的缩写正文也不写词频");
        fresh("3", "9", "长按/9");
        check("39".equals(Keyboard.raw) && !matched(), "数字原文态即使数字相同也不匹配缩写");
        fresh("3", "9", "分词");
        check(!matched(), "分词键隐藏缩写");
        fresh("3", "分词", "9");
        check(!matched(), "中间分词不合并数字触发缩写");
        fresh("3", "6", "音/en");
        check(Keyboard.locks == 1 && !matched(), "点选左侧音节后隐藏缩写");
        fresh("3", "9", "锁字母/d");
        check(Keyboard.locks == 1 && !matched(), "锁定字母后隐藏缩写");
        fresh("2", "3", "9");
        EngineWorker.deliver("啊");
        tap("词/啊");
        check("39".equals(Keyboard.raw) && !matched(), "选首字后剩余组合即使精确也不触发");
        tap("2", "退格");
        check("39".equals(Keyboard.raw) && !matched(), "修改分段余串回到精确长度仍不触发");
        Composition remainder = new Composition(EngineWorker.request);
        check(remainder.abbreviationKeys().isEmpty(), "分段组合快照保留禁出状态");
        tap("退格", "退格", "3", "9");
        check(matched(), "分段余串删空后新组合恢复匹配");
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, false).apply();
        fresh("2", "3", "9");
        EngineWorker.deliver("啊");
        tap("英文", "中文");
        check("啊".contentEquals(ime.text) && "39".equals(Keyboard.raw) && !matched(),
                "关闭学习时切页提交首字，回中文恢复余串仍不触发");
        for (int type : new int[]{TYPE_NULL, TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS}) {
            start(type);
            tap("中文", "3", "9");
            check(!matched(), "直输、电话和地址框不触发：" + type);
        }
        for (String page : new String[]{"英文", "数字", "符号"}) {
            fresh(page, "3", "9");
            check(!matched(), page + "页不触发缩写");
        }
        fresh("3", "9");
        ime.rejectCommit = true;
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        check(ime.text.length() == 0 && matched(), "宿主拒绝提交时保留缩写候选");
        ime.rejectCommit = false;
        LocalTexts.Phrases.Entry stale = Keyboard.abbreviations.get(0);
        editor.edit(1, "已改", "ab");
        Keyboard.chooseAbbreviation.accept(stale);
        check(ime.text.length() == 0 && Keyboard.abbreviations.size() == 2 && !Keyboard.abbreviations.contains(stale),
                "编辑后到达的过期点击不提交，并移除当前栏的旧缩写");
        fresh("2", "2");
        check(Keyboard.abbreviations.size() == 1 && Keyboard.abbreviations.get(0).text.equals("已改"),
                "服务未销毁时重开键盘读取新绑定");
        String longText = "合成\r\n甲\n乙\r丙" + "𠀀".repeat(300);
        String preview = CandidateBox.abbreviationPreview(longText);
        check(preview.startsWith("合成 甲 乙 丙") && preview.endsWith("…") && preview.length() < 100
                && !Character.isHighSurrogate(preview.charAt(preview.length() - 2)), "长段预览折叠换行、截断加省略号且不拆码点");
        remainder.backspace();
        remainder.backspace();
        remainder.push('3');
        remainder.push('9');
        check("39".equals(remainder.abbreviationKeys()), "组合快照删空再输入不沿用上次分段标志");
        ime.onDestroy();
    }
}
