package app.jiugong.ime;

import android.view.View;
import android.view.inputmethod.EditorInfo;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import static android.text.InputType.*;

// Hold a query until its result is delivered explicitly. This test checks the
// service's ordering, while EngineTest and CachedTest run real Rime separately.
final class EngineWorker {
    interface Result { void show(String[] words, ExpandedCandidates ready); }
    static int queries;
    static String input;
    static Result pending;
    static Composition request;
    static String[] primary;
    static Consumer<ExpandedCandidates> supplement;
    private final JiugongService service;
    EngineWorker(JiugongService service) { this.service = service; }
    static boolean requestedNeural, holdScore;
    static int scores;
    static NeuralRank lastScore;
    static Runnable delayed;
    private int generation;
    void score(NeuralRank request, Consumer<Integer> done) {
        scores++;
        lastScore = request;
        int id = generation;
        Runnable run = () -> {
            if (id == generation)
                done.accept(NeuralRank.score(request, () -> service.getAssets().open(NeuralRank.ASSET)));
        };
        if (holdScore) delayed = run; else run.run();
    }
    static boolean requestedBeam;
    static java.util.List<String> requestedPins;
    void query(Composition c, java.util.List<String> pins, boolean beam, boolean neural, Result callback, Consumer<ExpandedCandidates> expanded) {
        queries++;
        generation++;
        requestedNeural = neural;
        requestedBeam = beam && c.beamEligible();
        requestedPins = pins;
        request = new Composition(c);
        input = request.decoderInput();
        pending = callback;
        supplement = expanded;
    }
    void cancel() { generation++; pending = null; supplement = null; }
    void reset() { input = null; cancel(); }
    static void deliver(String... words) {
        Result current = pending;
        pending = null;
        primary = request.filterCandidates(words);
        current.show(primary, null);
    }
    static void deliverMore(Function<String, String[]> lookup) {
        ExpandedCandidates more = ExpandedCandidates.supplement(request, primary, lookup);
        if (more != null) supplement.accept(more);
    }
    // Match the worker's single delayed callback when no primary or exact abbreviation exists.
    static void finishEmptyLookup() {
        primary = request.filterCandidates(Associations.EMPTY);
        if (primary.length != 0 || !CandidatePins.needsSupplement(request, primary, requestedPins))
            throw new AssertionError("expected an empty lookup requiring a supplement");
        Result current = pending;
        pending = null;
        current.show(primary, ExpandedCandidates.supplement(request, primary, k -> Associations.EMPTY));
    }
}

final class GuideActivity { static final String EXTRA_SYMBOL_TAB = "symbol_tab"; }

final class Keyboard {
    long[] uiState(int category, int result) {
        return new long[]{1, category, tools?1:0, 48, 54,54,54,54,264,0,0,result};
    }
    static boolean night;
    boolean themeChanged(int uiMode) { return night != ((uiMode & 0x30) == 0x20); }
    void loadLayouts(android.content.SharedPreferences settings) {}
    interface Listener { void key(String action);
        default void exposed(boolean expanded, boolean page, int[] ranks, String[] words) {}
        default boolean canForget(String word) { return false; } }
    static Listener dispatch;
    static BackspaceRepeat repeat;
    static Runnable next;
    static String raw;
    static Composition.State state;
    static String[] shown;
    static String[] suggestions = {};
    static List<String> quickSymbols = Collections.emptyList();
    static Calculation calculation;
    static List<LocalTexts.Phrases.Entry> abbreviations;
    static Consumer<LocalTexts.Phrases.Entry> chooseAbbreviation;
    static ExpandedCandidates more;
    static java.util.List<String> expandedWords;
    static java.util.List<CandidatePanel.Item> expandedItems = java.util.Collections.emptyList();
    static String display, pronunciation, staged;
    String readingText() { return display; }
    static java.util.List<String> syllables;
    static JiugongService.Mode mode;
    static String enterLabel;
    static CandidateBox box;
    static boolean tools;
    static List<String> shortcuts = Collections.emptyList();
    static String confirmation;
    static String activeTool;
    static String[] marks;
    static boolean extending, canCopy;
    static TextPanel panel;
    static TextPanel.Listener actions;
    static android.inputmethodservice.InputMethodService local, abbreviation;
    static Consumer<Boolean> focusEdit;
    static Consumer<String> finishEdit;
    static String feedback;
    static int revealIndex;
    android.view.inputmethod.InputConnection beginTextEdit(String text, String abbr, boolean inAbbr,
            Consumer<Boolean> focus, Consumer<String> finish) {
        local = new android.inputmethodservice.InputMethodService();
        local.text.append(text);
        if (abbr != null) {
            abbreviation = new android.inputmethodservice.InputMethodService();
            abbreviation.text.append(abbr);
        }
        focusEdit = focus;
        finishEdit = finish;
        return editorConnection(inAbbr);
    }
    android.view.inputmethod.InputConnection editorConnection(boolean inAbbr) {
        return (inAbbr ? abbreviation : local).getCurrentInputConnection();
    }
    String textDraft() { return local.text.toString(); }
    String abbreviationDraft() { return abbreviation == null ? null : abbreviation.text.toString(); }
    void focusField(boolean inAbbr) { focusEdit.accept(inAbbr); }
    void endTextEdit() { local = abbreviation = null; finishEdit = null; focusEdit = null; }
    void localKey(int code, boolean inAbbr) { (inAbbr ? abbreviation : local).sendDownUpKeyEvents(code); }
    void feedback(String message) { feedback = message; }
    static boolean swipeEnabled;
    static String deleteHint;
    void enableDeleteSwipe(boolean enabled) { swipeEnabled = enabled; }
    void deleteHint(String message) { deleteHint = message; }
    void openTool(String name) {
        if (!tools) throw new AssertionError("tool without toolbar");
        repeat.stop();
        confirmation = null;
        activeTool = name;
        panel = null;
    }
    void showTexts(TextPanel content, TextPanel.Listener listener, int reveal) {
        panel = content;
        actions = listener;
        revealIndex = reveal;
    }
    void showToolMenu() {}
    void showToolbarEditor() {
        if (!"工具库".equals(activeTool)) throw new AssertionError("工具库必须独立打开");
    }
    void confirmClear(String action) { confirmation = action; }
    void refreshTools(String active) {
        shortcuts = tools ? new InputSettings.Tools(service.getSharedPreferences("settings", 0)).visible()
                : Collections.emptyList();
    }
    static String heightText;
    static boolean fillingHeight;
    void showHeightPanel(String text, boolean filling) {
        fillingHeight = filling;
        heightText = text;
    }
    void previewHeight(String text) { heightText = text; }
    void showOverview() {}
    void showSelection() {}
    void updateSelection(boolean selecting, boolean selected) {
        extending = selecting;
        canCopy = selected;
    }
    static int locks;
    static boolean allLocked;
    View view;
    private final JiugongService service;
    Keyboard(JiugongService service, Listener keys, CandidateBox candidateBox) {
        this.service = service;
        box = candidateBox;
        dispatch = keys;
        repeat = new BackspaceRepeat(keys, (task, delay) -> {
            if (delay != 72 || next != null) throw new AssertionError("timer scheduling");
            next = task;
        }, task -> { if (task == next) next = null; });
    }
    static void holdErase() {
        repeat.down(repeat);
        repeat.longPress(repeat);
    }
    static void tick() {
        Runnable task = next;
        next = null;
        task.run();
    }
    void clear() { activeTool=confirmation=null; shortcuts=quickSymbols=Collections.emptyList(); panel=null; tools=false; repeat.stop(); raw=""; shown=new String[0]; suggestions=new String[0]; display=""; syllables=new java.util.ArrayList<>(); locks=0; allLocked=false; enterLabel="回车"; }
    static boolean uppercase, locked;
    static boolean phone;
    static int rowHeight, candidateHeight, candidateSize, layoutCount;
    static boolean compact;
    private boolean wide;
    boolean updateSizes(int height, int barHeight, int size) {
        boolean landscape = service.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        int next = InputSettings.rowDp(height, landscape);
        boolean changed = rowHeight != next || candidateHeight != barHeight || candidateSize != size || wide != landscape;
        wide = landscape;
        rowHeight = next;
        candidateHeight = barHeight;
        candidateSize = size;
        return changed;
    }
    static String symbolCategory;
    static java.util.List<String> recent;
    void stopTouch() { repeat.stop(); }
    static java.util.List<String> pins;
    static boolean chineseAllowed;
    void layout(JiugongService.Mode m, boolean chinese, boolean upper,
                boolean shiftLocked, String[] sideSymbols, String symbolCategory, java.util.List<String> recentSymbols, boolean telephone) {
        layoutCount++;
        chineseAllowed = chinese;
        compact = wide;
        marks = m == JiugongService.Mode.NUMBERS ? KeyboardGrid.numberSide(telephone, sideSymbols) : sideSymbols;
        phone = telephone;
        mode = m;
        uppercase = upper;
        Keyboard.symbolCategory = symbolCategory;
        recent = recentSymbols;
        locked = shiftLocked;
    }
    void setEnterLabel(String label) { enterLabel = label; }
    void toggleCandidates() { box.toggle(); }
    boolean expanded() { return box.expanded(); }
    void bar(JiugongService.Mode m, Composition c, String[] words, ExpandedCandidates expanded,
             boolean loading, boolean failed, String[] next, List<String> symbols, boolean available, java.util.List<String> marked,
             FrequencyRanking ranking, Calculation current, List<LocalTexts.Phrases.Entry> matches,
             Consumer<LocalTexts.Phrases.Entry> choose) {
        abbreviations = matches;
        chooseAbbreviation = choose;
        calculation = current;
        pins = marked;
        if (activeTool != null) repeat.stop();
        confirmation = null;
        activeTool = null;
        tools = available;
        refreshTools(null);
        panel = null;
        suggestions = next;
        quickSymbols = symbols;
        raw = c.input();
        staged = c.pendingText();
        state = c.state();
        shown = words;
        more = expanded;
        display = c.display(words, expanded, loading, pins);
        pronunciation = c.preview(words, expanded, display,
                ranking == null || words.length == 0 ? null : ranking.learnedKey(words[0]));
        syllables = c.stripOptions();
        locks = c.lockedCount();
        allLocked = c.fullyLocked();
        box.update(!c.empty() && !c.isLiteral(), words.length + matches.size() + (more == null ? 0 : more.extraEnds.size()));
        expandedWords = new java.util.ArrayList<>();
        if (box.expanded()) {
            expandedItems = CandidatePanel.project(c, words, more, pins);
            for (CandidatePanel.Item item : expandedItems) expandedWords.add(item.word);
        }
    }
}

public final class ServiceTest {
    static int count;
    static JiugongService ime;
    static long learningOffset;
    static void settle() {
        learningOffset += 601_000;
        if (android.os.Handler.pending != null) android.os.Handler.pending.run();
    }
    static java.util.List<String> stripItems(String head) {
        return Arrays.asList(head.split(" "));
    }

    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name + " (DEL count=" + ime.deletes + ")");
        count++;
        System.out.println("PASS " + name);
    }
    static void start(int type) {
        EditorInfo e = new EditorInfo();
        e.inputType = type;
        ime.onStartInput(e, false);
        ime.onStartInputView(e, false);
        ime.onWindowShown();
    }
    static void tap(String... keys) {
        for (String key : keys) Keyboard.dispatch.key(key);
    }
    static void testBottomKeys() {
        start(TYPE_CLASS_TEXT);
        for (JiugongService.Mode mode : JiugongService.Mode.values()) {
            if (mode == JiugongService.Mode.NUMBERS) continue; // Covered via its four actual rows in testNumbers.
            String select = mode == JiugongService.Mode.PINYIN ? "中文"
                    : mode == JiugongService.Mode.LETTERS ? "英文"
                    : "符号";
            tap(select);
            int enters = ime.enters;
            ime.text.setLength(0);
            tap("空格", "回车");
            check(Keyboard.mode == mode && " ".contentEquals(ime.text) && ime.enters == enters + 1,
                    mode + " 空格和回车");
            tap("符号");
            check(Keyboard.mode == JiugongService.Mode.SYMBOLS, mode + " 底行符号");
            tap(select, "数字");
            check(Keyboard.mode == JiugongService.Mode.NUMBERS, mode + " 底行 123");
            boolean pinyin = mode == JiugongService.Mode.PINYIN;
            tap(select, pinyin ? "英文" : "中文");
            check(Keyboard.mode == (pinyin ? JiugongService.Mode.LETTERS : JiugongService.Mode.PINYIN),
                    mode + " 底行中英切换或返回中文");
        }
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD);
        int queries = EngineWorker.queries;
        tap("符号", "符号返回", "数字", "返回", "中文");
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.shown.length == 0
                && EngineWorker.queries == queries, "直输框从符号与数字返回英文，不启用中文");
    }
    static void testEnterLabels() {
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        int[] actions = {EditorInfo.IME_ACTION_SEARCH, EditorInfo.IME_ACTION_SEND,
                EditorInfo.IME_ACTION_DONE, EditorInfo.IME_ACTION_NEXT, EditorInfo.IME_ACTION_GO, 0};
        String[] labels = {"搜索", "发送", "完成", "下一项", "前往", "回车"};
        for (int i = 0; i < actions.length; i++) {
            info.imeOptions = actions[i];
            ime.onStartInput(info, false);
            ime.onStartInputView(info, false);
            check(labels[i].equals(Keyboard.enterLabel), "回车动作 " + labels[i]);
            for (String key : new String[]{"英文", "数字", "符号", "中文"}) {
                tap(key);
                check(labels[i].equals(Keyboard.enterLabel), key + "模式保持回车动作 " + labels[i]);
            }
        }
        int actionsBefore = ime.editorActions, entersBefore = ime.enters;
        ime.handlesAction = true;
        tap("6", "4", "回车");
        check("ni".contentEquals(ime.text) && EngineWorker.pending == null
                && ime.editorActions == actionsBefore && ime.enters == entersBefore,
                "未上屏时回车立即只提交当前拼音");
        tap("回车");
        check(ime.editorActions == actionsBefore + 1 && ime.enters == entersBefore, "默认编辑器动作成功不发回车事件");
        ime.handlesAction = false;
        tap("回车");
        check(ime.editorActions == actionsBefore + 2 && ime.enters == entersBefore + 1, "默认动作失败才发回车事件");
        ime.text.setLength(0);
    }
    static void composeLong(String[] words) {
        for (String key : new String[]{"4", "2", "4", "分词", "6", "8", "分词",
                "4", "3", "分词", "9", "3", "6", "分词", "8", "4"}) {
            tap(key);
            EngineWorker.deliver(words);
        }
    }
    static void testLocksAndFiltering() {
        for (boolean expanded : new boolean[]{false, true}) {
            tap("清空");
            ime.text.setLength(0);
            tap("9","4","2","6","9","2","4","9","4","3","4","3");
            EngineWorker.deliver("现在这个", "现在這个", "這", "现在", "现");
            if (expanded) tap("候选切换");
            check(!Keyboard.allLocked && Keyboard.locks == 0 && Keyboard.syllables.contains("xian")
                    && java.util.Arrays.equals(Keyboard.shown, new String[]{"现在这个","现在","现"}),
                    "未锁定时两面板均过滤繁体 expanded=" + expanded);
            tap("音/xian");
            EngineWorker.deliver("西安","现在这个","现在","现");
            check(Keyboard.syllables.contains("zai") && !Keyboard.allLocked
                    && "现在这个".equals(Keyboard.shown[0]) && Keyboard.box.expanded() == expanded,
                    "锁 xian 后换第二音节并过滤 xi expanded=" + expanded);
            tap("音/zai","音/zhe","音/ge");
            EngineWorker.deliver("现有","现在写个","现在这个","现在","现");
            check(Keyboard.allLocked && Keyboard.syllables.equals(java.util.Arrays.asList("xian","zai","zhe","ge"))
                    && "xian'zai'zhe'ge".equals(Keyboard.display) && "现在这个".equals(Keyboard.shown[0])
                    && Keyboard.box.expanded() == expanded, "逐个锁定后四项高亮 expanded=" + expanded);
            if (expanded) {
                List<String> beforeReturn = List.copyOf(Keyboard.expandedWords);
                tap("候选切换");
                check(!Keyboard.box.expanded() && Keyboard.allLocked && Keyboard.locks == 4
                        && "xian'zai'zhe'ge".equals(Keyboard.display) && ime.text.length() == 0,
                        "展开返回仍保留四个已选音节，不提交组合");
                tap("候选切换");
                check(Keyboard.box.expanded() && Keyboard.allLocked && beforeReturn.equals(Keyboard.expandedWords)
                        && Keyboard.syllables.equals(Arrays.asList("xian","zai","zhe","ge")),
                        "返回后再展开保留音节选中态及候选顺序");
            }
            tap("解锁/1");
            check(Keyboard.locks == 1 && !Keyboard.allLocked && Keyboard.syllables.contains("zai")
                    && "xian'92494343".equals(EngineWorker.input), "从第二音节解除 expanded=" + expanded);
            tap("音/zai");
            EngineWorker.deliver("现在","现");
            tap("词/现");
            check(ime.text.length() == 0 && "现".equals(Keyboard.staged) && "zai'94343".equals(EngineWorker.input)
                    && Keyboard.locks == 1 && Keyboard.syllables.contains("zhe") && Keyboard.box.expanded() == expanded,
                    "分段待上屏保留后续锁定及面板 expanded=" + expanded);
            EngineWorker.deliver("在这个", "在這个");
            tap("空格");
            check(Keyboard.staged.isEmpty(), "空格选完末段清除暂存 expanded=" + expanded);
            check("现在这个".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.locks == 0
                    && !Keyboard.box.expanded(), "空格提交剩余整句并收起 expanded=" + expanded);
        }
        ime.text.setLength(0);
        tap("9","4","3","音/xie","9","4","3","音/xie","解锁/1");
        check("xie'943".equals(EngineWorker.input) && Keyboard.locks == 1, "重复音节点第二项只解除第二项");
        tap("音/xie","重输");
        check(Keyboard.raw.isEmpty() && Keyboard.locks == 0 && !Keyboard.allLocked, "重输清空多重锁定");
        tap("9","4","音/xian","9","2","4","音/zai","清空");
        check(Keyboard.raw.isEmpty() && Keyboard.locks == 0 && EngineWorker.pending == null, "清空撤销补全及后续锁定");
        tap("9","4","3","4","3","空格");
        EngineWorker.deliver("這个","这个","这");
        check("这个".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "异步空格只提交筛选后的首项");
        ime.text.setLength(0);
    }
    static void testExpansion() {
        start(TYPE_CLASS_TEXT);
        tap("9","4","3","4");
        EngineWorker.deliver("这","喆");
        EngineWorker.deliverMore(k -> new String[]{"喆"});
        tap("词/喆");
        check(ime.text.length() == 0 && "这".equals(Keyboard.shown[0])
                && !Arrays.asList(Keyboard.shown).contains("喆")
                && Arrays.asList(Keyboard.shown).containsAll(Arrays.asList("月黑风高", "一狠二狠", "问官答花")),
                "折叠候选不能点选兜底的喆");
        tap("候选切换","词/喆");
        check(ime.text.length() == 0 && "喆".equals(Keyboard.staged) && "4".equals(EngineWorker.input) && Keyboard.box.expanded(),
                "展开点选兜底的喆，分段待上屏保留余码 4");
        ime.text.setLength(0);
        start(TYPE_CLASS_TEXT);
        Function<String, String[]> lookup = k -> new String[]{"給","溼","和","个","黑你","给","给你"};
        tap("4","3","4","6","4");
        EngineWorker.deliver("给你","给","給","黑","嘿","嗨","溼");
        EngineWorker.deliverMore(lookup);
        tap("词/和");
        check(ime.text.length() == 0 && Arrays.asList(Keyboard.shown).contains("规定")
                && Arrays.equals(Arrays.stream(Keyboard.shown).filter(w -> !EngineWorker.request.isInitialWord(w))
                        .toArray(String[]::new), new String[]{"给你","给","黑","嘿","嗨"})
                && "gei'ni".equals(Keyboard.display), "折叠保持过滤后的原序和顶部，不能点选隐藏补充项");
        tap("候选切换");
        check(Keyboard.more.groups.get("he").contains("和") && Keyboard.more.groups.get("ge").contains("个"),
                "展开使用补查分组");
        tap("词/和", "词/和");
        check(ime.text.length() == 0 && "和".equals(Keyboard.staged) && "464".equals(EngineWorker.input)
                && Keyboard.more == null && Keyboard.box.expanded(), "展开点补充的和仅暂存一次，保留 464 与展开状态");
        tap("重输","4","3","4","6","4","空格","6","4");
        EngineWorker.deliver("给你","给");
        check("给你".contentEquals(ime.text) && "64".equals(EngineWorker.input),
                "空格及后续按键不等补查，按原首选和队列顺序执行");
        tap("重输","4","3","4","6","4");
        EngineWorker.deliver("给你","给");
        tap("候选切换");
        EngineWorker.deliverMore(lookup);
        tap("候选切换","候选切换","空格");
        check("给你给你".contentEquals(ime.text) && EngineWorker.supplement == null && Keyboard.more == null,
                "展开中收到补查，再收放和空格仍提交给你并取消迟到补查");
        tap("4","3","4","6","4","音/gei");
        EngineWorker.deliver("给你","给");
        EngineWorker.deliverMore(k -> { throw new AssertionError(k); });
        tap("候选切换","词/和","词/给");
        check("给你给你".contentEquals(ime.text) && "给".equals(Keyboard.staged) && "64".equals(EngineWorker.input),
                "锁音后不使用旧补查，原候选分段待上屏正常");
        ime.text.setLength(0);
        start(TYPE_CLASS_TEXT);
    }
    static void fresh() {
        ime.text.setLength(0);
        ime.trailing = 0;
        ime.anchor = -1;
        start(TYPE_CLASS_TEXT);
    }
    static void testNumbers() {
        fresh();
        int queries = EngineWorker.queries;
        tap("数字", "1","2","3","4","5","6","7","8","9","0",".","5");
        check("1234567890.5".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.NUMBERS
                && Keyboard.raw.isEmpty() && EngineWorker.queries == queries, "数字和小数点连续直输，不开组合");
        tap("退格");
        check("1234567890.".contentEquals(ime.text), "数字页点按删除一位");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.tick();
        Keyboard.repeat.stop();
        check("12345678".contentEquals(ime.text) && Keyboard.next == null, "数字页长按连删，松手停止");
        tap("空格", "长按空格/0");
        check("12345678 ".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.NUMBERS,
                "数字页空格点按空格，旧长按动作无效");
        SpaceSwipe swipe = new SpaceSwipe(16, Keyboard.dispatch);
        swipe.start(40, 10, false);
        check(!swipe.finish(8, 10) && ime.trailing == 2 && "12345678 ".contentEquals(ime.text),
                "数字页空格滑移光标两格，不补空格");
        int actions = ime.editorActions, enters = ime.enters;
        ime.handlesAction = true;
        tap("回车");
        check(ime.editorActions == actions + 1 && ime.enters == enters, "数字页回车优先编辑器动作");
        ime.handlesAction = false;
        tap("回车");
        check(ime.editorActions == actions + 2 && ime.enters == enters + 1, "数字页编辑器未处理才发回车");

        fresh();
        tap("数字");
        String[] math = KeyboardGrid.numberSide(Keyboard.phone);
        check(math.length == 25 && String.join("", math).startsWith("+−×/=%()[]<>;")
                && String.join("", math).chars().noneMatch(c -> "，。？！、：；".indexOf(c) >= 0),
                "数字页数学首屏和滚动符号，不沿用中文标点");
        for (String mark : math) tap(KeyboardGrid.markAction(mark));
        check("+-×/=%()[]<>;±≠≤≥√^÷*{}π∞".contentEquals(ime.text)
                && Keyboard.mode == JiugongService.Mode.NUMBERS, "逐项点按数学符号，减号输入半角");
        tap(KeyboardGrid.numberAction(1, 4), KeyboardGrid.numberAction(2, 4));
        check(ime.text.toString().endsWith(" :"), "第二行空格和第三行独立冒号各提交一次");
        for (boolean letters : new boolean[]{false, true}) {
            fresh();
            if (letters) tap("英文");
            tap("数字", "符号", "符号返回", "符号", "符号/+");
            check(Keyboard.mode == JiugongService.Mode.NUMBERS && "+".contentEquals(ime.text),
                    "符号返回和选符号都回数字页，来自英文=" + letters);
            tap("返回");
            check(Keyboard.mode == (letters ? JiugongService.Mode.LETTERS : JiugongService.Mode.PINYIN),
                    "数字页记住实际来路，来自英文=" + letters);
        }
        for (int type : new int[]{TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_DATETIME,
                TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD}) {
            fresh();
            tap("数字");
            int beforeDirect = EngineWorker.queries;
            start(type);
            boolean password = type == (TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
            check(Keyboard.mode == (password ? JiugongService.Mode.LETTERS : JiugongService.Mode.NUMBERS),
                    "直输框按类型进入英文或数字页 " + type);
            if (password) tap("数字");
            check(Keyboard.phone == (type == TYPE_CLASS_PHONE), "切换输入框时重置电话布局标记 " + type);
            tap("1", ".", "2", "符号", "符号返回");
            check(Keyboard.mode == JiugongService.Mode.NUMBERS && "1.2".contentEquals(ime.text),
                    "直输框共用数字页及符号入口 " + type);
            tap("返回", "中文");
            check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.shown.length == 0
                    && EngineWorker.queries == beforeDirect, "换直输框清除原来路，返回英文且不启用中文 " + type);
        }
    }
    static void testNumberHold() {
        fresh();
        tap("长按/1","5", "分词");
        check("1".contentEquals(ime.text) && "5'".equals(Keyboard.raw), "长按 1 直出，短按 5 和 1 仍为组合与分词");
        tap("重输","6","4","长按/5");
        check("64".equals(Keyboard.raw) && "1".contentEquals(ime.text) && EngineWorker.pending == null
                && Keyboard.state == Composition.State.DIGITS, "长按数字取消未完成的查询，整串留在候选栏");
        tap("重输","6","4");
        EngineWorker.deliver("你","米");
        tap("长按/1","英文","长按/5","a","数字","5","符号","(");
        check("1你1a5(".contentEquals(ime.text), "长按 1 与直输模式分派互不干扰");
    }
    static void testPairs() {
        check("（".equals(Punctuation.alternate("「")) && "）".equals(Punctuation.alternate("」"))
                && "【".equals(Punctuation.alternate("『")) && "】".equals(Punctuation.alternate("』"))
                && Punctuation.alternate("《") == null, "21 项中四个长按入口可达全角圆括号与方括号");
        for (String pair : new String[]{"（）","《》","“”","【】","『』"}) {
            fresh();
            int before = ime.edits;
            tap(pair.substring(0,1));
            check(pair.contentEquals(ime.text) && ime.trailing == 1 && ime.batchDepth == 0
                    && ime.edits == before + 1, pair + " 批量提交且光标居中");
            tap("0");
            check((pair.charAt(0) + "0" + pair.charAt(1)).contentEquals(ime.text), pair + " 中间可继续输入");
            fresh();
            tap(pair.substring(1));
            check(pair.substring(1).contentEquals(ime.text) && ime.trailing == 0, pair + " 右半单独上屏");
        }
        fresh();
        tap("6","4","《");
        EngineWorker.deliver("你");
        check("你《》".contentEquals(ime.text) && ime.trailing == 1, "异步首选之后配对");
        fresh();
        tap("「","‘","英文","(","（","数字","(","符号","[");
        check("「‘(（([".contentEquals(ime.text) && ime.trailing == 0,
                "其他中文标点、英文页和半角左括号不配对");

        fresh();
        ime.commitAttempts = 0;
        ime.rejectSecondCommit = true;
        tap("（");
        ime.rejectSecondCommit = false;
        check(ime.text.length() == 0 && ime.trailing == 0 && ime.batchDepth == 0,
                "成对标点右半拒收时回滚已提交的左半");
        tap("（");
        check("（）".contentEquals(ime.text) && ime.trailing == 1,
                "成对标点回滚后重试不叠加左半");

        fresh();
        ime.text.append("甲乙");
        ime.getCurrentInputConnection().setSelection(0, 1);
        ime.commitAttempts = 0;
        ime.rejectSecondCommit = true;
        tap("（");
        ime.rejectSecondCommit = false;
        check("甲乙".contentEquals(ime.text) && ime.trailing == 1,
                "成对标点失败回滚恢复原选区内容");
    }
    static void testCursor() {
        fresh();
        ime.text.append("保留文字");
        tap("左移","左移","右移");
        check(ime.left == 2 && ime.right == 1 && ime.trailing == 1 && "保留文字".contentEquals(ime.text),
                "左右移动只发方向键，不改正文");
        tap("6","4","左移","空格","右移");
        EngineWorker.deliver("你");
        check(ime.left == 2 && ime.right == 1 && "保留文你字".contentEquals(ime.text),
                "组合和等待首选期间不移动，不重放滑动");
        SpaceSwipe swipe = new SpaceSwipe(16, Keyboard.dispatch);
        swipe.start(100, 10, false);
        check(swipe.move(115.9f, 10) && ime.right == 1, "未满 16dp 不移动");
        check(!swipe.move(116, 11) && ime.right == 2, "恰到阈值右移一格");
        swipe.move(131, 9);
        check(!swipe.finish(151, 9) && ime.right == 4 && "保留文你字".contentEquals(ime.text),
                "跨事件累积余量，右滑 51dp 三格，松手不补空格");
        swipe.start(100, 10, false);
        swipe.move(63, 10);
        check(!swipe.finish(100, 10) && ime.left == 4 && ime.right == 6, "左滑两格再折返不误点");
        swipe.start(0, 0, false);
        swipe.cancel();
        check(!swipe.finish(100, 0) && ime.right == 6, "取消手势不移动也不点击");
        swipe.start(0, 0, false);
        check(!swipe.finish(1, 40) && ime.right == 6, "上下划出不误点空格");
        swipe.start(0, 0, false);
        if (swipe.finish(3, 1)) tap("空格");
        check("保留文你字 ".contentEquals(ime.text), "轻点空格上屏空格");
        tap("6","4");
        EngineWorker.deliver("你");
        swipe.start(90, 9, true);
        if (swipe.finish(10, 9)) tap("空格");
        check(ime.left == 4 && "64".equals(Keyboard.raw) && "保留文你字 ".contentEquals(ime.text),
                "有组合滑动不提交也不移光标");
        swipe.start(90, 9, true);
        if (swipe.finish(90, 9)) tap("空格");
        check("保留文你字 你".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "有组合轻点仍选首选");
    }
    static void birthday() {
        tap("7","4","3","6","4","7","4");
        EngineWorker.deliver("生气","生日","生");
        tap("词/生日");
    }
    static void testPredictionSelection() {
        for (boolean unknown : new boolean[]{false, true}) {
            fresh();
            ime.text.append("朋友");
            ime.unknownCursor = unknown;
            birthday();
            ime.onUpdateSelection(2, 2, 4, 4, -1, -1);
            check("朋友生日".contentEquals(ime.text) && Arrays.asList(Keyboard.suggestions).contains("快乐"),
                    "宿主确认上屏位置时保留联想，光标快照不可用=" + unknown);
            ime.getCurrentInputConnection().setSelection(0, 2);
            ime.onUpdateSelection(4, 4, 0, 2, -1, -1);
            tap("联想/快乐");
            check(Keyboard.suggestions.length == 0 && "朋友生日".contentEquals(ime.text)
                    && ime.anchor == 0 && ime.focus() == 2, "宿主选中文字后旧联想不覆盖选区，光标快照不可用="
                    + unknown + "，实际正文=" + ime.text);

            fresh();
            ime.text.append("朋友");
            birthday();
            // The host applied the selection, but onUpdateSelection has not arrived yet.
            check(Arrays.asList(Keyboard.suggestions).contains("快乐")
                    && ime.getCurrentInputConnection().setSelection(2, 0),
                    "联想仍可见时宿主已反向选中前文，光标快照不可用=" + unknown);
            int attempts = ime.commitAttempts;
            tap("联想/快乐");
            check(ime.commitAttempts == attempts && "朋友生日".contentEquals(ime.text)
                    && ime.anchor == 2 && ime.focus() == 0 && Keyboard.suggestions.length == 0,
                    "通知到达前点联想不覆盖选区，光标快照不可用=" + unknown);

            fresh();
            birthday();
            tap("联想/快乐");
            check("生日快乐".contentEquals(ime.text), "原位点击联想正常上屏，光标快照不可用=" + unknown);
        }
        ime.unknownCursor = false;
        fresh();
        birthday();
        ime.getCurrentInputConnection().setSelection(1, 1);
        tap("联想/快乐");
        check("生日".contentEquals(ime.text) && ime.focus() == 1 && Keyboard.suggestions.length == 0,
                "光标移入原词但通知未到时，点联想不拆开原词");
        fresh();
        birthday();
        ime.getCurrentInputConnection().setSelection(1, 1);
        ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
        check(Keyboard.suggestions.length == 0, "宿主移动光标后立即收起旧联想");

        for (boolean self : new boolean[]{false, true}) {
            fresh();
            birthday();
            check(Arrays.asList(Keyboard.suggestions).contains("快乐"), "隐藏前已有联想，主动收起=" + self);
            if (self) tap("收起");
            ime.onWindowHidden();
            ime.onWindowShown();
            boolean idle = Keyboard.suggestions.length == 0 && Keyboard.tools;
            ime.getCurrentInputConnection().setSelection(1, 1);
            ime.onUpdateSelection(2, 2, 1, 1, -1, -1);
            tap("联想/快乐");
            check("生日".contentEquals(ime.text) && ime.focus() == 1,
                    "重显后旧联想不能在新光标位置插入，主动收起=" + self);
            check(idle, "重显后立即恢复空闲工具栏，主动收起=" + self);
        }
    }
    static void testChainedPredictionNotice() {
        for (String action : new String[]{"退格", "联想/好"}) {
            fresh();
            tap("9","4","3","9","4","3","空格");
            EngineWorker.deliver("谢谢","这些");
            tap("联想/你");
            check("谢谢你".contentEquals(ime.text) && Arrays.asList(Keyboard.suggestions).contains("好"),
                    "连续联想已更新，等待两次上屏通知 " + action);
            // Both commits have landed before the first selection callback arrives.
            ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
            ime.onUpdateSelection(2, 2, 3, 3, -1, -1);
            int deletes = ime.deletes;
            tap(action);
            if (action.equals("退格")) {
                check(ime.deletes == deletes && "谢谢你".contentEquals(ime.text) && Keyboard.suggestions.length == 0,
                        "前词通知迟到后退格只清新联想，不删已上屏的字");
            } else {
                check("谢谢你好".contentEquals(ime.text) && ime.focus() == 4,
                        "前词通知迟到后仍可点下一条联想");
            }
        }
    }
    static void testDigitPredictionNotice() {
        for (String action : new String[]{"0", "长按/1"}) {
            String original = "生日" + action.charAt(action.length() - 1);
            for (boolean move : new boolean[]{true, false}) {
                fresh();
                tap("7","4","3","6","4","7","4",action);
                EngineWorker.deliver("生日");
                ime.unknownCursor = true;
                // The word and digit are separate commits. Their notifications can arrive together.
                ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
                ime.onUpdateSelection(2, 2, 3, 3, -1, -1);
                if (move) {
                    check(Arrays.asList(Keyboard.suggestions).contains("快乐") && original.contentEquals(ime.text),
                            "词和数字的两次上屏通知保留联想 " + action);
                    ime.getCurrentInputConnection().setSelection(2, 2);
                    ime.onUpdateSelection(3, 3, 2, 2, -1, -1);
                }
                int attempts = ime.commitAttempts;
                boolean dismissed = Keyboard.suggestions.length == 0;
                tap("联想/快乐");
                ime.unknownCursor = false;
                if (move) {
                    check(dismissed && ime.commitAttempts == attempts && ime.focus() == 2
                            && original.contentEquals(ime.text), "收到移回数字前的通知后，快照失效也不提交旧联想 " + action);
                } else {
                    check(ime.commitAttempts == attempts + 1 && (original + "快乐").contentEquals(ime.text),
                            "数字上屏通知后快照失效，原位联想仍可提交 " + action);
                }
            }
            fresh();
            tap("7","4","3","6","4","7","4",action);
            EngineWorker.deliver("生日");
            check(Arrays.asList(Keyboard.suggestions).contains("快乐") && original.contentEquals(ime.text)
                    && ime.getCurrentInputConnection().setSelection(1, 1), "词后数字上屏后移入词内 " + action);
            // The host coalesced both commits and the move. It still knows the cursor now.
            ime.onUpdateSelection(0, 0, 1, 1, -1, -1);
            boolean dismissed = Keyboard.suggestions.length == 0;
            int attempts = ime.commitAttempts;
            ime.unknownCursor = true;
            tap("联想/快乐");
            ime.unknownCursor = false;
            check(dismissed && ime.commitAttempts == attempts && ime.focus() == 1 && original.contentEquals(ime.text),
                    "合并通知时已能确认移位，快照随后失效也不把联想插入词内 " + action);
        }
    }
    static void testPredictions() {
        fresh();
        birthday();
        check("生日".contentEquals(ime.text) && Keyboard.raw.isEmpty() && !Keyboard.box.expanded()
                && Arrays.equals(Keyboard.suggestions, new String[]{"快乐","礼物"}),
                "点选整词生日后按词频显示快乐、礼物");
        tap("联想/快乐");
        check("生日快乐".contentEquals(ime.text) && Keyboard.suggestions.length == 0,
                "联想只上屏后缀，快乐无后续恢复空栏");
        tap("9","4","3","9","4","3","空格");
        EngineWorker.deliver("谢谢","这些");
        check(Arrays.equals(Keyboard.suggestions, new String[]{"了","大家","您","合作","你们","你"}),
                "异步空格上屏谢谢，联想含你");
        tap("联想/你");
        check("生日快乐谢谢你".contentEquals(ime.text) && Arrays.equals(Keyboard.suggestions,
                new String[]{"们","的","好","是","要","说","就","在"}), "只按新后缀继续联想，去重限八项");
        int deletes = ime.deletes;
        tap("退格");
        check(ime.deletes == deletes && Keyboard.suggestions.length == 0
                && "生日快乐谢谢你".contentEquals(ime.text), "退格先清联想不删正文");
        tap("退格");
        check(ime.deletes == deletes + 1 && "生日快乐谢谢".contentEquals(ime.text), "再按退格正常删字");
        fresh();
        birthday();
        tap("5","联想/快乐");
        check(Keyboard.suggestions.length == 0 && "5".equals(Keyboard.raw)
                && "生日".contentEquals(ime.text), "起新组合清联想，旧联想点击无效");
        fresh();
        birthday();
        tap("英文","联想/快乐","中文");
        check(Keyboard.suggestions.length == 0 && "生日".contentEquals(ime.text), "切模式不保留联想");
        birthday();
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        tap("联想/快乐","词/生日","中文","5");
        check(Keyboard.suggestions.length == 0 && Keyboard.shown.length == 0
                && "生日生日5".contentEquals(ime.text), "切到直输框撤销旧联想，不得注入中文");
        fresh();
        birthday();
        start(TYPE_CLASS_TEXT);
        check(Keyboard.suggestions.length == 0, "切到另一个普通输入框也清联想");
        tap("6","4","4","2","6");
        EngineWorker.deliver("你","你好");
        tap("词/你");
        check("426".equals(Keyboard.raw) && Keyboard.suggestions.length == 0, "分段待上屏不出联想");
        fresh();
        birthday();
        tap("空格");
        check("生日 ".contentEquals(ime.text) && Keyboard.suggestions.length == 0, "联想时轻点空格仍出空格");
        birthday();
        tap("左移");
        check(Keyboard.suggestions.length == 0 && ime.trailing == 1, "移动光标后撤销联想");
        fresh();
        tap("6","4","，");
        EngineWorker.deliver("你");
        check("你，".contentEquals(ime.text) && Keyboard.suggestions.length == 0, "标点带出的首选不联想");
        birthday();
        tap("长按/1");
        check(Keyboard.suggestions.length == 0 && "你，生日1".contentEquals(ime.text), "长按数字也清理联想");
        fresh();
        ime.rejectCommit = true;
        birthday();
        ime.rejectCommit = false;
        check(ime.text.length() == 0 && Keyboard.suggestions.length == 0, "编辑器拒绝提交时不联想");
    }
    static void act(TextPanel.Action action, int index) {
        Keyboard.actions.click(Keyboard.panel, action, index);
    }

    static void resetClipboardPanel() {
        ime.clipboard.copy(null, false);
        tap("菜单", "清除剪贴板历史", "剪贴板");
    }

    static void testTools() {
        fresh();
        tap("菜单", "清除剪贴板历史");
        check(Keyboard.tools && ime.clipboard.listener != null && ime.clipboard.reads > 0,
                "普通框空闲显示入口，监听启动时主动读取");
        tap("剪贴板");
        check(Keyboard.panel.clipboard && Keyboard.panel.size() == 0 && Keyboard.tools, "打开剪贴板空态并保留工具栏");
        EngineWorker.deliver();
        ime.clipboard.copy(null, false);
        ime.clipboard.denied = true;
        ime.clipboard.copy("x", true);
        ime.clipboard.denied = false;
        check(Keyboard.panel.size() == 0, "延迟拼音回调不挤掉面板，非文本和拒读不收录");
        int reads = ime.clipboard.reads;
        tap("剪贴板", "剪贴板");
        check(Keyboard.panel.size() == 1 && Keyboard.panel.text(0).equals("x") && ime.clipboard.reads == reads + 1,
                "监听漏收时重新打开面板补收当前敏感文字，关闭不读取");
        act(TextPanel.Action.MENU, 0);
        act(TextPanel.Action.DELETE, 0);
        act(TextPanel.Action.CONFIRM_DELETE, 0);
        check(Keyboard.panel.size() == 0 && ime.clipboard.reads == reads + 1, "删除当前条目后刷新不立即补回");
        StringBuilder sample = new StringBuilder("sample");
        ime.clipboard.copy(sample, true);
        sample.append('!');
        check(Keyboard.panel.size() == 1 && Keyboard.panel.text(0).equals("sample"),
                "变化监听收录敏感标记并只保留纯文本快照");
        resetClipboardPanel();
        for (String unit : new String[]{"字", "🙂"}) {
            String limit = unit.repeat(10_000);
            ime.clipboard.copy(limit, false);
            check(Keyboard.panel.size() == 1 && Keyboard.panel.text(0).equals(limit),
                    "监听接受 10000 码点，单字长度 " + unit.length());
            ime.clipboard.copy(limit + unit, false);
            check(Keyboard.panel.size() == 1 && Keyboard.panel.text(0).equals(limit),
                    "监听拒绝 10001 码点，单字长度 " + unit.length());
            resetClipboardPanel();
        }
        String prefix = "字".repeat(255);
        String longClip = prefix + "🙂\n第二行";
        ime.clipboard.copy(longClip, false);
        check(Keyboard.panel.label(0).equals(prefix + "…"), "长文本预览有界且无置顶标记");
        act(TextPanel.Action.SELECT, 0);
        check(longClip.contentEquals(ime.text), "短按省略预览仍上屏原文");
        fresh();
        resetClipboardPanel();
        ime.clipboard.copy("a", false);
        ime.clipboard.copy("b", false);
        TextPanel old = Keyboard.panel;
        ime.rejectCommit = true;
        act(TextPanel.Action.SELECT, 1);
        ime.rejectCommit = false;
        check(old == Keyboard.panel && old.text(0).equals("b"), "剪贴板拒收不排序");
        act(TextPanel.Action.SELECT, 1);
        Keyboard.actions.click(old, TextPanel.Action.SELECT, 0);
        check(Keyboard.panel.text(0).equals("a") && "a".contentEquals(ime.text), "成功点用置前，旧行号失效");
        tap("剪贴板", "剪贴板");
        check(Keyboard.panel.text(0).equals("a"), "补收同一系统剪贴不覆盖点用顺序");
        act(TextPanel.Action.MENU, 1);
        check(Arrays.equals(Keyboard.panel.actions(), new TextPanel.Action[]{TextPanel.Action.EXTRACT, TextPanel.Action.EDIT, TextPanel.Action.DELETE}),
                "剪贴板菜单有智能提取、编辑和删除");
        act(TextPanel.Action.DELETE, 1);
        TextPanel pending = Keyboard.panel;
        act(TextPanel.Action.CONFIRM_DELETE, 0);
        act(TextPanel.Action.CLOSE, 1);
        Keyboard.actions.click(pending, TextPanel.Action.CONFIRM_DELETE, 1);
        check(Keyboard.panel.size() == 2 && !Keyboard.panel.hasMenu(), "取消或错位确认不删除剪贴板");
        act(TextPanel.Action.MENU, 1);
        act(TextPanel.Action.DELETE, 1);
        act(TextPanel.Action.CONFIRM_DELETE, 1);
        check(Keyboard.panel.size() == 1 && Keyboard.panel.text(0).equals("a"), "剪贴板确认删除只删目标");
        int readsBeforeClear = ime.clipboard.reads;
        tap("菜单", "清除剪贴板历史");
        check(Keyboard.panel == null && ime.clipboard.reads == readsBeforeClear && android.os.Handler.pending == null
                && new LocalTexts.History(ime.getSharedPreferences(LocalTexts.CLIPS, 0)).size() == 0,
                "工具菜单确认清除后历史为空，不立即补回当前内容");
        tap("剪贴板");
        check(Keyboard.panel.size() == 0 && ime.clipboard.clip.getItemAt(0).getText().toString().equals("b"),
                "清空后再次打开不收回旧内容，系统当前文字保留");
        tap("剪贴板");
        check(Keyboard.tools && Keyboard.panel == null, "再点剪贴板返回");
        LocalTexts.Phrases phrases = new LocalTexts.Phrases(ime.getSharedPreferences(LocalTexts.PHRASES, 0));
        phrases.edit(0, "b");
        tap("常用语");
        check(!Keyboard.panel.clipboard && Keyboard.panel.text(0).equals("b"), "常用语读取引导页编辑后的私有数据");
        ime.rejectCommit = true;
        act(TextPanel.Action.SELECT, 0);
        check(Keyboard.panel != null && "a".contentEquals(ime.text), "编辑器拒绝时保留面板供重试");
        ime.rejectCommit = false;
        act(TextPanel.Action.SELECT, 0);
        check(Keyboard.tools && Keyboard.panel != null && "ab".contentEquals(ime.text) && Keyboard.suggestions.length==0,
                "常用语上屏保持打开且不触发联想");
        tap("常用语");
        check(Keyboard.panel == null && "ab".contentEquals(ime.text), "再点常用语返回不提交");
        tap("常用语");
        TextPanel beforeEdit = Keyboard.panel;
        phrases.edit(0, "c");
        act(TextPanel.Action.SELECT, 0);
        check("ab".contentEquals(ime.text) && Keyboard.panel != beforeEdit && "c".equals(Keyboard.panel.text(0)),
                "常用语编辑后点旧条目只刷新面板，不提交旧文或替换后的内容");
        Keyboard.actions.click(beforeEdit, TextPanel.Action.SELECT, 0);
        act(TextPanel.Action.SELECT, 0);
        check("abc".contentEquals(ime.text) && Keyboard.panel != null,
                "旧面板迟到的点选失效，新面板条目正常上屏一次");
        Runnable restorePhrase = phrases.delete(0);
        act(TextPanel.Action.SELECT, 0);
        check("abc".contentEquals(ime.text) && Keyboard.panel.size() == phrases.size(),
                "常用语删除后点原位置不提交已删条目或递补条目");
        restorePhrase.run();
        phrases.edit(0, "b");
        tap("常用语");
        fresh();
        tap("6","4","剪贴板","常用语","选择");
        check(!Keyboard.tools && Keyboard.activeTool == null && Keyboard.raw.equals("64") && ime.text.length()==0,
                "组合中拒绝过期工具点击，不吞码或误上屏");
        EngineWorker.deliver("你");
        tap("音/ni");
        EngineWorker.deliver("你");
        check(!Arrays.asList(Keyboard.shown).contains("你好"), "服务锁音不注入简拼");
        fresh();
        birthday();
        tap("剪贴板","常用语","选择");
        check(!Keyboard.tools && Keyboard.activeTool == null && Keyboard.suggestions.length>0, "已有联想时隐藏并拒绝三入口");
        tap("退格");
        check(Keyboard.tools, "收起联想恢复入口");
        fresh();
        tap("常用语");
        old = Keyboard.panel;
        for (int type : new int[]{TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_URI, TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
                TYPE_CLASS_TEXT|TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS, TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME}) {
            start(type);
            Keyboard.actions.click(old, TextPanel.Action.SELECT, 0);
            tap("剪贴板","常用语","选择","菜单");
            check(!Keyboard.tools && Keyboard.activeTool == null && Keyboard.panel == null && Keyboard.shown.length == 0
                    && ime.text.length()==0, "直输框无入口、无中文候选、拒绝旧面板提交 " + type);
        }
        fresh();
    }

    static void testNumberReturnViaSymbols() {
        fresh();
        tap("符号", "数字", "返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN,
                "中文页经符号直达数字后返回中文页");
        tap("英文", "符号", "数字", "返回");
        check(Keyboard.mode == JiugongService.Mode.LETTERS,
                "英文页经符号直达数字后返回英文页");

        // A custom symbol grid can have a direct 123 key.
        for (boolean letters : new boolean[]{false, true}) {
            fresh();
            if (letters) tap("英文");
            tap("数字", "符号", "数字");
            check(Keyboard.mode == JiugongService.Mode.NUMBERS, "符号页直达键回到数字页，来自英文=" + letters);
            tap("返回");
            check(Keyboard.mode == (letters ? JiugongService.Mode.LETTERS : JiugongService.Mode.PINYIN),
                    "数字页经符号直达键折返后仍能按原来路返回，来自英文=" + letters);
        }
        start(TYPE_CLASS_PHONE);
        tap("符号", "数字", "符号", "数字", "返回");
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.shown.length == 0,
                "电话框数字页多次经符号折返后返回英文且无中文候选");
    }
    static void testLayoutActions() {
        fresh();
        tap("英文", "英文长按/@");
        check("@".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "英文长按字符直出");
        fresh();
        tap("符号", "符号分类/中文", "符号/÷");
        check("÷".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN,
                "符号分类点选后回到原中文模式");
        tap("收起");
        check(ime.hidden, "收起键盘动作可达");
        fresh();

        // Custom symbol cells send a bare digit or a direct letter, unlike 符号/… and the 123 shortcut.
        tap("英文", "符号", "7");
        check("7".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.LETTERS,
                "自定义符号页点单个数字后回到英文页");
        tap("数字", "符号", "直输/a");
        check("7a".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.NUMBERS,
                "自定义符号页点字母后回到数字页");
        tap("返回");
        check(Keyboard.mode == JiugongService.Mode.LETTERS, "符号页直输不改变数字页的英文来路");
        ime.text.setLength(0);
        start(TYPE_CLASS_PHONE);
        ime.rejectCommit = true;
        tap("符号", "直输/2"); // Long press W and release on its digit.
        ime.rejectCommit = false;
        check(ime.text.length() == 0 && Keyboard.mode == JiugongService.Mode.SYMBOLS,
                "直输框拒收长按角标时保留符号页");
        tap("直输/2");
        check("2".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.NUMBERS
                && Keyboard.shown.length == 0, "直输框重试角标只上屏一次并回数字页");
        fresh();
    }

    static void testShortReadings() {
        fresh();
        tap("6", "4", "4", "2");
        check("ni'ha".equals(Keyboard.display) && EngineWorker.pending != null,
                "6442 临时顶部与两个音节的按键数一致");
        EngineWorker.deliver("你好", "你");
        tap("候选切换");
        check(Keyboard.box.expanded() && "ni'ha".equals(Keyboard.display)
                && "你好".equals(Keyboard.shown[0]), "6442 回调首选你好，展开不补出 o");
        String[] beforeReturn = Keyboard.shown.clone();
        int beforeQueries = EngineWorker.queries;
        tap("候选切换");
        check(!Keyboard.box.expanded() && Keyboard.mode == JiugongService.Mode.PINYIN
                && "6442".equals(Keyboard.raw) && "ni'ha".equals(Keyboard.display)
                && Arrays.equals(beforeReturn, Keyboard.shown) && ime.text.length() == 0
                && EngineWorker.queries == beforeQueries, "展开返回收起至九键，保留原组合和全部候选，不上屏、不重查");
        tap("候选切换");
        tap("改音/1");
        check("ni'42".equals(Keyboard.raw) && Keyboard.locks == 1
                && Keyboard.syllables.equals(stripItems("ha ga g h i 4 G H I")),
                "展开点截短的第二段只固定 ni，剩余 42 可选 ha、ga，不补出 hao");
        tap("音/hao");
        EngineWorker.deliver("你好");
        check(Keyboard.allLocked && "ni'hao".equals(Keyboard.display), "直接发送补全锁音指令仍按完整读音显示");
        tap("改音/1");
        EngineWorker.deliver("你好", "你");
        check("ni'ha".equals(Keyboard.display) && Keyboard.locks == 1, "改音解锁后只截第二段");
        tap("词/你");
        check(ime.text.length() == 0 && "你".equals(Keyboard.staged) && "42".equals(Keyboard.raw)
                && "ha".equals(Keyboard.display), "分段选词后余码 42 立即显示 ha");
        EngineWorker.deliver("好");
        check("ha".equals(Keyboard.display) && "好".equals(Keyboard.shown[0]), "余码回包不补尾字母");

        fresh();
        tap("6", "4", "4", "改音/1");
        EngineWorker.deliver("你好");
        check(Keyboard.locks == 1 && "ni'4".equals(Keyboard.raw)
                && stripItems("g h i 4 G H I").equals(Keyboard.syllables),
                "回包前点单声母尾段，回包后左列为 4 的小写、4、大写");
        fresh();
        tap("5");
        EngineWorker.deliver("了", "就", "看");
        String other = Keyboard.shown[1];
        tap("置顶/" + other);
        check(other.equals(Keyboard.shown[0]) && "j".equals(Keyboard.display) && Keyboard.locks == 0,
                "置顶首选按单键截短，不产生音节锁");
        tap("候选切换");
        check(Keyboard.box.expanded() && "j".equals(Keyboard.display), "展开置顶首选仍按单键显示");
        fresh();
        tap("5");
        check(EngineWorker.pending != null && "j".equals(Keyboard.display),
                "单键置顶首选等待时也只预览对应首字母");
        EngineWorker.deliver("了", "就", "看");
        check(other.equals(Keyboard.shown[0]) && "j".equals(Keyboard.display),
                "单键置顶回包后顶部不跳变");
        tap("置顶/" + other);
        check("l".equals(Keyboard.display), "撤销置顶恢复原首选的单键显示");
        fresh();
    }

    static void testEditing() {
        fresh();
        tap("9","4","2","6","9","2","4","9","4","3","4","3");
        EngineWorker.deliver("现在这个");
        tap("改音/1");
        check(ime.text.length() == 0 && "xian'92494343".equals(Keyboard.raw)
                && Keyboard.syllables.contains("zai") && Keyboard.locks == 1, "点顶部第二音节只重定位，不上屏");
        tap("音/zai");
        EngineWorker.deliver("现在这个");
        tap("候选切换","改音/0");
        check("942692494343".equals(Keyboard.raw) && Keyboard.locks == 0
                && Keyboard.box.expanded(), "展开改第一音节解除其后锁定");
        fresh();
        tap("6","4","分词","4","2","6","音/ni","音/hao");
        EngineWorker.deliver("你号","你");
        tap("词/你号");
        check(Keyboard.raw.isEmpty() && Keyboard.suggestions.length == 0, "无组合和关联字时可空按重输");
        int queries = EngineWorker.queries;
        tap("重输","重输");
        check("你号".contentEquals(ime.text) && Keyboard.raw.isEmpty() && EngineWorker.queries == queries,
                "连续空按重输不改正文、不产生查询");
        tap("退格");
        check(ime.text.length() == 0 && "ni'hao".equals(Keyboard.raw)
                && Keyboard.locks == 2 && Keyboard.suggestions.length == 0, "空按重输后退格仍能恢复全部锁定和组合");
        EngineWorker.deliver("你号","你");
        check(Keyboard.shown.length == 2, "恢复后候选重新出现");
        tap("退格","退格");
        check("64'426".equals(Keyboard.raw) && ime.text.length() == 0, "仅恢复一次，后续退格逐个解锁并保留分词符");
        EngineWorker.deliver("你","你好");
        tap("空格","退格");
        check("64'426".equals(Keyboard.raw) && ime.text.length() == 0, "空格分段待上屏后恢复完整原串");
        tap("退格");
        check("64'42".equals(Keyboard.raw), "再退格正常删一位");
        fresh();
        birthday();
        tap("退格");
        check("生日".contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && Keyboard.suggestions.length == 0, "有联想时立即退格只收起联想");
        fresh();
        tap("6","4","空格");
        EngineWorker.deliver("你");
        tap("，","退格");
        check("你".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "标点取消上次恢复机会");
        tap("6","4","。");
        EngineWorker.deliver("你");
        tap("退格");
        check("你你".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "标点带出的首选不触发恢复");
        fresh();
        tap("6","4","4","2","6","空格");
        EngineWorker.deliver("你号");
        ime.text.append("x");
        tap("退格");
        check("你号".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "光标前正文不匹配不误删整词");
        fresh();
        tap("6","4","空格");
        EngineWorker.deliver("你");
        start(TYPE_CLASS_TEXT);
        tap("退格");
        check(ime.text.length() == 0 && Keyboard.raw.isEmpty(), "切换编辑器丢弃恢复记录");
        fresh();
        tap("6","4","4","2","6","空格");
        EngineWorker.deliver("你号");
        ime.rejectDelete = true;
        tap("退格");
        ime.rejectDelete = false;
        check("你号".contentEquals(ime.text) && Keyboard.raw.isEmpty() && ime.batchDepth == 0,
                "编辑器拒绝删除不恢复、不重复删除，批量编辑结束");
        fresh();
        tap("7","4","6","6","4","6");
        Function<String, String[]> lookup = k -> "746946".equals(k)
                ? new String[]{"拼音", "拼音", "拼"} : new String[0];
        EngineWorker.deliver("贫民");
        EngineWorker.deliverMore(lookup);
        tap("词/拼音");
        check(ime.text.length() == 0 && Arrays.equals(Keyboard.shown, new String[]{"贫民"}),
                "有精确词时折叠不展示也不能选容错词");
        tap("候选切换", "词/拼音");
        check("拼音".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开可选容错词");
        tap("退格");
        check("746646".equals(Keyboard.raw) && ime.text.length() == 0, "容错选词恢复误触原码");
        EngineWorker.Result pending = EngineWorker.pending;
        EngineWorker.pending = null;
        pending.show(new String[0], ExpandedCandidates.supplement(EngineWorker.request, new String[0], lookup));
        check(Arrays.equals(Keyboard.shown, new String[]{"拼音"}), "精确为空折叠给出完整容错词并去重");
        tap("空格");
        check("拼音".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "空格可提交折叠容错词");
        fresh();
        tap("6","4","空格");
        EngineWorker.deliver("你");
        tap("4","2","6","空格");
        EngineWorker.deliver("郝");
        tap("退格");
        check("你".contentEquals(ime.text) && "426".equals(Keyboard.raw),
                "连续提交只恢复最后一次，前词原样保留");
        fresh();
    }

    static void testEnglish() {
        fresh();
        tap("英文");
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.uppercase && !Keyboard.locked,
                "句首进入英文自动大写");
        tap(EnglishGrid.letter(0, 0, Keyboard.uppercase));
        check("Q".contentEquals(ime.text) && !Keyboard.uppercase && !Keyboard.locked,
                "一次大写后恢复小写");
        tap("大写");
        check(Keyboard.uppercase && !Keyboard.locked, "点按切到一次大写");
        tap("大写");
        check(Keyboard.uppercase && Keyboard.locked, "双击锁定大写");
        tap(".");
        check(Keyboard.uppercase && Keyboard.locked, "英文句号保留大写锁定");
        String[] rows = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        String[][] hints = {
                {"1","2","3","4","5","6","7","8","9","0"},
                {"-","/",":",";","(",")","~","'","\""},
                {"@","-","#","&","?","!","…"}
        };
        StringBuilder expected = new StringBuilder("Q.");
        for (boolean upper : new boolean[]{true, false}) {
            if (!upper) {
                tap("大写");
                check(!Keyboard.uppercase && !Keyboard.locked, "再点解除锁定并回小写");
            }
            for (int row = 0; row < rows.length; row++) {
                String keys = upper ? rows[row].toUpperCase(java.util.Locale.ROOT) : rows[row];
                check(EnglishGrid.letterCount(row) == keys.length(), "英文字母数第 " + (row + 1) + " 行 大写=" + upper);
                for (int i = 0; i < keys.length(); i++) {
                    tap(EnglishGrid.letter(row, i, Keyboard.uppercase));
                    expected.append(keys.charAt(i));
                    check(expected.toString().contentEquals(ime.text) && Keyboard.uppercase == upper
                            && Keyboard.locked == upper, "英文点按 " + keys.charAt(i) + " 大小写状态保持");
                    String hold = EnglishGrid.hold(row, i);
                    String labels = SelectionStrip.english(String.valueOf(keys.charAt(i)), hold);
                    check(labels.equals("" + Character.toUpperCase(keys.charAt(i)) + hints[row][i]
                            + Character.toLowerCase(keys.charAt(i))), "英文选择带逐键顺序 " + keys.charAt(i));
                    check(hold.codePointCount(0, hold.length()) == 1 && hints[row][i].equals(hold),
                            "英文角标 " + keys.charAt(i) + " 仅一个字符 " + hints[row][i]);
                    SelectionStrip strip = SelectionTest.strip(labels, 360, 180);
                    check(strip.selected() == 1 && strip.labels.charAt(1) == hints[row][i].charAt(0),
                            "英文角标默认高亮 " + keys.charAt(i));
                    tap(strip.finish(180, 94));
                    expected.append(hints[row][i]);
                    check(expected.toString().contentEquals(ime.text)
                            && Keyboard.uppercase == upper && Keyboard.locked == upper,
                            "英文角标 " + keys.charAt(i) + " 长按输入 " + hints[row][i] + " 且保持大小写状态");
                }
            }
        }
        tap(",");
        expected.append(',');
        check(expected.toString().contentEquals(ime.text) && !Keyboard.uppercase,
                "英文半角逗号直输，不触发句首大写");
        tap(".");
        expected.append('.');
        check(expected.toString().contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.LETTERS,
                "英文半角句号直输并留在本页");
        tap(EnglishGrid.letter(1, 0, Keyboard.uppercase));
        expected.append('A');
        check(expected.toString().contentEquals(ime.text) && !Keyboard.uppercase && !Keyboard.locked,
                "英文句号后下一字母自动大写一次，随后恢复小写");
        tap("长按空格/0");
        check(expected.toString().contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.LETTERS,
                "英文长按空格不出 0 并留在本页");
        tap("退格");
        expected.setLength(expected.length() - 1);
        check(expected.toString().contentEquals(ime.text), "英文退格一次");
        Keyboard.holdErase();
        Keyboard.tick();
        Keyboard.tick();
        Keyboard.repeat.stop();
        expected.setLength(expected.length() - 3);
        check(expected.toString().contentEquals(ime.text) && Keyboard.next == null, "英文长按连删并停止");
        SpaceSwipe swipe = new SpaceSwipe(16, Keyboard.dispatch);
        swipe.start(40, 10, false);
        check(!swipe.finish(8, 10) && ime.trailing == 2, "英文空格左滑两格");
        swipe.start(8, 10, false);
        check(!swipe.finish(40, 10) && ime.trailing == 0 && expected.toString().contentEquals(ime.text),
                "英文空格右滑两格不插入空格");
        tap("符号", "符号返回");
        check(Keyboard.mode == JiugongService.Mode.LETTERS, "英文进符号页再返回英文");
        tap("符号", "符号/@", "数字", "5", "返回");
        expected.append("@5");
        check(Keyboard.mode == JiugongService.Mode.LETTERS && expected.toString().contentEquals(ime.text),
                "英文选符号后经 123 页输入数字再回英文");
        int actions = ime.editorActions, enters = ime.enters;
        ime.handlesAction = true;
        tap("回车");
        check(ime.editorActions == actions + 1 && ime.enters == enters, "英文回车优先编辑器动作");
        ime.handlesAction = false;
        tap("回车");
        check(ime.editorActions == actions + 2 && ime.enters == enters + 1, "英文回车回退到换行");
        tap("空格");
        check(Keyboard.mode == JiugongService.Mode.PINYIN && ime.text.toString().endsWith(" "),
                "临时英文经符号和数字回程后点空格返回中文");
        tap("英文", "中文");
        check(Keyboard.mode == JiugongService.Mode.PINYIN, "英文中英键手动返回中文");
        int queries = EngineWorker.queries;
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        tap("英文", "A", "英文长按/@", ",", ".", "空格", "数字", "返回", "符号", "符号返回", "中文");
        check(Keyboard.mode == JiugongService.Mode.LETTERS && ime.text.toString().endsWith("A@,. ")
                        && EngineWorker.queries == queries && Keyboard.raw.isEmpty() && Keyboard.shown.length == 0,
                "直输框英文底行和长按保持直输，不启用中文");
        fresh();
    }

    static void testRejectedEnglishKeys() {
        fresh();
        tap("英文");
        ime.rejectCommit = true;
        tap(EnglishGrid.letter(0, 0, Keyboard.uppercase));
        ime.rejectCommit = false;
        tap(EnglishGrid.letter(0, 0, Keyboard.uppercase));
        check("Q".contentEquals(ime.text) && !Keyboard.uppercase && !Keyboard.locked,
                "拒收首字母后重按仍大写，成功后恢复小写");
        tap("空格");
        check("Q ".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN,
                "重试字母成功后空格正常回中文");

        fresh();
        tap("英文");
        ime.rejectCommit = true;
        tap("Q");
        ime.rejectCommit = false;
        tap("空格");
        check(" ".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.LETTERS,
                "只拒收过字母时空格留在临时英文页");

        fresh();
        tap("英文", "Q");
        ime.rejectCommit = true;
        tap(".");
        ime.rejectCommit = false;
        check("Q".contentEquals(ime.text) && !Keyboard.uppercase, "拒收句号不触发句首大写");
        tap("数字", "返回");
        tap(EnglishGrid.letter(1, 0, Keyboard.uppercase));
        check("Qa".contentEquals(ime.text), "拒收句号后切页返回仍按句中输入");
        tap("大写");
        ime.rejectCommit = true;
        tap("A");
        ime.rejectCommit = false;
        tap(EnglishGrid.letter(1, 0, Keyboard.uppercase));
        check("QaA".contentEquals(ime.text) && !Keyboard.uppercase && !Keyboard.locked,
                "拒收字母不消耗手动一次大写");
    }

    static void testShiftSequence() {
        long[] now = {1_000L};
        ime = new JiugongService(() -> now[0]);
        ime.getSharedPreferences("settings", 0).edit().putBoolean("auto_upper", false).apply();
        ime.onCreate();
        ime.onCreateInputView();
        for (String key : new String[]{",", ".", "空格", "退格"}) {
            fresh();
            ime.text.append("a");
            tap("英文", "大写");
            now[0] += 100;
            tap(key);
            now[0] += 100;
            tap("大写");
            String prefix = key.equals("退格") ? "" : "a" + (key.equals("空格") ? " " : key);
            for (int i = 0; i < 2; i++) tap(EnglishGrid.letter(0, 0, Keyboard.uppercase));
            check((prefix + "qq").contentEquals(ime.text) && !Keyboard.uppercase && !Keyboard.locked,
                    "两次 Shift 之间插入其他按键不锁大写 " + key);
        }
        for (int gap : new int[]{450, 451}) {
            fresh();
            tap("英文", "大写");
            now[0] += gap;
            tap("大写");
            boolean lock = gap == 450;
            check(Keyboard.locked == lock && Keyboard.uppercase == lock, "连续 Shift 间隔毫秒 " + gap);
        }
        ime.onDestroy();
    }

    static void testAutoUpperOff() {
        ime = new JiugongService();
        ime.getSharedPreferences("settings", 0).edit().putBoolean("auto_upper", false).apply();
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        tap("英文", "a", ".");
        tap(EnglishGrid.letter(1, 0, Keyboard.uppercase));
        check("a.a".contentEquals(ime.text) && !Keyboard.uppercase,
                "关闭句首自动大写后，英文句号不切换大写");
        ime.onDestroy();
    }

    static void testMixing() {
        fresh();
        tap("英文","A","b","空格");
        check("Ab ".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN, "临时英文空格后回中文");
        tap("英文","a","中文");
        check("Ab a".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN, "英文可手动回中文");
        for (int variant : new int[]{TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
                TYPE_TEXT_VARIATION_URI, TYPE_TEXT_VARIATION_PASSWORD}) {
            start(TYPE_CLASS_TEXT | variant | TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            check(Keyboard.mode == JiugongService.Mode.LETTERS, "默认英文场景 " + variant);
            tap("a","空格");
            check(Keyboard.mode == JiugongService.Mode.LETTERS, "场景英文空格不回中文 " + variant);
            tap(".");
            check(!Keyboard.uppercase, "地址或密码中的半角点不切换大写 " + variant);
        }
        start(TYPE_CLASS_PHONE);
        check(Keyboard.mode == JiugongService.Mode.NUMBERS, "电话框默认进入共用数字页");
        String[] phone = KeyboardGrid.numberSide(Keyboard.phone);
        String[] math = KeyboardGrid.numberSide(false);
        check(Keyboard.phone && "*#+-".equals(String.join("", Arrays.copyOf(phone, 4)))
                && Arrays.equals(Arrays.copyOfRange(phone, 4, phone.length), Arrays.copyOfRange(math, 4, math.length)),
                "电话左列只换首四格");
        for (int i = 0; i < 4; i++) tap(KeyboardGrid.markAction(phone[i]));
        check(ime.text.toString().endsWith("*#+-") && Keyboard.mode == JiugongService.Mode.NUMBERS,
                "电话框四项直接输入，留在本页");
        tap("符号", "符号/*", "符号", "符号/#");
        check(ime.text.toString().endsWith("*#") && Keyboard.mode == JiugongService.Mode.NUMBERS,
                "电话框可从符号页输入星井号并回到数字页");
        for (String action : new String[]{"长按/1", "0"}) {
            fresh();
            tap("7","4","3","6","4","7","4",action);
            EngineWorker.deliver("生日");
            check(("生日" + action.substring(action.length()-1)).contentEquals(ime.text)
                    && Arrays.asList(Keyboard.suggestions).contains("快乐") && Keyboard.raw.isEmpty()
                    && Keyboard.mode == JiugongService.Mode.PINYIN, "组合等待首选后出数字并保留联想 " + action);
            tap("6"); // 64 has initial matches even when the native lookup is empty.
            EngineWorker.deliver();
            tap(action);
            check(ime.text.length() == 4 && Keyboard.raw.isEmpty() && Keyboard.mode == JiugongService.Mode.PINYIN,
                    "无候选仅出数字 " + action);
        }
        fresh();
    }

    static void testRetypeAndLongInput() {
        fresh();
        int queries = EngineWorker.queries;
        tap("长按空格/0", "重输");
        check(ime.text.length() == 0 && EngineWorker.queries == queries && EngineWorker.pending != null,
                "未组合的重输为空操作，中文空格长按不出 0");
        tap("6", "4", "长按空格/0");
        check("64".equals(Keyboard.raw) && ime.text.length() == 0, "长按空格不提交正在查询的组合");
        tap("重输");
        check(Keyboard.raw.isEmpty() && EngineWorker.pending == null && ime.text.length() == 0,
                "重输可取消正在查询的拼音");
        tap("6", "4");
        EngineWorker.deliver("你");
        tap("2", "词/你");
        check(ime.text.length() == 0 && "642".equals(Keyboard.raw),
                "查询等待时保留显示的旧候选点按不上屏");
        tap("重输");
        tap("6", "4");
        EngineWorker.deliver("你");
        tap("空格", "重输", "退格");
        check(Keyboard.raw.isEmpty() && ime.text.length() == 0, "有关联字时重输作废恢复机会，随后退格删字");
        tap("重输");
        for (int i = 0; i < 16; ++i) tap("6", "4", "分词");
        check(Keyboard.display.split("'").length == 16 && Keyboard.display.endsWith("'"),
                "长拼音显示完整十六音节和末尾分词符");
        EngineWorker.deliver("你");
        check(Keyboard.display.split("'").length == 16 && Keyboard.display.startsWith("ni'")
                && Keyboard.display.endsWith("'"), "长串仅匹配前缀时，查询完成后仍能查看后续音节");
        tap("改音/14");
        check(Keyboard.locks == 14 && ime.text.length() == 0, "长串点选靠后音节仍能重新切分");
        fresh();
    }

    static void testInitialFallback() {
        for (String[] sample : new String[][] {
                {"555555", "l'l'l'l'l'l'"}, {"444444", "h'h'h'h'h'h'"},
                {"777777", "q'q'q'q'q'q'"}, {"999999", "w'w'w'w'w'w'"}, {"55552", "l'l'l'l'a'"}}) {
            fresh();
            for (String key : sample[0].split("")) {
                tap(key);
                check(EngineWorker.pending != null && Keyboard.shown.length == 0
                        && !Keyboard.display.isEmpty() && !Keyboard.display.contains("·"),
                        sample[0] + " 异步查询中前缀 " + Keyboard.raw + " 顶部无占位点");
            }
            String pending = Keyboard.display;
            EngineWorker.finishEmptyLookup();
            check(sample[1].equals(pending) && pending.equals(Keyboard.display) && Keyboard.shown.length > 0,
                    sample[0] + " 服务回调前后顶部字母及末撇号完全一致");
        }
        fresh();
        tap("5","5","5","5","5","5");
        check(Keyboard.shown.length == 0 && Keyboard.syllables.equals(stripItems("j k l 5 J K L")),
                "补查结束前可选字母及数字，不提前发布候选");
        EngineWorker.finishEmptyLookup();
        check(Keyboard.syllables.equals(stripItems("j k l 5 J K L"))
                && "l'l'l'l'l'l'".equals(Keyboard.display) && "啦啦啦啦啦啦".equals(Keyboard.shown[0]),
                "服务折叠兜底逐项显示小写、5、大写和六段声母");
        int queries = EngineWorker.queries;
        tap("改音/0","改音/1","改音/5","改音/6","音/x","音/77");
        check(Keyboard.locks == 0 && queries == EngineWorker.queries && "555555".equals(Keyboard.raw)
                && "l'l'l'l'l'l'".equals(Keyboard.display) && ime.text.length() == 0,
                "兜底顶部首中尾点击和过期左列项不误锁、不查询、不上屏");
        tap("音/k");
        check("k'l'l'l'l'l'".equals(Keyboard.display) && "看啦啦啦啦啦".equals(Keyboard.shown[0])
                && "555555".equals(Keyboard.raw) && Keyboard.locks == 0 && queries == EngineWorker.queries,
                "左列改 k 只换第一声母与首字，无锁音或二次查询");
        tap("退格");
        check("k'l'l'l'l'".equals(Keyboard.display) && Keyboard.shown.length == 0,
                "退格后查询中保留手选声母，暂不显示候选");
        EngineWorker.finishEmptyLookup();
        check("55555".equals(Keyboard.raw) && "k'l'l'l'l'".equals(Keyboard.display)
                && "看啦啦啦啦".equals(Keyboard.shown[0]) && Keyboard.syllables.equals(stripItems("j k l 5 J K L")),
                "兜底退格删去一位，首位选择保留，顶部与字数同步");
        tap("退格");
        EngineWorker.deliver();
        check("5555".equals(Keyboard.raw) && "j'j'j'l".equals(Keyboard.display) && Keyboard.shown.length == 15
                && "良久良久".equals(Keyboard.shown[6])
                && Arrays.asList(Keyboard.shown).contains("将计就计")
                && "基金经理".equals(Keyboard.shown[0]) && Keyboard.syllables.equals(stripItems("j k l 5 J K L")),
                "退到四位自动退出兜底，恢复真实简拼列表和顶部");
        tap("5");
        EngineWorker.finishEmptyLookup();
        check("l'l'l'l'l'".equals(Keyboard.display), "经过普通候选后不继承旧首位选择");
        tap("音/5");
        check("5'5555".equals(Keyboard.raw) && Keyboard.locks == 1 && ime.text.length() == 0
                && Keyboard.syllables.equals(stripItems("j k l 5 J K L")), "兜底选原键数字只锁一位，保留后四键");
        tap("退格");
        check("55555".equals(Keyboard.raw) && Keyboard.locks == 0, "兜底数字锁退格恢复组合");

        fresh();
        tap("5","5","5","5","5","5");
        EngineWorker.finishEmptyLookup();
        tap("候选切换");
        check(Keyboard.box.expanded() && Keyboard.expandedWords.size() == Keyboard.shown.length
                && Keyboard.expandedWords.containsAll(Arrays.asList(Keyboard.shown))
                && Keyboard.syllables.equals(stripItems("j k l 5 J K L")),
                "展开兜底保留左列并列出折叠区全部候选");
        String alternate = Keyboard.shown[1];
        tap("置顶/" + alternate);
        check(Keyboard.shown[0].equals(alternate) && Keyboard.expandedWords.get(0).equals(alternate)
                && "k'".repeat(6).equals(Keyboard.display), "兜底置顶同步折叠、展开分组和首选声母");
        tap("置顶/" + alternate);
        check("l'".repeat(6).equals(Keyboard.display) && Keyboard.pins.isEmpty(), "兜底取消置顶恢复原排序");
        tap("音/j");
        check("j'l'l'l'l'l'".equals(Keyboard.display) && "姐啦啦啦啦啦".equals(Keyboard.shown[0])
                && Keyboard.expandedWords.contains(Keyboard.shown[0]), "展开点字母刷新候选与首段");
        String chosen = Keyboard.expandedWords.get(1);
        tap("词/" + chosen);
        check(chosen.contentEquals(ime.text) && Keyboard.raw.isEmpty() && !Keyboard.box.expanded(),
                "展开选择非首项整词上屏并关闭组合");
        tap("退格");
        EngineWorker.finishEmptyLookup();
        check(ime.text.length() == 0 && "555555".equals(Keyboard.raw)
                && "j'l'l'l'l'l'".equals(Keyboard.display), "选词后退格恢复原码及已选首位");
        tap("词/" + Keyboard.shown[0]);
        check("姐啦啦啦啦啦".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "折叠点击兜底首项整词上屏");

        fresh();
        tap("4","4","4","4","4","4","空格");
        EngineWorker.finishEmptyLookup();
        check("哈哈哈哈哈哈".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.shown.length == 0,
                "补查未返回时排队的空格只提交一次兜底首项");
        fresh();
        tap("5","5","5","5","2");
        EngineWorker.finishEmptyLookup();
        tap("空格");
        check("啦啦啦啦啊".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "混合码空格提交完整首选");
        fresh();
        tap("7","7","7","7","7","7");
        EngineWorker.finishEmptyLookup();
        tap("候选切换","音/s");
        check(Keyboard.syllables.equals(stripItems("p q r s 7 P Q R S"))
                && "s'q'q'q'q'q'".equals(Keyboard.display) && Keyboard.shown[0].startsWith("算"),
                "七键展开左列按小写、7、大写排列，末位小写字母可选");
        tap("音/1", "音/5");
        check("777777".equals(Keyboard.raw) && Keyboard.locks == 0, "展开兜底拒绝异键数字");
        tap("音/7");
        check("7'77777".equals(Keyboard.raw) && Keyboard.locks == 1 && ime.text.length() == 0,
                "展开兜底锁本键数字，保留余码");

        fresh();
        tap("5","5","5","5","5","5");
        EngineWorker.finishEmptyLookup();
        start(TYPE_CLASS_NUMBER);
        tap("音/5","音/k","改音/0");
        check(Keyboard.mode == JiugongService.Mode.NUMBERS && Keyboard.shown.length == 0
                && Keyboard.raw.isEmpty() && ime.text.length() == 0, "转入直输框后旧兜底操作无效");
        fresh();
    }

    static void testPinnedInitialPreview() {
        fresh();
        String[] keys = "555555".split("");
        tap(keys);
        EngineWorker.finishEmptyLookup();
        String[] natural = Keyboard.shown.clone();
        String alternate = natural[1];
        tap("置顶/" + alternate);
        check(Keyboard.shown[0].equals(alternate) && "k'".repeat(6).equals(Keyboard.display),
                "置顶兜底次项后首选与声母同步");

        fresh();
        tap("5","5","5","5","5");
        check(Keyboard.pins.isEmpty() && "l'".repeat(5).equals(Keyboard.display),
                "置顶只影响完整编码，较短前缀沿用默认排名");
        tap("5");
        String pending = Keyboard.display;
        check(EngineWorker.pending != null && Keyboard.pins.contains(alternate)
                && Keyboard.shown.length == 0 && Keyboard.locks == 0 && Keyboard.syllables.equals(stripItems("j k l 5 J K L"))
                && "k'".repeat(6).equals(pending),
                "重新输入置顶兜底码，回调前即显示置顶声母，保留本键数字且不提前发布候选");
        EngineWorker.finishEmptyLookup();
        check(pending.equals(Keyboard.display) && Keyboard.shown[0].equals(alternate)
                && Keyboard.shown.length == natural.length && Keyboard.syllables.contains("k"),
                "置顶兜底预览与回调后逐字一致，实际候选仍由补查完成后给出");

        int queries = EngineWorker.queries;
        tap("音/j");
        check(Keyboard.display.equals("j'" + "l'".repeat(5)) && Keyboard.locks == 0
                && queries == EngineWorker.queries && !Arrays.asList(Keyboard.shown).contains(alternate),
                "有置顶时手改首字母仍生效，不匹配的旧置顶不混入");
        fresh();
        tap(keys);
        check(pending.equals(Keyboard.display), "新组合不继承上次手选字母");
        EngineWorker.finishEmptyLookup();
        tap("置顶/" + alternate);
        check(Keyboard.pins.isEmpty() && Arrays.equals(natural, Keyboard.shown)
                && "l'".repeat(6).equals(Keyboard.display), "取消置顶立即恢复原序和默认声母");
        fresh();
        tap(keys);
        String reset = Keyboard.display;
        check(EngineWorker.pending != null && Keyboard.shown.length == 0 && "l'".repeat(6).equals(reset),
                "取消置顶后重新输入，查询中恢复默认声母");
        EngineWorker.finishEmptyLookup();
        check(reset.equals(Keyboard.display) && Arrays.equals(natural, Keyboard.shown),
                "取消置顶后回调前后逐字一致，候选原序不变");

        // Vary the last key and pin two different ranks. Unpinning the newer
        // one must reveal the older one, including during the next lookup.
        fresh();
        String[] mixed = "55552".split("");
        tap(mixed);
        EngineWorker.finishEmptyLookup();
        String[] originals = Keyboard.shown.clone();
        tap("置顶/" + originals[1]);
        String older = Keyboard.display;
        tap("置顶/" + originals[2]);
        String newer = Keyboard.display;
        check(!older.equals(newer) && Keyboard.pins.size() == 2, "混合编码的两个置顶项对应不同声母串");
        for (int rank : new int[]{2, 1}) {
            fresh();
            tap(mixed);
            String preview = Keyboard.display;
            check(EngineWorker.pending != null && Keyboard.shown.length == 0
                    && preview.equals(rank == 2 ? newer : older), "混合编码按现有置顶顺序预览第 " + rank + " 项");
            EngineWorker.finishEmptyLookup();
            check(preview.equals(Keyboard.display) && originals[rank].equals(Keyboard.shown[0]),
                    "混合编码置顶项 " + rank + " 逐位预览与最终首选一致");
            tap("置顶/" + originals[rank]);
        }

        // A normal single-key candidate can also be the first character in a
        // repeat row. Its ordinary preview must not gain a trailing apostrophe.
        fresh();
        tap("2");
        EngineWorker.deliver("啊");
        tap("置顶/" + Keyboard.shown[0]);
        fresh();
        tap("2");
        check(EngineWorker.pending != null && Keyboard.pins.size() == 1 && "a".equals(Keyboard.display),
                "普通单键词与叠词排名重合时仍保留正常临时音节");
        EngineWorker.deliver("啊");
        check("a".equals(Keyboard.display) && Keyboard.syllables.contains("b") && Keyboard.syllables.equals(stripItems("a b c 2 A B C")),
                "普通单键置顶返回后保留原读音，左列可选同键字母");
        tap("置顶/" + Keyboard.shown[0]);
        fresh();
    }

    static void testPins() {
        fresh();
        android.content.SharedPreferences store = ime.getSharedPreferences("candidate_pins", 0);
        String first = "你", second = "米";
        tap("6","4");
        EngineWorker.deliver(first, second);
        String[] natural = Keyboard.shown.clone();
        tap("置顶/非候选", "词/" + first);
        check(store.writes == 0 && store.getAll().isEmpty(), "普通选词和无效长按不写置顶数据");
        fresh();
        tap("6","4");
        EngineWorker.deliver(first, second);
        tap("置顶/" + second);
        check(Keyboard.shown[0].equals(second) && Keyboard.pins.equals(Arrays.asList(second))
                && ime.text.length() == 0 && Keyboard.shown.length == natural.length,
                "长按置顶并标记，不上屏也不重复");
        java.util.Map<String,?> data = store.getAll();
        check(store.writes == 1 && data.size() == 1 && data.containsValue(second)
                && data.keySet().iterator().next().matches("[0-9a-f]{64}"),
                "私有存储只有编码索引和明确置顶的词，无原始键串、次数或上下文");
        check(new CandidatePins(store).load("64").equals(Arrays.asList(second)),
                "重新打开本机存储仍能读到对应置顶");
        tap("置顶/" + first);
        check(Keyboard.shown[0].equals(first) && Keyboard.shown[1].equals(second)
                && Keyboard.pins.size() == 2, "同码多个置顶按手动操作排列");
        tap("置顶/" + first);
        check(Keyboard.shown[0].equals(second) && store.getAll().equals(data),
                "取消其中一个置顶只移除相应词");
        fresh();
        tap("6","4");
        check(EngineWorker.pending != null && Keyboard.pins.contains(second) && Keyboard.shown.length == 0
                && "ni".equals(Keyboard.display), "普通词置顶不改变查询中的正常拼音");
        EngineWorker.deliver(first, second);
        check(second.equals(Keyboard.shown[0]) && "mi".equals(Keyboard.display),
                "普通词置顶仍在回调后按真实首选更新读音");
        fresh();
        tap("6");
        EngineWorker.deliver(first, second);
        check(first.equals(Keyboard.shown[0]) && Keyboard.pins.isEmpty(), "相同候选在其他编码不提权");
        tap("4","分词");
        EngineWorker.deliver(first, second);
        check(first.equals(Keyboard.shown[0]) && Keyboard.pins.isEmpty(), "手动分词边界独立匹配");
        tap("重输","6","4","音/mi");
        EngineWorker.deliver(second);
        check(Keyboard.pins.isEmpty() && "mi".equals(Keyboard.raw), "锁定拼音与九键码独立");
        tap("置顶/" + second);
        check(store.getAll().size() == 2 && Keyboard.pins.contains(second), "按锁定拼音独立置顶");
        tap("置顶/" + second);
        fresh();
        tap("6","4","空格");
        EngineWorker.deliver(first, second);
        check(second.contentEquals(ime.text) && store.getAll().equals(data) && store.writes == 5,
                "换输入框再输入同码，延迟空格取置顶词且不学习");
        fresh();
        tap("6", "4");
        EngineWorker.deliver(first, second);
        tap("置顶/" + second);
        check(Arrays.equals(natural, Keyboard.shown) && Keyboard.pins.isEmpty() && store.getAll().isEmpty(),
                "再次长按恢复引擎顺序，最后一项取消后移除索引");
        start(TYPE_CLASS_PHONE);
        tap("置顶/" + first);
        check(store.getAll().isEmpty() && store.writes == 6 && ime.text.length() == 0,
                "直输框拒绝过期置顶动作");

        fresh();
        String extra = "和";
        String[] base = {"给你","给"};
        Function<String,String[]> lookup = k -> new String[]{extra};
        tap("4","3","4","6","4");
        EngineWorker.deliver(base);
        EngineWorker.deliverMore(lookup);
        tap("置顶/" + extra);
        check(store.getAll().isEmpty(), "折叠时不能凭空置顶隐藏补查项");
        tap("候选切换","置顶/" + extra);
        check(Keyboard.box.expanded() && Keyboard.pins.contains(extra) && Keyboard.shown[0].equals(extra)
                && CandidatePins.groups(Keyboard.more.groups, Keyboard.pins).iterator().next().get(0).equals(extra),
                "展开置顶保留分组，补查项可成为折叠首选");
        fresh();
        tap("4","3","4","6","4","空格");
        check(CandidatePins.needsSupplement(EngineWorker.request, base, EngineWorker.requestedPins)
                && ime.text.length() == 0, "主候选缺少置顶项时等待本次补查");
        EngineWorker.Result pending = EngineWorker.pending;
        EngineWorker.pending = null;
        pending.show(base, ExpandedCandidates.supplement(EngineWorker.request, base, lookup));
        check(ime.text.length() == 0 && extra.equals(Keyboard.staged) && "464".equals(Keyboard.raw), "补查项置顶选段后按原偏移保留余码");
        fresh();
        tap("4","3","4","6","4");
        EngineWorker.deliver(base);
        String[] unpinned = Keyboard.shown.clone();
        check(Arrays.asList(unpinned).containsAll(Arrays.asList(base)) && base[0].equals(unpinned[0])
                && !Arrays.asList(unpinned).contains(extra), "本轮未返回的旧置顶不凭空加入候选");
        EngineWorker.deliverMore(lookup);
        tap("候选切换","置顶/" + extra);
        check(store.getAll().isEmpty() && Arrays.equals(Keyboard.shown, unpinned),
                "展开再次长按取消补查项置顶并恢复原顺序");
        fresh();
    }

    static void pickPair() {
        tap("6","4","4","2","6","空格");
        EngineWorker.deliver("你号");
    }

    static void testCommitPosition() {
        fresh();
        pickPair();
        ime.onUpdateSelection(0, 0, 2, 2, -1, -1);
        tap("退格");
        check(ime.text.length() == 0 && Keyboard.raw.equals("64426"), "确认选区仍在提交处可立即整词恢复");
        fresh();
        pickPair();
        ime.ignoreDelete = true;
        tap("退格");
        ime.ignoreDelete = false;
        check("你号".contentEquals(ime.text) && Keyboard.raw.isEmpty() && ime.batchDepth == 0,
                "宿主接收整词删除但正文未变时不恢复拼音，避免重复上屏");
        fresh();
        ime.text.append("你号");
        pickPair();
        ime.trailing = 2; // Move without a selection callback.
        int deleted = ime.deletes;
        tap("退格");
        check(ime.deletes == deleted + 1 && ime.text.length() == 3 && Keyboard.raw.isEmpty(),
                "同框另一处同词仅普通退格，缺少回调也不能误恢复");
        fresh();
        pickPair();
        ime.onUpdateSelection(2, 2, 0, 2, -1, -1);
        ime.onUpdateSelection(0, 2, 2, 2, -1, -1);
        tap("退格");
        check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), "选区变化再折回也已失效");
        fresh();
        pickPair();
        ime.replaceConnection();
        tap("退格");
        check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), "输入连接更换即失效，即使正文和光标位置相同");
        fresh();
        pickPair();
        ime.selectionLength = 1;
        tap("退格");
        ime.selectionLength = 0;
        check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), "即时选区非折叠时拒绝整词恢复");
        for (boolean before : new boolean[]{true, false}) {
            fresh();
            ime.unknownCursor = before;
            pickPair();
            ime.unknownCursor = !before;
            tap("退格");
            ime.unknownCursor = false;
            check(ime.text.length() == 1 && Keyboard.raw.isEmpty(), "无法确认位置只发普通退格 提交时=" + before);
        }
    }

    static void testBackspaceWithoutSelectedText() {
        fresh();
        ime.unsupportedSelection = true;
        int deleted = ime.deletes;
        try {
            pickPair();
            tap("退格");
        } finally {
            ime.unsupportedSelection = false;
        }
        check(ime.deletes == deleted + 1 && "你".contentEquals(ime.text)
                && Keyboard.raw.isEmpty() && ime.batchDepth == 0,
                "宿主不支持选区回读时只发一次普通退格，不恢复拼音并结束批量编辑");
    }

    static void testSymbolReopen() {
        fresh();
        tap("符号", "符号分类/括号类");
        ime.onCreateInputView();
        check(Keyboard.mode == JiugongService.Mode.SYMBOLS && "括号类".equals(Keyboard.symbolCategory),
                "符号页内重建视图保留所选分类");
        tap("符号返回", "符号");
        check(Keyboard.mode == JiugongService.Mode.SYMBOLS
                && SymbolLayout.pages(Keyboard.symbolCategory, Keyboard.recent).get(0).contains("123."),
                "从括号类返回再开符号页能点到默认网格的 123.");
        tap("符号/123.");
        check("123.".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN,
                "默认网格多字符符号一次上屏并回到拼音页");

        tap("英文", "符号", "符号分类/中", "符号/！", "符号");
        check(Keyboard.mode == JiugongService.Mode.SYMBOLS && "默认".equals(Keyboard.symbolCategory)
                && !Keyboard.recent.isEmpty() && "！".equals(Keyboard.recent.get(0)),
                "选符号自动返回后重开默认网格，最近使用仍保留");
        tap("符号分类/最近使用");
        start(TYPE_CLASS_PHONE);
        tap("符号");
        check(Keyboard.recent.isEmpty() && SymbolLayout.pages(Keyboard.symbolCategory, Keyboard.recent)
                .get(0).containsAll(List.of("*", "#", "+")), "直输框打开符号页不沿用空的最近使用网格");
        tap("符号返回");
        check(Keyboard.mode == JiugongService.Mode.NUMBERS, "直输框重开符号页后仍能返回数字页");
    }

    static void testRetention() {
        fresh();
        tap("菜单", "清除剪贴板历史", "菜单", "清除最近符号");
        android.content.SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        android.content.SharedPreferences symbols = ime.getSharedPreferences("symbols", 0);
        int reads = ime.clipboard.reads;
        android.content.ClipboardManager.OnPrimaryClipChangedListener stale = ime.clipboard.listener;
        ime.onWindowHidden();
        ime.clipboard.copy("a", false);
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 1);
        stale.onPrimaryClipChanged();
        check(ime.clipboard.listener == null && ime.clipboard.reads == reads, "窗口隐藏解绑并拒绝旧剪贴回调");
        ime.onWindowShown();
        stale.onPrimaryClipChanged();
        check(ime.clipboard.listener != null && ime.clipboard.reads == reads + 1
                && new LocalTexts.History(clips).text(0).equals("a"), "重新显示补收隐藏期间的复制，旧回调仍无效");
        tap("菜单", "清除剪贴板历史");
        ime.onWindowHidden();
        ime.clipboard.copy("a", true);
        ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 2);
        ime.onWindowShown();
        check(new LocalTexts.History(clips).size() == 1, "恢复监听时也补收系统敏感标记的文字");
        ime.clipboard.copy("a", false);
        tap("符号","符号/+", "符号","符号分类/最近使用");
        check(new LocalTexts.History(clips).size() == 1 && Keyboard.recent.size() == 1, "普通框可见会话收录两类本地记录");
        int writes = symbols.writes;
        reads = ime.clipboard.reads;
        EditorInfo search = new EditorInfo();
        search.inputType = TYPE_CLASS_TEXT;
        search.imeOptions = EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
        search.privateImeOptions = "app.jiugong.ime.learnedSearch";
        ime.onStartInput(search, false);
        ime.onStartInputView(search, false);
        ime.onWindowShown();
        int beforeSearch = ime.text.length();
        tap("符号", "符号/！");
        check(ime.text.length() == beforeSearch + 1 && symbols.writes == writes
                && RecentSymbols.load(symbols).equals(List.of("+")), "已学词搜索可输入符号但不写最近使用");
        ime.clipboard.copy("b", false);
        check(ime.clipboard.listener == null && ime.clipboard.reads == reads
                && new LocalTexts.History(clips).size() == 1, "已学词搜索不补收或监听剪贴板");
        tap("6", "4");
        check("64".equals(Keyboard.raw), "已学词搜索保留九键中文输入");
        for (int type : new int[]{TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD}) {
            start(type);
            ime.clipboard.copy("b", false);
            tap("符号", "符号分类/最近使用");
            check(Keyboard.recent.isEmpty() && ime.clipboard.listener == null && ime.clipboard.reads == reads,
                    "直输框不读剪贴板且最近符号为空 " + type);
            int length = ime.text.length();
            tap("符号分类/中", "符号/！", "清除最近符号", "清除剪贴板历史");
            check(ime.text.length() == length + 1 && symbols.writes == writes
                    && new LocalTexts.History(clips).size() == 1, "直输符号仅上屏，不改本地记录 " + type);
        }
        fresh();
        check(ime.clipboard.listener != null, "离开已学词搜索后普通输入框恢复原有监听");
        ime.onFinishInputView(false);
        check(ime.clipboard.listener == null, "结束视图暂停监听");
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        ime.onStartInput(info, false);
        check(ime.clipboard.listener == null, "仅开始输入尚未显示视图不监听");
        ime.onStartInputView(info, false);
        ime.onFinishInput();
        ime.onWindowShown();
        check(ime.clipboard.listener == null, "结束输入后窗口回调不能重新启用监听");
        fresh();
        tap("菜单", "清除剪贴板历史", "菜单", "清除最近符号", "符号", "符号分类/最近使用");
        check(Keyboard.recent.isEmpty() && RecentSymbols.load(symbols).isEmpty()
                && new LocalTexts.History(clips).size() == 0, "两项清除同步生效，重开无残留");
        tap("符号返回","收起");
        check(ime.clipboard.listener == null, "主动收起立即暂停收录");
    }

    static void testPasswordClipboard() {
        int sdk = android.os.Build.VERSION.SDK_INT;
        try {
            testPasswordClipboard(sdk);
            android.os.Build.VERSION.SDK_INT = 25;
            testPasswordClipboard(25);
        } finally {
            android.os.Build.VERSION.SDK_INT = sdk;
        }
    }

    static void testPasswordClipboardRestart() {
        int sdk = android.os.Build.VERSION.SDK_INT;
        try {
            for (int api : new int[]{sdk, 25}) {
                android.os.Build.VERSION.SDK_INT = api;
                testPasswordClipboardRestart(api, true);
                testPasswordClipboardRestart(api, false);
            }
        } finally {
            android.os.Build.VERSION.SDK_INT = sdk;
        }
    }

    static void testPasswordClipboardRestart(int api, boolean finished) {
        String scenario = " API " + api + (finished ? " 结束输入后重启" : " 输入中重启");
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        LocalTexts.History.shared(ime.getSharedPreferences(LocalTexts.CLIPS, 0)).add("原记录");
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        ime.clipboard.copy("密码框复制", false);
        if (finished) {
            ime.onFinishInputView(true);
            ime.onFinishInput();
        }

        JiugongService next = new JiugongService();
        next.restoreAfterRestart(ime);
        ime = next;
        ime.onCreate();
        ime.onCreateInputView();
        fresh();
        tap("剪贴板");
        android.content.SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        LocalTexts.History saved = new LocalTexts.History(clips);
        check(Keyboard.panel.size() == 1 && saved.size() == 1 && saved.text(0).equals("原记录"),
                "服务重建不补收密码框复制的文字" + scenario + "，历史条数 " + saved.size());
        if (api >= 26) ime.onWindowHidden();
        ime.clipboard.copy("普通框新复制", false);
        if (api >= 26) {
            ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 1);
            ime.onWindowShown();
        }
        saved = new LocalTexts.History(clips);
        check(saved.size() == 2 && saved.text(0).equals("普通框新复制"),
                "服务重建后仍收录普通框新复制的文字" + scenario);
        ime.onDestroy();
    }

    static void testPasswordClipboard(int sdk) {
        fresh();
        tap("菜单", "清除剪贴板历史");
        android.content.SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        LocalTexts.History.shared(clips).add("原记录");
        for (boolean sensitive : new boolean[]{false, true}) {
            String scenario = " API " + sdk + " 敏感标记 " + sensitive;
            start(TYPE_CLASS_TEXT | (sensitive ? TYPE_TEXT_VARIATION_VISIBLE_PASSWORD : TYPE_TEXT_VARIATION_PASSWORD));
            int reads = ime.clipboard.reads;
            ime.clipboard.copy("密码框复制", sensitive);
            LocalTexts.History before = new LocalTexts.History(clips);
            check(ime.clipboard.reads == reads && before.size() == 1 && before.text(0).equals("原记录"),
                    "密码框复制时不读剪贴板且保留原历史" + scenario + "，历史条数 " + before.size());
            if (sensitive) {
                ime.onFinishInputView(true);
                ime.onFinishInput();
            }
            fresh();
            LocalTexts.History saved = new LocalTexts.History(clips);
            check(saved.size() == 1 && saved.text(0).equals("原记录"),
                    "切回普通框不补收密码框复制的文字" + scenario + "，历史条数 " + saved.size());
            if (sdk >= 26) ime.clipboard.listener.onPrimaryClipChanged();
            ime.onWindowHidden();
            ime.onWindowShown();
            tap("剪贴板");
            check(Keyboard.panel.size() == 1 && new LocalTexts.History(clips).size() == 1,
                    "重显键盘并打开剪贴板也不补收密码框文字" + scenario);
            tap("剪贴板");
        }
        if (sdk >= 26) ime.onWindowHidden();
        ime.clipboard.copy("普通框新复制", true);
        if (sdk >= 26) {
            // Simulate a later copy even when the host runs both events in one millisecond.
            ime.clipboard.clip.getDescription().setTimestamp(System.currentTimeMillis() + 1);
            ime.onWindowShown();
        }
        LocalTexts.History saved = new LocalTexts.History(clips);
        check(saved.size() == 2 && saved.text(0).equals("普通框新复制"),
                "离开密码框后普通框的新复制仍正常收录 API " + sdk);
    }

    static void testRepeatBoundary() {
        fresh();
        ime.text.append("abcd");
        BackspaceRepeat repeat = Keyboard.repeat;
        repeat.longPress(repeat);
        check(ime.text.length() == 3 && Keyboard.next == null, "读屏节点长按只删一次且不排定时任务");
        Keyboard.holdErase();
        check(ime.text.length() == 2 && Keyboard.next != null
                && repeat.move(repeat, 9, 9, 10, 10), "真触摸长按在键内启动连删");
        Keyboard.tick();
        Runnable stale = Keyboard.next;
        check(!repeat.move(repeat, 10, 5, 10, 10) && Keyboard.next == null, "滑出右边界立即停机");
        stale.run();
        check(ime.text.length() == 1 && !repeat.move(repeat, 1, 1, 10, 10), "重新滑入及过期回调不重启");
        Keyboard.holdErase();
        ime.onWindowHidden();
        check(Keyboard.next == null, "窗口隐藏立即结束连删");
    }

    static void testHiddenToolReopen() {
        fresh();
        tap("剪贴板");
        check("剪贴板".equals(Keyboard.activeTool) && Keyboard.panel != null,
                "收起前剪贴板面板已打开");
        ime.onWindowHidden();
        ime.onWindowShown();
        check(Keyboard.activeTool == null && Keyboard.panel == null && Keyboard.tools
                        && ime.clipboard.listener != null,
                "窗口隐藏再显示清除旧工具面板并恢复普通工具栏");
        fresh();
    }

    static void testEnterAfterHidden() {
        fresh();
        tap("6", "4");
        EngineWorker.deliver("你");
        int enter = android.view.KeyEvent.KEYCODE_ENTER;
        ime.onKeyDown(enter, new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, enter, 0, 0));
        // The key-up can be lost when the system hides the input window mid-press.
        ime.onWindowHidden();
        ime.onWindowShown();
        tap("6", "4");
        EngineWorker.deliver("你");
        ime.onKeyDown(enter, new android.view.KeyEvent(1, 1, android.view.KeyEvent.ACTION_DOWN, enter, 0, 0));
        ime.onKeyUp(enter, new android.view.KeyEvent(1, 2, android.view.KeyEvent.ACTION_UP, enter, 0, 0));
        check("nini".contentEquals(ime.text), "窗口隐藏丢失回车抬起后下一次实体回车仍可确认新组合");
    }

    static void testEnterAfterFinishedView() {
        fresh();
        tap("6", "4");
        EngineWorker.deliver("你");
        int enter = android.view.KeyEvent.KEYCODE_ENTER;
        ime.onKeyDown(enter, new android.view.KeyEvent(0, 0, android.view.KeyEvent.ACTION_DOWN, enter, 0, 0));
        check("ni".contentEquals(ime.text), "结束视图前实体回车已确认首个组合");
        ime.onFinishInputView(false);
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        ime.onStartInputView(info, false);
        tap("6", "4");
        EngineWorker.deliver("你");
        ime.onKeyDown(enter, new android.view.KeyEvent(1, 1, android.view.KeyEvent.ACTION_DOWN, enter, 0, 0));
        ime.onKeyUp(enter, new android.view.KeyEvent(1, 2, android.view.KeyEvent.ACTION_UP, enter, 0, 0));
        check("nini".contentEquals(ime.text), "结束视图丢失回车抬起后下一次实体回车仍可确认新组合");
    }

    static void testImplicit() {
        for (String action : new String[]{"长按/1", "0", "数字", "英文", "符号", "，", "空格"}) {
            fresh();
            tap("6","4","分词","4","2","6",action);
            EngineWorker.deliver("你");
            String expected = "你";
            switch (action) {
                case "数字":
                    check(Keyboard.mode == JiugongService.Mode.NUMBERS, "余码暂存期间可用数字页");
                    tap("返回");
                    break;
                case "英文":
                    check(Keyboard.mode == JiugongService.Mode.LETTERS, "余码暂存期间可用字母页");
                    tap("中文");
                    break;
                case "符号":
                    check(Keyboard.mode == JiugongService.Mode.SYMBOLS, "余码暂存期间可用符号页");
                    tap("符号返回");
                    break;
                case "长按/1": expected += "1"; break;
                case "空格": expected = ""; break;
                default: expected += action;
            }
            check(expected.contentEquals(ime.text) && Keyboard.raw.equals("426")
                    && "426".equals(EngineWorker.input), "部分首选仅消费匹配前缀并重查余码 " + action);
            fresh();
            tap("6","4","分词","4","2","6",action,"8");
            ime.rejectCommit = true;
            EngineWorker.deliver("你");
            ime.rejectCommit = false;
            if (action.equals("空格")) {
                check(ime.text.length() == 0 && "你".equals(Keyboard.staged) && "4268".equals(Keyboard.raw),
                        "空格选段后排队数字追加到剩余拼音");
                continue;
            }
            check(ime.text.length() == 0 && Keyboard.raw.equals("64'426")
                    && Keyboard.shown.length != 0 && Keyboard.mode == JiugongService.Mode.PINYIN,
                    "拒收不清组合、不切页、不执行排队后续动作 " + action);
        }
        fresh();
        tap("6","4","4","2","6","数字");
        EngineWorker.deliver("你");
        fresh();
        check(Keyboard.raw.isEmpty(), "换框丢弃暂存余码");
    }

    static void testDeferredNumbers() {
        for (boolean slow : new boolean[]{false, true}) {
            fresh();
            tap("6", "4");
            if (!slow) EngineWorker.deliver("你");
            tap("数字", "2", "8", "0");
            if (slow) EngineWorker.deliver("你");
            check(Keyboard.mode == JiugongService.Mode.NUMBERS && "你280".contentEquals(ime.text)
                    && Keyboard.raw.isEmpty(), "切数字页后连续按键按序上屏一次，查词迟到=" + slow);
        }
        fresh();
        tap("6", "4", "分词", "4", "2", "6", "数字", "8", "退格", "9");
        EngineWorker.deliver("你");
        tap("返回");
        check("你9".contentEquals(ime.text) && "426".equals(Keyboard.raw)
                && Keyboard.mode == JiugongService.Mode.PINYIN, "切页后排队退格只删数字，返回中文保留余码");

        fresh();
        tap("6", "数字", "8");
        EngineWorker.deliver();
        check("8".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.NUMBERS,
                "无首选时切到数字页也不丢紧接的数字");

        fresh();
        int enters = ime.enters, actions = ime.editorActions;
        tap("6", "4", "数字", "数字", "直输/1", "空格", "回车", "7");
        EngineWorker.deliver("你");
        tap("返回");
        check("你1 7".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN
                && ime.enters == enters && ime.editorActions == actions,
                "排队数字和空格保序，重复切页不改回程，旧确认键不发送");
    }

    static void testPinnedAndDeferred() {
        fresh();
        tap("7","4","6","6","4","6");
        String original = Keyboard.display;
        EngineWorker.deliver("贫民");
        EngineWorker.deliverMore(k -> k.equals("746946") ? new String[]{"拼音"} : new String[0]);
        tap("候选切换","置顶/拼音");
        check(Keyboard.more != null && !Keyboard.more.correctionsFolded && Keyboard.pins.size() == 1
                && "qiong'n".equals(original) && original.equals(Keyboard.display), "混合候选置顶邻键词保持原码切分");
        tap("候选切换");
        check(original.equals(Keyboard.display), "折叠后容错首选继续显示原音节");
        tap("置顶/拼音");
        fresh();
        tap("6","4","分词","4","2","6","分词","6","4","空格","改音/1");
        EngineWorker.deliver("你");
        check(Keyboard.locks == 0 && Keyboard.raw.equals("426'64"), "排队选词消费前缀后旧改音序号不得锁住新组合");
        fresh();
        tap("9","4","2","6","分词","6","4");
        Composition c = EngineWorker.request;
        Composition.Segment last = c.segment(1, "xian'ni");
        check(last != null && c.locate(last, "xi'an'ni") == 2, "切分变化按原码边界重新定位，不能沿用序号");
        check(c.locate(c.segment(1, "xi'an'ni"), "xian'ni") < 0, "目标边界消失取消改音");
        fresh();
        tap("6","4","分词","4","2","6","空格","改音/1");
        EngineWorker.deliver();
        check(Keyboard.locks == 1 && Keyboard.raw.endsWith("'426"), "无候选未消费原码时仍可执行准确定位的改音");
    }

    static void testPageAndLabels() {
        for (boolean failed : new boolean[]{false, true}) {
            for (String key : new String[]{"数字", "英文", "符号"}) {
                fresh();
                tap("6", key);
                EngineWorker.pending.show(failed ? null : new String[0], null);
                JiugongService.Mode expected = "数字".equals(key) ? JiugongService.Mode.NUMBERS
                        : "英文".equals(key) ? JiugongService.Mode.LETTERS : JiugongService.Mode.SYMBOLS;
                check(Keyboard.raw.isEmpty() && Keyboard.mode == expected && ime.text.length() == 0,
                        "无首选取消组合后允许切页 " + key + " 加载失败=" + failed);
            }
        }
        EditorInfo info = new EditorInfo();
        info.inputType = TYPE_CLASS_TEXT;
        for (int flags : new int[]{0, EditorInfo.IME_FLAG_NO_ENTER_ACTION}) {
            info.imeOptions = EditorInfo.IME_ACTION_PREVIOUS | flags;
            ime.onStartInput(info, false);
            ime.onStartInputView(info, false);
            String label = flags == 0 ? "上一项" : "回车";
            check(label.equals(Keyboard.enterLabel), "空组合按编辑器显示 " + label);
            tap("6","4");
            check("确认".equals(Keyboard.enterLabel), "等待候选时回车显示确认 " + label);
            tap("回车");
            check(EngineWorker.pending == null && label.equals(Keyboard.enterLabel), "上屏后恢复宿主动作 " + label);
            int actions = ime.editorActions, enters = ime.enters;
            ime.handlesAction = true;
            tap("回车");
            ime.handlesAction = false;
            check(ime.editorActions == actions + (flags == 0 ? 1 : 0)
                    && ime.enters == enters + (flags == 0 ? 0 : 1), "回车动作与标签一致 " + label);
        }
    }

    static void testLiveUpper() {
        fresh();
        android.content.SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        tap("英文");
        settings.edit().putBoolean("auto_upper", false).apply();
        check(!Keyboard.uppercase, "运行中关闭自动大写即时回小写");
        settings.edit().putBoolean("auto_upper", true).apply();
        check(Keyboard.uppercase, "运行中开启自动大写即时更新句首");
        tap("A", "大写", "B", "大写");
        check(!Keyboard.locked && Keyboard.uppercase, "字母中断双击计时");
        tap("数字","返回","大写");
        check(!Keyboard.locked && !Keyboard.uppercase, "换页中断双击计时");
        for (int type : new int[]{TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI}) {
            start(type);
            if (Keyboard.mode != JiugongService.Mode.NUMBERS) tap("数字");
            tap("返回");
            check(!Keyboard.uppercase && !Keyboard.locked, "直输框数字页返回不自动大写 " + type);
            tap("大写","数字","返回");
            check(Keyboard.uppercase && !Keyboard.locked, "直输框手动大小写跨页保留 " + type);
            tap("大写");
        }
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        tap("大写");
        check(Keyboard.uppercase && !Keyboard.locked, "换输入框清除双击计时");
        fresh();
    }

    public static void main(String[] args) throws Exception {
        ime = new JiugongService();
        // These simulated worker replies assert exact native order, including empty results.
        InputSettings.ENGLISH.save(ime.getSharedPreferences("settings", 0), false);
        InputSettings.LEARNING.save(ime.getSharedPreferences("settings", 0), false);
        android.content.SharedPreferences clips = ime.getSharedPreferences(LocalTexts.CLIPS, 0);
        clips.edit().putInt("count", 1).putString("text0", "x").putLong("time0", 1L).apply();
        ime.onCreate();
        check(new LocalTexts.History(clips).size() == 1 && ime.clipboard.reads == 0 && android.os.Handler.pending == null,
                "创建服务时保留旧版长期未置顶记录，键盘未显示不读系统剪贴板");
        ime.onCreateInputView();
        start(TYPE_CLASS_TEXT);
        testTools();
        testLayoutActions();
        testRetypeAndLongInput();
        ime.deletes = 0;
        testPins();
        fresh();
        tap("2", "6", "4", "音/0", "音/1", "音/6");
        check("264".equals(Keyboard.raw) && Keyboard.locks == 0 && ime.text.length() == 0,
                "查询中忽略非当前键数字");
        tap("音/2", "音/2");
        check("2'64".equals(Keyboard.raw) && Keyboard.locks == 1 && ime.text.length() == 0
                && Keyboard.syllables.equals(stripItems("ni mi m n o 6 M N O")),
                "锁当前键后数字切到下一段，忽略已过期数字");
        fresh();
        testInitialFallback();
        testPinnedInitialPreview();
        tap("剪贴板", "常用语");
        check(ime.text.length() == 0, "工具入口不得把动作名当正文");
        fresh();
        tap("6", "4");
        EngineWorker.deliver("你", "米");
        check(Arrays.asList(Keyboard.shown).contains("你好"), "真实索引补入简拼候选");
        tap("词/你好");
        check("你好".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "简拼整词上屏结束组合");
        fresh();
        testEnterLabels();
        testLocksAndFiltering();
        testExpansion();
        int beforeSplit = EngineWorker.queries;
        tap("分词");
        check(ime.text.length() == 0 && Keyboard.raw.isEmpty() && beforeSplit == EngineWorker.queries, "空组合分词不提交文字");
        String[] longCandidates = {"海鸥核问题", "海鸥", "海", "鸥", "核问题"};
        composeLong(longCandidates);
        tap("词/海");
        check(ime.text.length() == 0 && "海".equals(Keyboard.staged) && "68'43'936'84".equals(EngineWorker.input)
                && !Keyboard.box.expanded(), "折叠状态分段待上屏保留剩余拼音");
        EngineWorker.deliver("鸥核问题", "鸥", "核问题");
        tap("清空");
        ime.text.setLength(0);
        composeLong(longCandidates);
        tap("候选切换");
        check(Keyboard.box.expanded(), "长串候选展开");
        tap("词/海");
        check(ime.text.length() == 0 && "海".equals(Keyboard.staged) && "68'43'936'84".equals(EngineWorker.input)
                && Keyboard.box.expanded(), "展开状态分段待上屏保持展开");
        tap("词/鸥");
        check(ime.text.length() == 0 && "海".equals(Keyboard.staged) && "68'43'936'84".equals(EngineWorker.input),
                "异步查询期间快速连选不重复上屏");
        EngineWorker.deliver("鸥核问题", "鸥", "核问题");
        tap("词/鸥");
        check(ime.text.length() == 0 && "海鸥".equals(Keyboard.staged) && "43'936'84".equals(EngineWorker.input)
                && Keyboard.box.expanded(), "逐词选择继续保留剩余组合");
        EngineWorker.deliver("核问题");
        tap("词/核问题");
        check("海鸥核问题".contentEquals(ime.text) && Keyboard.staged.isEmpty(),
                "展开点选末段立即上屏整句");
        tap("词/海鸥核问题");
        check("海鸥核问题".contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && !Keyboard.box.expanded(), "选完收起候选框，过期的整句点击不重复提交");
        ime.text.setLength(0);
        composeLong(new String[]{"海", "海鸥", "鸥", "核问题"});
        tap("空格");
        check(ime.text.length() == 0 && "海".equals(Keyboard.staged) && "68'43'936'84".equals(EngineWorker.input),
                "空格首选分段待上屏保留剩余拼音");
        EngineWorker.deliver("鸥核问题", "鸥", "核问题");
        tap("清空");
        ime.text.setLength(0);
        String[] pinyinCandidates = {"拼音", "亲信", "亲自", "侵袭", "亲子", "亲"};
        for (String key : new String[]{"7", "4", "6", "9", "4"}) {
            tap(key);
            EngineWorker.deliver(pinyinCandidates);
        }
        tap("6");
        EngineWorker.deliver(pinyinCandidates);
        check("pin'yin".equals(Keyboard.display) && Keyboard.syllables.contains("pin")
                && Keyboard.syllables.contains("qin") && Keyboard.locks == 0,
                "首选驱动拼音，默认首音无高亮");
        tap("候选切换");
        check(Keyboard.box.expanded(), "候选框展开");
        tap("候选切换");
        check(!Keyboard.box.expanded() && ime.text.length() == 0 && "746946".equals(Keyboard.raw),
                "收起不提交，原串保留");
        for (boolean expanded : new boolean[]{false, true}) {
            if (expanded) tap("候选切换");
            tap("音/qin");
            check("qin'946".equals(EngineWorker.input) && Keyboard.locks == 1
                    && Keyboard.box.expanded() == expanded, "点选 qin 等待时保留面板 expanded=" + expanded);
            EngineWorker.deliver(pinyinCandidates);
            check("qin'xin".equals(Keyboard.display)
                    && java.util.Arrays.equals(Keyboard.shown, new String[]{"亲信","亲自","侵袭","亲子","亲"})
                    && Keyboard.syllables.contains("yin") && Keyboard.box.expanded() == expanded,
                    "按首音过滤并显示第二音节选项 expanded=" + expanded);
            tap("退格");
            EngineWorker.deliver(pinyinCandidates);
            check("746946".equals(EngineWorker.input) && Keyboard.locks == 0
                    && "pin'yin".equals(Keyboard.display) && java.util.Arrays.equals(Keyboard.shown, pinyinCandidates)
                    && Keyboard.box.expanded() == expanded, "退格解锁恢复自动混排 expanded=" + expanded);
        }
        tap("退格");
        check("74694".equals(EngineWorker.input) && Keyboard.box.expanded() && ime.deletes == 0,
                "展开删除叉先删组合");
        EngineWorker.deliver("亲自", "侵袭", "亲子", "亲");
        check(Keyboard.box.expanded() && "qin'zi".equals(Keyboard.display), "展开退格收到新词仍展开");
        tap("词/亲子");
        check("亲子".contentEquals(ime.text) && Keyboard.raw.isEmpty() && !Keyboard.box.expanded(),
                "展开点非首选上屏并回到折叠键盘");
        ime.text.setLength(0);
        tap("9", "4", "分词", "分词", "2", "6");
        check("94'26".equals(EngineWorker.input) && ime.text.length() == 0, "分词在异步查询期间直接插入边界");
        EngineWorker.deliver("西安", "议案");
        check("xi'an".equals(Keyboard.display) && "西安".equals(Keyboard.shown[0]), "西安组合显示");
        tap("候选切换", "退格", "退格");
        check("94'".equals(EngineWorker.input) && Keyboard.box.expanded(), "删除尾音后保留显式边界");
        tap("退格");
        check("94".equals(EngineWorker.input), "跨分词符退格不吞前一位");
        tap("退格", "退格");
        check(!Keyboard.box.expanded() && Keyboard.raw.isEmpty() && ime.deletes == 0, "展开删空回键盘");
        tap("9", "4", "音/xi", "分词", "2", "6");
        EngineWorker.deliver("西安");
        tap("重输");
        check(Keyboard.raw.isEmpty() && Keyboard.shown.length == 0 && Keyboard.display.isEmpty()
                && Keyboard.syllables.isEmpty() && Keyboard.locks == 0 && ime.text.length() == 0, "重输清空锁定、候选与高亮");
        tap("符号");
        check(Keyboard.mode == JiugongService.Mode.SYMBOLS, "符号键进入符号页");
        tap("+");
        check("+".contentEquals(ime.text) && Keyboard.mode == JiugongService.Mode.PINYIN,
                "符号提交后自动回到九键拼音页");
        tap("0");
        check("+0".contentEquals(ime.text), "九键右列 0 直接上屏");
        tap("，");
        check("+0，".contentEquals(ime.text), "标点列点选直接上屏");
        tap("符号", "符号返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN, "符号页返回拼音页");
        tap("数字", "返回");
        check(Keyboard.mode == JiugongService.Mode.PINYIN, "从拼音进入数字页按返回回到拼音页");
        ime.text.setLength(0);
        tap("6","4","音/ni","4","2","6");
        check("ni'426".equals(EngineWorker.input), "服务只锁定 ni 并保留数字尾段");
        tap("退格");
        check("ni'42".equals(EngineWorker.input) && ime.deletes==0, "先回删锁音之后追加的数字，锁内读音保留");
        tap("退格","退格","退格","音/mi");
        check("mi".equals(EngineWorker.input), "直接改选 mi");
        EngineWorker.deliver("米","迷");
        tap("词/迷");
        check("迷".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "点选非首选候选后清串");
        tap("6","4","退格","退格");
        check(ime.deletes==0 && Keyboard.raw.isEmpty(), "退格删完拼音不碰编辑器");
        tap("退格");
        check(ime.deletes==1 && ime.text.length()==0, "无拼音时退格发往编辑器");

        ime.text.append("+0");
        tap("6", "4");
        EngineWorker.deliver("你");
        tap("重输");
        check("+0".contentEquals(ime.text) && Keyboard.raw.isEmpty() && Keyboard.shown.length == 0,
                "重输只清空未上屏拼音串");

        ime.text.setLength(0);
        ime.text.append("保留你甲乙丙丁");
        ime.deletes=0;
        tap("6","4","4","2","6","空格");
        // A long press before the pending space has a candidate, then release.
        Keyboard.holdErase();
        for (int i=0; i<5; ++i) Keyboard.tick();
        Keyboard.repeat.stop();
        EngineWorker.deliver("你好");
        check(ime.deletes==6 && "保留你".contentEquals(ime.text) && Keyboard.next == null, "等待期间首帧和五次连发各执行一次，松手后无新事件");
        tap("6","4","空格","退格","退格");
        EngineWorker.deliver("你");
        check(ime.deletes==8 && "保留".contentEquals(ime.text), "独立点按退格仍按顺序处理");
        tap("6","4","音/ni","4","2","6","音/hao");
        Keyboard.holdErase();
        check("ni'426".equals(Keyboard.raw), "按住首次只解锁 hao");
        Keyboard.tick();
        check("ni'42".equals(Keyboard.raw), "继续连删先回删尾段，未触及 ni");
        for (int i=0; i<4; ++i) Keyboard.tick();
        check("6".equals(Keyboard.raw), "锁定解除后每次连删一位");
        Keyboard.tick();
        check(Keyboard.raw.isEmpty() && ime.deletes==8, "连删清完未上屏串才触达编辑器");
        Keyboard.tick();
        Runnable stale = Keyboard.next;
        Keyboard.repeat.stop();
        stale.run();
        check(ime.deletes==9 && "保".contentEquals(ime.text) && Keyboard.next==null, "停止后过期定时回调无效");
        tap("6","4","音/ni");
        Keyboard.holdErase();
        Runnable previous = Keyboard.next;
        int queries = EngineWorker.queries;
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD | TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        previous.run();
        check(ime.deletes==9 && Keyboard.next==null && EngineWorker.pending==null &&
                Keyboard.raw.isEmpty() && Keyboard.shown.length==0, "切换到直输框取消旧组合、查询与连删");
        tap("中文","6","4","音/mi","词/米");
        check(EngineWorker.queries==queries && "保64".contentEquals(ime.text), "网页直输框不进入中文查询或提交候选");
        start(TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD);
        tap("中文","6","4");
        check(EngineWorker.queries==queries && "保6464".contentEquals(ime.text), "数字直输框只提交数字");
        start(TYPE_CLASS_TEXT);
        tap("6","4","空格");
        EngineWorker.deliver("你","米");
        check("保6464你".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "恢复普通框后空格提交首选");
        testBottomKeys();
        testNumberHold();
        SelectionTest.run();
        testPairs();
        testCursor();
        testPredictions();
        testPredictionSelection();
        testChainedPredictionNotice();
        testDigitPredictionNotice();
        testShortReadings();
        testEditing();
        testMixing();
        testEnglish();
        testRejectedEnglishKeys();
        testNumbers();
        testNumberReturnViaSymbols();
        SymbolColumnChecks.run();
        CalculationServiceChecks.run();
        testCommitPosition();
        testBackspaceWithoutSelectedText();
        testSymbolReopen();
        testRetention();
        testPasswordClipboard();
        testRepeatBoundary();
        ToolChecks.run();
        testHiddenToolReopen();
        testEnterAfterHidden();
        testEnterAfterFinishedView();
        testImplicit();
        testDeferredNumbers();
        testPinnedAndDeferred();
        testPageAndLabels();
        testLiveUpper();
        start(TYPE_CLASS_TEXT);
        ime.text.setLength(0);
        tap("直输/2", "直输/8");
        check("28".contentEquals(ime.text) && Keyboard.raw.isEmpty(), "布局编辑 中文页独立数字键不进入拼音组合");
        ime.onDestroy();
        check(ime.clipboard.listener == null && android.os.Handler.pending == null, "销毁服务解绑剪贴板和定时器");
        testPasswordClipboardRestart();
        testAutoUpperOff();
        testShiftSequence();
        DeleteSwipeChecks.run();
        Build066Checks.run();
        GuideChecks.run();
        FeedbackChecks.run();
        CorrectionServiceChecks.run(args[0]);
        AbbreviationChecks.run();
        Build072Checks.run();
        RankingChecks.run();
        BackupSafetyChecks.run();
        System.out.println("ServiceTest passed=" + count);
    }
}
