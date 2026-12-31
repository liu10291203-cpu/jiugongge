package app.jiugong.ime;

import java.util.Arrays;
import static android.text.InputType.*;
import static app.jiugong.ime.Composition.State.*;
import static app.jiugong.ime.ServiceTest.*;

/** Exercise real strip hit testing, service dispatch and the host editor boundary together. */
final class SelectionTest {
    private static String scenario = "初始";
    private static void current(Composition.State state, String text) {
        check(Keyboard.state == state && Keyboard.mode == JiugongService.Mode.PINYIN
                && text.equals(Keyboard.raw) && text.equals(Keyboard.display)
                && Arrays.equals(new String[]{text}, Keyboard.shown)
                && Keyboard.more == null && Keyboard.syllables.isEmpty() && Keyboard.pins.isEmpty()
                && Keyboard.suggestions.length == 0 && !Keyboard.box.expanded() && !Keyboard.tools
                && "确认".equals(Keyboard.enterLabel) && EngineWorker.pending == null
                && ime.text.length() == 0, "仅原文候选，宿主为空 " + state + " " + text + " " + scenario);
    }

    private static void pinyin5(String host) {
        tap("5");
        check(Keyboard.state == PINYIN && "5".equals(Keyboard.raw) && "5".equals(EngineWorker.input)
                && "l".equals(Keyboard.display) && EngineWorker.pending != null
                && host.contentEquals(ime.text), "下一串短按 5 恢复拼音 " + host.length() + " " + scenario);
    }

    private static void six(String name) {
        scenario = name;
        fresh();
        tap("5","5","5","5","5","5");
        check("555555".equals(EngineWorker.input) && "l'l'l'l'l'l'".equals(Keyboard.display)
                && Keyboard.shown.length == 0 && ime.text.length() == 0, "六键查询前原码、顶部和宿主 " + scenario);
        EngineWorker.finishEmptyLookup();
        check("l'l'l'l'l'l'".equals(Keyboard.display) && Keyboard.shown.length == 3
                && Keyboard.state == PINYIN, "六键兜底与预览一致 " + scenario);
    }

    private static void chooseNine(char key, int index, char expected) {
        SelectionStrip s = strip(SelectionStrip.nine(key), 360, 180);
        boolean center = index == s.labels.length() / 2;
        float x = center ? 180 : (s.edge(index) + s.edge(index + 1)) / 2f;
        float y = center ? 94 : 32;
        if (!center) s.move(x, y);
        String action = s.finish(x, y);
        check(s.selected() == index && ("长按/" + expected).equals(action),
                "九键 " + key + " 松手确认 " + expected + " " + scenario);
        tap(action);
    }

    private static void commitFirst(String expected) {
        tap("词/" + Keyboard.shown[0]);
        check(expected.contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.shown.length == 0
                && Keyboard.state == PINYIN, "点第一候选上屏原文并清空组合 " + expected);
        pinyin5(expected);
    }

    private static void examples() {
        six("选 L");
        int queries = EngineWorker.queries;
        chooseNine('5', 2, 'L');
        current(UPPER, "LLLLLL");
        tap("5");
        current(UPPER, "LLLLLLL");
        tap("6");
        current(UPPER, "LLLLLLLM");
        chooseNine('5', 6, 'l');
        current(UPPER, "LLLLLLLMl");
        tap("5");
        current(UPPER, "LLLLLLLMlL");
        check(queries == EngineWorker.queries, "大写混排不发中文查询");
        commitFirst("LLLLLLLMlL");

        six("选 K");
        chooseNine('5', 1, 'K');
        current(UPPER, "KKKKKK");
        tap("5");
        current(UPPER, "KKKKKKK");
        commitFirst("KKKKKKK");

        six("选数字");
        chooseNine('5', 3, '5');
        current(DIGITS, "555555");
        tap("6");
        current(DIGITS, "5555556");
        String digits = Keyboard.shown[0];
        chooseNine('6', 5, 'n');
        current(DIGITS, "5555556n");
        check((digits + "n").equals(Keyboard.shown[0]), "数字串只在末尾追加一个小写 n");
        tap("6");
        current(DIGITS, "5555556n6");
        commitFirst("5555556n6");

        fresh();
        scenario = "单键直选";
        chooseNine('5', 2, 'L');
        current(UPPER, "L");
        tap("重输");
        check(Keyboard.raw.isEmpty() && Keyboard.state == PINYIN && ime.text.length() == 0,
                "重输后以空拼音组合开始数字选择");
        scenario = "单键数字";
        chooseNine('5', 3, '5');
        current(DIGITS, "5");
        tap("长按/5","长按/6","长按/l","6");
        current(DIGITS, "556l6");

        six("切换原串");
        tap("长按/L","长按/l","5","6");
        current(UPPER, "LLLLLLlLM");
        tap("长按/N","6");
        current(UPPER, "LLLLLLlLMNN");
        int before = Keyboard.shown[0].length();
        chooseNine('9', 4, '9');
        current(DIGITS, "55555555666");
        check(Keyboard.shown[0].length() == before, "大写混排转数字没有增减位数");
        before = Keyboard.shown[0].length();
        chooseNine('7', 2, 'R');
        current(UPPER, "LLLLLLLLNNN");
        check(Keyboard.shown[0].length() == before, "数字转记忆大写没有增减位数");
        tap("7");
        current(UPPER, "LLLLLLLLNNNR");
        tap("长按/2");
        current(DIGITS, "555555556667");
        tap("长按/K");
        current(UPPER, "KKKKKKKKNNNR");

        fresh();
        tap("长按/A","2","3","4","5","6","7","8","9");
        current(UPPER, "AADGJMPTW");
        tap("长按/9","2","3","4","5","6","7","8","9");
        current(DIGITS, "22345678923456789");
        tap("长按/L");
        current(UPPER, "AADGLMPTWADGLMPTW");

        fresh();
        tap("6","4");
        EngineWorker.deliver("你");
        tap("长按/H");
        current(UPPER, "NH");
        tap("重输","6","4","分词","5","分词","长按/L");
        current(UPPER, "NIL");
        tap("重输","6","4","分词","5","分词","长按/2");
        current(DIGITS, "645");
        tap("重输","9","4","音/xian","6","4","长按/N");
        current(UPPER, "XINI");
        tap("重输","5","5","5","5","5","5","长按/K");
        current(UPPER, "KKKKKK");
        check(EngineWorker.supplement == null, "未返回时切状态取消主查询和展开补查");
    }

    private static void oneKey() {
        scenario = "单键首查";
        fresh();
        pinyin5("");
        String[] first = {"了", "就", "看", "来", "将", "啦"};
        EngineWorker.deliver(first);
        check("l".equals(Keyboard.display) && Arrays.equals(first, Keyboard.shown)
                && stripItems("j k l 5 J K L").equals(Keyboard.syllables),
                "一次 5 回包仍为 l，保留候选前六项，左列有本键字母及本键数字");
        EngineWorker.deliverMore(k -> new String[0]);
        tap("候选切换");
        check(Keyboard.box.expanded() && "l".equals(Keyboard.display)
                && Keyboard.expandedWords.containsAll(Arrays.asList(first)), "展开后顶部仍是单个 l，候选可见");
        tap("候选切换", "空格");
        check("了".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "短按一次 5 再空格只上屏首选了");

        fresh();
        tap("5");
        check(stripItems("j k l 5 J K L").equals(Keyboard.syllables),
                "等待时单键 5 也不显示任何补全");
        // Exercise the engine lock command independently of what the strip offers.
        tap("音/le");
        check("le".equals(Keyboard.display) && Keyboard.allLocked && "le".equals(EngineWorker.input),
                "只按过 5，服务仍接受补全锁音指令并显示完整 le");
        EngineWorker.deliver("了");
        check("le".equals(Keyboard.display), "单键锁定 le 回包不截短");
        tap("解锁/0");
        check("l".equals(Keyboard.display) && Keyboard.locks == 0, "解锁 le 立即回到 l");
        EngineWorker.deliver(first);
        check("l".equals(Keyboard.display), "解锁 le 回包仍为 l");
        tap("音/jiu");
        EngineWorker.deliver("就");
        check("jiu".equals(Keyboard.display) && Keyboard.allLocked, "其他单键补全音节锁定后也完整显示");
        tap("改音/0");
        EngineWorker.deliver(first);
        check("l".equals(Keyboard.display) && Keyboard.locks == 0, "点顶部第一段解锁后回到单键预览");
        tap("重输", "5");
        EngineWorker.deliver(first);
        scenario = "重输后返回";
        chooseNine('5', 2, 'L');
        current(UPPER, "L");
        fresh();
        tap("5");
        scenario = "单键等待";
        chooseNine('5', 2, 'L');
        current(UPPER, "L");
        fresh();
    }

    private static void lowercase() {
        fresh();
        tap("长按/l");
        check(Keyboard.state == PINYIN && "l".equals(Keyboard.display) && Keyboard.locks == 1
                && Keyboard.allLocked && "l".equals(EngineWorker.input) && ime.text.length() == 0,
                "空组合选小写进入单字母拼音锁");
        EngineWorker.deliver("了","你");
        check(Arrays.asList(Keyboard.shown).contains("了") && !Arrays.asList(Keyboard.shown).contains("你")
                && "l".equals(Keyboard.display), "小写锁允许该声母的补全，顶部保留选中字母");
        tap("解锁/0");
        check("5".equals(Keyboard.raw) && Keyboard.locks == 0, "左列可按原键码解锁单字母");
        tap("重输","6","4","长按/l");
        check("64'l".equals(EngineWorker.input) && Keyboard.locks == 1 && !Keyboard.allLocked
                && Keyboard.syllables.contains("ni") && ime.text.length() == 0, "末位单独锁定且前码仍可改选");
        EngineWorker.deliver("你");
        tap("词/你");
        check("你".contentEquals(ime.text) && "l".equals(EngineWorker.input) && Keyboard.allLocked,
                "只消费前缀时保留末位字母锁");
        tap("退格");
        check(ime.text.length() == 0 && "64'l".equals(Keyboard.raw) && Keyboard.locks == 1,
                "拼音退格恢复包括末位字母锁");
        tap("音/ni","5","长按/k");
        check("ni'l'5'k".equals(EngineWorker.input) && Keyboard.locks == 3
                && Keyboard.state == PINYIN, "左列锁音与追加字母、短按混合");
        tap("长按/M");
        current(UPPER, "MILLK");

        six("追加小写");
        tap("长按/k");
        check(Keyboard.state == PINYIN && "555555'k".equals(EngineWorker.input)
                && Keyboard.locks == 1 && Keyboard.display.endsWith("'k")
                && Keyboard.shown.length == 0 && ime.text.length() == 0, "声母兜底追加字母只重算拼音");
    }

    private static void exits() {
        for (String choice : new String[]{"L", "5"}) {
            String text = choice + "n" + choice;
            for (String action : new String[]{"词/" + text, "空格", "回车", "，", "英文", "符号", "数字", "0", "长按/1"}) {
                scenario = "提交 " + choice + action;
                fresh();
                tap("长按/" + choice, "长按/n", "5");
                int enters = ime.enters, actions = ime.editorActions;
                tap("候选切换", "置顶/" + text, "词/过期", "音/la", "改音/0", "分词");
                current(choice.equals("5") ? DIGITS : UPPER, text);
                tap(action);
                String suffix = action.equals("，") || action.equals("0") ? action : action.equals("长按/1") ? "1" : "";
                String host = text + suffix;
                check(host.contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.state == PINYIN
                        && ime.enters == enters && ime.editorActions == actions && Keyboard.suggestions.length == 0,
                        "确认只交原文，隐式提交先交原文再执行 " + choice + action);
                if (action.equals("英文")) {
                    check(Keyboard.mode == JiugongService.Mode.LETTERS, "提交后切英文 " + choice);
                    tap("中文");
                } else if (action.equals("符号")) {
                    check(Keyboard.mode == JiugongService.Mode.SYMBOLS, "提交后切符号 " + choice);
                    tap("符号返回");
                } else if (action.equals("数字")) {
                    check(Keyboard.mode == JiugongService.Mode.NUMBERS, "提交后切数字页 " + choice);
                    tap("返回");
                }
                pinyin5(host);
                tap("长按/A","5");
                check("LJ".equals(Keyboard.display), "提交清除记住的字母 " + action + choice);
            }
            for (String action : new String[]{"词/" + choice, "空格", "回车", "，", "英文"}) {
                scenario = "拒收 " + choice + action;
                fresh();
                tap("长按/" + choice);
                ime.rejectCommit = true;
                tap(action);
                ime.rejectCommit = false;
                current(choice.equals("5") ? DIGITS : UPPER, choice);
                tap("5","空格","退格");
                check(choice.contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.state == PINYIN,
                        "拒收保留原串，重试成功后普通退格 " + choice + action);
            }
            for (String exit : new String[]{"退格", "重输", "清空", "收起", "隐藏", "换框", "结束视图", "直输"}) {
                scenario = "退出 " + choice + exit;
                fresh();
                tap("长按/L");
                if (choice.equals("5")) tap("长按/5");
                switch (exit) {
                    case "隐藏": ime.onWindowHidden(); ime.onWindowShown(); break;
                    case "换框": start(TYPE_CLASS_TEXT); break;
                    case "结束视图": ime.onFinishInputView(false); start(TYPE_CLASS_TEXT); break;
                    case "直输":
                        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
                        tap("长按/L","长按/5","英文长按/w");
                        check("w".contentEquals(ime.text) && Keyboard.shown.length == 0 && Keyboard.raw.isEmpty()
                                && Keyboard.mode == JiugongService.Mode.LETTERS, "直输框无组合和候选 " + choice);
                        fresh();
                        break;
                    default: tap(exit);
                }
                pinyin5("");
                tap("长按/A","5");
                current(UPPER, "LJ");
            }
        }
        fresh();
        tap("长按/L","5","退格","5");
        current(UPPER, "LL");
        tap("词/LL","退格");
        check("L".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "点大写候选后退格不恢复拼音");
        fresh();
        tap("长按/5","6","词/56","退格");
        check("5".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "点数字候选后退格不恢复拼音");
        fresh();
        tap("6","4","空格","长按/L","5");
        EngineWorker.deliver("你");
        check("你".contentEquals(ime.text) && "LL".equals(Keyboard.display)
                && Keyboard.state == UPPER, "先前空格排队确认，后续选择与短按保持顺序");
        fresh();
        tap("6","4","空格","长按/L","5");
        ime.onWindowHidden();
        if (EngineWorker.pending != null) EngineWorker.deliver("你");
        ime.onWindowShown();
        check(Keyboard.state == PINYIN && Keyboard.raw.isEmpty() && ime.text.length() == 0,
                "查询未完成时隐藏键盘丢弃待确认与排队选择");
        fresh();
        tap("长按/l");
        ime.onWindowHidden();
        ime.onWindowShown();
        check(Keyboard.raw.isEmpty() && Keyboard.locks == 0, "隐藏键盘也清除单字母锁");
    }

    static SelectionStrip strip(String labels, int width, int center) {
        return new SelectionStrip(labels, width, center, 60, 44, 46, center, 94, 8);
    }

    private static void cancelOutside(String labels) {
        String raw = Keyboard.raw, display = Keyboard.display, host = ime.text.toString();
        String[] shown = Keyboard.shown.clone();
        Composition.State state = Keyboard.state;
        JiugongService.Mode mode = Keyboard.mode;
        boolean upper = Keyboard.uppercase, locked = Keyboard.locked;
        int queries = EngineWorker.queries;
        for (int releaseY : new int[]{13, 60, 94}) {
            SelectionStrip s = strip(labels, 360, 180);
            int x = s.edge(1) + 1;
            s.move(x, 32);
            check(s.selected() == 1, "取消前确已滑入第二格 " + labels + "/" + releaseY);
            String action = s.finish(x, releaseY);
            if (action != null) tap(action);
            check(action == null && s.selected() == -1 && Keyboard.mode == mode && Keyboard.state == state
                    && Keyboard.uppercase == upper && Keyboard.locked == locked && raw.equals(Keyboard.raw)
                    && display.equals(Keyboard.display) && Arrays.equals(shown, Keyboard.shown)
                    && host.contentEquals(ime.text) && EngineWorker.queries == queries,
                    "滑出后松手无动作，状态、顶部、候选和宿主保持 " + mode + "/" + state + "/" + releaseY);
        }
    }

    private static void geometry() {
        String[] expected = {"ABC2abc","DEF3def","GHI4ghi","JKL5jkl","MNO6mno",
                "PQRS7pqrs","TUV8tuv","WXYZ9wxyz","W2w"};
        for (int i = 0; i < expected.length; i++) {
            String labels = i == 8 ? SelectionStrip.english("w", EnglishGrid.hold(0, 1))
                    : SelectionStrip.nine((char)('2' + i));
            SelectionStrip s = strip(labels, 360, 180);
            String prefix = i == 8 ? "英文长按/" : "长按/";
            check(expected[i].equals(labels) && s.selected() == labels.length() / 2
                    && s.top == 14 && s.left * 2 + s.width == 360
                    && (prefix + expected[i].charAt(s.selected())).equals(s.finish(180, 94)),
                    "逐字顺序、居中、默认高亮和原地松手 " + expected[i]);
            s.move(s.edge(0) + 1, 94);
            check(s.selected() == 0, "原键横滑按横坐标落格 " + labels);
            for (int j = 0; j < labels.length(); ++j) {
                s.move(s.edge(j), s.top);
                check(s.selected() == j && (prefix + expected[i].charAt(j)).equals(
                        s.finish(s.edge(j + 1) - 0.1f, 59)), "向右滑过边界第 " + j + " 格 " + labels);
            }
            for (int j = labels.length() - 1; j >= 0; --j) {
                s.move((s.edge(j) + s.edge(j+1)) / 2f, 32);
                check(s.selected() == j, "向左滑回第 " + j + " 格 " + labels);
            }
            check(s.finish(180, 13) == null && s.selected() == -1 && s.finish(180, 60) == null,
                    "滑出上下边界不产生动作 " + labels);
        }
        check(strip(expected[5], 360, 180).width / 9 < strip(expected[3], 360, 180).width / 7,
                "九格自适应收窄");
        for (int width : new int[]{240, 320, 360, 411, 720}) {
            int pad = KeyboardGrid.PAD_DP;
            PinyinGrid p = new PinyinGrid(60, 1);
            EnglishGrid e = new EnglishGrid(1);
            p.setWidth(width - 2 * pad);
            e.setWidth(width - 2 * pad);
            for (int n : new int[]{2, 9, 0, 1}) {
                int col = n >= 2 ? (n-1) % 3 + 1 : n * 9;
                int center = pad + Math.round(n >= 2 ? (p.left(col, false) + p.right(col, false)) / 2
                        : (e.left(0, col) + e.right(0, col)) / 2);
                String labels = n >= 2 ? SelectionStrip.nine((char)('0' + n))
                        : SelectionStrip.english(EnglishGrid.letter(0, col, false), EnglishGrid.hold(0, col));
                SelectionStrip s = strip(labels, width, center);
                check(s.left >= 0 && s.edge(labels.length()) <= width
                        && s.left == Math.max(0, Math.min(width - s.width, center - s.width / 2))
                        && s.finish(center, 94).endsWith(labels.substring(labels.length()/2,labels.length()/2+1)),
                        "边缘键不出界且原地松手仍选中间 " + width + " " + labels);
            }
        }

        six("滑出取消");
        cancelOutside(SelectionStrip.nine('5'));
        fresh();
        tap("长按/L");
        cancelOutside(SelectionStrip.nine('6'));
        current(UPPER, "L");
        tap("6");
        current(UPPER, "LM");
        tap("长按/5");
        cancelOutside(SelectionStrip.nine('7'));
        current(DIGITS, "56");
        fresh();
        tap("英文");
        cancelOutside(SelectionStrip.english(EnglishGrid.letter(0, 1, Keyboard.uppercase), EnglishGrid.hold(0, 1)));
        for (int i = 0; i < 3; i++) {
            if (i == 1) tap("大写");
            if (i == 2) tap("大写","大写");
            boolean upper = Keyboard.uppercase, locked = Keyboard.locked;
            check(upper == (i != 1) && locked == (i == 2), "W 选择前进入预期 Shift 状态 " + i);
            String host = ime.text.toString();
            for (int j = 0; j < 3; j++) {
                String labels = SelectionStrip.english(EnglishGrid.letter(0, 1, upper), EnglishGrid.hold(0, 1));
                SelectionStrip w = strip(labels, 360, 55);
                w.move(w.edge(j) + 2, 30);
                check(w.selected() == j && "W2w".equals(labels), "英文 W 真实键面与滑动高亮 " + i + "/" + j);
                tap(w.finish(w.edge(j) + 2, 30));
                host += "W2w".charAt(j);
                check(host.contentEquals(ime.text) && Keyboard.uppercase == upper && Keyboard.locked == locked
                        && Keyboard.raw.isEmpty() && Keyboard.display.isEmpty() && Keyboard.shown.length == 0
                        && Keyboard.mode == JiugongService.Mode.LETTERS, "英文 W 三格直出保持 Shift " + i + "/" + j);
            }
        }
        fresh();
    }

    static void run() {
        oneKey();
        examples();
        lowercase();
        exits();
        geometry();
    }
}
