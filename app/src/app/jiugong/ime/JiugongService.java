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
    private InputTrace inputTrace;
    private boolean hiddenInput, terminalInput, toolsRestricted, clipboardAllowed;
    private String editorPackage;
    private int editorType, editorField;
    private InputConnection pendingEditor;
    private Composition composition;
    private Composition suspended;
    private long revision;
    private Calibration calibration;
    private boolean paged;

    private void exposure(boolean panel, boolean page, int[] ranks, String[] visible) {
        if (!viewActive || loading || !logEditorAllowed || !ordinaryText() || editing != null
                || composition.empty() || inputTrace == null || !inputTrace.recording()) return;
        paged |= page;
        inputTrace.exposure(revision,panel,page,ranks,visible);
        if (calibration != null) calibration.expose(visible,page);
    }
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
    private static final List<String> QUICK_SYMBOLS = Collections.unmodifiableList(Arrays.asList(
            "，", "。", "？", "！", "、", "：", "；", "😊", "😂", "👍", "🙏", "❤️", "👏", "😅", "🎉"));
    private List<String> quickSymbols = Collections.emptyList();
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
    private TextPanel editing;
    private int editIndex;
    private Mode beforeAbbr;
    private InputConnection localConnection;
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
    private LogSink logs;
    private boolean logEditorAllowed;
    // The composition's editorPackage is cleared on hide, even if the input session continues.
    private String logEditorPackage;
    private long logSession;
    private FrequencyRanking ranked;
    private Parts parts;
    private String stagedAuto;

    private boolean canForget(String word) {
        return editing == null && learningAllowed && !composition.learningBlocked()
                && frequency != null && frequency.hasLearning(word);
    }

    // Exists only during one uninterrupted composition in an eligible editor.
    private static final class Parts {
        final InputConnection editor;
        int position;
        String text = "", spelling = "";
        boolean tapped;
        int phrases;

        Parts(InputConnection editor, int position) {
            this.editor = editor;
            this.position = position;
        }

        boolean matches(InputConnection ic, int start) {
            return editor == ic && start == position;
        }

        String append(String key, boolean tap, int after, boolean done) {
            int split = key.indexOf('\t');
            if (split > 1) phrases++;
            boolean prior = !text.isEmpty();
            text += key.substring(0, split);
            spelling += (prior ? " " : "") + key.substring(split + 1);
            position = after;
            tapped |= tap;
            return done && prior && tapped ? text + "\t" + spelling : null;
        }
    }
    private final SharedPreferences.OnSharedPreferenceChangeListener settingChanged = (store, key) -> {
        if (keyboard != null && (key == null || InputSettings.TOOLBAR.equals(key)))
            keyboard.refreshTools(activeTool);
        if (key == null || InputSettings.DELETE_SWIPE.key.equals(key)) {
            deletions.clear();
            if (viewActive && keyboard != null && activeTool == null) drawLayout();
        }
        if (keyboard != null && (key == null || key.startsWith(InputSettings.LAYOUT))) {
            keyboard.loadLayouts(store);
            if (viewActive && activeTool == null && !keyboard.expanded()) drawLayout();
        }
        if (key == null || InputSettings.MEMORY.key.equals(key)) {
            learning.breakSequence();
            oldLead = null;
            if (inputActive && !composition.empty() && !composition.isLiteral()) refresh();
        }
        if (InputSettings.CALIBRATED.key.equals(key)) rerank();
        if (InputSettings.NEURAL.key.equals(key) && inputActive && composition.neuralEligible()) refresh();
        if (InputSettings.BEAM.key.equals(key) && inputActive && composition.beamEligible()) refresh();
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
        if ((key == null || InputSettings.QUICK_SYMBOLS.key.equals(key)) && !quickSymbols.isEmpty()
                && !InputSettings.QUICK_SYMBOLS.read(store)) {
            quickSymbols = Collections.emptyList();
            drawBar();
        }
        if ((key == null || InputSettings.ROW_HEIGHT.key.equals(key) || InputSettings.CANDIDATE_HEIGHT.key.equals(key)
                || InputSettings.CANDIDATE_SIZE.key.equals(key))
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
    private NeuralRank decision;
    private String oldLead;
    private boolean useMemory() {
        return useLearning() && InputSettings.MEMORY.read(settings);
    }
    private int winner;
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
        frequency.protect(() -> {
            Set<String> protectedWords = new CandidatePins(candidates).all();
            for (PersonalWords.Entry entry : new PersonalWords(candidates).words()) protectedWords.add(entry.word);
            return protectedWords;
        });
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
        history.onClear(monitor::historyCleared);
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
        String draft = null, abbreviation = null;
        ExtractedText offsets = null;
        if (editing != null) {
            draft = keyboard.textDraft();
            abbreviation = keyboard.abbreviationDraft();
            if (localConnection != null) offsets = EditorSelection.offsets(localConnection);
            keyboard.endTextEdit();
        }
        if (keyboard != null) keyboard.clear();
        keyboard = new Keyboard(this, new Keyboard.Listener() {
            @Override public void key(String action) { loggedKey(action); }
            @Override public void exposed(boolean panel, boolean page, int[] ranks, String[] visible) {
                exposure(panel,page,ranks,visible);
            }
            @Override public boolean canForget(String word) { return JiugongService.this.canForget(word); }
        }, candidateBox);
        keyboard.loadLayouts(settings);
        drawLayout();
        if (editing != null) {
            bindTextEdit(editing, draft, abbreviation);
            if (offsets != null && localConnection != null)
                localConnection.setSelection(offsets.startOffset + offsets.selectionStart, offsets.startOffset + offsets.selectionEnd);
        }
        return keyboard.view;
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (keyboard == null) return;
        if (keyboard.themeChanged(configuration.uiMode)) setInputView(onCreateInputView());
        else if (updateSizes()) drawLayout();
    }

    private static boolean ordinaryLogEditor(EditorInfo info) {
        return info != null && (info.privateImeOptions == null || info.privateImeOptions.isEmpty())
                && LogPolicy.canRecordContent(info.inputType, info.imeOptions, info.packageName);
    }

    private void stopEditorLog() {
        logSession++;
        if (logs != null) logs.updateEditor(false);
        if (inputTrace != null) inputTrace.updateEditor(false);
    }

    private boolean logDetails() {
        return logs != null && editing == null && viewActive && logs.recording();
    }

    // A staged prefix still belongs to its editor while another keyboard page is visible.
    private boolean hasPendingSentence() {
        return composition.hasPending() || (suspended != null && suspended.hasPending());
    }

    @Override public void onStartInput(EditorInfo info, boolean restarting) {
        super.onStartInput(info, restarting);
        if (logs == null) logs = LogBridge.current();
        inputTrace = InputTrace.current();
        deletions.clear();
        learning.clear();
        int type = info == null ? 0 : info.inputType;
        stopEditorLog();
        boolean terminal = info != null && InputPolicy.terminal(type, info.packageName);
        hiddenInput = info == null || terminal || InputPolicy.hidden(type);
        toolsRestricted = info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        boolean pending = hasPendingSentence();
        boolean keep = restarting && inputActive && info != null
                && (!pending || editorField == info.fieldId)
                && ((editorPackage != null && !editorPackage.isEmpty() && editorPackage.equals(info.packageName))
                    || (pending && Objects.equals(editorPackage, info.packageName)
                        && pendingEditor != null && pendingEditor == getCurrentInputConnection()))
                && terminalInput == terminal && InputPolicy.compatible(editorType, type);
        // A restart may carry a composition from a previously restricted field.
        logEditorAllowed = ordinaryLogEditor(info) && (!keep || composition.idle() || logEditorAllowed);
        if (!keep) finishSentence();
        else if (pending) pendingEditor = getCurrentInputConnection();
        editorField = info == null ? 0 : info.fieldId;
        if (keep) {
            // A restart may lift the field restriction. It cannot make earlier keys learnable.
            if (!learningAllowed) {
                composition.blockLearning();
                if (suspended != null) suspended.blockLearning();
            }
            Parts same = composition.hasPending() ? parts : null;
            resetEditorContext(false);
            if (same != null && same.editor == pendingEditor) parts = same;
        } else resetSession();
        editorPackage = info == null ? null : info.packageName;
        logEditorPackage = logEditorAllowed ? editorPackage : null;
        inputActive = true;
        viewActive = false;
        selection.update(info == null ? -1 : info.initialSelStart, info == null ? -1 : info.initialSelEnd);
        enterLabel = EnterActionLabel.text(info == null ? 0 : info.imeOptions);
        noEnterAction = info != null && (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        configureEditor(type, terminal, keep);
        learnedSearch = isLearnedSearch(info);
        learningAllowed = canLearn(info);
        clipboardAllowed = clipboardEditor(info);
        monitor.switchInput(!clipboardAllowed);
        lastUpperTap = 0;
        upper = upperLocked = manualCase = false;
        sentenceStart = true;
        readUpperSetting();
        if (keep && !loading && !composition.empty() && !composition.isLiteral()) rankCandidates();
        if (keyboard != null) drawLayout();
    }

    private void configureEditor(int type, boolean terminal, boolean keep) {
        editorType = type;
        terminalInput = terminal;
        chinese = InputPolicy.chineseAllowed(type) || terminal;
        address = InputPolicy.address(type);
        phone = InputPolicy.phone(type);
        if (!keep) {
            temporaryEnglish = typedEnglish = false;
            mode = ordinaryText() ? Mode.PINYIN : InputPolicy.numeric(type) ? Mode.NUMBERS : Mode.LETTERS;
            numberReturnMode = Mode.LETTERS;
        }
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        logEditorAllowed &= inputActive && ordinaryLogEditor(info) && editorField == info.fieldId
                && Objects.equals(logEditorPackage, info.packageName);
        if (logs != null) logs.updateEditor(logEditorAllowed);
        if (inputTrace != null) inputTrace.updateEditor(logEditorAllowed, "ordinary_text");
        int type = info == null ? 0 : info.inputType;
        boolean terminal = info != null && InputPolicy.terminal(type, info.packageName);
        hiddenInput |= info == null || terminal || InputPolicy.hidden(type);
        toolsRestricted |= info == null || (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
                || terminalInput != terminal;
        // A view-only callback may tighten the editor policy. Never carry a
        // composition into a password field, or grant the terminal exception here.
        if (chinese && !InputPolicy.chineseAllowed(type) && !(terminalInput && terminal)) {
            resetSession();
            configureEditor(type, false, false);
        }
        if (hiddenInput) deletions.clear();
        viewActive = true;
        boolean allowed = learningAllowed;
        learnedSearch |= isLearnedSearch(info);
        learningAllowed = learningAllowed && canLearn(info);
        clipboardAllowed &= clipboardEditor(info);
        if (!clipboardAllowed) monitor.switchInput(true);
        if (!learningAllowed) {
            parts = null;
            learning.clear();
        }
        if (allowed != learningAllowed) rerank();
        readUpperSetting();
        updateMonitor();
        drawLayout();
        if (mode == Mode.PINYIN && (!restarting || composition.empty() || loading || failed)) refresh();
    }

    @Override public void onFinishInputView(boolean finishing) {
        stopEditorLog();
        if (finishing) logEditorPackage = null;
        boolean preserve = !finishing && editing == null && hasPendingSentence();
        if (!preserve) editorPackage = null;
        viewActive = false;
        heldEnter = 0;
        monitor.pause();
        if (preserve) pauseSentence();
        else {
            if (finishing) finishSentence();
            resetSession();
        }
        super.onFinishInputView(finishing);
    }

    private void pauseSentence() {
        waiting = false;
        deferred.clear();
        engine.cancel();
        if (keyboard != null) keyboard.stopTouch();
    }

    private void finishSentence() {
        // Android may have installed the next connection by onStartInput. Never use it as fallback.
        if (!composition.ready() || editing != null) return;
        if (commitSentence(pendingEditor, true)) learning.confirm();
        else if (keyboard != null) keyboard.feedback("原输入框未接收整句，请重新输入");
    }

    @Override public void onFinishInput() {
        stopEditorLog();
        logEditorPackage = null;
        finishSentence();
        editorPackage = null;
        learningAllowed = false;
        heldEnter = 0;
        monitor.switchInput(false);
        inputActive = viewActive = false;
        resetSession();
        super.onFinishInput();
    }

    @Override public void onDestroy() {
        stopEditorLog();
        logEditorPackage = null;
        editorPackage = null;
        learning.clear();
        frequency.onManage(null);
        getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(phraseListener);
        settings.unregisterOnSharedPreferenceChangeListener(settingChanged);
        history.onClear(null);
        monitor.pause();
        resetSession();
        super.onDestroy();
    }

    @Override public void onWindowShown() {
        super.onWindowShown();
        windowVisible = true;
        if (viewActive && composition.hasPending() && loading) refresh();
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
        if (!hasPendingSentence()) editorPackage = null;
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
        if (editing != null) {
            resetSession();
            // Leaving the abbreviation field can restore a different keyboard page.
            drawLayout();
            return;
        }
        if (hadTool && keyboard != null) {
            leaveTool();
            drawBar();
        }
        // A pending lookup may own queued selections that must not run after hiding.
        if (hasPendingSentence()) {
            pauseSentence();
        } else if (!composition.empty() || suspended != null) {
            resetSession();
            drawBar();
        }
    }

    private boolean ordinaryText() { return chinese && !address && !hiddenInput; }

    private static boolean isLearnedSearch(EditorInfo info) {
        return info != null && InputPolicy.LEARNED_SEARCH.equals(info.privateImeOptions);
    }

    private boolean allowHistory() { return ordinaryText() && !learnedSearch; }

    private boolean useLearning() {
        return editing == null && learningAllowed && learningEnabled && !composition.learningBlocked();
    }

    private boolean canLearn(EditorInfo info) {
        return info != null && allowHistory() && !LogPolicy.web(info.inputType, info.packageName)
                && InputPolicy.chineseAllowed(info.inputType)
                && !InputPolicy.address(info.inputType) && !InputPolicy.phone(info.inputType)
                && (info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) == 0;
    }

    private boolean clipboardEditor(EditorInfo info) {
        // Text fields may opt out of personalization independently of the clipboard.
        return info != null && !learnedSearch && !terminalInput && !hiddenInput
                && InputPolicy.chineseAllowed(info.inputType);
    }

    private boolean canMonitor() {
        return inputActive && viewActive && windowVisible && clipboardAllowed;
    }

    private void updateMonitor() {
        if (canMonitor()) monitor.resume();
        else monitor.pause();
    }

    private boolean readUpperSetting() {
        autoUpper = InputSettings.UPPER.read(settings);
        if (mode != Mode.LETTERS || manualCase || upperLocked) return false;
        boolean next = beforeAbbr == null && ordinaryText() && autoUpper && sentenceStart;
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
            keyboard.endTextEdit();
            localConnection = null;
            if (beforeAbbr != null) mode = beforeAbbr;
            beforeAbbr = null;
            editing = null;
            selection.update(-1, -1);
        }
        reset();
    }

    private void resetEditorContext(boolean keepNumberKeys) {
        revision++;
        calibration = null;
        paged = false;
        if (composition != null) composition.before = composition.after = "";
        if (beforeCommit != null) beforeCommit.before = beforeCommit.after = "";
        if (suspended != null) suspended.before = suspended.after = "";
        forgetCalculation();
        parts = null;
        forgetContext();
        forgetCommit();
        leaveTool();
        clearSuggestions();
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
        pendingEditor = null;
        stagedAuto = null;
        candidateBox.clear();
        decision = null;
        oldLead = null;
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
            keyboard.setEnterLabel(composition.idle() ? (editing == null ? enterLabel : "回车") : "确认");
            ExpandedCandidates display = expanded;
            if (keyboard.expanded() && ranked != null) display = ranked.expanded();
            keyboard.bar(mode, composition, words, display, loading, failed, suggestions, quickSymbols, toolsAllowed(), pins, ranked,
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
        if (toolsRestricted || learnedSearch || !(ordinaryText() || terminalInput)
                || !composition.idle() || hasSuggestions() || calculation != null) return false;
        return editing == null || (!editing.clipboard && canMonitor() && suspended == null);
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
        // Keep the pressed toolbar attached. Rebuild resized keys only after leaving the library.
        if ("工具库".equals(name)) {
            if (closing) return;
        } else if (adjustingHeight || "工具库".equals(activeTool)) {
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
            case "工具库": keyboard.showToolbarEditor(); break;
            case "功能速览": keyboard.showOverview(); break;
            case "键盘调节":
                adjustingHeight = true;
                keyboard.showHeightPanel(heightText(), false);
                break;
            case "清除剪贴板历史": case "清除最近符号": keyboard.confirmClear(name); break;
            case "选择":
                selection.sync(target());
                keyboard.showSelection();
                selectionState();
                break;
            case "剪贴板":
                // Only an explicit open imports the current clip. Redrawing after clear/delete must not.
                if (canMonitor()) monitor.resume();
                openPanel(true);
                break;
            case "常用语": openPanel(false); break;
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
                boolean fromMenu = "菜单".equals(activeTool);
                drawLayout();
                if (fromMenu) toggleTool("菜单");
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
        // The local EditText does not send host onUpdateSelection callbacks.
        if (editing != null) selection.sync(ic);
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
        InputConnection editor = editing == null ? getCurrentInputConnection() : localConnection;
        deletions.connected(editor);
        return editor;
    }

    private void editKey(int code) {
        if (code != KeyEvent.KEYCODE_DEL) deletions.clear();
        forgetContext();
        if (code == KeyEvent.KEYCODE_DEL) learning.beforeDelete(1);
        else learning.clear();
        if (editing == null) sendDownUpKeyEvents(code);
        else keyboard.localKey(code, beforeAbbr != null);
        if (code == KeyEvent.KEYCODE_DEL) learning.afterDelete();
    }

    // A physical Enter that confirmed a composition owns the whole press, including
    // repeats arriving after clear(). Unhandled presses follow the normal editor path.
    @Override public boolean onKeyDown(int code, KeyEvent event) {
        if (code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            if (heldEnter == code) return true;
            if (viewActive && mode == Mode.PINYIN && !composition.idle()) {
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
            if (beforeAbbr != null) keyboard.focusField(false);
            else commit("\n");
            return;
        }
        if (noEnterAction || !sendDefaultEditorAction(true)) sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER);
    }

    private void openPanel(boolean clipboard) { openPanel(clipboard, -1); }

    private void openPanel(boolean clipboard, int reveal) {
        if (keyboard == null || !toolsAllowed()) return;
        if (clipboard) {
            panel = new TextPanel(history);
        } else {
            refreshPhrases();
            panel = new TextPanel(phrases);
        }
        keyboard.showTexts(panel, this::panelClick, reveal);
    }

    private void editText(TextPanel source, int index) {
        if (editing != null) return;
        deletions.clear();
        reset();
        editing = source;
        editIndex = index;
        drawLayout();
        String abbr = source.clipboard ? null : index < 0 ? "" : source.phrase(index).abbr;
        bindTextEdit(source, index < 0 ? "" : source.text(index), abbr);
    }

    private String savePhrase(TextPanel source, String value) {
        refreshPhrases();
        // Reloading replaces the entry objects. Never write a stale slot, even for identical texts.
        if (editIndex >= 0 && (editIndex >= phrases.size() || phrases.entry(editIndex) != source.phrase(editIndex)))
            return "常用语已变动，请取消后重新编辑";
        if (editIndex < 0 && phrases.size() >= LocalTexts.Phrases.LIMIT) return "常用语已满，最多 100 条";
        if (!LocalTexts.validPhrase(value)) return "内容不能为空，最多 500 字";
        String abbr = LocalTexts.Phrases.normalize(keyboard.abbreviationDraft());
        if (abbr == null) return LocalTexts.Phrases.INVALID;
        boolean saved = editIndex < 0 ? phrases.add(value, abbr) : phrases.edit(editIndex, value, abbr);
        return saved ? null : "常用语未保存";
    }

    private void bindTextEdit(TextPanel source, String text, String abbr) {
        Keyboard owner = keyboard;
        localConnection = keyboard.beginTextEdit(text, abbr, beforeAbbr != null, inAbbr -> {
            if (keyboard != owner || editing != source || inAbbr == (beforeAbbr != null)) return;
            if (!composition.idle() || suspended != null) {
                keyboard.focusField(!inAbbr);
                keyboard.feedback("请先选词或重输");
                return;
            }
            Mode next = inAbbr ? Mode.LETTERS : beforeAbbr;
            beforeAbbr = inAbbr ? mode : null;
            localConnection = keyboard.editorConnection(inAbbr);
            switchMode(next);
        }, value -> {
            if (keyboard != owner || editing != source || !viewActive || !windowVisible) return;
            int reveal = editIndex;
            if (value != null) {
                if (!source.clipboard && (!composition.idle() || suspended != null)) {
                    keyboard.feedback("请先选词或重输");
                    return;
                }
                String error = source.clipboard ? history.edit(source.entry(editIndex), value) : savePhrase(source, value);
                if (error != null) {
                    keyboard.feedback(error);
                    return;
                }
                if (source.clipboard) reveal = 0;
                else if (editIndex < 0) reveal = phrases.size() - 1;
            }
            resetSession();
            drawLayout();
            // Do not re-import the old system text on save or cancel.
            activeTool = source.clipboard ? "剪贴板" : "常用语";
            keyboard.openTool(activeTool);
            openPanel(source.clipboard, reveal);
        });
    }

    private void panelClick(TextPanel source, TextPanel.Action action, int index, int result) {
        if (!viewActive || !windowVisible || source == null || source != panel || !toolsAllowed()) return;
        if (editing != null && action != TextPanel.Action.SELECT) return;
        if (!source.clipboard && phrasesChanged) {
            openPanel(false);
            return;
        }
        if (action == TextPanel.Action.ADD) {
            if (!source.clipboard && index == -1 && source.size() < LocalTexts.Phrases.LIMIT) editText(source, -1);
            return;
        }
        if (index < 0 || index >= source.size()) return;
        int current = source.clipboard ? history.indexOf(source.entry(index)) : index;
        if (current < 0 || !source.clipboard && (current >= phrases.size() || phrases.entry(current) != source.phrase(index))) {
            openPanel(source.clipboard);
            return;
        }
        if (action == TextPanel.Action.SELECT || action == TextPanel.Action.INSERT) {
            boolean extracted = action == TextPanel.Action.INSERT;
            if (extracted) {
                if (!source.selected(index) || source.results == null || result < 0 || result >= source.results.size()) return;
            } else if (source.hasMenu()) return;
            String value = extracted ? source.results.get(result).value : source.text(index);
            if (!commit(value) || !source.clipboard) return;
            if (current != 0) history.used(source.entry(index));
            if (extracted || current != 0) openPanel(true, 0);
            return;
        }
        if (action == TextPanel.Action.MENU) {
            panel = source.menu(index);
        } else if (!source.selected(index)) {
            return;
        } else if (action == TextPanel.Action.CLOSE) {
            panel = source.menu(-1);
        } else if (source.results != null) {
            return;
        } else if (source.confirmingDelete) {
            if (action == TextPanel.Action.CONFIRM_DELETE) {
                if (source.clipboard) history.delete(current);
                else phrases.delete(current);
                openPanel(source.clipboard);
            }
            return;
        } else if (source.clipboard && action == TextPanel.Action.EXTRACT) {
            panel = source.extract();
        } else if (action == TextPanel.Action.DELETE) {
            panel = source.confirmDelete();
        } else if (action == TextPanel.Action.EDIT) {
            editText(source, index);
            return;
        } else if (!source.clipboard && source.enabled(action)
                && (action == TextPanel.Action.UP || action == TextPanel.Action.DOWN)) {
            int moved = phrases.move(source.phrase(index), action == TextPanel.Action.UP ? -1 : 1);
            // The synchronous preference notification is our own write. Preserve object identity.
            phrasesChanged = false;
            panel = new TextPanel(phrases).menu(moved);
        } else {
            return;
        }
        keyboard.showTexts(panel, this::panelClick, -1);
    }

    private void refresh() {
        revision++;
        calibration = null;
        paged = false;
        final long queryRevision = revision;
        final long calculationStarted = System.nanoTime();
        composition.invalidate();
        CursorContext.read(composition, target(), editing == null && learningAllowed && ordinaryText()
                && !composition.learningBlocked(), CursorContext.WINDOW);
        final long session = logSession;
        final boolean recordCandidates = logDetails();
        final String detailedInput = composition.input();
        clearSuggestions();
        decision = null;
        expanded = engineMore = null;
        ranked = null;
        engineWords = primary = words = Associations.EMPTY;
        // Keep the previous container until the result callback clears and fills it.
        // While loading, words and expanded are empty, so no old match can be selected.
        if (composition.ready()) {
            engine.cancel();
            pins = Collections.emptyList();
            loading = failed = false;
            words = new String[]{composition.pendingText()};
            drawBar();
            return;
        }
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
        EnglishMix mix = new EnglishMix();
        boolean neural = ordinaryText() && InputSettings.NEURAL.read(settings) && pins.isEmpty()
                && composition.neuralEligible();
        Runnable publish = () -> {
            if (queryRevision != revision) return;
            loading = false;
            drawBar();
            if (logs != null) {
                logs.candidateCalculation((System.nanoTime() - calculationStarted) / 1_000_000L);
                if (recordCandidates && session == logSession && logDetails()) logs.candidates(detailedInput, words);
            }
            if (session == logSession && inputTrace != null) inputTrace.candidates(detailedInput, words);
            waiting = false;
            while (!waiting && !deferred.isEmpty()) deferred.removeFirst().run();
            // Switching to 123 stops a held key as the old layout detaches.
            // Its END may precede the queued ticks that just ran.
            if (mode == Mode.NUMBERS) deletions.finish(target());
        };
        engine.query(composition, pins, ordinaryText() && InputSettings.BEAM.read(settings), neural, (result, ready) -> {
            if (queryRevision != revision) return;
            failed = result == null;
            engineWords = failed ? Associations.EMPTY : result;
            engineMore = ready;
            NeuralRank initial = mergeCandidates(mix, neural && ready != null);
            NeuralRank request = neural && ready == null && expanded != null && !expanded.personalPaths.isEmpty()
                    ? mergeCandidates(mix, true) : initial;
            if (request == null) {
                publish.run();
                return;
            }
            // Remain in the normal loading state. Space and enter are deferred
            // until the final order is available. Cancelled revisions never publish.
            words = Associations.EMPTY;
            expanded = null;
            ranked = null;
            engine.score(request, index -> {
                if (queryRevision != revision) return;
                decision = request;
                winner = index;
                // Preferences, learning and personal filters may have changed in flight.
                mergeCandidates(mix, false);
                publish.run();
            });
        }, more -> {
            if (queryRevision != revision) return;
            engineMore = more;
            if (loading) return;
            String[] previous = words;
            mergeCandidates(mix, false);
            if (!Arrays.equals(previous, words)
                    || (keyboard != null && (keyboard.expanded() || words.length == 0))) drawBar();
        });
    }

    // Both worker callbacks and an immediate hide start from the untouched engine results.
    private void mergeCandidates() { mergeCandidates(null, false); }

    private NeuralRank mergeCandidates(EnglishMix mix, boolean requestScore) {
        if (failed) matches.clear();
        else matches = personal.match(composition, ordinaryText(), matches);
        String[] result = matches.prepend(engineWords);
        ExpandedCandidates ready = ExpandedCandidates.personalize(composition, engineWords, engineMore,
                matches.exact, matches.abbreviated, matches.excluded);
        primary = failed ? Associations.EMPTY : composition.resolveCandidates(result, ready);
        if (ordinaryText() && InputSettings.BEAM.read(settings))
            ready = BeamSearch.project(composition, primary, ready, engineMore, matches.excluded);
        expanded = composition.inFallback() ? null : ready;
        return rankCandidates(mix, requestScore);
    }

    // The two callbacks of a single refresh share a spelling. A promoted
    // correction can change the base array. Pins and personal filters can also
    // change between callbacks, so don't reuse those mixes.
    private static final class EnglishMix {
        String[] base;
        EnglishIndex.Result result;
    }

    private void rankCandidates() {
        if (expanded != null && !expanded.personalPaths.isEmpty()) mergeCandidates();
        else rankCandidates(null, false);
    }

    private NeuralRank rankCandidates(EnglishMix mix, boolean requestScore) {
        // A bundled English pin must not suppress the decoder's folded correction.
        List<String> enginePins = pins;
        if (!pins.isEmpty()) {
            enginePins = new ArrayList<>(pins);
            enginePins.removeIf(word -> WordFrequency.isEnglish(word) && !matches.exact.contains(word));
        }
        if (expanded != null) expanded = expanded.withPins(primary, enginePins);
        String[] base = matches.visible(CandidatePins.rank(primary, expanded, enginePins));
        boolean english = InputSettings.ENGLISH.read(settings);
        EnglishIndex.Result hits = null;
        if (english && !failed && englishIndex != null) {
            boolean reusable = mix != null && pins.isEmpty() && matches.exact.isEmpty()
                    && matches.excluded.isEmpty();
            if (reusable && Arrays.equals(base, mix.base)) hits = mix.result;
            else {
                hits = englishIndex.merge(composition, base, pins, matches);
                if (reusable) {
                    mix.base = base;
                    mix.result = hits;
                }
            }
        }
        candidateBox.pairedEnglish = hits == null ? Collections.emptySet() : hits.pairedForms;
        // Expand first so learning a spelling moves only that spelling.
        if (hits != null) base = hits.expand(hits.groups);
        boolean compare = useMemory() && !failed;
        boolean calculate = requestScore || decision != null && winner >= 0;
        int limit = InputSettings.limit(settings), threshold = InputSettings.THRESHOLD.read(settings);
        String previous = useLearning() ? learning.previous() : null;
        NeuralRank baseline = null;
        oldLead = null;
        if (compare) {
            // Preserve the untouched primary and worker output for the second pass.
            ranked = new FrequencyRanking(frequency, composition, expanded, pins, base, matches.excluded,
                    limit, threshold, previous, english, true);
            words = ranked.folded();
            rankContext();
            String[] original = words;
            words = BeamSearch.merge(words, expanded, pins, ranked);
            baseline = calculate ? selection() : null;
            NeuralRank old = decision == null ? null : decision.baselineOnly ? decision : decision.baseline;
            int result = decision == null ? -1 : decision.baselineOnly ? winner : decision.oldWinner;
            if (baseline != null && old != null && result >= 0 && Arrays.equals(old.choices, baseline.choices))
                words = baseline.promote(words, result);
            else if (ranked.softFront()) words = original;
            if (words.length > 0) oldLead = words[0];
        }
        ranked = useLearning() && !failed
                ? new FrequencyRanking(frequency, composition, expanded, pins, base, matches.excluded,
                        limit, threshold, previous, english) : null;
        words = ranked == null ? base : ranked.folded();
        rankContext();
        String[] original = words;
        words = BeamSearch.merge(original, expanded, pins, ranked);
        BeamSearch.Personal recalled = null;
        if (compare && limit > 0) {
            recalled = new BeamSearch.Personal(frequency, composition, expanded, pins, ranked,
                    matches.excluded, base, words);
            words = recalled.folded;
            expanded = recalled.more;
            ranked.displaySource(expanded);
        }
        NeuralRank current = calculate ? selection() : null;
        if (requestScore) {
            if (current != null) {
                current.baseline = baseline;
                return current;
            }
            if (baseline != null) {
                baseline.baselineOnly = true;
                return baseline;
            }
        }
        if (current != null && decision != null && !decision.baselineOnly && Arrays.equals(decision.choices, current.choices)) {
            words = current.promote(words, winner);
        } else if (words != original && ranked != null && ranked.softFront()
                && (recalled == null || recalled.paths.isEmpty())) {
            words = original;
            expanded.beamPanel = Collections.emptyList();
        }
        if (recalled != null) words = recalled.finish(words, oldLead);
        if (!composition.inFallback() && words.length > 1 && !failed && composition.lockedCount() == 0
                && (expanded == null || !expanded.correctionsFolded)) {
            int fixed = ranked == null ? 0 : ranked.hardCount();
            for (int i = 0; i < words.length; i++) {
                String w = words[i];
                if (pins.contains(w) || matches.exact.contains(w) || matches.abbreviated.contains(w)
                        || base.length > 0 && w.equals(base[0]) && composition.fullWord(w)
                        && frequency.tier(composition.digits(), w) == 0)
                    fixed = Math.max(fixed, i+1);
            }
            if (fixed == 0 && composition.neuralEligible() && !composition.isInitialWord(words[0])) {
                String[] contextual = CursorContext.rank(composition.before, composition.after, associations, words, 0);
                if (contextual != words && (composition.fullWord(contextual[0])
                        || composition.assembled(contextual[0],expanded))) words = contextual;
            }
            if (useLearning() && limit > 0 && inputTrace != null && inputTrace.recording() && logEditorAllowed) {
                int[] features = new int[Math.min(24,words.length)];
                Map<String,Double> edits = frequency.feedbackScores(composition.digits());
                for (int i=fixed; i<features.length; i++) {
                    String word = words[i];
                    features[i] = (composition.fullWord(word) ? 2 : 0)
                            + (int)Math.round(6*edits.getOrDefault(word,0.0));
                }
                if (calibration == null || !Arrays.equals(calibration.original,words))
                    calibration = new Calibration(settings,words,fixed,features);
                words = calibration.display();
            }
        }
        if (ranked != null && limit > 0 && composition.beamEligible() && words.length > 1
                && pins.isEmpty() && ranked.hardCount() == 0 && composition.assembled(words[0],expanded)) {
            Map<String,Double> scores = frequency.feedbackScores(composition.digits());
            if (scores.getOrDefault(words[0],0.0) <= -.25) {
                for (int i=1; i<words.length; i++) {
                    if (scores.getOrDefault(words[i],0.0) <= -.25 || !composition.assembled(words[i],expanded)) continue;
                    words = words.clone();
                    String better = words[i];
                    System.arraycopy(words,0,words,1,i);
                    words[0] = better;
                    break;
                }
            }
        }
        if (ranked != null && limit > 0 && !composition.inFallback() && composition.lockedCount()==0
                && composition.rawLength()==composition.digits().length()) {
            // Durable entries only supply missing candidates. They have no extra prior.
            for (Map.Entry<String,String> row : frequency.vocabulary(composition.digits()).entrySet()) {
                String word = row.getKey();
                if (matches.excluded.contains(word) || Arrays.asList(words).contains(word)
                        || !composition.matchesFull(row.getValue())) continue;
                if (expanded == null) expanded = ExpandedCandidates.display(null);
                expanded.personalPaths = new LinkedHashMap<>(expanded.personalPaths);
                expanded.personalPaths.put(word,row.getValue());
                expanded.extraEnds.put(word,composition.rawLength());
                words = Arrays.copyOf(words,words.length+1);
                words[words.length-1] = word;
            }
        }
        composition.publish(words, expanded, w -> ranked == null ? null : ranked.learnedKey(w), this::consumptionEnd);
        return null;
    }

    private NeuralRank selection() {
        if (!ordinaryText() || !InputSettings.NEURAL.read(settings)
                || !matches.exact.isEmpty() || !matches.abbreviated.isEmpty()) return null;
        return NeuralRank.select(composition, words, expanded, pins, ranked);
    }

    private void rankContext() {
        String context = composition.hasPending() ? composition.pendingWord() : previousWord;
        if (context == null || associations == null || words.length < 2 || composition.inFallback()) return;
        List<String> visible = Arrays.asList(words);
        int hit = -1;
        for (String suffix : associations.lookup(context)) {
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
        if (!composition.hasPending() && !contextMatches()) {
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
        calibration = null;
        paged = false;
        engine.cancel();
        decision = null;
        expanded = engineMore = null;
        composition.clear();
        pendingEditor = null;
        stagedAuto = null;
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
        if (editing == null && !hiddenInput) deletions.committed(ic, text.length(), -1);
        else deletions.clear();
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

    private static final String PINYIN_PUNCTUATION = Punctuation.values() + "【】";

    private boolean commitLiteral(String text) {
        // A punctuation key after the final pick must confirm the preceding text before the cursor moves.
        if (mode == Mode.PINYIN && useLearning() && PINYIN_PUNCTUATION.contains(text)) learning.confirm();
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

    private void suggest(String word) { suggest(word, true); }

    private void suggest(String word, boolean afterWord) {
        // A queued key was pressed before suggestions were visible. In particular,
        // a queued backspace must still delete the preceding commit.
        boolean allowed = editing == null && ordinaryText() && !hiddenInput && mode == Mode.PINYIN && deferred.isEmpty();
        suggestions = allowed && associations != null ? associations.lookup(word) : Associations.EMPTY;
        quickSymbols = allowed && afterWord && InputSettings.QUICK_SYMBOLS.read(settings)
                ? QUICK_SYMBOLS : Collections.emptyList();
        suggestionPosition = previousPosition;
        // A digit after a word keeps its suggestions but clears the ranking context.
        if (hasSuggestions() && previousWord == null) {
            InputConnection editor = target();
            suggestionPosition = editor == null ? -1 : cursor(editor);
        }
    }

    private boolean hasSuggestions() {
        return suggestions.length > 0 || !quickSymbols.isEmpty();
    }

    private void clearSuggestions() {
        suggestions = Associations.EMPTY;
        quickSymbols = Collections.emptyList();
    }

    private void dismissSuggestions() {
        if (!hasSuggestions()) return;
        clearSuggestions();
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
        if (text.isEmpty() || !commit(composition.pendingText() + text)) {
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
        String key = wordKey(word);
        return WordFrequency.spelled(key) ? key : composition.frequencyKey(word, expanded);
    }

    private int consumptionEnd(String word) {
        Integer end = ranked == null ? null : ranked.learnedEnd(word);
        return end != null ? end : composition.consumptionEnd(word, expanded);
    }

    /** Stage partial spans. Only a single complete candidate commits immediately. */
    private enum Pick { TAP, SPACE, COMPLETION }

    private void commitCandidate(String word, Pick pick, int selectedEnd) {
        boolean tapped = pick == Pick.TAP;
        String method = pick == Pick.SPACE ? "space" : pick == Pick.COMPLETION ? "completion"
                : selectedEnd > 0 ? "expanded" : "tap";
        int end = consumptionEnd(word);
        boolean english = WordFrequency.isEnglish(word) && !matches.exact.contains(word)
                && (ranked == null || ranked.learnedKey(word) == null || ranked.learnedEnglish(word));
        if (english && !composition.hasPending() && end == composition.rawLength()) {
            // A standalone English selection (including a completion) remains a literal commit.
            boolean record = logDetails();
            int rank = Arrays.asList(words).indexOf(word) + 1;
            long pickedRevision = revision;
            boolean page = paged;
            if (commitRaw(word, false)) {
                if (record) logs.selected(rank);
                if (inputTrace != null) {
                    inputTrace.selected(word, rank);
                    inputTrace.picked(pickedRevision,method,rank,page,word);
                }
            }
            return;
        }
        // A second span of a polyphone must not inherit another reading's key.
        boolean alternate = selectedEnd > 0 && selectedEnd != end;
        int index = Arrays.asList(words).indexOf(word);
        if (selectedEnd > 0 && keyboard != null && keyboard.expanded()) {
            for (int slot = 0; slot < keyboard.expandedItems.size(); slot++) {
                CandidatePanel.Item item = keyboard.expandedItems.get(slot);
                if (item.word.equals(word) && item.end == selectedEnd) { index = slot; break; }
            }
        }
        int rank = index < 0 ? 6 : index + 1;
        int consumed = alternate ? selectedEnd : end;
        if (consumed <= 0 || consumed > composition.rawLength()) return;
        boolean eligible = useLearning() && ranked != null;
        boolean pinned = pins.contains(word);
        String committed = english ? word : composition.withLiterals(word, consumed);
        InputConnection ic = target();
        if (ic == null) { deferred.clear(); return; }
        int start = cursor(ic);
        SplitBeam selected = english ? null : composition.selectPath(word,expanded,
                alternate ? null : wordKey(word),consumed);
        String part = !english && !alternate && parts != null && parts.matches(ic, start) ? segmentKey(word) : null;
        if (composition.hasPending() || consumed < composition.rawLength()) {
            if (!composition.hasPending()) pendingEditor = ic;
            boolean done = consumed == composition.rawLength();
            if (parts == null || !WordFrequency.spelled(part) || parts.text.length() + word.length() > 8) parts = null;
            stagedAuto = parts == null ? null : parts.append(part, tapped, start, done);
            String selection = null;
            if (eligible && useMemory() && !english && committed.equals(word)) {
                String spelling = selectedSpelling(word, part);
                if (selected != null && selected.parts.length >= word.length() && !matches.exact.contains(word)) {
                    StringJoiner syllables = new StringJoiner(" ");
                    for (int n=0; n<word.length(); n++) syllables.add(selected.parts[n].syllable);
                    if (PersonalMemory.valid(word+"\t"+syllables)) spelling = syllables.toString();
                }
                if (spelling != null && PersonalMemory.valid(word + "\t" + spelling)) selection = word + "\t" + spelling;
            }
            composition.stage(committed, consumed, english, selection);
            if (logDetails()) logs.selected(index + 1);
            if (inputTrace != null) {
                inputTrace.selected(committed, index + 1);
                inputTrace.picked(revision,method,index+1,paged,committed);
            }
            // Completion owns the following key. Keep the staged sentence for it or for a rejected write.
            if (done && pick != Pick.COMPLETION && commitSentence(ic, false)) {
                if (english) forgetCommit(); // Backspace after an English ending deletes one letter.
                return;
            }
            refresh();
            return;
        }
        String key = eligible && !alternate ? wordKey(word) : null;
        boolean custom = matches.exact.contains(word) || matches.abbreviated.contains(word);
        String context = custom ? word : composition.lastWord(word);
        String next = WordFrequency.spelled(part) ? word : null;
        if (writeSelection(ic, start, committed, composition.digits(), key, null, rank, tapped,
                pinned, next, context, eligible, false, method)) {
            if (logDetails()) logs.selected(index + 1);
            if (inputTrace != null) {
                inputTrace.selected(committed, index + 1);
                inputTrace.picked(revision,method,index+1,paged,committed);
            }
            suggest(word);
            clear();
        }
    }

    private boolean commitSentence(InputConnection editor, boolean finishing) {
        if (!composition.ready() || editor == null || editor != pendingEditor) return false;
        String text = composition.pendingText();
        // Legacy AUTO rows only support six syllables. Longer manually
        // spelled words use the existing full-code TERM count for promotion.
        String auto = parts != null && text.length() <= 6 ? stagedAuto : null;
        if (!writeSelection(editor, cursor(editor), text, composition.pendingDigits(), null, auto,
                1, parts != null && parts.tapped, false, auto == null ? null : text, text, useLearning(), finishing, "staged"))
            return false;
        if (!finishing && logDetails()) logs.selected(1);
        if (inputTrace != null) inputTrace.selected(text, 1);
        if (!finishing) suggest(text);
        clear();
        return true;
    }

    private String selectedSpelling(String text, String key) {
        SplitBeam chosen = composition.hypothesis(text);
        String spelling = expanded == null ? null : expanded.personalPaths.get(text);
        if (spelling == null) spelling = matches.readings.get(text);
        if (spelling == null && expanded != null) spelling = expanded.correctionReadings.get(text);
        if (spelling == null && WordFrequency.spelled(key)) spelling = PersonalMemory.reading(key);
        if (spelling == null && chosen != null && chosen.parts.length >= text.length()) {
            StringJoiner reading = new StringJoiner(" ");
            for (int i=0; i<text.length(); i++) reading.add(chosen.parts[i].syllable);
            String value = reading.toString();
            if (PersonalMemory.valid(text+"\t"+value)) spelling = value;
        }
        return spelling != null ? spelling : composition.matchedReading(text);
    }

    private boolean writeSelection(InputConnection ic, int start, String text, String digits, String key,
                                   String whole, int rank, boolean tapped, boolean pinned, String next,
                                   String context, boolean eligible, boolean finishing, String method) {
        learning.confirm();
        boolean remember = eligible && useMemory();
        PersonalMemory.Block before = remember ? learning.previousBlock() : null;
        PersonalMemory.Block block = null;
        if (remember && composition.hasPending()) {
            List<String> pieces = composition.pendingPieces();
            if (pieces != null) block = new PersonalMemory.Block(pieces);
        } else if (remember) {
            String path = expanded == null ? null : expanded.beamReadings.get(text);
            block = PersonalMemory.segment(composition, text, path != null ? path : selectedSpelling(text, key));
        }
        String previous = eligible ? learning.previous() : null;
        if (!ic.commitText(text, 1)) {
            deferred.clear();
            return false;
        }
        int after = cursor(ic);
        boolean inPlace = start >= 0 && after == start + text.length();
        if (inPlace && !finishing && editing == null && !hiddenInput)
            deletions.committed(ic, text.length(), after);
        else deletions.clear();
        if (!finishing) rememberContext(context, ic, after);
        if (!finishing && deferred.isEmpty()) {
            beforeCommit = new Composition(composition.original());
            beforeCommit.before = beforeCommit.after = "";
            committedWord = text;
            committedEditor = ic;
            committedPosition = inPlace ? after : -1;
        }
        if (eligible && inPlace) {
            String code = WordFrequency.han(text) ? digits : null;
            String record = WordFrequency.selectionKey(text, digits, key);
            // A lock or a custom word containing letters isn't an English segment.
            if (record != null && WordFrequency.englishSentence(text)
                    && !composition.pendingEnglish() && !record.equals(key)) record = null;
            boolean trial = remember && words.length > 0 && oldLead != null && !composition.hasPending();
            if (trial) RankingStats.selected(settings, text.equals(oldLead), text.equals(words[0]));
            boolean personalPath = expanded != null && expanded.personalPaths.containsKey(text);
            boolean learnWord = composition.hasPending() || !personalPath;
            SplitBeam chosen = composition.hasPending() ? null
                    : composition.selectPath(text,expanded,key,composition.rawLength());
            String spelling = chosen != null && chosen.parts.length == text.length()
                    ? chosen.preview.replace((char)39, ' ').trim() : selectedSpelling(text, key);
            if (composition.hasPending() && block != null) spelling = PersonalMemory.reading(block.key);
            Calibration.Trial sample = calibration == null || composition.hasPending() || inputTrace == null
                    || !inputTrace.recording() ? null : calibration.pick(text,method);
            long selectedRevision = revision;
            long session = logSession;
            Consumer<Boolean> settle = sample == null ? null : deleted -> {
                if (inputTrace == null || session != logSession || !inputTrace.recording()) return;
                sample.settle(deleted);
                inputTrace.shadow(selectedRevision,sample.oldRank,sample.newRank,sample.strength,deleted,sample.training);
            };
            if (matches.exact.contains(text) || matches.abbreviated.contains(text)) spelling = null;
            learning.committed(ic, after, text, code, record, whole, rank, tapped, pinned,
                    previous, next, InputSettings.THRESHOLD.read(settings), before, block,
                    remember ? () -> RankingStats.deleted(settings) : null, learnWord,
                    digits, spelling, settle);
            // Only a selected term or a verified manually composed word can qualify.
            // Staged sentences, multi-word decoder paths and dictionary rows are excluded.
            boolean manualWord = composition.hasPending() && parts != null && parts.phrases < 2
                    && stagedAuto != null && text.equals(parts.text);
            if (manualWord) spelling = parts.spelling;
            boolean learnedWord = !composition.hasPending() && WordFrequency.spelled(key)
                    && frequency.automaticWord(key);
            if (learnWord && spelling != null && text.length() >= 2 && text.length() <= 8
                    && (!composition.hasPending() || manualWord)
                    && (expanded == null || !expanded.beamReadings.containsKey(text)
                    && !expanded.flexible.containsKey(text))
                    && composition.mainReading(text) == null && !matches.exact.contains(text)
                    && !matches.abbreviated.contains(text) && !matches.excluded.contains(text)
                    && (manualWord || learnedWord || !composition.assembled(text,expanded)))
                learning.promoteAfterConfirmation(text, spelling, InputSettings.PROMOTE_WORD.read(settings));
        } else learning.clear();
        return true;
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
        InputConnection current = target();
        if (deletions.lateRestore(current, oldStart, oldEnd, start, end, committedWord, committedPosition)) return;
        if (learning.lateCorrection(oldStart, oldEnd, start, end)) return;
        boolean lateInsert = deletions.lateInsert(current, oldStart, oldEnd, start, end);
        learning.selection(oldStart, oldEnd, start, end, lateInsert);
        if (lateInsert) return;
        deletions.selection(current, oldStart, oldEnd, start, end);
        selection.update(start, end);
        selectionState();
        if (pendingDeleteFrom != null) recalculate();
        else if (calculation != null && (start != calculationPosition || end != start)
                && (target() != calculationEditor || cursor(calculationEditor) != calculationPosition))
            dismissCalculation();
        // A trailing digit clears the ranking context but still leaves a known suggestion position.
        boolean leftSuggestion = false;
        if (hasSuggestions() && suggestionPosition >= 0 && start == end && start != suggestionPosition) {
            leftSuggestion = oldStart == suggestionPosition && oldEnd == suggestionPosition;
            // Coalesced callbacks may skip the digit's position. Check for an actual move now.
            if (!leftSuggestion && previousWord == null) {
                InputConnection editor = target();
                leftSuggestion = editor == null || EditorSelection.movedOrSelected(editor, suggestionPosition);
            }
        }
        boolean leftContext = previousWord != null && (start != previousPosition || end != previousPosition);
        // A previous commit's notification can arrive after the next suffix has already landed.
        if (leftContext && hasSuggestions() && start == end && !leftSuggestion && contextMatches())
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
            learning.restored();
            if (editing == null && !hiddenInput) deletions.restored(ic, position, position - word.length());
            selectedDeleted(true);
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

    private void selectedDeleted(boolean deleted) {
        if (logs != null) logs.selectedDeleted(deleted);
        if (inputTrace != null) inputTrace.selectedDeleted(deleted);
    }

    private boolean deleteSwipeEnabled() {
        return inputActive && !hiddenInput && editing == null && InputSettings.DELETE_SWIPE.read(settings);
    }

    private void deleteGesture(boolean undo) {
        if (!deleteSwipeEnabled() || !windowVisible || !viewActive || activeTool != null
                || adjustingHeight || panel != null) return;
        if (logs != null) logs.deleteSwipe(undo);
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
            if (!deletions.deleteAll(editor, composition.idle() ? suspended : composition)) {
                keyboard.deleteHint("无法确认完整删除");
                return;
            }
            selectedDeleted(true);
            suspended = null;
        }
        learning.clear();
        forgetContext();
        forgetCommit();
        forgetCalculation();
        parts = null;
        clearSuggestions();
        if (!undo) {
            engine.reset();
            clear();
        } else if (saved != null && mode == Mode.PINYIN) {
            composition = saved;
            if (composition.hasPending()) pendingEditor = editor;
            refresh();
        } else {
            if (saved != null) {
                suspended = saved;
                if (saved.hasPending()) pendingEditor = editor;
            }
            drawBar();
            if (calculationAllowed()) recalculate();
        }
    }

    private void deleteCharacter(boolean repeating) {
        boolean record = deleteSwipeEnabled() && viewActive && windowVisible;
        if (record) deletions.begin(target(), repeating);
        editKey(KeyEvent.KEYCODE_DEL);
        selectedDeleted(true);
        if (record && !repeating) deletions.finish(target());
    }

    // While 123 waits for a lookup, the pinyin layout still sends taps.
    private static boolean numberPageTap(String action) {
        if (action.equals("退格") || action.equals("空格")) return true;
        return Composition.isStripDigit(action.startsWith("直输/") ? action.substring(3) : action);
    }

    private void loggedKey(String k) {
        long started = System.nanoTime();
        if (logs != null) {
            if (k.startsWith("长按/") || k.startsWith("锁字母/") || k.startsWith("长按空格")
                    || k.startsWith("英文长按/") || k.startsWith("调序/") || BackspaceRepeat.FIRST.equals(k))
                logs.longPress();
            // Candidate action strings may carry text. Record only an accepted selection below.
            if (logDetails() && activeTool == null && !k.startsWith("快捷/") && !k.startsWith("调序/")
                    && !k.startsWith("词/") && !k.startsWith("展开词/") && !k.startsWith("联想/")
                    && !k.startsWith("隐藏/") && !k.startsWith("置顶/") && !k.startsWith("忘记/"))
                logs.detailedKey(k);
        }
        try { key(k); }
        finally {
            long latency = (System.nanoTime() - started) / 1_000_000L;
            if (logs != null) logs.keyLatency(latency);
            if (inputTrace != null) inputTrace.key(k, words, latency);
        }
    }

    private void key(String k) {
        if (hasPendingSentence() && (!windowVisible || !viewActive)) return;
        // Only consecutive Shift taps can lock uppercase.
        if (lastUpperTap != 0 && !"大写".equals(k)) lastUpperTap = 0;
        boolean repeating = BackspaceRepeat.FIRST.equals(k) || BackspaceRepeat.TICK.equals(k);
        boolean swipe = DeleteSwipe.DELETE.equals(k) || DeleteSwipe.UNDO.equals(k);
        if (waiting && (swipe || repeating || BackspaceRepeat.END.equals(k))) {
            String pending = k;
            if (deferred.size() < MAX_DEFERRED) deferred.addLast(() -> {
                if (mode == Mode.PINYIN || (mode == Mode.NUMBERS && !swipe)) key(pending);
            });
            return;
        }
        if (BackspaceRepeat.END.equals(k)) {
            deletions.finish(target());
            return;
        }
        // The library edits preferences directly. Ignore clicks queued by the previous toolbar.
        if ("工具库".equals(activeTool) && !"工具返回".equals(k)) return;
        if (logs != null && !repeating && !swipe && !"退格".equals(k) && !"符号/删除".equals(k))
            selectedDeleted(false);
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
        if (k.equals("标记问题") || k.equals("快捷/标记问题")) {
            if (!viewActive || !windowVisible || !toolsAllowed() || keyboard == null) return;
            if (k.equals("标记问题") ? !"菜单".equals(activeTool)
                    : !new InputSettings.Tools(settings).visible().contains("标记问题")) return;
            int category = terminalInput ? 2 : hiddenInput ? 3 : !chinese ? 4
                    : address ? 5 : !logEditorAllowed ? 6 : 1;
            long[] state = keyboard.uiState(category, monitor.result);
            if (logs != null && logs.markProblem(state)) {
                if (inputTrace != null) inputTrace.markProblem(state);
                keyboard.feedback("已标记问题");
            }
            return;
        }
        pendingDeleteFrom = null;
        if (k.startsWith("计算/")) {
            chooseCalculation(k);
            return;
        }
        if (k.startsWith("快捷/") || k.startsWith("调序/")) {
            String name = k.substring(3);
            if (!viewActive || !windowVisible || !toolsAllowed() || !new InputSettings.Tools(settings).visible().contains(name)) return;
            forgetCommit();
            if (k.startsWith("调序/")) {
                toggleTool("工具库");
            } else if (name.equals("设置")) {
                drawLayout();
                startActivity(settingsIntent(null));
            } else if (name.equals("收起")) {
                hideWindowState();
                requestHideSelf(0);
            } else toggleTool(name);
            return;
        }
        if (k.equals("设置") || k.equals("键盘调节") || k.startsWith("行高/")) {
            if ((!"菜单".equals(activeTool) && !adjustingHeight) || !windowVisible || !viewActive || !toolsAllowed()) return;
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
        if (k.equals("收起联想") || (k.equals("重输") && composition.idle())) {
            if (suggestions.length > 0) forgetCommit();
            dismissSuggestions();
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
            if ("工具库".equals(activeTool)) drawLayout();
            else {
                leaveTool();
                drawBar();
            }
            return;
        }
        if (k.equals("功能速览")) {
            if ("菜单".equals(activeTool)) keyboard.showOverview();
            return;
        }
        if (activeTool != null && !k.equals("清除剪贴板历史") && !k.equals("清除最近符号")) return;
        if (SpaceSwipe.LEFT.equals(k) || SpaceSwipe.RIGHT.equals(k)) {
            if (!waiting && composition.idle()) {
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
            if (!windowVisible || !viewActive || !toolsAllowed()) return;
            if (!"菜单".equals(activeTool) && !k.equals(activeTool)) return;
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
                if (!action.equals("回车") || !composition.idle()) key(action);
            });
            return;
        }
        if (k.equals("退格")) {
            if (logs != null) logs.backspace(repeating);
            // Symbols alone must not take the backspace that restores a just-picked composition.
            if (suggestions.length == 0) dismissSuggestions();
            parts = null;
            if (composition.hasPending()) {
                selectedDeleted(true);
                composition = composition.undoStage();
                if (!composition.hasPending()) pendingEditor = null;
                stagedAuto = null;
                refresh();
                return;
            }
            if (suggestions.length > 0) {
                // Dismissing associations leaves the preceding selection intact.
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
        if (composition.ready()) {
            if (k.equals("空格") || k.equals("回车") || k.equals("词/" + composition.pendingText())) {
                commitSentence(target(), false);
                return;
            }
            if (k.contains("/") && !k.startsWith("直输/") && !k.startsWith("长按/")) return;
            if (!commitSentence(target(), false)) return;
            learning.confirm();
            forgetCommit();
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
            boolean symbol = quickSymbols.contains(suffix);
            if (!ordinaryText() || mode != Mode.PINYIN || !composition.idle()
                    || (!symbol && !Arrays.asList(suggestions).contains(suffix))) return;
            InputConnection editor = target();
            if (editor == null) return;
            // The host may have moved or selected text before onUpdateSelection arrives.
            if (EditorSelection.movedOrSelected(editor, suggestionPosition)) {
                forgetContext();
                dismissSuggestions();
            } else if (symbol) {
                if (useLearning()) learning.confirm();
                if (commit(suffix)) dismissSuggestions();
            } else if (commit(suffix)) {
                int rank = Arrays.asList(suggestions).indexOf(suffix) + 1;
                if (logDetails()) logs.selected(rank);
                if (inputTrace != null) inputTrace.selected(suffix, rank);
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
                        commitCandidate(item.word, Pick.TAP, item.end);
                        break;
                    }
                }
            }
            return;
        }
        if (k.startsWith("词/") || k.startsWith("置顶/") || k.startsWith("隐藏/") || k.startsWith("忘记/")) {
            boolean pin = k.startsWith("置顶/");
            boolean hide = k.startsWith("隐藏/");
            boolean forget = k.startsWith("忘记/");
            String word = k.substring(pin || hide || forget ? 3 : 2);
            if (chinese && mode == Mode.PINYIN && !composition.empty() && (Arrays.asList(words).contains(word)
                    || (expanded != null && keyboard != null && keyboard.expanded()
                    && (expanded.extraEnds.containsKey(word)
                    || ((pin || hide || forget) && keyboard.expandedItems.stream().anyMatch(item -> item.word.equals(word))))))) {
                if (composition.isLiteral()) {
                    if (!pin && !hide && !forget && word.equals(composition.input())) commitCurrent();
                } else if (forget) {
                    if (canForget(word)) frequency.forgetWord(word);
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
                } else commitCandidate(word, Pick.TAP, 0);
            }
            return;
        }
        if (mode == Mode.PINYIN && k.length()==1 && k.charAt(0)>='2' && k.charAt(0)<='9') {
            boolean first = composition.empty();
            if (composition.push(k.charAt(0))) {
                deletions.composing();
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
                    deletions.composing();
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
            if (composition.hasPending() && page) {
                // switchMode suspends the complete composition, including its selected prefix.
            } else if (composition.hasPending() && words.length == 0) {
                return;
            } else if (composition.hasPending() && !k.equals("空格")) {
                // Re-enter the same action after every asynchronous lookup, ahead of later keys.
                parts = null; // Punctuation completion does not create an automatic word.
                commitCandidate(words[0], Pick.COMPLETION, 0);
                if (composition.ready()) {
                    if (!commitSentence(target(), false)) return;
                    learning.confirm();
                    forgetCommit();
                } else if (loading) {
                    deferred.addFirst(() -> key(action));
                    waiting = true;
                    return;
                } else return;
            } else if (words.length == 0) {
                if (!page && !digit) return;
                if (digit && !commit(held ? k.substring(3) : k)) {
                    deferred.clear();
                    return;
                }
                clear();
                if (digit) return;
            } else if (k.equals("空格")) {
                commitCandidate(words[0], Pick.SPACE, 0);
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
                    else if (composition.empty()) suggest(first, false);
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
                temporaryEnglish = mode == Mode.PINYIN && ordinaryText();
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
                if (useMemory()) learning.confirm();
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
                    if (mode == Mode.LETTERS && ".".equals(literal) && ordinaryText() && autoUpper && !upper) {
                        upper = true;
                        drawLayout();
                    }
                }
                // Custom symbol grids also send digits and letters as literal keys.
                if (mode == Mode.SYMBOLS) switchMode(symbolReturnMode);
        }
    }

    private void switchMode(Mode next) {
        if (logs != null) logs.page(next.ordinal());
        lastUpperTap = 0;
        // A page may interrupt a prefix commit. Only carry its remainder within this input session.
        Composition remainder = mode == Mode.PINYIN && !composition.empty() ? new Composition(composition) : suspended;
        mode = next;
        if (mode == Mode.PINYIN) temporaryEnglish = typedEnglish = false;
        reset(next == Mode.NUMBERS);
        if (remainder != null) {
            if (mode == Mode.PINYIN) composition = remainder;
            else suspended = remainder;
            if (remainder.hasPending()) pendingEditor = target();
        }
        readUpperSetting();
        drawLayout();
        if (mode == Mode.PINYIN) refresh();
    }
}
