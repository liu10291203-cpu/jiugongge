package app.jiugong.ime;

import android.content.Intent;
import android.content.SharedPreferences;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class SymbolColumnChecks {
    private static final SymbolColumn CHINESE = InputSettings.CHINESE_SYMBOLS;
    private static final SymbolColumn NUMBERS = InputSettings.NUMBER_SYMBOLS;

    public static void main(String[] args) {
        ime = new JiugongService();
        Map<String, byte[]> fixtures = ime.getAssets().fixtures;
        fixtures.put("rime/spellings.tsv", "6\to\n64\tni\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        fixtures.put("rime/pinyin_simp.dict.yaml", new byte[0]);
        fixtures.put("rime/common-han.bin", new byte[(0xa000 - 0x4e00) / 8]);
        ime.onCreate();
        ime.onCreateInputView();
        run();
        ime.onDestroy();
        System.out.println("SymbolColumnChecks passed=" + count);
    }

    static void run() {
        columnChecks();
        fresh();
        ime.launched = null;
        tap("自定义");
        check(ime.launched != null && ime.launched.getIntExtra("symbol_tab", -1) == 0,
                "中文自定义打开九键侧边栏");
        ime.launched = null;
        tap("6", "自定义");
        check(ime.launched == null && !Keyboard.raw.isEmpty(), "组合中不打开设置，不丢拼音");
        start(TYPE_CLASS_NUMBER);
        tap("自定义");
        check(ime.launched != null && ime.launched.getIntExtra("symbol_tab", -1) == 1,
                "数字自定义打开数字侧边栏");
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        String original = settings.getString(NUMBERS.key, null);
        SymbolColumn.Editor numbers = NUMBERS.edit(settings);
        numbers.move(0, 1);
        check(Arrays.equals(Keyboard.marks, NUMBERS.read(settings)), "设置更改后在用的左列立即重绘");
        ime.onFinishInputView(false);
        numbers.move(1, 2);
        start(TYPE_CLASS_NUMBER);
        check(Keyboard.mode == JiugongService.Mode.NUMBERS && Arrays.equals(Keyboard.marks, NUMBERS.read(settings)),
                "从设置重新显示数字键盘时读取存储中的最新顺序");
        if (original == null) numbers.reset();
        else settings.edit().putString(NUMBERS.key, original).apply();
        ime.launched = null;
        fresh();
    }

    private static void columnChecks() {
        editing();
        storage();
        undo();
        int flags = Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP;
        Intent chinese = ime.settingsIntent(CHINESE);
        check(chinese.target == GuideActivity.class && Intent.ACTION_APPLICATION_PREFERENCES.equals(chinese.action)
                && (chinese.flags & flags) == flags && chinese.getIntExtra("symbol_tab", -1) == 0
                && ime.settingsIntent(NUMBERS).getIntExtra("symbol_tab", -1) == 1
                && ime.settingsIntent(null).getIntExtra("symbol_tab", -1) == -1,
                "复用设置实例，九键和数字各带目标参数，普通设置不带页签");
    }

    private static void editing() {
        SharedPreferences settings = new SharedPreferences();
        SymbolColumn.Editor chinese = CHINESE.edit(settings);
        SymbolColumn.Editor numbers = NUMBERS.edit(settings);
        check(chinese.items.equals(Arrays.asList(Punctuation.items())) && chinese.items.size() == 25
                && numbers.items.equals(Arrays.asList(KeyboardGrid.numberSide(false))) && numbers.items.size() == 25
                && SymbolColumn.LIMIT == 40,
                "两列各有 25 个默认符号，单列上限 40 且自定义不占位");
        check("默认".equals(chinese.categories().iterator().next())
                && chinese.grid("默认").containsAll(Arrays.asList("/", "÷", "\\"))
                && chinese.grid("默认").stream().filter("/"::equals).count() == 1
                && chinese.grid("括号类").contains("『") && !chinese.grid("中").contains("删除")
                && !chinese.categories().contains("返回") && !chinese.categories().contains("最近使用"),
                "符号库首开默认分类，顺序去重，排除功能键及动态记录");
        SharedPreferences fullStore = new SharedPreferences();
        SymbolColumn.Editor full = CHINESE.edit(fullStore);
        String available = null;
        for (String category : full.categories()) for (String symbol : full.grid(category)) {
            if (!full.items.contains(symbol)) available = symbol;
            if (full.items.size() >= SymbolColumn.LIMIT) break;
            full.add(symbol);
        }
        int fullWrites = fullStore.writes;
        check(full.items.size() == SymbolColumn.LIMIT && full.add("，").contains("已有")
                && available != null && full.add(available).contains("先删") && fullStore.writes == fullWrites,
                "满额提示先删，满额重复仍判重且不写入");
        check(!chinese.move(-1, 0) && !chinese.move(0, -1) && !chinese.move(0, 0) && settings.writes == 0,
                "越界及原位松手不写入");
        chinese.move(0, 1);
        check(chinese.items.subList(0, 3).equals(Arrays.asList("。", "，", "？"))
                && "。".equals(CHINESE.read(settings)[0]), "下移即时保存");
        chinese.move(1, 0);
        check(Arrays.equals(CHINESE.read(settings), Punctuation.items()), "上移还原顺序");
        chinese.deleteAt(chinese.items.indexOf("『"));
        check(chinese.items.size() == 24 && !chinese.items.contains("『") && "』".equals(chinese.items.get(11)),
                "删除所选且余项前移");
        check(chinese.add("，").contains("已有") && chinese.items.size() == 24, "未满额也不重复添加");
        check(chinese.add("『") == null && "『".equals(CHINESE.read(settings)[24])
                && "【".equals(Punctuation.alternate(chinese.items.get(24))) && "】".equals(Punctuation.closing("【")),
                "删后加回排末尾并保留原长按配对映射");
        check(!NUMBERS.modified(settings) && CHINESE.modified(settings), "编辑中文不改变数字");
        int writes = settings.writes;
        numbers.move(24, 25);
        check(settings.writes == writes, "末项下移不写入");
        numbers.deleteAt(24);
        check(numbers.add("\\") == null && "\\".equals(NUMBERS.read(settings)[24])
                && "『".equals(CHINESE.read(settings)[24]), "反斜杠可加回，数字与中文分别保存");
        numbers.reset();
        writes = settings.writes;
        check(numbers.move(0, 3) && "−".equals(numbers.items.get(0))
                && "+".equals(NUMBERS.read(settings)[3]) && settings.writes == writes + 1, "拖动落位一次保存新顺序");
        check(numbers.deleteAt(0) == null && numbers.undoDeletes() == 1
                && "−".equals(NUMBERS.read(settings)[0]), "删除撤销可按原位恢复且不丢符号");
        numbers.reset();
        check(!settings.getAll().containsKey(NUMBERS.key) && CHINESE.modified(settings)
                && numbers.items.equals(Arrays.asList(KeyboardGrid.numberSide(false))), "面板恢复只移除当前列并立即刷新");
        numbers.deleteAt(1);
        check(numbers.add("−") == null && numbers.items.contains("−"), "默认减号可从库找回");
        settings.edit().putString("unrelated", "保留").apply();
        InputSettings.resetAll(settings, false);
        check(CHINESE.modified(settings) && NUMBERS.modified(settings), "取消全局恢复保留两列");
        InputSettings.resetAll(settings, true);
        check(!CHINESE.modified(settings) && !NUMBERS.modified(settings)
                && settings.getAll().equals(Collections.singletonMap("unrelated", "保留")), "全局恢复清除两列键且不碰其他数据");
    }

    private static void undo() {
        SharedPreferences settings = new SharedPreferences();
        settings.edit().putString(NUMBERS.key, "+\n−\n/\n÷\n123.").apply();
        SymbolColumn.Editor editor = NUMBERS.edit(settings);
        editor.deleteAt(1);
        editor.deleteAt(1);
        editor.move(0, 2);
        int writes = settings.writes;
        check(editor.undoDeletes() == 2 && settings.writes == writes + 1
                && Arrays.equals(NUMBERS.read(settings), new String[]{"−", "/", "÷", "123.", "+"}),
                "连续删后再排序，整组按后邻锚点逆序撤销并一次保存");
        editor.deleteAt(4);
        editor.add("\\");
        check(editor.undoDeletes() == 1 && editor.items.indexOf("+") == 4, "删除末项再追加，按前邻恢复");
        editor.deleteAt(0);
        editor.clearUndo();
        check(editor.undoDeletes() == 0 && !editor.items.contains("−"), "撤销窗口过期不再还原");
        editor.deleteAt(0);
        editor.reset();
        check(editor.undoDeletes() == 0 && !NUMBERS.modified(settings), "恢复本列清掉待撤销删除");
        SymbolColumn.Editor chinese = CHINESE.edit(settings);
        check(chinese.add("123.") == null && editor.add("123.") == null && chinese.add("123.").contains("已有"),
                "多字符按整串判重，分列独立添加");
    }

    private static void storage() {
        SharedPreferences settings = new SharedPreferences();
        List<String> legacy = Arrays.asList(Punctuation.items());
        Collections.rotate(legacy, 7);
        settings.edit().putString(CHINESE.key, String.join("\n", legacy)).apply();
        check(legacy.size() == 25 && legacy.equals(CHINESE.edit(settings).items), "旧版 25 个换行符号原序读入");
        for (String raw : new String[]{"", "\n", "损坏", "，\n删除", "+\n\n/", "自定义"}) {
            settings.edit().putString(CHINESE.key, raw).apply();
            check(Arrays.equals(CHINESE.read(settings), Punctuation.items()), "非法存储回退中文默认：" + raw.replace("\n", "|"));
        }
        settings.edit().putInt(NUMBERS.key, 7).apply();
        check(Arrays.equals(NUMBERS.read(settings), KeyboardGrid.numberSide(false)), "偏好类型损坏回退数字默认");
        settings.edit().putString(NUMBERS.key, "/\n÷\n/\n\\\n123.").apply();
        String[] shortList = NUMBERS.read(settings);
        check(Arrays.equals(shortList, new String[]{"/", "÷", "\\", "123."}), "有序去重且多字符符号不拆分");
        List<String> overLimit = new ArrayList<>();
        for (String category : SymbolLayout.categories()) overLimit.addAll(SymbolLayout.grid(category));
        LinkedHashSet<String> unique = new LinkedHashSet<>(overLimit);
        unique.remove("删除");
        settings.edit().putString(NUMBERS.key, "#\n#\n" + String.join("\n", unique)).apply();
        String[] capped = NUMBERS.read(settings);
        check(capped.length == 40 && "#".equals(capped[0]), "超限先去重再保留前 40 项");
        String[] phone = KeyboardGrid.numberSide(true, capped);
        check(phone.length == 40 && Arrays.equals(Arrays.copyOf(phone, 4), new String[]{"*", "#", "+", "-"})
                && Arrays.equals(Arrays.copyOfRange(phone, 4, 40), Arrays.copyOfRange(capped, 4, 40))
                && Arrays.equals(NUMBERS.read(settings), capped), "电话覆盖前四项，第五项起原序，不额外占名额");
        settings.edit().putString(NUMBERS.key, "÷").apply();
        SymbolColumn.Editor single = NUMBERS.edit(settings);
        check(single.deleteAt(0) != null && single.items.equals(Collections.singletonList("÷")), "不写空列，保留最后一项并提示");
        check(Arrays.equals(KeyboardGrid.numberSide(true, NUMBERS.read(settings)), new String[]{"*", "#", "+", "-"})
                && NUMBERS.read(settings).length == 1, "短列表电话框也固定四项且不回写");
    }

}
