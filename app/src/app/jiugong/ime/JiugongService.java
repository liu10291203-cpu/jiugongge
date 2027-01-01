package app.jiugong.ime;

import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.inputmethodservice.InputMethodService;
import android.view.*;
import android.view.inputmethod.*;
import java.io.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

public final class JiugongService extends InputMethodService {
    enum Mode { PINYIN, LETTERS, NUMBERS, SYMBOLS }
    private Keyboard keyboard;
    private final CandidateBox candidateBox = new CandidateBox();
    private final DeleteEdits deletions = new DeleteEdits();
    private boolean hiddenInput;
    private String editorPackage;
    private int editorType;
    private Composition composition;
    private Composition suspended;
    private long revision;
    private Composition beforeCommit;
    private String committedWord;
    private int committedPosition = -1;
    private InputConnection committedEditor;
    private Associations associations;
    private EnglishIndex englishIndex;
    private String previousWord;
    private InputConnection previousEditor;
    private int previousPosition;
    private String[] suggestions = Associations.EMPTY;
    private int suggestionPosition = -1;
    private final LongSupplier clock;
    private long calculationGeneration;
    private Calculation calculation;
    private InputConnection calculationEditor;
    private int calculationPosition;
    private Integer pendingDeleteFrom;
    private EngineWorker engine;
    private LocalTexts.History history;
    private LocalTexts.Phrases phrases;
    private boolean phrasesChanged;
    private final SharedPreferences.OnSharedPreferenceChangeListener phraseListener = (store, key) -> phrasesChanged = true;
    private final Consumer<LocalTexts.Phrases.Entry> phraseClick = this::chooseAbbreviation;
    private ClipboardMonitor monitor;
    private boolean inputActive, viewActive, windowVisible;
    private int heldEnter;
    private String activeTool;
    private boolean adjustingHeight;
    private String heightDraft;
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
    private LearningSession learning;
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
            try {
                CharSequence prefix = ic.getTextBeforeCursor(text.length(), 0);
                return prefix != null && text.contentEquals(prefix);
            } catch (UnsupportedOperationException ignored) {
                return false;
            }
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
        if (key == null || InputSettings.DELETE_SWIPE.key.equals(key)) {
            deletions.clear();
            if (viewActive && keyboard != null && activeTool == null) drawLayout();
        }
        if (keyboard != null && (key == null || key.startsWith(InputSettings.LAYOUT))) {
            keyboard.loadLayouts(store);
            if (viewActive && activeTool == null && !keyboard.expanded()) drawLayout();
        }
        if (key == null || WordFrequency.ENABLED.equals(key)) {
            learningEnabled = InputSettings.LEARNING.read(store);
            if (!learningEnabled) { parts = null; learning.clear(); }
            rerank();
        } else if (InputSettings.LIMIT.equals(key) || InputSettings.THRESHOLD.key.equals(key)
                || InputSettings.ENGLISH.key.equals(key)) rerank();
        if ((key == null || InputSettings.UPPER.key.equals(key)) && readUpperSetting() && viewActive)
            drawLayout();
        SymbolColumn column = symbolColumn();
        if (viewActive && activeTool == null && column != null && (key == null || column.key.equals(key)))
            drawLayout();
        if ((key == null || InputSettings.AUTO_CALCULATE.key.equals(key)) && !InputSettings.AUTO_CALCULATE.read(store))
            dismissCalculation();
        if ((key == null || InputSettings.ROW_HEIGHT.key.equals(key) || InputSettings.CANDIDATE_HEIGHT.key.equals(key))
                && viewActive && keyboard != null) {
            boolean resized = updateSizes();
            if (adjustingHeight) keyboard.previewHeight(heightText());
            else if (resized) drawLayout();
        }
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

    public JiugongService() { this(System::currentTimeMillis); }

    JiugongService(LongSupplier clock) { this.clock = clock; }

    @Override public void onCreate() {
        super.onCreate();
        engine = new EngineWorker(this);
        SharedPreferences candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        pinStore = new CandidatePins(candidates);
        personal = new PersonalWords(candidates);
        history = LocalTexts.History.shared(getSharedPreferences(LocalTexts.CLIPS, MODE_PRIVATE));
        SharedPreferences phraseStore = getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE);
        phrases = new LocalTexts.Phrases(phraseStore);
        phraseStore.registerOnSharedPreferenceChangeListener(phraseListener);
        symbolStore = getSharedPreferences("symbols", MODE_PRIVATE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        frequency = WordFrequency.get(getNoBackupFilesDir(), clock);
        learning = new LearningSession(frequency, clock, this::target);
        frequency.onManage(() -> {
            parts = null;
            learning.clear();
            if (inputActive && !composition.empty() && !composition.isLiteral()) {
                pins = pinStore.load(composition.input());
                if (!loading) {
                    mergeCandidates();
                    drawBar();
                }
            }
        });
        learningEnabled = InputSettings.LEARNING.read(settings);
        settings.registerOnSharedPreferenceChangeListener(settingChanged);
        readUpperSetting();
        SharedPreferences guard = getSharedPreferences("clipboard_guard", MODE_PRIVATE);
        monitor = new ClipboardMonitor(getSystemService(ClipboardManager.class), history, guard, () -> {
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
        try (InputStream table = getAssets().open("english.tsv")) {
            englishIndex = new EnglishIndex(table);
        } catch (IOException ignored) {
            // The optional dictionary must never prevent Chinese input.
        }
        try (InputStream table = getAssets().open("associations.tsv")) {
            associations = new Associations(table);
        } catch (IOException ignored) {
            // A missing optional index must not stop normal typing.
        }
    }

    @Override public boolean onEvaluateFullscreenMode() { return false; }

    @Override public View onCreateInputView() {
        String draft = null;
        ExtractedText offsets = null;
        if (editing != null) {
            draft = keyboard.clipDraft();
            if (clipConnection != null) offsets = EditorSelection.offsets(clipConnection);
            keyboard.endClipEdit();
        }
        if (keyboard != null) keyboard.clear();
        keyboard = new Keyboard(this, this::key, candidateBox);
        keyboard.loadLayouts(settings);
        drawLayout();
        if (editing != null) {
            bindClipEdit(editing, draft);
            if (offsets != null && clipConnection != null)
                clipConnection.setSelection(offsets.startOffset + offsets.selectionStart, offsets.startOffset + offsets.selectionEnd);
        }
        return keyboard.view;
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (keyboard == null) return;
        if (keyboard.themeChanged(configuration.uiMode)) setInputView(onCreateInputView());
        else if (updateSizes()) drawLayout();
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        deletions.clear();
        learning.clear();
        int type = info == null ? 0 : info.inputType;
        hiddenInput = info == null || InputPolicy.hidden(type);
        monitor.switchInput(hiddenInput);
        boolean keep = restarting && inputActive && info != null && editorPackage != null && !editorPackage.isEmpty()
                && editorPackage.equals(info.packageName) && InputPolicy.compatible(editorType, type);
        if (keep) resetEditorContext(false);
        else resetSession();
        editorPackage = info == null ? null : info.packageName;
        editorType = type;
        inputActive = true;
        viewActive = false;
        selection.update(info == null ? -1 : info.initialSelStart, info == null ? -1 : info.initialSelEnd);
        enterLabel = EnterActionLabel.text(info == null ? 0 : info.imeOptions);
        noEnterAction = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        chinese = InputPolicy.chineseAllowed(type);
        address = InputPolicy.address(type);
        phone = InputPolicy.phone(type);
        learnedSearch = isLearnedSearch(info);
        learningAllowed = canLearn(info);
        if (!keep) {
            temporaryEnglish = typedEnglish = false;
            mode = chinese && !address ? Mode.PINYIN : InputPolicy.numeric(type) ? Mode.NUMBERS : Mode.LETTERS;
            numberReturnMode = Mode.LETTERS;
        }
        lastUpperTap = 0;
        upper = upperLocked = manualCase = false;
        sentenceStart = true;
        readUpperSetting();
        if (keep && !loading && !composition.empty() && !composition.isLiteral()) rankCandidates();
        if (keyboard != null) drawLayout();
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        hiddenInput |= info == null || InputPolicy.hidden(info.inputType);
        if (hiddenInput) {
            monitor.switchInput(true);
            deletions.clear();
        }
        viewActive = true;
        boolean allowed = learningAllowed;
        learnedSearch |= isLearnedSearch(info);
        learningAllowed = learningAllowed && canLearn(info);
        if (!learningAllowed) { parts = null; learning.clear(); }
        if (allowed != learningAllowed) rerank();
        readUpperSetting();
        updateMonitor();
        drawLayout();
        if (mode == Mode.PINYIN && (!restarting || composition.empty() || loading || failed)) refresh();
    }

    @Override public void onFinishInputView(boolean finishing) {
        editorPackage = null;
        viewActive = false;
        heldEnter = 0;
        monitor.pause();
        resetSession();
        super.onFinishInputView(finishing);
    }

    @Override public void onFinishInput() {
        editorPackage = null;
        learningAllowed = false;
        heldEnter = 0;
        monitor.switchInput(false);
        inputActive = viewActive = false;
        resetSession();
        super.onFinishInput();
    }

    @Override public void onDestroy() {
        editorPackage = null;
        learning.clear();
        frequency.onManage(null);
        getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(phraseListener);
        settings.unregisterOnSharedPreferenceChangeListener(settingChanged);
        monitor.pause();
        resetSession();
        super.onDestroy();
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        windowVisible = true;
        if (phrasesChanged) drawBar();
        updateMonitor();
        boolean upperChanged = readUpperSetting();
        if (viewActive && keyboard != null && (upperChanged || updateSizes())) drawLayout();
    }

    @Override public void onWindowHidden() {
        hideWindowState();
        super.onWindowHidden();
    }

    private void hideWindowState() {
        boolean hadTool = activeTool != null || panel != null || adjustingHeight;
        learning.clear();
        heldEnter = 0;
        editorPackage = null;
        windowVisible = false;
        deletions.clear();
        dismissCalculation();
        dismissSuggestions();
        if (adjustingHeight) drawLayout();
        monitor.pause();
        forgetContext();
        forgetCommit();
        if (keyboard != null) keyboard.stopTouch();
        // A hidden input view may be shown again without a new input session.
        // Remove the old tool body now so it cannot cover the normal keyboard.
        if (hadTool && keyboard != null) {
            leaveTool();
            drawBar();
        }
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
                && !InputPolicy.address(info.inputType) && !InputPolicy.phone(info.inputType)
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    private boolean canMonitor() {
        return inputActive && viewActive && windowVisible && !hiddenInput && allowHistory();
    }

    private void updateMonitor() {
        if (canMonitor()) monitor.resume();
        else monitor.pause();
    }

    private boolean readUpperSetting() {
        autoUpper = InputSettings.UPPER.read(settings);
        if (mode != Mode.LETTERS || manualCase || upperLocked) return false;
        boolean next = ordinaryText() && autoUpper && sentenceStart;
        if (upper == next) return false;
        upper = next;
        return true;
    }

    // Mode switches and retyping reset the composition but keep the local editor.
    // Ending the host session must discard both.
    private void resetSession() {
        deletions.clear();
        learning.clear();
        if (editing != null) {
            keyboard.endClipEdit();
            clipConnection = null;
            editing = null;
        }
        reset();
    }

    private void resetEditorContext(boolean keepNumberKeys) {
        revision++;
        forgetCalculation();
        parts = null;
        forgetContext();
        forgetCommit();
        leaveTool();
        suggestions = Associations.EMPTY;
        waiting = false;
        if (!keepNumberKeys) deferred.clear();
    }

    private void reset() {
        reset(false);
    }

    private void reset(boolean keepNumberKeys) {
        resetEditorContext(keepNumberKeys);
        suspended = null;
        engine.reset();
        composition.clear();
        candidateBox.clear();
        expanded = engineMore = null;
        ranked = null;
        engineWords = primary = words = Associations.EMPTY;
        matches.clear();
        pins = Collections.emptyList();
        loading = failed = false;
        if (keyboard != null) keyboard.clear();
    }

    private boolean updateSizes() {
        return keyboard.updateSizes(InputSettings.ROW_HEIGHT.read(settings), InputSettings.CANDIDATE_HEIGHT.read(settings),
                InputSettings.CANDIDATE_SIZE.read(settings));
    }

    private SymbolColumn symbolColumn() {
        if (mode == Mode.PINYIN) return InputSettings.CHINESE_SYMBOLS;
        if (mode == Mode.NUMBERS) return InputSettings.NUMBER_SYMBOLS;
        return null;
    }

    private void drawLayout() {
        leaveTool();
        if (keyboard == null) return;
        keyboard.enableDeleteSwipe(deleteSwipeEnabled());
        updateSizes();
        keyboard.setEnterLabel(editing == null ? enterLabel : "回车");
        recentSymbols = ordinaryText() ? RecentSymbols.load(symbolStore) : Collections.emptyList();
        SymbolColumn column = symbolColumn();
        keyboard.layout(mode, chinese, upper, upperLocked, column == null ? null : column.read(settings),
                symbolCategory, recentSymbols, phone);
        drawBar();
    }

    private void drawBar() {
        if (keyboard != null && activeTool == null) {
            refreshPhrases();
            keyboard.setEnterLabel(composition.empty() ? (editing == null ? enterLabel : "回车") : "确认");
            ExpandedCandidates display = expanded;
            if (keyboard.expanded() && ranked != null) display = ranked.expanded();
            keyboard.bar(mode, composition, words, display, loading, failed, suggestions, toolsAllowed(), pins, ranked,
                    calculation, abbreviationMatches(), phraseClick);
        }
    }

    private void refreshPhrases() {
        if (!phrasesChanged) return;
        phrases.reload();
        phrasesChanged = false;
    }

    private List<LocalTexts.Phrases.Entry> abbreviationMatches() {
        if (!phrases.hasAbbreviations() || mode != Mode.PINYIN || !ordinaryText() || phone || editing != null
                || composition.empty()) return Collections.emptyList();
        return phrases.matches(composition.abbreviationKeys());
    }

    private void chooseAbbreviation(LocalTexts.Phrases.Entry item) {
        if (!viewActive || !windowVisible || activeTool != null || waiting) return;
        if (phrasesChanged) {
            drawBar();
            return;
        }
        if (!abbreviationMatches().contains(item)) return;
        pendingDeleteFrom = null;
        if (commitRaw(item.text, false)) parts = null;
    }

    private boolean toolsAllowed() {
        return editing == null && ordinaryText() && composition.empty() && suggestions.length == 0 && calculation == null;
    }

    private void leaveTool() {
        if (adjustingHeight) {
            finishHeightEntry();
            adjustingHeight = false;
        }
        activeTool = null;
        panel = null;
        selection.stop();
    }

    private void toggleTool(String name) {
        // A click posted just before composition started must leave all raw keys intact.
        if (keyboard == null || !toolsAllowed()) return;
        boolean closing = name.equals(activeTool);
        if (adjustingHeight) {
            drawLayout();
            if (closing) return;
        }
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

    private String heightText() {
        return heightDraft == null ? String.valueOf(InputSettings.ROW_HEIGHT.read(settings)) : heightDraft;
    }

    private void finishHeightEntry() {
        if (heightDraft == null) return;
        String input = heightDraft;
        heightDraft = null;
        InputSettings.ROW_HEIGHT.editHeight(settings, input, true);
    }

    private void heightKey(String action) {
        if (heightDraft != null) {
            if (action.equals("完成")) {
                finishHeightEntry();
                keyboard.showHeightPanel(heightText(), false);
                return;
            }
            if (action.equals("删除")) {
                if (!heightDraft.isEmpty()) heightDraft = heightDraft.substring(0, heightDraft.length() - 1);
            } else if (action.length() == 1 && action.charAt(0) >= '0' && action.charAt(0) <= '9' && heightDraft.length() < 4) {
                heightDraft += action;
            } else return;
            InputSettings.ROW_HEIGHT.editHeight(settings, heightDraft, false);
            keyboard.previewHeight(heightText());
            return;
        }
        switch (action) {
            case "加": case "减":
                int step = action.equals("加") ? 2 : -2;
                int value = InputSettings.ROW_HEIGHT.read(settings) + step;
                InputSettings.ROW_HEIGHT.editHeight(settings, String.valueOf(value), true);
                break;
            case "默认": InputSettings.ROW_HEIGHT.reset(settings); break;
            case "填写":
                heightDraft = "";
                keyboard.showHeightPanel(heightText(), true);
                break;
            case "返回":
                drawLayout();
                toggleTool("菜单");
                break;
        }
    }

    private void selectionState() {
        if (keyboard != null && "选择".equals(activeTool))
            keyboard.updateSelection(selection.extending(), selection.selected());
    }

    private void selectionKey(String action) {
        deletions.clear();
        learning.clear();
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
        InputConnection editor = editing == null ? getCurrentInputConnection() : clipConnection;
        deletions.connected(editor);
        return editor;
    }

    private void editKey(int code) {
        if (code != KeyEvent.KEYCODE_DEL) deletions.clear();
        forgetContext();
        if (code == KeyEvent.KEYCODE_DEL) learning.beforeDelete(1);
        else learning.clear();
        if (editing == null) sendDownUpKeyEvents(code);
        else keyboard.clipKey(code);
        if (code == KeyEvent.KEYCODE_DEL) learning.afterDelete();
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
        deletions.clear();
        learning.clear();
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
            refreshPhrases();
            panel = new TextPanel(phrases);
        }
        keyboard.showTexts(panel, this::panelClick);
    }

    private void editClip(LocalTexts.History.Entry entry) {
        deletions.clear();
        reset();
        editing = entry;
        drawLayout();
        bindClipEdit(entry, entry.text);
    }

    private void bindClipEdit(LocalTexts.History.Entry entry, String text) {
        Keyboard owner = keyboard;
        clipConnection = keyboard.beginClipEdit(text, value -> {
            if (keyboard != owner || editing != entry) return;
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
        if (!viewActive || !windowVisible || source != panel || !toolsAllowed()) return;
        if (index < 0 || index >= source.size()) return;
        if (source.clipboard && history.indexOf(source.entry(index)) != index) {
            openPanel(true);
            return;
        } else if (!source.clipboard && phrasesChanged) {
            openPanel(false);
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
        // Keep the previous container until the result callback clears and fills it.
        // While loading, words and expanded are empty, so no old match can be selected.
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
        if (failed) matches.clear();
        else matches = personal.match(composition, ordinaryText(), matches);
        String[] result = matches.prepend(engineWords);
        ExpandedCandidates ready = ExpandedCandidates.personalize(composition, engineWords, engineMore,
                matches.exact, matches.abbreviated, matches.excluded);
        primary = failed ? Associations.EMPTY : composition.resolveCandidates(result, ready);
        expanded = composition.inFallback() ? null : ready;
        rankCandidates();
    }

    private void rankCandidates() {
        // A bundled English pin must not suppress the decoder's folded correction.
        List<String> enginePins = pins;
        if (!pins.isEmpty()) {
            enginePins = new ArrayList<>(pins);
            enginePins.removeIf(word -> WordFrequency.isEnglish(word) && !matches.exact.contains(word));
        }
        if (expanded != null) expanded = expanded.withPins(primary, enginePins);
        String[] base = matches.visible(CandidatePins.rank(primary, expanded, enginePins));
        boolean english = InputSettings.ENGLISH.read(settings);
        EnglishIndex.Result hits = english && !failed && englishIndex != null
                ? englishIndex.merge(composition, base, pins, matches) : null;
        candidateBox.pairedEnglish = hits == null ? Collections.emptySet() : hits.pairedForms;
        if (hits != null) base = hits.groups;
        ranked = useLearning() && !failed
                ? new FrequencyRanking(frequency, composition, expanded, pins, base, matches.excluded,
                        InputSettings.limit(settings), InputSettings.THRESHOLD.read(settings), learning.previous(), english) : null;
        words = ranked == null ? base : ranked.folded();
        rankContext();
        if (hits != null) words = hits.expand(words);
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
        matches.clear();
        pins = Collections.emptyList();
        loading = false;
        drawBar();
    }

    private boolean commit(String text) {
        InputConnection ic = target();
        if (ic == null || !ic.commitText(text, 1)) return false;
        deletions.clear();
        learning.clear();
        forgetContext();
        return true;
    }

    private static boolean rollbackLiteral(InputConnection ic, String text, String selectedText) {
        try {
            CharSequence before = ic.getTextBeforeCursor(text.length(), 0);
            if (before == null || !text.contentEquals(before)) return false;
            if (!ic.deleteSurroundingText(text.length(), 0)) return false;
            return selectedText == null || ic.commitText(selectedText, 1);
        } catch (UnsupportedOperationException ignored) {
            // A host that cannot read or delete its cursor is left untouched.
            return false;
        }
    }

    private boolean commitLiteral(String text) {
        String right = (mode == Mode.PINYIN && chinese) || mode == Mode.NUMBERS
                ? Punctuation.closing(text) : null;
        if (right == null) {
            boolean accepted = commit(text);
            if (mode == Mode.NUMBERS) {
                if (accepted && !text.isEmpty() && Calculation.canEnd(text.charAt(text.length() - 1))) recalculate();
                else dismissCalculation();
            }
            return accepted;
        }
        dismissCalculation();
        InputConnection ic = target();
        if (ic == null) return false;
        String selectedBefore = null;
        try {
            CharSequence selected = ic.getSelectedText(0);
            if (selected != null && selected.length() > 0) selectedBefore = selected.toString();
        } catch (UnsupportedOperationException ignored) {
            // The rollback can still protect a collapsed cursor if context is readable.
        }
        // commitText cannot address the inside of its argument. Leave the cursor
        // after the first half, then at the start of the second half.
        ic.beginBatchEdit();
        try {
            if (!ic.commitText(text, 1)) return false;
            deletions.clear();
            learning.clear();
            forgetContext();
            if (ic.commitText(right, 0)) return true;
            rollbackLiteral(ic, text, selectedBefore);
            return false;
        } finally {
            ic.endBatchEdit();
        }
    }

    private boolean calculationAllowed() {
        return mode == Mode.NUMBERS && ordinaryText() && viewActive && windowVisible && editing == null
                && activeTool == null && composition.empty() && suspended == null && suggestions.length == 0
                && InputSettings.AUTO_CALCULATE.read(settings);
    }

    private void forgetCalculation() {
        calculation = null;
        calculationEditor = null;
        pendingDeleteFrom = null;
    }

    private void dismissCalculation() {
        boolean visible = calculation != null;
        forgetCalculation();
        if (visible) drawBar();
    }

    private CharSequence calculationText(InputConnection editor, int position) {
        if (position <= 0) return null;
        try {
            return editor.getTextBeforeCursor(Calculation.LIMIT + 2, 0);
        } catch (UnsupportedOperationException unsupported) {
            return null;
        }
    }

    private void recalculate() {
        InputConnection editor = calculationAllowed() ? target() : null;
        int position = editor == null ? -1 : cursor(editor);
        if (editor != null && pendingDeleteFrom != null && position == pendingDeleteFrom) {
            dismissCalculation();
            // At a collapsed document start, Backspace cannot have a delayed deletion.
            if (position != 0) pendingDeleteFrom = position;
            return;
        }
        pendingDeleteFrom = null;
        Calculation next = Calculation.before(calculationText(editor, position), position, clock.getAsLong(),
                ++calculationGeneration);
        if (next == null) {
            dismissCalculation();
            return;
        }
        calculation = next;
        calculationEditor = editor;
        calculationPosition = position;
        drawBar();
    }

    private void chooseCalculation(String action) {
        Calculation current = calculation;
        if (current == null) return;
        Calculation.Choice choice = current.choice(action);
        if (choice == null) return;
        InputConnection editor = calculationEditor;
        int position = calculationPosition;
        dismissCalculation();
        if (!calculationAllowed() || target() != editor || cursor(editor) != position) return;
        String verified = Calculation.expressionBefore(calculationText(editor, position), position);
        if (!current.expression.equals(verified)) return;
        boolean committed = choice.append ? editor.commitText("=" + current.result, 1)
                : replaceCalculation(editor, position, current.expression, choice.text);
        if (committed) {
            deletions.clear();
            forgetContext();
        }
    }

    private static boolean replaceCalculation(InputConnection editor, int position, String expression, String replacement) {
        try {
            int start = position - expression.length();
            if (!editor.setSelection(start, position)) return false;
            boolean committed = false;
            try {
                ExtractedText selected = EditorSelection.offsets(editor, expression.length());
                if (selected == null) return false;
                int from = Math.min(selected.selectionStart, selected.selectionEnd);
                int to = Math.max(selected.selectionStart, selected.selectionEnd);
                if (selected.startOffset + from != start || selected.startOffset + to != position) return false;
                CharSequence range = editor.getSelectedText(0);
                if (range == null && selected.partialStartOffset < 0 && selected.text != null
                        && to <= selected.text.length()) range = selected.text.subSequence(from, to);
                committed = range != null && expression.contentEquals(range) && editor.commitText(replacement, 1);
                return committed;
            } finally {
                if (!committed) editor.setSelection(position, position);
            }
        } catch (UnsupportedOperationException unsupported) {
            return false;
        }
    }

    private void suggest(String word) {
        // A queued key was pressed before suggestions were visible. In particular,
        // a queued backspace must still delete the preceding commit.
        suggestions = editing == null && associations != null && chinese && mode == Mode.PINYIN && deferred.isEmpty()
                ? associations.lookup(word) : Associations.EMPTY;
        suggestionPosition = previousPosition;
        // A digit after a word keeps its suggestions but clears the ranking context.
        if (suggestions.length > 0 && previousWord == null) {
            InputConnection editor = target();
            suggestionPosition = editor == null ? -1 : cursor(editor);
        }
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
        return commitRaw(keyboard.readingText().replace("'", ""), true);
    }

    private boolean commitRaw(String text, boolean confirmed) {
        if (confirmed && useLearning()) learning.confirm();
        if (text.isEmpty() || !commit(text)) {
            deferred.clear();
            return false;
        }
        if (confirmed && useLearning() && WordFrequency.learnableEnglish(text)
                && !personal.hiddenFor(WordFrequency.englishDigits(text)).contains(text)) {
            InputConnection editor = target();
            learning.committed(editor, cursor(editor), text, null, text, null, 6, true, false,
                    null, null, InputSettings.THRESHOLD.read(settings));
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
        if (expanded != null && expanded.customInitials.contains(word)) return null;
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
        if (WordFrequency.isEnglish(word) && !matches.exact.contains(word)) {
            // The match spans every remaining key. Already committed Han stay in the editor.
            commitRaw(word, false);
            return;
        }
        // A second span of a polyphone must not inherit another reading's key.
        int end = consumptionEnd(word);
        boolean alternate = selectedEnd > 0 && selectedEnd != end;
        int index = Arrays.asList(words).indexOf(word);
        if (selectedEnd > 0 && keyboard != null && keyboard.expanded()) {
            for (int slot = 0; slot < keyboard.expandedItems.size(); slot++) {
                CandidatePanel.Item item = keyboard.expandedItems.get(slot);
                if (item.word.equals(word) && item.end == selectedEnd) { index = slot; break; }
            }
        }
        int rank = index < 0 ? 6 : index + 1;
        boolean eligible = useLearning() && !alternate && ranked != null;
        String key = eligible && tapped ? (rank == 1 ? wordKey(word) : ranked.selection(word)) : null;
        boolean complete = end == composition.rawLength();
        String code = eligible && complete && WordFrequency.han(word) ? composition.digits() : null;
        boolean pinned = pins.contains(word);
        boolean segment = parts != null && !parts.text.isEmpty();
        learning.confirm();
        String previous = eligible ? learning.previous() : null;
        InputConnection ic = target();
        boolean remember = deferred.isEmpty();
        int start = ic != null && (remember || parts != null || eligible) ? cursor(ic) : -1;
        String part = !alternate && parts != null && parts.matches(ic, start) ? segmentKey(word) : null;
        int consumed = alternate ? selectedEnd : end;
        String committed = composition.withLiterals(word, consumed);
        if (ic == null || !ic.commitText(committed, 1)) {
            parts = null;
            deferred.clear();
            return;
        }
        deletions.clear();
        int after = cursor(ic);
        boolean custom = matches.exact.contains(word) || matches.abbreviated.contains(word);
        rememberContext(custom ? word : composition.lastWord(word), ic, after);
        boolean inPlace = start >= 0 && after == start + committed.length();
        // Keys queued before the editor accepted this word are not post-commit edits.
        if (remember) {
            beforeCommit = new Composition(composition);
            committedWord = committed;
            committedEditor = ic;
            committedPosition = inPlace ? after : -1;
        }
        composition.consumeTo(consumed);
        String whole = null;
        if (parts == null || part == null || !inPlace || parts.text.length() + word.length() > 6) parts = null;
        else whole = parts.append(part, tapped, after, composition.empty());
        if (eligible && inPlace) {
            String next = complete && WordFrequency.valid(part) && !segment ? word : null;
            if (whole != null) next = whole.substring(0, whole.indexOf('\t'));
            learning.committed(ic, after, word, segment ? null : code, pinned ? null : key, whole,
                    rank, tapped, pinned, previous, next, InputSettings.THRESHOLD.read(settings));
        } else learning.clear();
        if (composition.empty()) {
            suggest(word);
            clear();
        } else {
            refresh();
        }
    }

    private void forgetCommit() {
        beforeCommit = null;
        committedWord = null;
        committedEditor = null;
        committedPosition = -1;
    }

    // A null selected string alone cannot distinguish a collapsed cursor from an unsupported API.
    static int cursor(InputConnection ic) {
        ExtractedText text = EditorSelection.offsets(ic);
        if (text == null || text.selectionStart != text.selectionEnd) return -1;
        return text.startOffset + text.selectionStart;
    }

    @Override public void onUpdateSelection(int oldStart, int oldEnd, int start, int end,
                                            int candidatesStart, int candidatesEnd) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, candidatesStart, candidatesEnd);
        if (editing != null) return;
        deletions.selection(target(), oldStart, oldEnd, start, end);
        learning.selection(start, end);
        selection.update(start, end);
        selectionState();
        if (pendingDeleteFrom != null) recalculate();
        else if (calculation != null && (start != calculationPosition || end != start)
                && (target() != calculationEditor || cursor(calculationEditor) != calculationPosition))
            dismissCalculation();
        // A trailing digit clears the ranking context but still leaves a known suggestion position.
        boolean leftSuggestion = false;
        if (suggestions.length > 0 && suggestionPosition >= 0 && start == end && start != suggestionPosition) {
            leftSuggestion = oldStart == suggestionPosition && oldEnd == suggestionPosition;
            // Coalesced callbacks may skip the digit's position. Check for an actual move now.
            if (!leftSuggestion && previousWord == null) {
                InputConnection editor = target();
                leftSuggestion = editor == null || EditorSelection.movedOrSelected(editor, suggestionPosition);
            }
        }
        boolean leftContext = previousWord != null && (start != previousPosition || end != previousPosition);
        // A previous commit's notification can arrive after the next suffix has already landed.
        if (leftContext && suggestions.length > 0 && start == end && !leftSuggestion && contextMatches())
            leftContext = false;
        if (leftContext || leftSuggestion || start != end) dismissSuggestions();
        if (leftContext) {
            forgetContext();
            rerank();
        }
        if (parts != null && (start != parts.position || end != parts.position)) parts = null;
        if (start != committedPosition || end != committedPosition) committedPosition = -1;
    }

    private boolean restoreCommit() {
        if (beforeCommit == null) return false;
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
            CharSequence prefix;
            try {
                CharSequence selected = ic.getSelectedText(0);
                if (selected != null && selected.length() != 0) return false;
                prefix = ic.getTextBeforeCursor(word.length(), 0);
            } catch (UnsupportedOperationException ignored) { return false; }
            if (prefix == null || !word.contentEquals(prefix)) return false;
            learning.beforeDelete(word.length());
            // An accepted delete can be a no-op. Consume the key without retrying or restoring.
            if (!ic.deleteSurroundingText(word.length(), 0) || cursor(ic) != position - word.length()) {
                learning.clear();
                return true;
            }
            learning.afterDelete();
            forgetContext();
        } finally {
            ic.endBatchEdit();
        }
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

    Intent settingsIntent(SymbolColumn column) {
        Intent intent = new Intent(this, GuideActivity.class).setAction(Intent.ACTION_APPLICATION_PREFERENCES)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (column != null) intent.putExtra(GuideActivity.EXTRA_SYMBOL_TAB, column == InputSettings.NUMBER_SYMBOLS ? 1 : 0);
        return intent;
    }

    private boolean deleteSwipeEnabled() {
        return inputActive && !hiddenInput && editing == null && InputSettings.DELETE_SWIPE.read(settings);
    }

    private void deleteGesture(boolean undo) {
        if (!deleteSwipeEnabled() || !windowVisible || !viewActive || activeTool != null
                || adjustingHeight || panel != null) return;
        InputConnection editor = target();
        Composition saved = null;
        if (undo) {
            DeleteHistory.Step step = deletions.undo(editor);
            if (step == null) {
                keyboard.deleteHint("没有可撤回的删除");
                return;
            }
            saved = step.composition;
        } else {
            if (!deletions.deleteAll(editor, composition.empty() ? suspended : composition)) {
                keyboard.deleteHint("无法确认完整删除");
                return;
            }
            suspended = null;
        }
        learning.clear();
        forgetContext();
        forgetCommit();
        forgetCalculation();
        parts = null;
        suggestions = Associations.EMPTY;
        if (!undo) {
            engine.reset();
            clear();
        } else if (saved != null && mode == Mode.PINYIN) {
            composition = saved;
            refresh();
        } else {
            if (saved != null) suspended = saved;
            drawBar();
            if (calculationAllowed()) recalculate();
        }
    }

    private void deleteCharacter(boolean repeating) {
        boolean record = deleteSwipeEnabled() && viewActive && windowVisible;
        if (record) deletions.begin(target(), repeating);
        editKey(KeyEvent.KEYCODE_DEL);
        if (record && !repeating) deletions.finish(target());
    }

    // While 123 waits for a lookup, the pinyin layout still sends taps.
    private static boolean numberPageTap(String action) {
        if (action.equals("退格") || action.equals("空格")) return true;
        return Composition.isStripDigit(action.startsWith("直输/") ? action.substring(3) : action);
    }

    private void key(String k) {
        // Only consecutive Shift taps can lock uppercase.
        if (lastUpperTap != 0 && !"大写".equals(k)) lastUpperTap = 0;
        boolean repeating = BackspaceRepeat.FIRST.equals(k) || BackspaceRepeat.TICK.equals(k);
        boolean swipe = DeleteSwipe.DELETE.equals(k) || DeleteSwipe.UNDO.equals(k);
        if (waiting && (swipe || repeating || BackspaceRepeat.END.equals(k))) {
            String pending = k;
            if (deferred.size() < MAX_DEFERRED) deferred.addLast(() -> {
                if (mode == Mode.PINYIN) key(pending);
            });
            return;
        }
        if (BackspaceRepeat.END.equals(k)) {
            deletions.finish(target());
            return;
        }
        if (swipe) {
            deleteGesture(DeleteSwipe.UNDO.equals(k));
            return;
        }
        if (k.equals("自定义")) {
            SymbolColumn column = symbolColumn();
            if (column != null && keyboard != null && viewActive && windowVisible && activeTool == null
                    && (composition.empty() || composition.isLiteral())) {
                startActivity(settingsIntent(column));
            }
            return;
        }
        pendingDeleteFrom = null;
        if (k.startsWith("计算/")) {
            chooseCalculation(k);
            return;
        }
        if (k.equals("设置") || k.equals("键盘调节") || k.startsWith("行高/")) {
            if (!"菜单".equals(activeTool) || !windowVisible || !viewActive || !toolsAllowed()) return;
            if (adjustingHeight) {
                if (k.startsWith("行高/")) heightKey(k.substring(3));
            } else if (k.equals("键盘调节")) {
                adjustingHeight = true;
                keyboard.showHeightPanel(heightText(), false);
            } else if (k.equals("设置")) {
                toggleTool("菜单");
                startActivity(settingsIntent(null));
            }
            return;
        }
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
        if (repeating) k = "退格";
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
        if (adjustingHeight || "选择".equals(activeTool) || panel != null) return;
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
                dismissCalculation();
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
                if (mode == Mode.NUMBERS && !numberPageTap(action)) return;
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
                if (InputSettings.RESTORE_PINYIN.read(settings) && restoreCommit()) return;
                forgetCommit();
                deleteCharacter(repeating);
            } else if (composition.backspace()) {
                if (composition.empty()) { engine.reset(); clear(); }
                else refresh();
            } else {
                InputConnection editor = calculationAllowed() ? target() : null;
                if (editor != null) pendingDeleteFrom = cursor(editor);
                deleteCharacter(repeating);
                if (editor != null) recalculate();
            }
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
            if (!chinese || mode != Mode.PINYIN || !composition.empty()
                    || !Arrays.asList(suggestions).contains(suffix)) return;
            InputConnection editor = target();
            if (editor == null) return;
            // The host may have moved or selected text before onUpdateSelection arrives.
            if (EditorSelection.movedOrSelected(editor, suggestionPosition)) {
                forgetContext();
                dismissSuggestions();
            } else if (commit(suffix)) {
                rememberContext(suffix, editor, cursor(editor));
                suggest(suffix);
                drawBar();
            }
            return;
        }
        if (k.startsWith("音/") || k.startsWith("锁字母/")) {
            if (!chinese || mode != Mode.PINYIN) return;
            boolean longPress = k.startsWith("锁字母/");
            String value = k.substring(longPress ? 4 : 2);
            // In fallback only lowercase taps select an initial. Uppercase always locks one key.
            boolean letter = longPress || (value.length() == 1 && Character.isUpperCase(value.charAt(0)));
            if (!letter && composition.inFallback() && !Composition.isStripDigit(value)) {
                if (value.length() != 1) return;
                String[] selected = composition.selectInitial(value.charAt(0));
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
                    // Learned English can also match across locks and breaks.
                    String code = ranked != null && ranked.learnedEnglish(word)
                            ? composition.digits() : composition.input();
                    if (WordFrequency.isEnglish(word) && code.equals(WordFrequency.englishDigits(word)))
                        frequency.forget(word); // Also covers a custom entry masking the same English hit.
                    else if (!WordFrequency.isEnglish(word)
                            && (expanded == null || !Arrays.asList(expanded.corrections).contains(word)))
                        frequency.forget(wordKey(word));
                    personal.hide(code, word, pinStore);
                    pins = pinStore.load(composition.input());
                    mergeCandidates();
                    drawBar();
                } else if (pin) {
                    if (WordFrequency.isEnglish(word) && !matches.exact.contains(word)
                            && !candidateBox.pairedEnglish.contains(word)) return;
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
                deletions.clear();
                if (useLearning()) learning.digit(k.charAt(0));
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
                    deletions.clear();
                    parts = null;
                    refresh();
                }
                return;
            }
        }
        boolean direct = k.startsWith("直输/");
        if (direct) k = k.substring(3);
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
            boolean digit = held || direct || k.equals("0");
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
                int end = consumptionEnd(first);
                if (!commit(composition.withLiterals(first, end))) {
                    deferred.clear();
                    return;
                }
                parts = null;
                composition.consumeTo(end);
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
                // The standard category strip has no shortcut back to the default grid.
                symbolCategory = "默认";
                switchMode(Mode.SYMBOLS);
                break;
            case "数字":
                Mode origin = mode == Mode.SYMBOLS ? symbolReturnMode : mode;
                // A 123 shortcut on the symbol grid can lead back to the same number page.
                if (origin != Mode.NUMBERS)
                    numberReturnMode = chinese && origin == Mode.PINYIN ? Mode.PINYIN : Mode.LETTERS;
                switchMode(Mode.NUMBERS);
                break;
            case "返回":
                if (mode == Mode.NUMBERS) switchMode(numberReturnMode);
                break;
            case "大写":
                long now = clock.getAsLong();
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
                dismissCalculation();
                if (commit(" ") && mode == Mode.LETTERS && temporaryEnglish && typedEnglish)
                    switchMode(Mode.PINYIN);
                break;
            case "回车":
                dismissCalculation();
                enter();
                break;
            default:
                String literal = held ? k.substring(3) : k;
                if (!commitLiteral(literal)) return;
                if (mode == Mode.LETTERS && literal.length() == 1 && Character.isLetter(literal.charAt(0))
                        && upper && !upperLocked) {
                    upper = false;
                    drawLayout();
                }
                if (mode == Mode.LETTERS && literal.length() == 1 && Character.isLetter(literal.charAt(0))) {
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
                // Custom symbol grids also send digits and letters as literal keys.
                if (mode == Mode.SYMBOLS) switchMode(symbolReturnMode);
        }
    }

    private void switchMode(Mode next) {
        lastUpperTap = 0;
        // A page may interrupt a prefix commit. Only carry its remainder within this input session.
        Composition remainder = mode == Mode.PINYIN && !composition.empty() ? new Composition(composition) : suspended;
        mode = next;
        if (mode == Mode.PINYIN) temporaryEnglish = typedEnglish = false;
        reset(next == Mode.NUMBERS);
        if (mode != Mode.PINYIN) suspended = remainder;
        else if (remainder != null) composition = remainder;
        readUpperSetting();
        drawLayout();
        if (mode == Mode.PINYIN) refresh();
    }
}
