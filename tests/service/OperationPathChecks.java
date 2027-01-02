package app.jiugong.ime;

import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.view.inputmethod.EditorInfo;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.finishLookup;

/** End-to-end paths with independently specified boundaries, leaders and complete learning rows. */
final class OperationPathChecks {
    private static WordFrequency db;
    private static SharedPreferences settings;
    private static long now;
    private static int failures;

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message + " | " + ime.text + " / " + Keyboard.staged
                + " / " + Keyboard.raw + " / " + Arrays.stream(Keyboard.shown).limit(6).toList());
    }

    private static void scenario(String label, Runnable actions) {
        now += 601_000;
        fresh();
        db.clear();
        try {
            actions.run();
            check(true, "操作矩阵 " + label);
        } catch (AssertionError failure) {
            failures++;
            System.out.println("FAIL 操作矩阵 " + label + " " + failure.getMessage());
        }
    }

    private static void resolve() {
        if (EngineWorker.pending != null) finishLookup();
    }

    private static void type(String digits) {
        for (char d : digits.toCharArray()) tap(d == '\'' ? "分词" : String.valueOf(d));
        resolve();
    }

    private static void panel(boolean expanded) {
        if (Keyboard.box.expanded() != expanded) tap("候选切换");
        require(Keyboard.box.expanded() == expanded, "切换候选栏");
    }

    private static void leaders(String... prefix) {
        List<String> expected = Arrays.asList(prefix);
        boolean open = Keyboard.box.expanded();
        panel(false);
        require(Arrays.stream(Keyboard.shown).limit(prefix.length).toList().equals(expected), "折叠应为 " + expected);
        panel(true);
        require(Keyboard.expandedWords.stream().limit(prefix.length).toList().equals(expected),
                "展开应为 " + expected + " 实为 " + Keyboard.expandedWords.stream().limit(prefix.length).toList());
        panel(open);
    }

    private static void state(String text, String staged, String raw, String lead) {
        require(text.contentEquals(ime.text) && staged.equals(Keyboard.staged) && raw.equals(Keyboard.raw),
                "应为 " + text + " / " + staged + " / " + raw);
        if (lead.isEmpty()) require(Keyboard.shown.length == 0, "不应有组合候选");
        else leaders(lead);
    }

    private static void choose(String word, int end, boolean expanded) {
        panel(expanded);
        if (expanded) {
            List<CandidatePanel.Item> hits = Keyboard.expandedItems.stream()
                    .filter(i -> i.word.equals(word) && i.end == end).toList();
            require(hits.size() == 1, "展开按钮 " + word + "/" + end);
            tap(hits.get(0).action());
        } else {
            require(Collections.frequency(Arrays.asList(Keyboard.shown), word) == 1, "折叠按钮 " + word);
            tap("词/" + word);
        }
        resolve();
    }

    private static void confirm() {
        now += 4001;
        if (android.os.Handler.pending != null) android.os.Handler.pending.run();
    }

    // Each argument specifies the stored key (including spelling or digits) and count.
    private static void rows(String... expected) {
        List<String> actual = db.entries().stream().map(e -> e.key + "=" + e.count).sorted().toList();
        require(actual.equals(Arrays.stream(expected).sorted().toList()),
                "学习应为 " + Arrays.toString(expected) + " 实为 " + actual);
    }

    private static void done(String text, String... expected) {
        state(text, "", "", "");
        confirm();
        rows(expected);
    }

    private static void editor(int field, boolean restart, boolean named) {
        EditorInfo info = new EditorInfo();
        info.inputType = android.text.InputType.TYPE_CLASS_TEXT;
        info.packageName = named ? "test.paths" : null;
        info.fieldId = field;
        ime.onStartInput(info, restart);
        ime.onStartInputView(info, restart);
        ime.onWindowShown();
        resolve();
    }

    private static void rotate() {
        Configuration config = new Configuration();
        config.orientation = Configuration.ORIENTATION_LANDSCAPE;
        ime.onConfigurationChanged(config);
        ime.onCreateInputView();
    }

    private static void resume(String page, String action) {
        boolean named = !action.equals("无包名同框重启");
        editor(7, false, named);
        type("24426");
        state("", "", "24426", "爱好");
        choose("AI", 2, false);
        state("", "AI", "426", "好");
        if (!page.equals("中文")) tap(page);
        boolean change = action.equals("换框");
        if (action.equals("临时收起")) {
            ime.onWindowHidden();
            ime.onFinishInputView(false);
        }
        if (action.equals("旋转重建")) rotate();
        if (!action.equals("直接返回")) editor(change ? 8 : 7, true, named);
        if (change) {
            require(Keyboard.mode == JiugongService.Mode.PINYIN, "换框未取消旧页");
            state("", "", "", "");
            rows();
            type("64");
            state("", "", "64", "你");
            choose("米", 2, true);
            done("米", "米\tmi=1");
            return;
        }
        switch (page) {
            case "英文": require(Keyboard.mode == JiugongService.Mode.LETTERS, "英文页"); tap("中文"); break;
            case "数字": require(Keyboard.mode == JiugongService.Mode.NUMBERS, "数字页"); tap("返回"); break;
            case "符号": require(Keyboard.mode == JiugongService.Mode.SYMBOLS, "符号页"); tap("符号返回"); break;
        }
        resolve();
        state("", "AI", "426", "好");
        rows();
        choose("好", 3, true);
        done("AI好", "AI好\t24426=1");
    }

    private static void pages() {
        for (String page : List.of("中文", "英文", "符号", "数字"))
            for (String action : List.of("直接返回", "旋转重建", "无包名同框重启", "临时收起", "换框")) {
                if (page.equals("中文") && action.equals("直接返回")) continue;
                scenario(page + "页 " + action, () -> resume(page, action));
            }
    }

    // Triples give the physical keys, expected leader before the pick and visible target.
    private static void mixedCase(boolean expanded, String... spans) {
        String code = "", sentence = "";
        for (int i = 0; i < spans.length; i += 3) {
            code += spans[i];
            sentence += spans[i + 2];
        }
        String label = (expanded ? "展开 " : "折叠 ") + code + " " + sentence
                + (InputSettings.NEURAL.read(settings) ? "" : "（关闭智能排序）");
        String original = code, result = sentence;
        scenario("混排 " + label, () -> {
            int before = ime.commitAttempts;
            type(original);
            String staged = "", remaining = original;
            for (int i = 0; i < spans.length; i += 3) {
                state("", staged, remaining, spans[i + 1]);
                confirm();
                rows();
                int end = spans[i].length();
                choose(spans[i + 2], end, expanded);
                staged += spans[i + 2];
                remaining = remaining.substring(end);
            }
            require(ime.commitAttempts == before + 1, "耗尽后只提交一次");
            String row = result + "\t" + original;
            done(result, row + "=1");
            type(original);
            state(result, "", original, result);
            rank(result, 1); // 已学整句先于原生和所有纠错项。
            choose(result, original.length(), !expanded);
            done(result + result, row + "=2");
        });
    }

    private static void rank(String word, int position) {
        boolean open = Keyboard.box.expanded();
        panel(false);
        int folded = Arrays.asList(Keyboard.shown).indexOf(word) + 1;
        panel(true);
        int full = Keyboard.expandedWords.indexOf(word) + 1;
        require(folded == position && full == position,
                word + " 应排 " + position + " 实排 " + folded + "/" + full);
        panel(open);
    }

    private static void mixed() {
        for (boolean expanded : new boolean[]{false, true}) {
            // This ambiguous 17-key code also has complete full-spelling paths.
            // Check both leaders and verify AI remains selectable and learnable.
            mixedCase(expanded, "24","辞职能撰写","AI", "9446364","只能撰写","智能",
                    "94826","撰写","转", "943","这","写");
            try {
                InputSettings.NEURAL.save(settings, false);
                mixedCase(expanded, "24","比只能撰写","AI", "9446364","只能撰写","智能",
                        "94826","撰写","转", "943","这","写");
            } finally { InputSettings.NEURAL.reset(settings); }
            for (String form : List.of("AI", "ai", "Ai")) {
                mixedCase(expanded, "24","饼干",form, "64426","你好","你好");
                mixedCase(expanded, "24","并",form, "64","你","你好");
                mixedCase(expanded, "96","我爱好","我", "24","爱好",form, "426","好","好");
                mixedCase(expanded, "426","好比","好", "24","比",form);
                mixedCase(expanded, "24","此次好",form, "24","爱好","ai", "426","好","好");
            }
            mixedCase(expanded, "24","此次","AI", "24","比","Ai");
            mixedCase(expanded, "43556","和","hello", "24","比","AI");
            mixedCase(expanded, "474663","期末带","iPhone", "24","比","ai");
        }
    }

    private static void segments() {
        for (boolean expanded : new boolean[]{false, true}) {
            String bar = expanded ? "展开" : "折叠";
            scenario("分段 " + bar + " 错段退回重选空格", () -> {
                type("64426");
                state("", "", "64426", "你好");
                choose("米", 2, expanded);
                state("", "米", "426", "好");
                tap("退格");
                resolve();
                state("", "", "64426", "你好");
                choose("你", 2, !expanded);
                state("", "你", "426", "好");
                rows();
                tap("空格");
                done("你好", "你好\t64426=1");
            });
            scenario("分段 " + bar + " 末段空格与整句复选", () -> {
                type("64426");
                choose("你", 2, expanded);
                state("", "你", "426", "好");
                tap("空格");
                done("你好", "你好\t64426=1", "你好\tni hao=1");
                fresh();
                type("64426");
                state("", "", "64426", "你好");
                choose("你好", 5, !expanded);
                done("你好", "你好\t64426=2", "你好\tni hao=1");
            });
            scenario("分段 " + bar + " 连退三段跨栏改写", () -> {
                type("642443556426");
                choose("你", 2, expanded);
                choose("ai", 2, !expanded);
                choose("hello", 5, expanded);
                state("", "你aihello", "426", "好");
                tap("退格"); resolve();
                state("", "你ai", "43556426", "和");
                tap("退格"); resolve();
                state("", "你", "2443556426", "闭合");
                tap("退格"); resolve();
                state("", "", "642443556426", "你闭合");
                rows();
                choose("你", 2, !expanded);
                choose("Ai", 2, expanded);
                choose("hello", 5, !expanded);
                choose("好", 3, expanded);
                done("你Aihello好", "你Aihello好\t642443556426=1");
            });
            scenario("分段 " + bar + " 上屏后立即退回改选", () -> {
                type("24426");
                choose("AI", 2, expanded);
                choose("好", 3, !expanded);
                state("AI好", "", "", "");
                tap("退格"); resolve();
                state("", "", "24426", "爱好");
                confirm();
                rows();
                choose("AI", 2, !expanded);
                choose("号", 3, expanded);
                done("AI号", "AI号\t24426=1");
            });
        }
    }

    private static void continueTyping(String before) {
        type("64");
        state(before, "", "64", "你");
        choose("米", 2, true);
        done(before + "米", "米\tmi=1");
    }

    private static void holdThree() {
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.tick();
        Keyboard.repeat.stop();
        resolve();
    }

    private static void deletions() {
        scenario("删除 逐键退空再打", () -> {
            type("64426");
            String code = "64426";
            for (String lead : List.of("你哈", "你好", "你", "嗯", "")) {
                tap("退格"); resolve();
                code = code.substring(0, code.length() - 1);
                state("", "", code, lead);
                rows();
            }
            continueTyping("");
        });
        scenario("删除 长按退三键继续点选", () -> {
            type("64426");
            holdThree();
            state("", "", "64", "你");
            choose("米", 2, false);
            done("米", "米\tmi=1");
        });
        scenario("删除 收起联想再删已上屏汉字", () -> {
            type("64"); choose("米", 2, true);
            require(Keyboard.suggestions.length > 0, "应有接词");
            tap("退格");
            state("米", "", "", "");
            tap("退格");
            done("");
            type("426"); leaders("好");
            choose("好", 3, false);
            done("好", "好\thao=1");
        });
        scenario("删除 英文末段退一字母取消整句学习", () -> {
            type("6424"); choose("你", 2, true);
            state("", "你", "24", "比");
            choose("AI", 2, false);
            state("你AI", "", "", "");
            tap("退格");
            done("你A");
            continueTyping("你A");
        });
        for (boolean undo : new boolean[]{false, true}) {
            scenario("删除 长按删上屏文本 " + (undo ? "下滑撤回" : "直接续打"), () -> {
                type("43556"); choose("hello", 5, false);
                holdThree();
                done("he");
                if (undo) tap(DeleteSwipe.UNDO);
                continueTyping(undo ? "hello" : "he");
            });
        }
        for (String page : List.of("中文", "英文", "符号", "数字")) {
            scenario("删除 " + page + "页清空与恢复正文和已选段", () -> {
                type("43556"); choose("hello", 5, true);
                type("24426"); choose("AI", 2, false);
                state("hello", "AI", "426", "好");
                if (!page.equals("中文")) tap(page);
                tap(DeleteSwipe.DELETE);
                state("", "", "", "");
                rows();
                tap(DeleteSwipe.UNDO);
                if (page.equals("数字")) tap("返回");
                if (page.equals("英文")) tap("中文");
                if (page.equals("符号")) tap("符号返回");
                resolve();
                state("hello", "AI", "426", "好");
                choose("好", 3, true);
                done("helloAI好", "AI好\t24426=1");
            });
        }
        scenario("删除 上滑清空后直接打新词", () -> {
            type("24426"); choose("AI", 2, true);
            tap(DeleteSwipe.DELETE);
            done("");
            continueTyping("");
        });
    }

    private static void locks() {
        for (boolean expanded : new boolean[]{false, true}) {
            String bar = expanded ? "展开" : "折叠";
            scenario("锁音 " + bar + " 退锁换读音", () -> {
                type("64"); panel(expanded);
                Build058Checks.choose("mi");
                state("", "", "mi", "米");
                tap("退格"); resolve();
                state("", "", "64", "你");
                Build058Checks.choose("ni");
                state("", "", "ni", "你");
                choose("你", 2, expanded);
                done("你", "你\tni=1");
            });
            scenario("锁音 " + bar + " 全锁解首音后重选分段", () -> {
                type("64426"); panel(expanded);
                Build058Checks.choose("mi");
                Build058Checks.choose("hao");
                state("", "", "mi'hao", "米好");
                require(Keyboard.allLocked, "应显示可解锁项");
                tap("解锁/0"); resolve();
                state("", "", "64426", "你好");
                Build058Checks.choose("ni");
                Build058Checks.choose("hao");
                choose("你", 2, expanded);
                state("", "你", "hao", "好");
                rows();
                choose("好", 3, !expanded);
                done("你好", "你好\t64426=1");
            });
            scenario("锁音 " + bar + " 解末音重锁", () -> {
                type("64426"); panel(expanded);
                Build058Checks.choose("ni");
                Build058Checks.choose("hao");
                require(Keyboard.allLocked, "应能解锁第二段");
                tap("解锁/1"); resolve();
                state("", "", "ni'426", "你好");
                Build058Checks.choose("gan");
                choose("你敢", 5, expanded);
                done("你敢", "你敢\tni gan=1");
            });
        }
    }

    private static void panels() {
        scenario("面板 第200项上屏后复打", () -> {
            type("64"); leaders("你");
            panel(true);
            require(Keyboard.expandedItems.size() == 200
                    && Keyboard.expandedItems.get(199).word.equals("你是"), "末项你是");
            choose("你是", 2, true);
            done("你是", "你是\t64=1");
            type("64"); state("你是", "", "64", "你是"); rank("你是", 1);
            choose("你是", 2, false);
            done("你是你是", "你是\t64=2");
        });
        // 0.1.86 limited English completions. Keep the original 744 learning path too.
        scenario("面板 744 深位上屏后复打", () -> {
            type("744"); leaders("是");
            panel(true);
            require(Keyboard.expandedItems.size() == 199
                    && Keyboard.expandedItems.get(191).word.equals("提高"), "第192项提高");
            choose("提高", 3, true);
            done("提高", "提高\t744=1");
            type("744"); state("提高", "", "744", "提高"); rank("提高", 1);
            choose("提高", 3, false);
            done("提高提高", "提高\t744=2");
        });
        for (boolean expanded : new boolean[]{false, true}) {
            scenario("面板 " + (expanded ? "展开" : "折叠") + " 置顶忘记取消置顶再学", () -> {
                type("64"); choose("米", 2, expanded);
                done("米", "米\tmi=1");
                type("64"); leaders("米", "你");
                panel(expanded);
                tap("置顶/米");
                leaders("米", "你");
                require(Keyboard.dispatch.canForget("米"), "菜单应可忘记");
                tap("忘记/米");
                require(!Keyboard.dispatch.canForget("米") && Keyboard.pins.contains("米"), "忘记应保留置顶");
                rows();
                leaders("米", "你");
                tap("置顶/米");
                leaders("你", "米", "那个");
                rank("呢", 10);
                choose("米", 2, !expanded);
                done("米米", "米\tmi=1");
            });
        }
    }

    private static void tools() {
        for (String name : List.of("剪贴板", "常用语")) {
            scenario("插入 " + name + "后继续打", () -> {
                if (name.equals("剪贴板")) ime.clipboard.copy("资料", true);
                else new LocalTexts.Phrases(ime.getSharedPreferences(LocalTexts.PHRASES, 0)).edit(0, "资料");
                tap(name);
                require(Keyboard.panel != null && Keyboard.panel.text(0).equals("资料"), "插入项");
                act(TextPanel.Action.SELECT, 0);
                tap(name);
                done("资料");
                continueTyping("资料");
            });
        }
        for (String symbol : List.of("。", "！", "😊")) {
            for (String action : List.of("直接", "确认前接词", "确认后接词")) {
                scenario("插入 " + action + "点联想" + symbol + "续打", () -> {
                    boolean suffix = !action.equals("直接");
                    boolean early = action.equals("确认前接词");
                    type("64"); choose("你", 2, false);
                    rows();
                    if (suffix) {
                        if (!early) {
                            confirm();
                            rows("你\tni=1");
                        }
                        require(Arrays.asList(Keyboard.suggestions).contains("好"), "接词好");
                        tap("联想/好");
                        // As in FrequencyChecks, accepting a predicted suffix adds no rows.
                        if (early) rows();
                        else rows("你\tni=1");
                    }
                    require(Keyboard.quickSymbols.contains(symbol), "符号联想 " + symbol);
                    tap("联想/" + symbol);
                    String before = (suffix ? "你好" : "你") + symbol;
                    state(before, "", "", "");
                    type("64");
                    state(before, "", "64", "你");
                    choose("米", 2, true);
                    if (early) done(before + "米", "米\tmi=1");
                    else done(before + "米", "你\tni=1", "米\tmi=1");
                });
            }
        }
    }

    private static void controls() {
        deletions();
        locks();
        panels();
        tools();
        for (String page : List.of("英文", "符号", "数字")) {
            scenario("切页 未选段 " + page + "页返回保留未消费键", () -> {
                type("4355624");
                state("", "", "4355624", "和");
                tap(page, page.equals("英文") ? "中文" : page.equals("符号") ? "符号返回" : "返回");
                resolve();
                state("和", "", "55624", "金币");
                rows();
                choose("金币", 5, false);
                done("和金币", "金币\t55624=1");
            });
        }
    }

    private static void learn(String code, String word, int times) {
        for (int i = 0; i < times; i++) {
            fresh();
            type(code);
            choose(word, code.length(), i % 2 != 0);
            state(word, "", "", "");
            confirm();
        }
    }

    private static WordFrequency.Entry entry(String key) {
        return db.entries().stream().filter(e -> e.key.equals(key)).findFirst()
                .orElseThrow(() -> new AssertionError("缺学习记录 " + key));
    }

    private static void ordinaryRanking() {
        scenario("词频 一次单字与生效门槛", () -> {
            type("64");
            leaders("你", "米", "那个");
            rank("呢", 10);
            choose("米", 2, false);
            rows();
            type("64");  // A new digit confirms the preceding pick without a timer tick.
            state("米", "", "64", "米");
            leaders("米", "你", "那个");
            rank("呢", 10);
            rows("米\tmi=1");
            try {
                InputSettings.THRESHOLD.save(settings, "2");
                leaders("你", "米", "那个");
                rank("呢", 10);
                choose("米", 2, true);
                done("米米", "米\tmi=2", "@米\t米=1");
                type("64");
                leaders("米", "你");
            } finally { InputSettings.THRESHOLD.reset(settings); }
        });
        scenario("词频 一次整词与异音锁", () -> {
            learn("64426", "米高", 1);
            type("64426");
            state("米高", "", "64426", "米高");
            leaders("米高", "你好", "你敢");
            Build058Checks.choose("ni");
            state("米高", "", "ni'426", "你好");
            rank("米高", 0);
            rows("米高\tmi gao=1");
        });
        scenario("词频 原生首选一次仍第一", () -> {
            learn("64", "你", 1);
            type("64"); state("你", "", "64", "你");
            rows("你\tni=1");
        });
        scenario("词频 同码三二一次与旧设置", () -> {
            learn("64", "米", 2);
            learn("64", "迷", 3);
            learn("64", "拟", 1);
            type("64");
            state("拟", "", "64", "迷");
            leaders("迷", "米", "拟", "你", "那个");
            rank("呢", 10);
            try {
                InputSettings.PROMOTIONS.save(settings, "1");
                leaders("迷", "米", "拟", "你", "那个");
                rank("呢", 10);
                InputSettings.PROMOTIONS.save(settings, "0");
                leaders("你", "米", "那个", "美国", "迷");
                rank("呢", 10);
                choose("米", 2, false);
                done("拟米", "米\tmi=3", "迷\tmi=3", "拟\tni=1", "@拟\t米=1");
            } finally { InputSettings.PROMOTIONS.reset(settings); }
        });
        scenario("词频 相同次数按权重及最近使用", () -> {
            for (String word : List.of("米", "拟", "迷", "尼", "密")) learn("64", word, 1);
            type("64");
            state("密", "", "64", "密");
            leaders("密", "尼", "迷", "拟", "米", "你", "那个");
            rank("呢", 11);
            rows("米\tmi=1", "拟\tni=1", "迷\tmi=1", "尼\tni=1", "密\tmi=1");
        });
        scenario("词频 两次首选胜过一次高权重", () -> {
            type("744"); rank("石", 9);
            choose("石", 3, true);
            done("石", "石\tshi=1");
            fresh(); type("744"); tap("置顶/时");
            try {
                leaders("时", "石", "是");
                learn("744", "时", 2);
                type("744"); state("时", "", "744", "时");
            } finally { tap("置顶/时"); }
            leaders("时", "石", "是");
            rows("时\tshi=2", "石\tshi=1");
            require(entry("石\tshi").weight == 1 && Math.abs(entry("时\tshi").weight - 0.35) < 1e-6,
                    "高位低增益与深位高增益");
        });
        scenario("词频 误选改选改变首位", () -> {
            type("744"); leaders("是", "时");
            choose("是", 3, false);
            tap("退格", "退格");
            state("", "", "", "");
            type("744"); choose("时", 3, false);
            done("时", "-744\t是=1", "时\tshi=1");
            type("744"); leaders("时", "是");
            require(db.tier("744", "是") == 1, "误选一档");
        });
        scenario("词频 英文混排和关闭英文", () -> {
            type("8378"); leaders("test", "特区", "tests");
            choose("特区", 4, true);
            done("特区", "特区\tte qu=1");
            type("8378"); leaders("特区", "test");
            try {
                InputSettings.ENGLISH.save(settings, false);
                leaders("特区");
                rank("test", 0);
            } finally { InputSettings.ENGLISH.reset(settings); }
        });
        scenario("词频 单独点英文与逐键确认", () -> {
            type("86536"); leaders("token");
            choose("token", 5, true);
            done("token");
            fresh(); type("86536");
            for (String part : List.of("t", "o", "ken")) Build058Checks.choose(part);
            tap("回车");
            done("token", "token=1");
            type("86536"); state("token", "", "86536", "token");
        });
        scenario("词频 关闭学习保留计数不靠前", () -> {
            learn("64", "米", 1);
            type("64"); leaders("米", "你");
            try {
                InputSettings.LEARNING.save(settings, false);
                leaders("你", "米", "那个");
                rank("呢", 10);
                choose("米", 2, true);
                done("米米", "米\tmi=1");
            } finally { InputSettings.LEARNING.reset(settings); }
        });
    }

    private static void associatedRanking() {
        scenario("词频 三次搭配不能压过四次单字", () -> {
            learn("744", "石", 4);
            for (int i = 1; i <= 3; i++) {
                now += 601_000;
                fresh(); type("64426"); choose("你好", 5, false);
                type("744"); choose("市", 3, true);
                done("你好市", "你好\tni hao=" + i, "市\tshi=" + i, "@你好\t市=" + i, "石\tshi=4");
                require(entry("@你好\t市").draft() == (i < 3), "普通前词三次生效");
            }
            fresh(); type("744"); leaders("石", "市", "是");
            fresh(); type("64426"); choose("你好", 5, false);
            type("744"); state("你好", "", "744", "石");
            leaders("石", "市", "是");
            rows("你好\tni hao=4", "市\tshi=3", "@你好\t市=3", "石\tshi=4");
        });
        scenario("词频 一次造词排在两次整词后", () -> {
            learn("64426", "米高", 2);
            fresh(); type("64426");
            choose("你", 2, true); choose("郝", 3, false);
            done("你郝", "你郝\t64426=1", "你郝\tni hao=1", "米高\tmi gao=2");
            type("64426"); leaders("米高", "你郝", "你好");
            require(entry("你郝\tni hao").kind == WordFrequency.Kind.AUTO, "造词记录");
        });
        scenario("词频 造词草稿与重复分段", () -> {
            try {
                InputSettings.THRESHOLD.save(settings, "3");
                for (int i = 1; i <= 3; i++) {
                    fresh(); type("2426426"); leaders("长安");
                    rank("长按", 0);
                    choose("长", 5, false); choose("按", 2, true);
                    done("长按", "长按\t2426426=" + i, "长按\tchang an=1");
                }
                require(entry("长按\tchang an").draft(), "十分钟内造词只计一次");
                type("2426426"); leaders("长按", "长安");
            } finally { InputSettings.THRESHOLD.reset(settings); }
        });
        scenario("词频 造词达标即居首与五次主动命中", () -> {
            fresh(); type("2426426");
            choose("长", 5, false); choose("按", 2, true);
            done("长按", "长按\t2426426=1", "长按\tchang an=1");
            for (int i = 0; i <= 5; i++) {
                fresh(); type("2426426"); leaders("长按", "长安");
                require(entry("长按\tchang an").hits == i, "主动命中 " + i);
                // Same service and learned data. Isolate the absence of a full decoder phrase.
                CorrectionServiceChecks.enter("2426426");
                EngineWorker.deliver("长", "厂");
                if (i < 5) {
                    leaders("长按", "长");
                    // 主动命中仍要求点非首位，用置顶构造这个前提。
                    tap("置顶/长");
                    leaders("长", "长按");
                    choose("长按", 7, i % 2 == 0);
                    done("长按", "长按\t2426426=" + (i + 2), "长按\tchang an=" + (i + 2));
                    CorrectionServiceChecks.enter("2426426");
                    EngineWorker.deliver("长", "厂");
                    tap("置顶/长");
                } else leaders("长按", "长");
            }
            SharedPreferences store = ime.getSharedPreferences("candidate_pins", 0);
            store.edit().putString(PersonalWords.WORDS, "昌岸\tchang an").apply();
            try {
                CorrectionServiceChecks.enter("2426426");
                EngineWorker.deliver("长", "厂");
                leaders("长按", "昌岸");
                fresh(); type("2426426");
                state("", "", "2426426", "长按");
                rank("昌岸", 2);
                rows("长按\t2426426=6", "长按\tchang an=6");
            } finally { store.edit().remove(PersonalWords.WORDS).apply(); }
        });
        scenario("词频 一次整句跨计日衰减", () -> {
            type("24426"); choose("AI", 2, false); choose("好", 3, true);
            done("AI好", "AI好\t24426=1");
            type("24426"); leaders("AI好", "爱好");
            now += 86_400_000;
            fresh(); type("24426");
            state("", "", "24426", "AI好");
            rank("AI好", 1);
            rows("AI好\t24426=1");
            require(entry("AI好\t24426").effective(db.day()) < 0.25, "跨计日权重衰减不取消已满次数的资格");
        });
    }

    private static void frequency() {
        ordinaryRanking();
        associatedRanking();
    }

    static void run() {
        failures = 0;
        now = 20_000L * 86_400_000 + 3_600_000;
        ime = new JiugongService(() -> now);
        ime.onCreate();
        ime.onCreateInputView();
        db = WordFrequency.get(ime.getNoBackupFilesDir());
        settings = ime.getSharedPreferences("settings", 0);
        try {
            mixed();
            segments();
            controls();
            frequency();
            pages();
        } finally {
            ime.onDestroy();
        }
        if (failures != 0) throw new AssertionError("操作矩阵失败 " + failures);
    }
}
