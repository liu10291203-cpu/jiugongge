package app.jiugong.ime;

import android.content.ClipboardManager;
import android.content.SharedPreferences;
import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import java.io.*;
import java.util.*;

public final class JiugongService extends InputMethodService {
    enum Mode { PINYIN, LETTERS, NUMBERS, SYMBOLS }
    private Keyboard keyboard;
    private Composition composition;
    private Composition suspended;
    private long revision;
    private Composition beforeCommit;
    private String committedWord;
    private int committedPosition = -1;
    private InputConnection committedEditor;
    private Associations associations;
    private String previousWord;
    private InputConnection previousEditor;
    private int previousPosition;
    private String[] suggestions = Associations.EMPTY;
    private EngineWorker engine;
    private LocalTexts.History history;
    private ClipboardMonitor monitor;
    private boolean inputActive, viewActive, windowVisible;
    private int heldEnter;
    private String activeTool;
    private TextPanel panel;
    private LocalTexts.History.Entry editing;
    private InputConnection clipConnection;
    private final EditorSelection selection = new EditorSelection();
    private Mode mode = Mode.LETTERS;
    private Mode symbolReturnMode = Mode.PINYIN;
    private Mode numberReturnMode = Mode.LETTERS;
    private String symbolCategory = "默认";
    private List<String> recentSymbols = new ArrayList<>();
    private SharedPreferences symbolStore;
    private boolean chinese, upper, upperLocked, autoUpper = true, sentenceStart;
    private boolean address, phone, temporaryEnglish, typedEnglish;
    private boolean manualCase;
    private SharedPreferences settings;
    private WordFrequency frequency;
    private WordFrequency.Receipt learnedCommit;
    private boolean learningEnabled, learningAllowed, learnedSearch;
    private FrequencyRanking ranked;
    private Parts parts;

    // Exists only during one uninterrupted composition in an eligible editor.
    private static final class Parts {
        final InputConnection editor;
        int position;
        String text = "", spelling = "";
        boolean tapped;

        Parts(InputConnection editor, int position) {
            this.editor = editor;
            this.position = position;
        }

        boolean matches(InputConnection ic, int start) {
            if (editor != ic || start != position) return false;
            if (text.isEmpty()) return true;
            CharSequence prefix = ic.getTextBeforeCursor(text.length(), 0);
            return prefix != null && text.contentEquals(prefix);
        }

        String append(String key, boolean tap, int after, boolean done) {
            int split = key.indexOf('\t');
            boolean prior = !text.isEmpty();
            text += key.substring(0, split);
            spelling += (prior ? " " : "") + key.substring(split + 1);
            position = after;
            tapped |= tap;
            return done && prior && tapped ? text + "\t" + spelling : null;
        }
    }
    private final SharedPreferences.OnSharedPreferenceChangeListener settingChanged = (store, key) -> {
        if (key == null || WordFrequency.ENABLED.equals(key)) {
            learningEnabled = store.getBoolean(WordFrequency.ENABLED, false);
            if (!learningEnabled) parts = null;
            rerank();
        } else if (InputSettings.LIMIT.equals(key)) rerank();
        if ((key == null || "auto_upper".equals(key)) && readUpperSetting() && viewActive)
            drawLayout();
    };
    private long lastUpperTap;
    private boolean loading, failed, waiting;
    private String enterLabel = "回车";
    private boolean noEnterAction;
    private String[] words = {};
    private String[] primary = Associations.EMPTY;
    private CandidatePins pinStore;
    private PersonalWords personal;
    private PersonalWords.Matches matches = new PersonalWords.Matches();
    private String[] engineWords = Associations.EMPTY;
    private ExpandedCandidates engineMore;
    private List<String> pins = Collections.emptyList();
    private ExpandedCandidates expanded;
    // Pending space, a full composition with manual breaks, and its commit.
    private static final int MAX_DEFERRED = 2 * Composition.MAX_DIGITS + 2;
    private final ArrayDeque<Runnable> deferred = new ArrayDeque<>();

    @Override public void onCreate() {
        super.onCreate();
        engine = new EngineWorker(this);
        SharedPreferences candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        pinStore = new CandidatePins(candidates);
        personal = new PersonalWords(candidates);
        history = LocalTexts.History.shared(getSharedPreferences(LocalTexts.CLIPS, MODE_PRIVATE));
        symbolStore = getSharedPreferences("symbols", MODE_PRIVATE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        frequency = WordFrequency.get(getNoBackupFilesDir());
        frequency.onManage(() -> { parts = null; rerank(); });
        learningEnabled = settings.getBoolean(WordFrequency.ENABLED, false);
        settings.registerOnSharedPreferenceChangeListener(settingChanged);
        readUpperSetting();
        monitor = new ClipboardMonitor(getSystemService(ClipboardManager.class), history, () -> {
            if (windowVisible && viewActive && panel != null && panel.clipboard) openPanel(true);
        });
        Associations initials = null;
        try (InputStream table = getAssets().open("initials.tsv")) {
            initials = new Associations(table);
        } catch (IOException ignored) {
            // Full spelling remains available if the optional table is missing.
        }
        try (InputStream spellings = getAssets().open("rime/spellings.tsv");
             InputStream dictionary = getAssets().open("rime/pinyin_simp.dict.yaml");
             InputStream han = getAssets().open("rime/common-han.bin")) {
            composition = new Composition(spellings, dictionary, han, initials);
        } catch (IOException e) {
            throw new IllegalStateException("缺少拼音表", e);
        }
        try (InputStream table = getAssets().open("associations.tsv")) {
            associations = new Associations(table);
        } catch (IOException ignored) {
            // A missing optional index must not stop normal typing.
        }
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        if (editing != null) resetSession();
        if (keyboard != null) keyboard.clear();
        keyboard = new Keyboard(this, this::key);
        drawLayout();
        return keyboard.view;
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        monitor.pause();
        inputActive = true;
        viewActive = false;
        resetSession();
        selection.update(info == null ? -1 : info.initialSelStart, info == null ? -1 : info.initialSelEnd);
        enterLabel = EnterActionLabel.text(info == null ? 0 : info.imeOptions);
        noEnterAction = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        int type = info == null ? 0 : info.inputType;
        chinese = InputPolicy.chineseAllowed(type);
        address = InputPolicy.address(type);
        phone = InputPolicy.phone(type);
        learnedSearch = isLearnedSearch(info);
        learningAllowed = canLearn(info);
        temporaryEnglish = typedEnglish = false;
        lastUpperTap = 0;
        upper = upperLocked = manualCase = false;
        sentenceStart = true;
        mode = chinese && !address ? Mode.PINYIN : InputPolicy.numeric(type) ? Mode.NUMBERS : Mode.LETTERS;
        numberReturnMode = Mode.LETTERS;
        readUpperSetting();
        if (keyboard != null) drawLayout();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        viewActive = true;
        boolean allowed = learningAllowed;
        learnedSearch |= isLearnedSearch(info);
        learningAllowed = learningAllowed && canLearn(info);
        if (!learningAllowed) parts = null;
        if (allowed != learningAllowed) rerank();
        readUpperSetting();
        updateMonitor();
        drawLayout();
        if (mode == Mode.PINYIN) refresh();
    }

    @Override public void onFinishInputView(boolean finishing) {
        viewActive = false;
        monitor.pause();
        resetSession();
        super.onFinishInputView(finishing);
    }

    @Override public void onFinishInput() {
        learningAllowed = false;
        heldEnter = 0;
        inputActive = viewActive = false;
        monitor.pause();
        resetSession();
        super.onFinishInput();
    }

    @Override public void onDestroy() {
        frequency.onManage(null);
        settings.unregisterOnSharedPreferenceChangeListener(settingChanged);
        monitor.pause();
        resetSession();
        super.onDestroy();
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        windowVisible = true;
        updateMonitor();
        boolean upperChanged = readUpperSetting();
        if (viewActive && keyboard != null && (upperChanged || updateSizes())) drawLayout();
    }

    @Override public void onWindowHidden() {
        hideWindowState();
        super.onWindowHidden();
    }

    private void hideWindowState() {
        windowVisible = false;
        monitor.pause();
        forgetContext();
        forgetCommit();
        if (keyboard != null) keyboard.stopTouch();
        // A pending lookup may own queued selections that must not run after hiding.
        if (editing != null || !composition.empty() || suspended != null) {
            resetSession();
            drawBar();
        }
    }

    private boolean ordinaryText() { return chinese && !address; }

    private static boolean isLearnedSearch(EditorInfo info) {
        return info != null && InputPolicy.LEARNED_SEARCH.equals(info.privateImeOptions);
    }

    private boolean allowHistory() { return ordinaryText() && !learnedSearch; }

    private boolean useLearning() { return editing == null && learningAllowed && learningEnabled; }

    private boolean canLearn(EditorInfo info) {
        return info != null && allowHistory() && InputPolicy.chineseAllowed(info.inputType)
                && !InputPolicy.address(info.inputType)
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    private boolean canMonitor() {
        return inputActive && viewActive && windowVisible && allowHistory();
    }

    private void updateMonitor() {
        if (canMonitor()) monitor.resume();
        else monitor.pause();
    }

    private boolean readUpperSetting() {
        autoUpper = settings.getBoolean("auto_upper", true);
        if (mode != Mode.LETTERS || manualCase || upperLocked) return false;
        boolean next = ordinaryText() && autoUpper && sentenceStart;
        if (upper == next) return false;
        upper = next;
        return true;
    }

    // Mode switches and retyping reset the composition but keep the local editor.
    // Ending the host session must discard both.
    private void resetSession() {
        if (editing != null) {
            keyboard.endClipEdit();
            clipConnection = null;
            editing = null;
        }
        reset();
    }

    private void reset() {
        revision++;
        suspended = null;
        parts = null;
        forgetContext();
        forgetCommit();
        leaveTool();
        engine.reset();
        suggestions = Associations.EMPTY;
        composition.clear();
        expanded = engineMore = null;
        ranked = null;
        engineWords = primary = words = Associations.EMPTY;
        matches = new PersonalWords.Matches();
        pins = Collections.emptyList();
        loading = failed = waiting = false;
        deferred.clear();
        if (keyboard != null) keyboard.clear();
    }

    private boolean updateSizes() {
        return keyboard.updateSizes(InputSettings.ROW_HEIGHT.read(settings), InputSettings.CANDIDATE_SIZE.read(settings));
    }

    private void drawLayout() {
        leaveTool();
        if (keyboard == null) return;
        updateSizes();
        keyboard.setEnterLabel(editing == null ? enterLabel : "回车");
        recentSymbols = ordinaryText() ? RecentSymbols.load(symbolStore) : Collections.emptyList();
        keyboard.layout(mode, chinese, upper, upperLocked, symbolCategory, recentSymbols, phone);
        drawBar();
    }

    private void drawBar() {
        if (keyboard != null && activeTool == null) {
            keyboard.setEnterLabel(composition.empty() ? (editing == null ? enterLabel : "回车") : "确认");
            ExpandedCandidates display = expanded;
            if (keyboard.expanded() && ranked != null) display = ranked.expanded();
            keyboard.bar(mode, composition, words, display, loading, failed, suggestions, toolsAllowed(), pins, ranked);
        }
    }

    private boolean toolsAllowed() {
        return editing == null && ordinaryText() && composition.empty() && suggestions.length == 0;
    }

    private void leaveTool() {
        activeTool = null;
        panel = null;
        selection.stop();
    }

    private void toggleTool(String name) {
        // A click posted just before composition started must leave all raw keys intact.
        if (keyboard == null || !toolsAllowed()) return;
        boolean closing = name.equals(activeTool);
        leaveTool();
        if (closing) {
            drawBar();
            return;
        }
        activeTool = name;
        keyboard.openTool(name);
        switch (name) {
            case "菜单": keyboard.showToolMenu(); break;
            case "选择":
                selection.sync(getCurrentInputConnection());
                keyboard.showSelection();
                selectionState();
                break;
            case "剪贴板":
                // Only an explicit open imports the current clip. Redrawing after clear/delete must not.
                if (canMonitor()) monitor.collect();
                openPanel(true);
                break;
            default: openPanel(false);
        }
    }

    private void selectionState() {
        if (keyboard != null && "选择".equals(activeTool))
            keyboard.updateSelection(selection.extending(), selection.selected());
    }

    private void selectionKey(String action) {
        if (action.equals("剪贴板")) {
            toggleTool(action);
            return;
        }
        InputConnection ic = target();
        if (ic == null) return;
        forgetContext();
        switch (action) {
            case "退格":
                editKey(KeyEvent.KEYCODE_DEL);
                selection.edited(ic);
                break;
            case "空格":
                if (commit(" ")) selection.edited(ic);
                break;
            case "回车":
                enter();
                selection.edited(ic);
                break;
            default: selection.action(ic, action);
        }
        selectionState();
    }

    private InputConnection target() {
        // Never fall back to the host, even if the local view has no connection.
        return editing == null ? getCurrentInputConnection() : clipConnection;
    }

    private void editKey(int code) {
        forgetContext();
        if (editing == null) sendDownUpKeyEvents(code);
        else keyboard.clipKey(code);
    }

    // A physical Enter that confirmed a composition owns the whole press, including
    // repeats arriving after clear(). Unhandled presses follow the normal editor path.
    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (heldEnter == code) return true;
            if (viewActive && mode == Mode.PINYIN && !composition.empty()) {
                heldEnter = code;
                if (event.getRepeatCount() == 0) key("回车");
                return true;
            }
        }
        return super.onKeyDown(code, event);
    }

    @Override public boolean onKeyUp(int code, KeyEvent event) {
        if (heldEnter != 0 && heldEnter == code) {
            heldEnter = 0;
            return true;
        }
        return super.onKeyUp(code, event);
    }

    private void enter() {
        forgetContext();
        if (editing != null) {
            commit("\n");
            return;
        }
        if (noEnterAction || !sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    private void openPanel(boolean clipboard) {
        if (keyboard == null || !toolsAllowed()) return;
        if (clipboard) {
            panel = new TextPanel(history);
        } else {
            panel = new TextPanel(new LocalTexts.Phrases(getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE)));
        }
        keyboard.showTexts(panel, this::panelClick);
    }

    private void editClip(LocalTexts.History.Entry entry) {
        reset();
        editing = entry;
        drawLayout();
        clipConnection = keyboard.beginClipEdit(entry.text, value -> {
            if (editing != entry) return;
            if (value != null) {
                String error = history.edit(entry, value);
                if (error != null) {
                    keyboard.feedback(error);
                    return;
                }
            }
            resetSession();
            drawLayout();
            // Do not re-import the old system text on save or cancel.
            activeTool = "剪贴板";
            keyboard.openTool(activeTool);
            openPanel(true);
        });
    }

    private void panelClick(TextPanel source, TextPanel.Action action, int index) {
        if (source != panel || !toolsAllowed()) return;
        if (action == TextPanel.Action.CLEAR && source.clipboard) {
            history.clear();
        } else if (index < 0 || index >= source.size()) {
            return;
        } else if (source.clipboard && history.indexOf(source.entry(index)) != index) {
            openPanel(true);
            return;
        } else if (action == TextPanel.Action.SELECT) {
            commit(source.text(index));
            return;
        } else if (action == TextPanel.Action.TOGGLE && source.clipboard) {
            panel = source.toggle(index);
            keyboard.showTexts(panel, this::panelClick);
            return;
        } else if (action == TextPanel.Action.PIN && source.clipboard) {
            history.toggle(index);
        } else if (action == TextPanel.Action.EDIT && source.clipboard) {
            editClip(source.entry(index));
            return;
        } else if (action == TextPanel.Action.COPY && source.clipboard) {
            keyboard.feedback(monitor.copy(source.text(index)) ? "已复制" : "复制失败");
            return;
        } else if (action == TextPanel.Action.DELETE && source.clipboard) {
            history.delete(index);
        } else {
            return;
        }
        openPanel(true);
    }

    private void refresh() {
        revision++;
        suggestions = Associations.EMPTY;
        expanded = engineMore = null;
        ranked = null;
        engineWords = primary = words = Associations.EMPTY;
        matches = new PersonalWords.Matches();
        if (composition.isLiteral()) {
            engine.cancel();
            pins = Collections.emptyList();
            loading = failed = false;
            words = new String[]{composition.input()};
            drawBar();
            return;
        }
        pins = pinStore.load(composition.input());
        loading = true;
        failed = false;
        drawBar();
        engine.query(composition, pins, (result, ready) -> {
            loading = false;
            failed = result == null;
            engineWords = failed ? Associations.EMPTY : result;
            engineMore = ready;
            mergeCandidates();
            drawBar();
            waiting = false;
            while (!waiting && !deferred.isEmpty()) deferred.removeFirst().run();
        }, more -> {
            engineMore = more;
            String[] previous = words;
            mergeCandidates();
            if (!Arrays.equals(previous, words)
                    || (keyboard != null && (keyboard.expanded() || words.length == 0))) drawBar();
        });
    }

    // Both worker callbacks and an immediate hide start from the untouched engine results.
    private void mergeCandidates() {
        matches = failed ? new PersonalWords.Matches() : personal.match(composition, ordinaryText());
        String[] result = matches.prepend(engineWords);
        ExpandedCandidates ready = ExpandedCandidates.personalize(composition, engineWords, engineMore,
                matches.exact, matches.abbreviated, matches.excluded);
        primary = failed ? Associations.EMPTY : composition.resolveCandidates(result, ready);
        expanded = composition.inFallback() ? null : ready;
        rankCandidates();
    }

    private void rankCandidates() {
        if (expanded != null) expanded = expanded.withPins(primary, pins);
        String[] base = matches.visible(CandidatePins.rank(primary, expanded, pins));
        ranked = useLearning() && !failed
                ? new FrequencyRanking(frequency, composition, expanded, pins, base, matches.excluded,
                        InputSettings.limit(settings)) : null;
        words = ranked == null ? base : ranked.folded();
        rankContext();
    }

    private void rankContext() {
        if (previousWord == null || words.length < 2 || composition.inFallback()) return;
        List<String> visible = Arrays.asList(words);
        int hit = -1;
        for (String suffix : associations.lookup(previousWord)) {
            if (suffix.length() != 2) continue;
            int index = visible.indexOf(suffix);
            if (index < 0 || !composition.fullWord(suffix) || consumptionEnd(suffix) != composition.rawLength()) continue;
            if (hit >= 0) return;
            hit = index;
        }
        if (hit <= 0) return;
        int first = ranked == null ? 0 : ranked.priorityCount();
        for (int index = first; index < words.length; index++) {
            String word = words[index];
            if (pins.contains(word) || matches.exact.contains(word) || matches.abbreviated.contains(word))
                first = index + 1;
        }
        if (hit <= first) return;
        if (!contextMatches()) {
            forgetContext();
            return;
        }
        words = words.clone();
        System.arraycopy(words, first, words, first + 1, hit - first);
        words[first] = visible.get(hit);
    }

    private boolean contextMatches() {
        if (target() != previousEditor || cursor(previousEditor) != previousPosition) return false;
        try {
            CharSequence prefix = previousEditor.getTextBeforeCursor(previousWord.length(), 0);
            return prefix != null && previousWord.contentEquals(prefix);
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private void forgetContext() {
        previousWord = null;
        previousEditor = null;
        previousPosition = -1;
    }

    private void rememberContext(String word, InputConnection editor, int position) {
        forgetContext();
        if (word == null || editing != null || !ordinaryText() || associations == null || position < word.length()) return;
        previousWord = word;
        previousEditor = editor;
        previousPosition = position;
    }

    private void rerank() {
        if (!inputActive || loading || composition.empty() || composition.isLiteral()) return;
        rankCandidates();
        drawBar();
    }

    private void clear() {
        parts = null;
        revision++;
        engine.cancel();
        expanded = engineMore = null;
        composition.clear();
        ranked = null;
        engineWords = primary = words = Associations.EMPTY;
        matches = new PersonalWords.Matches();
        pins = Collections.emptyList();
        loading = false;
        drawBar();
    }

    private boolean commit(String text) {
        InputConnection ic = target();
        if (ic == null || !ic.commitText(text, 1)) return false;
        forgetContext();
        return true;
    }

    private void commitLiteral(String text) {
        String right = (mode == Mode.PINYIN && chinese) || mode == Mode.NUMBERS
                ? Punctuation.closing(text) : null;
        if (right == null) {
            commit(text);
            return;
        }
        InputConnection ic = target();
        if (ic == null) return;
        // commitText cannot address the inside of its argument. Leave the cursor
        // after the first half, then at the start of the second half.
        ic.beginBatchEdit();
        try {
            if (ic.commitText(text, 1)) {
                forgetContext();
                ic.commitText(right, 0);
            }
        } finally {
            ic.endBatchEdit();
        }
    }

    private void suggest(String word) {
        // A queued key was pressed before suggestions were visible. In particular,
        // a queued backspace must still delete the preceding commit.
        suggestions = editing == null && associations != null && chinese && mode == Mode.PINYIN && deferred.isEmpty()
                ? associations.lookup(word) : Associations.EMPTY;
    }

    private void dismissSuggestions() {
        if (suggestions.length == 0) return;
        suggestions = Associations.EMPTY;
        drawBar();
    }

    /** Literal strings never become pinyin undo snapshots or association seeds. */
    private boolean commitCurrent() {
        if (composition.isLiteral()) return commitRaw(composition.input(), false);
        // Only Enter confirms the actual reading, even before a lookup returns.
        return commitRaw(keyboard.readingText().replace("'", "").toLowerCase(Locale.ROOT), true);
    }

    private boolean commitRaw(String text, boolean confirmed) {
        if (text.isEmpty() || !commit(text)) {
            deferred.clear();
            return false;
        }
        if (confirmed && useLearning() && WordFrequency.isEnglish(text)
                && !personal.hiddenFor(WordFrequency.englishDigits(text)).contains(text)) {
            frequency.add(text);
        }
        forgetCommit();
        clear();
        return true;
    }

    private String wordKey(String word) {
        String full = ranked == null ? null : ranked.learnedKey(word);
        return full != null ? full : composition.frequencyKey(word, expanded);
    }

    private String segmentKey(String word) {
        if (expanded != null && (expanded.customInitials.contains(word)
                || Arrays.asList(expanded.corrections).contains(word))) return null;
        if (matches.exact.contains(word)) {
            String reading = matches.readings.get(word);
            return reading == null ? null : word + "\t" + reading;
        }
        return wordKey(word);
    }

    private int consumptionEnd(String word) {
        Integer end = ranked == null ? null : ranked.learnedEnd(word);
        return end != null ? end : composition.consumptionEnd(word, expanded);
    }

    /** Commit a selected candidate and keep any raw keys it did not consume. */
    private void commitCandidate(String word, boolean tapped) {
        commitCandidate(word, tapped, 0);
    }

    private void commitCandidate(String word, boolean tapped, int selectedEnd) {
        if (ranked != null && ranked.learnedEnglish(word)) {
            // The match spans every remaining key. Already committed Han stay in the editor.
            commitRaw(word, false);
            return;
        }
        // A second span of a polyphone must not inherit another reading's key.
        int end = consumptionEnd(word);
        boolean alternate = selectedEnd > 0 && selectedEnd != end;
        String key = tapped && !alternate && ranked != null && (words.length == 0 || !word.equals(words[0]))
                ? ranked.selection(word) : null;
        InputConnection ic = target();
        boolean remember = deferred.isEmpty();
        int start = ic != null && (remember || parts != null) ? cursor(ic) : -1;
        String part = !alternate && parts != null && parts.matches(ic, start) ? segmentKey(word) : null;
        if (ic == null || !ic.commitText(word, 1)) {
            parts = null;
            deferred.clear();
            return;
        }
        int after = cursor(ic);
        boolean custom = matches.exact.contains(word) || matches.abbreviated.contains(word);
        rememberContext(custom ? word : composition.lastWord(word), ic, after);
        boolean inPlace = start >= 0 && after == start + word.length();
        // Keys queued before the editor accepted this word are not post-commit edits.
        if (remember) {
            beforeCommit = new Composition(composition);
            committedWord = word;
            committedEditor = ic;
            committedPosition = inPlace ? after : -1;
        }
        composition.consumeTo(alternate ? selectedEnd : end);
        String whole = null;
        if (parts == null || part == null || !inPlace || parts.text.length() + word.length() > 6) parts = null;
        else whole = parts.append(part, tapped, after, composition.empty());
        if (key != null || whole != null) {
            WordFrequency.Receipt receipt = frequency.add(key, whole);
            if (remember) learnedCommit = receipt;
        }
        if (composition.empty()) {
            suggest(word);
            clear();
        } else {
            refresh();
        }
    }

    private void forgetCommit() {
        learnedCommit = null;
        beforeCommit = null;
        committedWord = null;
        committedEditor = null;
        committedPosition = -1;
    }

    // A null selected string alone cannot distinguish a collapsed cursor from an unsupported API.
    private static int cursor(InputConnection ic) {
        ExtractedText text = EditorSelection.offsets(ic);
        if (text == null || text.selectionStart != text.selectionEnd) return -1;
        return text.startOffset + text.selectionStart;
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int start, int end,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, candidatesStart, candidatesEnd);
        if (editing != null) return;
        selection.update(start, end);
        selectionState();
        if (previousWord != null && (start != previousPosition || end != previousPosition)) {
            forgetContext();
            rerank();
        }
        if (parts != null && (start != parts.position || end != parts.position)) parts = null;
        if (start != committedPosition || end != committedPosition) committedPosition = -1;
    }

    private boolean restoreCommit() {
        if (beforeCommit == null) return false;
        WordFrequency.Receipt receipt = learnedCommit;
        Composition saved = beforeCommit;
        String word = committedWord;
        int position = committedPosition;
        InputConnection editor = committedEditor;
        forgetCommit();
        InputConnection ic = target();
        if (ic == null || ic != editor || position < 0) return false;
        ic.beginBatchEdit();
        try {
            if (cursor(ic) != position) return false;
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() != 0) return false;
            CharSequence prefix = ic.getTextBeforeCursor(word.length(), 0);
            if (prefix == null || !word.contentEquals(prefix)) return false;
            if (!ic.deleteSurroundingText(word.length(), 0)) return true;
            forgetContext();
        } finally {
            ic.endBatchEdit();
        }
        frequency.undo(receipt);
        composition = saved;
        refresh();
        return true;
    }

    private void reselect(int index) {
        if (!chinese || mode != Mode.PINYIN || composition.empty() || composition.isLiteral()) return;
        long version = revision;
        String displayed = keyboard.readingText();
        Composition.Segment target = composition.segment(index, displayed);
        Runnable select = () -> {
            if (version != revision || mode != Mode.PINYIN) return;
            String current = composition.display(words, expanded, loading, pins);
            int at = target != null ? composition.locate(target, current)
                    : displayed.equals(current) ? index : -1;
            if (at >= 0 && composition.reselect(at, current)) {
                parts = null;
                refresh();
            }
        };
        if (!waiting) select.run();
        else if (target != null && deferred.size() < MAX_DEFERRED) deferred.addLast(select);
    }

    private void key(String k) {
        // Posted clicks from a detached selection panel must never become literal input.
        if (k.startsWith("选择/")) {
            if ("选择".equals(activeTool) && windowVisible && viewActive && toolsAllowed())
                selectionKey(k.substring(3));
            return;
        }
        if (k.equals("重输") && composition.empty()) {
            if (suggestions.length > 0) {
                forgetCommit();
                dismissSuggestions();
            }
            return;
        }
        if (k.startsWith("长按空格")) return;
        if (BackspaceRepeat.TICK.equals(k)) k = "退格";
        if (!k.equals("退格")) forgetCommit();
        if (k.equals("菜单") || k.equals("剪贴板") || k.equals("常用语") || k.equals("选择")) {
            toggleTool(k);
            return;
        }
        if (k.equals("收起")) {
            hideWindowState();
            requestHideSelf(0);
            return;
        }
        if ("选择".equals(activeTool) || panel != null) return;
        if (k.equals("工具返回")) {
            leaveTool();
            drawBar();
            return;
        }
        if (k.equals("功能速览")) {
            if ("菜单".equals(activeTool)) keyboard.showOverview();
            return;
        }
        if (activeTool != null && !k.equals("清除剪贴板历史") && !k.equals("清除最近符号")) return;
        if (SpaceSwipe.LEFT.equals(k) || SpaceSwipe.RIGHT.equals(k)) {
            if (!waiting && composition.empty()) {
                dismissSuggestions();
                editKey(SpaceSwipe.LEFT.equals(k) ? KeyEvent.KEYCODE_DPAD_LEFT : KeyEvent.KEYCODE_DPAD_RIGHT);
            }
            return;
        }
        if (k.equals("清空")) {
            reset();
            drawBar();
            return;
        }
        if (k.equals("重输")) {
            reset();
            drawBar();
            return;
        }
        if (k.equals("无动作")) {
            return;
        }
        if (k.equals("清除剪贴板历史") || k.equals("清除最近符号")) {
            if (!toolsAllowed()) return;
            if (k.equals("清除剪贴板历史")) {
                history.clear();
            } else {
                RecentSymbols.clear(symbolStore);
            }
            drawLayout();
            return;
        }
        if (k.startsWith("英文长按/")) {
            if (mode == Mode.LETTERS) {
                String selected = k.substring(5);
                if (commit(selected) && selected.length() == 1 && Character.isLetter(selected.charAt(0))) {
                    typedEnglish = true;
                    sentenceStart = false;
                    lastUpperTap = 0;
                }
            }
            return;
        }
        if (k.startsWith("符号分类/")) {
            if (mode == Mode.SYMBOLS) {
                symbolCategory = k.substring(5);
                drawLayout();
            }
            return;
        }
        if (k.equals("符号返回")) {
            if (mode == Mode.SYMBOLS) switchMode(symbolReturnMode);
            return;
        }
        if (k.startsWith("符号/")) {
            if (mode == Mode.SYMBOLS) {
                String symbol = k.substring(3);
                if ("删除".equals(symbol)) {
                    key("退格");
                    return;
                }
                if (commit(symbol)) {
                    if (allowHistory()) {
                        recentSymbols = RecentSymbols.record(RecentSymbols.load(symbolStore), symbol);
                        RecentSymbols.save(symbolStore, recentSymbols);
                    }
                    switchMode(symbolReturnMode);
                }
            }
            return;
        }
        if (k.equals("候选切换")) {
            if (keyboard != null && !composition.empty() && !composition.isLiteral()) {
                keyboard.toggleCandidates();
                drawBar();
            }
            return;
        }
        // Preserve typing order even if space arrives before a slow lookup.
        if (k.startsWith("改音/")) {
            reselect(Integer.parseInt(k.substring(3)));
            return;
        }
        final String action = k;
        if (waiting) {
            if (deferred.size() < MAX_DEFERRED) deferred.addLast(() -> {
                // A pending space may already have finished this composition.
                if (!action.equals("回车") || !composition.empty()) key(action);
            });
            return;
        }
        if (k.equals("退格")) {
            parts = null;
            if (suggestions.length > 0) {
                forgetCommit();
                dismissSuggestions();
            } else if (beforeCommit != null) {
                if (settings.getBoolean(InputSettings.RESTORE, true) && restoreCommit()) return;
                forgetCommit();
                editKey(KeyEvent.KEYCODE_DEL);
            } else if (composition.backspace()) {
                if (composition.empty()) { engine.reset(); clear(); }
                else refresh();
            } else editKey(KeyEvent.KEYCODE_DEL);
            return;
        }
        if (k.equals("分词")) {
            dismissSuggestions();
            if (mode == Mode.PINYIN && composition.separate()) {
                if (parts != null && !parts.text.isEmpty()) parts = null;
                refresh();
            }
            return;
        }
        if (k.startsWith("联想/")) {
            String suffix = k.substring(3);
            if (chinese && mode == Mode.PINYIN && composition.empty()
                    && Arrays.asList(suggestions).contains(suffix) && commit(suffix)) {
                InputConnection editor = target();
                if (editor != null) rememberContext(suffix, editor, cursor(editor));
                suggest(suffix);
                drawBar();
            }
            return;
        }
        if (k.startsWith("音/") || k.startsWith("锁字母/")) {
            if (!chinese || mode != Mode.PINYIN) return;
            boolean letter = k.startsWith("锁字母/");
            String value = k.substring(letter ? 4 : 2);
            if (!letter && composition.inFallback()) {
                if (value.length() != 1) return;
                char key = value.charAt(0);
                if (key == composition.input().charAt(0)) {
                    if (commit(value)) clear();
                    else deferred.clear();
                    return;
                }
                String[] selected = composition.selectInitial(key);
                if (selected != null) {
                    primary = selected;
                    rankCandidates();
                    drawBar();
                }
            } else if (letter ? composition.lockLetter(value) : composition.lock(value)) {
                if (parts != null && !parts.text.isEmpty()) parts = null;
                refresh();
            }
            return;
        }
        if (k.startsWith("解锁/")) {
            if (chinese && mode == Mode.PINYIN && composition.fullyLocked()
                    && composition.unlockFrom(Integer.parseInt(k.substring(3)))) {
                parts = null;
                refresh();
            }
            return;
        }
        if (k.startsWith("展开词/")) {
            if (chinese && mode == Mode.PINYIN && !composition.empty() && !composition.isLiteral()
                    && !loading && keyboard != null && keyboard.expanded()) {
                for (CandidatePanel.Item item : keyboard.expandedItems) {
                    if (item.action().equals(k)) {
                        commitCandidate(item.word, true, item.end);
                        break;
                    }
                }
            }
            return;
        }
        if (k.startsWith("词/") || k.startsWith("置顶/") || k.startsWith("隐藏/")) {
            boolean pin = k.startsWith("置顶/");
            boolean hide = k.startsWith("隐藏/");
            String word = k.substring(pin || hide ? 3 : 2);
            if (chinese && mode == Mode.PINYIN && !composition.empty() && (Arrays.asList(words).contains(word)
                    || (expanded != null && keyboard != null && keyboard.expanded()
                    && (expanded.extraEnds.containsKey(word)
                    || ((pin || hide) && keyboard.expandedItems.stream().anyMatch(item -> item.word.equals(word))))))) {
                if (composition.isLiteral()) {
                    if (!pin && !hide && word.equals(composition.input())) commitCurrent();
                } else if (hide) {
                    // Only a learned English hit uses a code independent of locks and breaks.
                    String code = ranked != null && ranked.learnedEnglish(word)
                            ? composition.digits() : composition.input();
                    if (WordFrequency.isEnglish(word) && code.equals(WordFrequency.englishDigits(word)))
                        frequency.forget(word); // Also covers a custom entry masking the same English hit.
                    else if (expanded == null || !Arrays.asList(expanded.corrections).contains(word))
                        frequency.forget(wordKey(word));
                    personal.hide(code, word, pinStore);
                    pins = pinStore.load(composition.input());
                    mergeCandidates();
                    drawBar();
                } else if (pin) {
                    if (ranked != null && ranked.learnedEnglish(word)) return;
                    pins = pinStore.toggle(composition.input(), word);
                    rankCandidates();
                    drawBar();
                } else commitCandidate(word, true);
            }
            return;
        }
        if (mode == Mode.PINYIN && k.length()==1 && k.charAt(0)>='2' && k.charAt(0)<='9') {
            boolean first = composition.empty();
            if (composition.push(k.charAt(0))) {
                if (first && useLearning()) {
                    InputConnection ic = target();
                    int position = ic == null ? -1 : cursor(ic);
                    if (position >= 0) parts = new Parts(ic, position);
                } else if (parts != null && !parts.text.isEmpty()) parts = null;
                refresh();
            }
            return;
        }
        // Only 1 retains its original long-press action. A strip selection never commits.
        boolean held = k.startsWith("长按/");
        if (held) {
            if (mode != Mode.PINYIN || !chinese || k.length() != 4) return;
            char selected = k.charAt(3);
            if (selected != '1') {
                String visible = keyboard == null ? composition.display(words, expanded, loading, pins)
                        : keyboard.readingText();
                if (composition.select(selected, visible)) {
                    parts = null;
                    refresh();
                }
                return;
            }
        }
        if (k.equals("回车") && !composition.empty()) {
            commitCurrent();
            return;
        }
        if (composition.isLiteral()) {
            if (!commitCurrent() || k.equals("空格")) return;
        }
        if (!composition.empty()) {
            if (loading) {
                deferred.addFirst(() -> key(action));
                waiting = true;
                return;
            }
            boolean digit = held || k.equals("0");
            boolean page = k.equals("数字") || k.equals("英文") || k.equals("符号");
            if (words.length == 0) {
                if (!page && !digit) return;
                if (digit && !commit(held ? k.substring(3) : k)) {
                    deferred.clear();
                    return;
                }
                clear();
                if (digit) return;
            } else if (k.equals("空格")) {
                commitCandidate(words[0], false);
                return;
            } else {
                String first = words[0];
                if (!commit(first)) {
                    deferred.clear();
                    return;
                }
                parts = null;
                composition.consumeTo(consumptionEnd(first));
                if (digit) {
                    if (!commit(held ? k.substring(3) : k)) deferred.clear();
                    else if (composition.empty()) suggest(first);
                }
                if (composition.empty()) clear();
                else if (!page) refresh();
                if (digit) return;
            }
        }
        dismissSuggestions();
        switch (k) {
            case "中文": if (chinese) switchMode(Mode.PINYIN); break;
            case "英文":
                temporaryEnglish = mode == Mode.PINYIN && chinese && !address;
                typedEnglish = false;
                switchMode(Mode.LETTERS);
                break;
            case "符号":
                symbolReturnMode = mode;
                switchMode(Mode.SYMBOLS);
                break;
            case "数字":
                numberReturnMode = chinese && mode == Mode.PINYIN ? Mode.PINYIN : Mode.LETTERS;
                switchMode(Mode.NUMBERS);
                break;
            case "返回":
                if (mode == Mode.NUMBERS) switchMode(numberReturnMode);
                break;
            case "大写":
                long now = System.currentTimeMillis();
                manualCase = true;
                if (upperLocked) {
                    upperLocked = false;
                    upper = false;
                    lastUpperTap = 0;
                } else if (lastUpperTap != 0 && now >= lastUpperTap && now - lastUpperTap <= 450) {
                    upperLocked = true;
                    upper = true;
                    lastUpperTap = 0;
                } else {
                    upper = !upper;
                    lastUpperTap = now;
                }
                drawLayout();
                break;
            case "空格":
                if (commit(" ") && mode == Mode.LETTERS && temporaryEnglish && typedEnglish)
                    switchMode(Mode.PINYIN);
                break;
            case "回车":
                enter();
                break;
            default:
                boolean returnToPinyin = chinese && mode == Mode.SYMBOLS;
                String literal = held ? k.substring(3) : k;
                commitLiteral(literal);
                if (mode == Mode.LETTERS && literal.length() == 1 && Character.isLetter(literal.charAt(0))
                        && upper && !upperLocked) {
                    upper = false;
                    drawLayout();
                }
                if (mode == Mode.LETTERS && literal.length() == 1 && Character.isLetter(literal.charAt(0))) {
                    lastUpperTap = 0;
                    manualCase = upperLocked;
                    sentenceStart = false;
                    typedEnglish = true;
                } else if (".?!。！？".contains(literal)) {
                    sentenceStart = true;
                    if (!upperLocked) manualCase = false;
                    if (mode == Mode.LETTERS && ".".equals(literal) && chinese && !address && autoUpper && !upper) {
                        upper = true;
                        drawLayout();
                    }
                }
                if (returnToPinyin) switchMode(Mode.PINYIN);
        }
    }

    private void switchMode(Mode next) {
        lastUpperTap = 0;
        // A page may interrupt a prefix commit. Only carry its remainder within this input session.
        Composition remainder = mode == Mode.PINYIN && !composition.empty() ? new Composition(composition) : suspended;
        mode = next;
        if (mode == Mode.PINYIN) temporaryEnglish = typedEnglish = false;
        reset();
        if (mode != Mode.PINYIN) suspended = remainder;
        else if (remainder != null) composition = remainder;
        readUpperSetting();
        drawLayout();
        if (mode == Mode.PINYIN) refresh();
    }
}
