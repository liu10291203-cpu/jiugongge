package app.jiugong.ime;

import android.content.SharedPreferences;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;

final class CalculationServiceChecks {
    private static String resultAction() {
        return Keyboard.calculation.choices.get(0).action;
    }

    private static String equationAction() {
        return Keyboard.calculation.choices.get(1).action;
    }

    public static void main(String[] args) {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        run();
        ime.onDestroy();
        System.out.println("CalculationServiceTest passed=" + count);
    }

    private static void example() {
        fresh();
        tap("数字", "2", "+", "2");
    }

    private static boolean showing(String equation) {
        return Keyboard.calculation != null && equation.equals(Keyboard.calculation.equation())
                && Keyboard.suggestions.length == 0 && Keyboard.raw.isEmpty() && !Keyboard.tools;
    }

    private static boolean idle() {
        return Keyboard.calculation == null && Keyboard.tools;
    }

    private static void repeatedExpression() {
        for (int index : new int[]{0, 1}) {
            example();
            String old = Keyboard.calculation.choices.get(index).action;
            tap("空格", "2", "+", "2");
            Calculation current = Keyboard.calculation;
            tap(old);
            check("2+2 2+2".contentEquals(ime.text) && Keyboard.calculation == current && showing("2+2=4"),
                    "前一处相同算式的旧按钮不能修改后一处或收起新候选 " + index);
            tap(current.choices.get(index).action);
            String expected = index == 0 ? "2+2 4" : "2+2 2+2=4";
            check(expected.contentEquals(ime.text) && idle(), "后一处算式仍能用当前按钮提交 " + index);

            example();
            old = Keyboard.calculation.choices.get(index).action;
            tap("退格", "2", old);
            check("2+2".contentEquals(ime.text) && showing("2+2=4"),
                    "同位置退格重输相同算式后旧按钮失效 " + index);
        }
    }

    static void run() {
        for (String snapshot : new String[]{"1+2", "1+", "1+1"}) {
            fresh();
            ime.text.append("共：尾");
            ime.trailing = 1;
            tap("数字", "1", "+", "1");
            ime.selectionSnapshot = snapshot;
            tap(Keyboard.calculation.choices.get(0).action);
            ime.selectionSnapshot = null;
            String expected = snapshot.equals("1+1") ? "共：2尾" : "共：1+1尾";
            check(expected.contentEquals(ime.text) && ime.trailing == 1 && ime.anchor == -1 && idle()
                    && ime.batchDepth == 0, "宿主仅返回选区快照时须完整匹配原式 " + snapshot);
        }
        for (int index : new int[]{1, 0}) {
            fresh();
            ime.deferSelection = true;
            tap("数字", "1", "+", "1");
            check(showing("1+1=2") && Keyboard.calculation.choices.size() == 2
                    && "2".equals(Keyboard.calculation.choices.get(0).text)
                    && "1+1=2".equals(Keyboard.calculation.choices.get(1).text), "1+1 同时展示纯结果和等式，点选项 " + index);
            tap(Keyboard.calculation.choices.get(index).action);
            ime.deferSelection = false;
            String expected = index == 0 ? "2" : "1+1=2";
            check(expected.contentEquals(ime.text) && ime.focus() == expected.length() && ime.anchor == -1
                    && idle() && ime.batchDepth == 0, "宿主在批末应用选区时点选 " + expected);
        }
        fresh();
        ime.text.append("金额合计尾");
        ime.trailing = 1;
        tap("数字", "1", "+", "1");
        check(showing("1+1=2"), "中文后无需标点即可显示算式");
        tap(Keyboard.calculation.choices.get(0).action);
        check("金额合计2尾".contentEquals(ime.text) && ime.trailing == 1 && idle(), "中文后点纯结果保留前后文");
        for (String prefix : new String[]{"nǐ", "ni\u030C"}) {
            fresh();
            ime.text.append(prefix);
            tap("数字", "1", "2", "/", "3", "0");
            check(idle() && (prefix + "12/30").contentEquals(ime.text),
                    "带声调的拼音后不截取日期或算式，前缀长度 " + prefix.length());
        }
        fresh();
        ime.text.append("合计：尾");
        ime.trailing = 1;
        tap("数字", "2", "+", "2");
        String previous = resultAction();
        ime.text.replace(0, 3, "ni\u030C");
        tap(previous);
        check(idle() && "ni\u030C2+2尾".contentEquals(ime.text) && ime.trailing == 1,
                "点选前左边界变为带组合音标的字母时不替换原式");
        example();
        check(showing("2+2=4") && "4".equals(Keyboard.calculation.result), "数字页默认展示结果与等式，不叠联想或工具");
        tap(resultAction(), equationAction());
        check("4".contentEquals(ime.text) && idle() && ime.batchDepth == 0, "点结果只替换算式，过期追加动作无效");
        example();
        tap(equationAction(), equationAction());
        check("2+2=4".contentEquals(ime.text) && idle(), "点等式只追加一次，不连环触发");
        ime.onUpdateSelection(3, 3, 5, 5, -1, -1);
        check(idle(), "追加后的宿主选区通知不再触发计算");
        fresh();
        ime.text.append("共：尾");
        ime.trailing = 1;
        tap("数字", "2", "+", "2");
        tap(resultAction());
        check("共：4尾".contentEquals(ime.text) && ime.trailing == 1, "光标居中仅替换紧邻算式，保留前后文字");
        example();
        tap("0");
        check(showing("2+20=22"), "继续输入数字即时更新");
        ime.onUpdateSelection(2, 2, 3, 3, -1, -1);
        ime.onUpdateSelection(3, 3, 4, 4, -1, -1);
        check(showing("2+20=22"), "快速续输时较旧的选区回调不应收掉新候选");
        tap("×");
        check(idle(), "运算符结尾收起计算");
        tap("3");
        check(showing("2+20×3=62"), "按原文和优先级更新等式");
        tap("退格", "退格");
        check(showing("2+20=22") && "2+20".contentEquals(ime.text), "退格直接删正文并重算");
        tap(BackspaceRepeat.TICK);
        check(showing("2+2=4"), "连删逐键重算");
        tap("退格");
        check(idle() && "2+".contentEquals(ime.text), "退到未完成算式恢复工具栏");
        for (String text : new String[]{"2+2", "12/30"}) {
            fresh();
            ime.text.append(text);
            ime.trailing = text.length();
            tap("数字", "退格");
            ime.trailing = 0;
            ime.onUpdateSelection(0, 0, text.length(), text.length(), -1, -1);
            check(idle() && text.contentEquals(ime.text), "文首退格后仅移光标不触发计算或日期 " + text);
        }
        example();
        tap("+");
        ime.delayDelete = true;
        tap("退格");
        ime.delayDelete = false;
        ime.text.setLength(3);
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        check(showing("2+2=4"), "宿主延迟执行退格时按选区通知重算");
        tap("+");
        ime.delayDelete = true;
        tap("退格");
        ime.delayDelete = false;
        ime.onUpdateSelection(3, 3, 4, 4, -1, -1);
        ime.text.setLength(3);
        ime.onUpdateSelection(4, 4, 3, 3, -1, -1);
        check(showing("2+2=4"), "先收到输入回调再收到异步退格回调仍能重算");
        tap("空格");
        ime.anchor = 3;
        ime.delayDelete = true;
        tap("退格");
        ime.delayDelete = false;
        ime.text.setLength(3);
        ime.anchor = -1;
        ime.onUpdateSelection(3, 4, 3, 3, -1, -1);
        check(showing("2+2=4"), "异步删除选区后重算露出的算式");
        fresh();
        ime.text.append("金额：尾");
        ime.trailing = 1;
        tap("数字", "2", "×", "-", "3");
        tap(equationAction());
        check("金额：2×-3=-6尾".contentEquals(ime.text) && ime.trailing == 1 && idle(), "光标居中追加负结果不覆盖两侧文字");
        for (String key : new String[]{"空格", "回车", "元", ":", "=", "（", "返回", "符号", SpaceSwipe.LEFT}) {
            example();
            tap(key);
            check(idle(), "算式栏让回工具栏：" + key);
        }
        example();
        String oldResult = resultAction();
        ime.onWindowHidden();
        tap(oldResult);
        check(idle() && "2+2".contentEquals(ime.text), "隐藏后不保留可点击的算式");
        for (int type : new int[]{TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI}) {
            fresh();
            start(type);
            if (Keyboard.mode != JiugongService.Mode.NUMBERS) tap("数字");
            tap("2", "+", "2", oldResult);
            check(Keyboard.calculation == null && "2+2".contentEquals(ime.text), "非普通框不算、不响应旧点选 " + type);
        }
        fresh();
        ime.text.append("2+2");
        tap("6", "4");
        EngineWorker.deliver("你");
        check(Keyboard.calculation == null && !Keyboard.raw.isEmpty(), "中文组合优先，不抢拼音栏");
        tap("词/你");
        check(Keyboard.suggestions.length > 0 && Keyboard.calculation == null, "中文联想不叠加计算");
        tap("数字", " ", "2", "+", "2");
        check(showing("2+2=4"), "离开联想后数字页独占原栏");
        example();
        ime.text.replace(0, 3, "3+3");
        tap(resultAction());
        check(idle() && "3+3".contentEquals(ime.text), "同长改字后核对失败不删改");
        fresh();
        tap("数字", "空格", "2", "+", "2");
        ime.text.setCharAt(0, 'a');
        tap(resultAction());
        check(idle() && "a2+2".contentEquals(ime.text), "宿主只改变左边界也不能截取半截替换");
        example();
        ime.text.replace(0, 3, "2+3");
        tap(equationAction());
        check(idle() && "2+3".contentEquals(ime.text), "宿主改字后也不追加");
        example();
        ime.replaceConnection();
        tap(resultAction());
        check(idle() && "2+2".contentEquals(ime.text), "换连接后不修改同文");
        example();
        ime.selectionLength = 1;
        tap(resultAction());
        ime.selectionLength = 0;
        check(idle() && "2+2".contentEquals(ime.text), "选区非空不替换");
        example();
        ime.rejectCommit = true;
        tap(resultAction());
        ime.rejectCommit = false;
        check(idle() && "2+2".contentEquals(ime.text) && ime.anchor == -1, "宿主拒绝提交也不丢原式");
        example();
        ime.noContext = true;
        tap(resultAction());
        ime.noContext = false;
        check(idle() && "2+2".contentEquals(ime.text), "核对时无法读取正文只收起");
        ime.unsupportedContext = true;
        example();
        ime.unsupportedContext = false;
        check(idle() && "2+2".contentEquals(ime.text), "宿主不支持前文读取时仍可直输");
        example();
        ime.trailing = 1;
        ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
        check(idle(), "宿主移光标立即撤掉旧候选");
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        example();
        oldResult = resultAction();
        settings.edit().putBoolean("auto_calculate", false).apply();
        check(idle(), "关闭开关立即恢复工具栏");
        tap("0", "退格", oldResult);
        check(idle() && "2+2".contentEquals(ime.text), "关闭时输入和退格不计算");
        InputSettings.AUTO_CALCULATE.reset(settings);
        tap("0");
        check(showing("2+20=22") && !InputSettings.AUTO_CALCULATE.modified(settings), "单项恢复为开，下次按键生效");
        SharedPreferences defaults = new SharedPreferences();
        InputSettings.AUTO_CALCULATE.save(defaults, false);
        check(!InputSettings.resetAll(defaults, false) && !InputSettings.AUTO_CALCULATE.read(defaults), "取消全局恢复保留计算开关");
        check(InputSettings.resetAll(defaults, true) && InputSettings.AUTO_CALCULATE.read(defaults)
                && !defaults.getAll().containsKey(InputSettings.AUTO_CALCULATE.key), "确认全局恢复移除计算设置并默认开启");
        example();
        oldResult = resultAction();
        tap("0", oldResult);
        check(showing("2+20=22") && "2+20".contentEquals(ime.text), "旧按钮不误选更新后的算式");
        repeatedExpression();
        example();
        ime.rejectRange = true;
        tap(resultAction());
        ime.rejectRange = false;
        check(idle() && "2+2".contentEquals(ime.text), "宿主拒绝选择原式时不改正文");
        example();
        ime.ignoreRange = true;
        tap(resultAction());
        ime.ignoreRange = false;
        check(idle() && "2+2".contentEquals(ime.text) && ime.batchDepth == 0, "宿主接受请求但没有选中算式时不误插结果");
        example();
        ime.unsupportedSelection = true;
        tap(resultAction());
        ime.unsupportedSelection = false;
        check(idle() && "2+2".contentEquals(ime.text) && ime.anchor == -1 && ime.focus() == 3
                && ime.batchDepth == 0, "宿主不支持选区回读时放弃替换并还原光标");
        example();
        ime.unknownCursor = true;
        tap(equationAction());
        ime.unknownCursor = false;
        check(idle() && "2+2".contentEquals(ime.text), "无法确认光标位置时连追加也放弃");
        fresh();
        tap("数字", "(", "2", "+", "3", ")", "×", "5", "0", "%");
        check(showing("(2+3)×50%=2.5"), "数字页括号和百分号通过实际按键更新");
        for (String invalid : new String[]{"2026-10-19", "2026/10/19", "010-12345678", "12345", "2/0", "a2+2"}) {
            fresh();
            tap("数字");
            for (int index = 0; index < invalid.length(); index++) tap(invalid.substring(index, index + 1));
            check(idle() && invalid.contentEquals(ime.text), "逐键保留非算式正文：" + invalid);
        }
        fresh();
    }
}
