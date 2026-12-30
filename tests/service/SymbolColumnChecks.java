package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class SymbolColumnChecks {
    private static final SymbolColumn CHINESE = InputSettings.CHINESE_SYMBOLS;
    private static final SymbolColumn NUMBERS = InputSettings.NUMBER_SYMBOLS;

    public static void main(String[] args) {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        run();
        ime.onDestroy();
        System.out.println("SymbolColumnChecks passed=" + count);
    }

    static void run() {
        editing();
        storage();
        keyboard();
        pairAndLiteral();
    }

    private static void editing() {
        SharedPreferences settings = new SharedPreferences();
        SymbolColumn.Editor chinese = CHINESE.edit(settings);
        SymbolColumn.Editor numbers = NUMBERS.edit(settings);
        check(chinese.items.equals(Arrays.asList(Punctuation.items())) && chinese.items.size() == 25
                && numbers.items.equals(Arrays.asList(KeyboardGrid.numberSide(false))) && numbers.items.size() == 25,
                "两列各有 25 个默认符号，自定义不占位");
        check("默认".equals(chinese.categories().iterator().next())
                && chinese.grid("默认").containsAll(Arrays.asList("/", "÷", "\\"))
                && chinese.grid("默认").stream().filter("/"::equals).count() == 1
                && chinese.grid("括号类").contains("『") && !chinese.grid("中").contains("删除")
                && !chinese.categories().contains("返回") && !chinese.categories().contains("最近使用"),
                "符号库首开默认分类，顺序去重，排除功能键及动态记录");
        check(chinese.add("/").contains("先删") && chinese.add("，").contains("已有") && settings.writes == 0,
                "满额提示先删，满额重复仍判重且不写入");
        chinese.move(-1);
        chinese.select(0);
        chinese.move(-1);
        check(settings.writes == 0, "未选中及首项上移不写入");
        chinese.move(1);
        check(chinese.selected == 1 && chinese.items.subList(0, 3).equals(Arrays.asList("。", "，", "？"))
                && "。".equals(CHINESE.read(settings)[0]), "下移跟随选中符号并即时保存");
        chinese.move(-1);
        check(chinese.selected == 0 && Arrays.equals(CHINESE.read(settings), Punctuation.items()), "上移还原顺序");
        chinese.select(chinese.items.indexOf("『"));
        chinese.delete();
        check(chinese.items.size() == 24 && !chinese.items.contains("『") && "』".equals(chinese.items.get(11)),
                "删除所选且余项前移");
        check(chinese.add("，").contains("已有") && chinese.items.size() == 24, "未满额也不重复添加");
        check(chinese.add("『") == null && "『".equals(CHINESE.read(settings)[24])
                && "【".equals(Punctuation.alternate(chinese.items.get(24))) && "】".equals(Punctuation.closing("【")),
                "删后加回排末尾并保留原长按配对映射");
        check(!NUMBERS.modified(settings) && CHINESE.modified(settings), "编辑中文不改变数字");
        numbers.select(24);
        int writes = settings.writes;
        numbers.move(1);
        check(settings.writes == writes, "末项下移不写入");
        numbers.delete();
        check(numbers.add("\\") == null && "\\".equals(NUMBERS.read(settings)[24])
                && "『".equals(CHINESE.read(settings)[24]), "反斜杠可加回，数字与中文分别保存");
        numbers.reset();
        check(!settings.getAll().containsKey(NUMBERS.key) && CHINESE.modified(settings)
                && numbers.items.equals(Arrays.asList(KeyboardGrid.numberSide(false))), "面板恢复只移除当前列并立即刷新");
        numbers.select(1);
        numbers.delete();
        check(numbers.add("−") == null && numbers.items.contains("−"), "默认减号可从库找回");
        settings.edit().putString("unrelated", "保留").apply();
        InputSettings.resetAll(settings, false);
        check(CHINESE.modified(settings) && NUMBERS.modified(settings), "取消全局恢复保留两列");
        InputSettings.resetAll(settings, true);
        check(!CHINESE.modified(settings) && !NUMBERS.modified(settings)
                && settings.getAll().equals(Collections.singletonMap("unrelated", "保留")), "全局恢复清除两列键且不碰其他数据");
    }

    private static void storage() {
        SharedPreferences settings = new SharedPreferences();
        for (String raw : new String[]{"", "\n", "损坏", "，\n删除", "+\n\n/", "自定义"}) {
            settings.edit().putString(CHINESE.key, raw).apply();
            check(Arrays.equals(CHINESE.read(settings), Punctuation.items()), "非法存储回退中文默认：" + raw.replace("\n", "|"));
        }
        settings.edit().putInt(NUMBERS.key, 7).apply();
        check(Arrays.equals(NUMBERS.read(settings), KeyboardGrid.numberSide(false)), "偏好类型损坏回退数字默认");
        settings.edit().putString(NUMBERS.key, "/\n÷\n/\n\\\n123.").apply();
        String[] shortList = NUMBERS.read(settings);
        check(Arrays.equals(shortList, new String[]{"/", "÷", "\\", "123."}), "有序去重且多字符符号不拆分");
        settings.edit().putString(NUMBERS.key, "#\n#\n" + String.join("\n", KeyboardGrid.numberSide(false))).apply();
        String[] capped = NUMBERS.read(settings);
        check(capped.length == 25 && "#".equals(capped[0]) && "π".equals(capped[24]), "超限先去重再保留前 25 项");
        settings.edit().putString(NUMBERS.key, "÷").apply();
        SymbolColumn.Editor single = NUMBERS.edit(settings);
        single.select(0);
        check(single.delete() != null && single.items.equals(Collections.singletonList("÷")), "不写空列，保留最后一项并提示");
        check(Arrays.equals(KeyboardGrid.numberSide(true, NUMBERS.read(settings)), new String[]{"*", "#", "+", "-"})
                && NUMBERS.read(settings).length == 1, "短列表电话框也固定四项且不回写");
    }

    private static void keyboard() {
        fresh();
        tap("6", "自定义");
        check(Keyboard.symbolEditor == null && "6".equals(Keyboard.raw) && ime.text.length() == 0, "拼音音节列拒绝过期自定义点击");
        tap("重输", "自定义");
        SymbolColumn.Editor editor = Keyboard.symbolEditor;
        check(editor != null && editor.items.get(0).equals("，"), "标点列打开中文编辑面板");
        editor.select(0);
        editor.move(1);
        tap("工具返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN && "。".equals(Keyboard.marks[0]) && ime.text.length() == 0,
                "返回原中文键盘按新顺序显示，不提交动作名");
        CHINESE.reset(ime.getSharedPreferences("settings", 0));
        check(Arrays.equals(Keyboard.marks, Punctuation.items()), "外部移除当前设置键时可见左列立即恢复");
        start(TYPE_CLASS_PHONE);
        tap("自定义");
        editor = Keyboard.symbolEditor;
        check(editor != null && editor.items.equals(Arrays.asList(KeyboardGrid.numberSide(false))), "电话面板编辑完整数字列");
        editor.select(3);
        editor.move(1);
        tap("工具返回");
        check(Keyboard.phone && Arrays.equals(Arrays.copyOf(Keyboard.marks, 5), new String[]{"*", "#", "+", "-", "/"}),
                "电话显示仅覆盖前四格，第五格起采用新顺序");
        start(TYPE_CLASS_NUMBER);
        check(!Keyboard.phone && "=".equals(Keyboard.marks[3]) && "/".equals(Keyboard.marks[4]), "数字直输框读取同一份未覆盖列表");
        tap("自定义");
        Keyboard.symbolEditor.reset();
        tap("工具返回", "/", "÷");
        check(Keyboard.mode == JiugongService.Mode.NUMBERS && "/÷".contentEquals(ime.text) && Keyboard.shown.length == 0,
                "数字直输框返回仍可直出 / 和 ÷，无中文候选");
        fresh();
    }

    private static void pairAndLiteral() {
        tap("自定义");
        SymbolColumn.Editor editor = Keyboard.symbolEditor;
        editor.select(editor.items.indexOf("『"));
        editor.delete();
        tap("工具返回");
        check(Keyboard.marks.length == 24 && !Arrays.asList(Keyboard.marks).contains("『"),
                "删除长按入口后返回，标点列不再包含该键");
        tap("自定义");
        editor = Keyboard.symbolEditor;
        editor.add("『");
        tap("工具返回");
        check(Keyboard.marks.length == 25 && "『".equals(Keyboard.marks[24]), "重新打开面板加回括号，末格恢复触发键");
        tap(Punctuation.alternate(Keyboard.marks[24]), "0");
        check("【0】".contentEquals(ime.text) && ime.trailing == 1 && ime.batchDepth == 0,
                "加回后的长按动作经服务提交成对括号，光标仍在中间");

        fresh();
        tap("6", "4", "长按/5", "自定义");
        check(Keyboard.symbolEditor != null && Keyboard.state == Composition.State.DIGITS,
                "转为数字字面串后为标点列，可在键盘内编辑");
        Keyboard.symbolEditor.reset();
        tap("工具返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN && Keyboard.state == Composition.State.DIGITS
                && "64".equals(Keyboard.raw) && ime.text.length() == 0 && Arrays.equals(Keyboard.marks, Punctuation.items()),
                "面板恢复并返回不提前上屏或丢失字面串，中文列回到默认");
        fresh();
    }
}
