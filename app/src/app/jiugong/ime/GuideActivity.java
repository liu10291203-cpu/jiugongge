package app.jiugong.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.*;

public final class GuideActivity extends Activity {
    private static final int TITLE_SP = 20;
    private static final int HEADING_SP = 17;
    private static final int BODY_SP = 16;
    private static final int SECONDARY_SP = 14;
    private static final String SETTINGS_HELP =
            "启用与切换\n"
            + "在系统设置中打开「九宫格输入法」，再返回这里切换。\n\n"
            + "词频学习\n"
            + "默认关闭。仅在本机保存词和次数，中文另存完整拼音和对应的九键数字串。不存句子和上下文。\n"
            + "全拼点选非首选词，或将一串全拼分段选完，可学习最多 6 字的词。分段时至少点选一次，末段可用空格，标点带出的末段不算。\n"
            + "在拼音栏按「确认」成功输入 2–32 个小写英文字母就记一次，包括 nihao 和选字后的剩余字母。点选英文词不计次。\n"
            + "直输框和禁止学习的输入框不记录、不显示学习词。关闭后暂停记录和排序，保留已学词。删除后可重新学习。\n"
            + "在「词频学习」里输入词或拼音查找，清空搜索框可查看全部已学词。\n\n"
            + "学习词靠前数量\n"
            + "中英文默认满 3 次生效，可在「词频学习」里改为 1–10 次，已学词也按新次数判断。\n"
            + "中文按九键数字串匹配，分词不同也能命中。英文按完整键位匹配，首选不变。按次数从多到少，同次整词优先。\n"
            + "英文词与中文单字和整词共用名额，默认 5，可填 0–50。填 0 暂停靠前和补入，继续计数。\n\n"
            + "我的词语\n"
            + "输入完整拼音时优先显示，简拼请展开候选查看。只保存你主动添加的词。\n"
            + "音节之间用空格隔开，如 liu a tan。纯汉字词每字一个音节。\n"
            + "拼音留空时，点保存可自动填入，核对或修改读音后再点保存。\n\n"
            + "本机隐私\n"
            + "离线运行，不申请任何权限。默认不记录选词，学习可选、只存本机。";
    private static final String CLIPBOARD_INFO =
            "在普通文本框里，键盘可见时复制的纯文本都会收录，包括标为敏感的内容。"
            + "打开键盘或剪贴板面板时，会补收系统剪贴板当前的文字。\n"
            + "每条最多 1 万字，最多保留 100 条，不过期。满了会移除最后一条未置顶记录，全置顶时不收新条。\n"
            + "历史只存本机。点文字输入全文。点卡片右上角的小三角，在文字下方展开置顶、编辑、复制、删除，再点收起。圆点表示已置顶，可取消置顶。\n"
            + "在面板里编辑，保存只改原条目，取消放弃改动。复制只写入系统剪贴板，不重复收录。可逐条删除或清空全部历史。";
    static final String OVERVIEW =
            "打字更快\n"
            + "点 1 分词，长按 1 输入 1 → 分开音节或输入数字。\n"
            + "按 64 → 用超级简拼选「你好」。\n"
            + "横滑拼音 → 查看已输拼音。\n"
            + "点拼音 → 改切分。\n"
            + "点候选或按空格 → 选词上屏。\n"
            + "还有拼音时，按回车键「确认」输入栏里剩下的小写字母，自动去掉分隔符。已选的汉字保留。松开再按才换行、发送或搜索。\n"
            + "按 86536，在左列依次点 t、o、ken，按「确认」输入 token。按 94374486536，先选 zhe、shi，点「这是」，再同样操作就能输入这是token。\n"
            + "开启词频学习后，默认设置下，用「确认」输入 token 满 3 次，再按 86536 可点选 token。空格仍选原首选。\n"
            + "左列可逐个选字母。如果点字母只改了第一个声母，长按该字母锁定，再选下一位。\n"
            + "点关联字 → 接着输入。有关联字时，按退格或重输只收起关联字，再退格删字。\n"
            + "无关联字时，「删错恢复拼音」默认开启。选词后在同一输入框原位置立即按退格恢复拼音，关掉则直接删字。\n"
            + "移动光标、改变选区或无法确认位置 → 无关联字时只做普通退格。\n"
            + "开启词频学习后，一串全拼分段选完也能学整词。至少点选一段，最后可按空格。\n"
            + "单字和整词达到生效次数后，按相同数字串可靠前，首选不变。例如打 94 显示 yi 时，学过的「字」也可靠前。可在「词频学习」调整生效次数和靠前数量。\n"
            + "点顶栏的剪贴板、常用语或选择 → 连续操作，再点同一图标回键盘。工具栏图标长按无动作。\n"
            + "打开选择工具 → 点圆盘中心「选择」，用方向键或句首、句尾选字，再点中心保留选区。\n"
            + "打开工具菜单 → 分别清除剪贴板历史和最近符号。\n"
            + "点右上角「收起」 → 隐藏键盘。\n\n"
            + "剪贴板\n"
            + CLIPBOARD_INFO + "\n\n"
            + "输入字母和数字\n"
            + "点 0 → 输入 0。\n"
            + "长按九键 2–9，左右滑 → 选大写字母、数字或小写字母，默认选数字。\n"
            + "滑出选择带上下边界松手 → 取消选择。\n"
            + "拼音时选小写 → 锁定一个字母。\n"
            + "拼音时选大写或数字 → 转换整串。\n"
            + "大写和数字状态下点键 → 续写，选小写只加一个字母。\n"
            + "大写和数字状态下点候选或按空格 → 上屏原文，随后退格只删一个字符。\n"
            + "点 123 → 进数字页直输数字、小数点和半角冒号。\n"
            + "点数字页左列 → 输入 +、−、×、/ 等，向上滑可找到 ÷。\n"
            + "中文标点列或数字左列滑到底 → 点「自定义」调整符号。\n"
            + "上下滑动数字页左列 → 找更多运算符。\n"
            + "电话框点对应键 → 直接输入 *、#、+、-。\n"
            + "点数字页「返回」 → 回原页。\n"
            + "英文页长按字母，滑选大写、角标或小写 → 松手直接输入，Shift 状态不变。\n"
            + "英文页双击 Shift 锁定大写 → 再点解除。\n"
            + "普通文本框从中文页点「中/英」 → 进入临时英文，输入字母后按空格回中文。\n"
            + "地址、网址等直输框按空格 → 不自动返回中文。\n\n"
            + "找标点和符号\n"
            + "中文页左列上下滑动 → 找标点或音节。\n"
            + "没在拼字时长按左列的「 或 『 → 输入成对括号（）或【】。\n"
            + "没在拼字时长按 」 或 』 → 输入右括号。\n"
            + "点「符号」 → 进入符号页。\n"
            + "普通文本框从符号页成功输入 → 收录到「最近使用」。\n"
            + "直输框不显示旧项 → 输入符号也不记录。\n\n"
            + "展开找词\n"
            + "点候选栏右侧箭头，长句一行一条，短词排在一起，单字每行五个。\n"
            + "上下滑动可找更多候选。点左侧音节可缩小范围，右下角可退格。\n\n"
            + "改候选\n"
            + "长按候选词会打开菜单 → 点「置顶」「取消置顶」或「隐藏此词」。\n"
            + "学到的英文词只能隐藏。隐藏后再按「确认」也不会重新学习，恢复后可重学。\n"
            + "置顶 ★ 或隐藏 → 只对当前编码生效。\n"
            + "打开「我的词语」 → 「已隐藏的词」 → 逐条恢复。\n"
            + "在「我的词语」 → 「置顶的词」里取消置顶 → 移除该词在所有编码下的置顶。\n\n"
            + "移动光标\n"
            + "没在拼字时左右滑动空格 → 移动光标。";
    private static final String VERSION = "版本 0.1.56  ·  57";
    private enum Screen {
        HOME(""), SETUP("启用与切换"), INPUT("输入设置"), LEARNING("词频学习"), PHRASES("常用语"),
        WORDS("我的词语"), HIDDEN("已隐藏的词"), PINS("置顶的词"), TIPS("使用说明"), ABOUT("帮助与关于");
        final String title;
        Screen(String title) { this.title = title; }

        Screen parent() {
            if (this == HIDDEN || this == PINS) return WORDS;
            if (this == TIPS) return ABOUT;
            return HOME;
        }
    }

    private Style s;
    private ScrollView scroll;
    private LinearLayout page, phraseRows, wordRows, hiddenRows, pinRows;
    private LearningPanel learningPanel;
    private Screen current = Screen.HOME;
    private GuideStatus status;
    private PersonalWords personal;
    private CandidatePins pins;
    private SharedPreferences candidates, settings;
    private final SharedPreferences.OnSharedPreferenceChangeListener hiddenChanged = (prefs, key) -> {
        if (learningPanel != null) learningPanel.refresh();
        else if (current == Screen.HIDDEN) renderHidden();
        else if (current == Screen.PINS) renderPins();
        else if (current == Screen.WORDS) render();
    };
    private PersonalWords.Readings readings;
    private LocalTexts.Phrases phrases;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        s = new Style(this);
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        page = new LinearLayout(this) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int width = Math.min(MeasureSpec.getSize(widthSpec), s.dp(436));
                super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
            }
        };
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(s.dp(18), s.dp(24), s.dp(18), s.dp(24));
        scroll.addView(page, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        personal = new PersonalWords(candidates);
        pins = new CandidatePins(candidates);
        phrases = new LocalTexts.Phrases(getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE));
        if (saved != null) current = Screen.valueOf(saved.getString("screen", Screen.HOME.name()));
        else if (Intent.ACTION_APPLICATION_PREFERENCES.equals(getIntent().getAction())) current = Screen.INPUT;
        setContentView(scroll);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_APPLICATION_PREFERENCES.equals(intent.getAction())) open(Screen.INPUT);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("screen", current.name());
        super.onSaveInstanceState(out);
    }

    private void open(Screen screen) {
        current = screen;
        render();
        scroll.scrollTo(0, 0);
    }

    @Override public void onBackPressed() {
        if (current == Screen.HOME) super.onBackPressed();
        else open(current.parent());
    }

    private void render() {
        page.removeAllViews();
        learningPanel = null;
        phraseRows = wordRows = hiddenRows = pinRows = null;
        if (current != Screen.HOME) {
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            action(bar, "‹ 返回", s.accent(), v -> open(current.parent()));
            TextView title = left(current.title, TITLE_SP, s.ink());
            title.setPadding(s.dp(12), 0, 0, 0);
            bar.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            add(bar, 0);
        }
        switch (current) {
            case HOME: home(); break;
            case SETUP: setup(); break;
            case INPUT: inputSettings(); break;
            case PHRASES: phraseRows = section(); renderPhrases(); break;
            case WORDS:
                menu(Screen.HIDDEN, personal.hidden().size() + " 条");
                menu(Screen.PINS, pins.all().size() + " 条");
                wordRows = section();
                renderWords();
                break;
            case HIDDEN: hiddenRows = section(); renderHidden(); break;
            case PINS: pinRows = section(); renderPins(); break;
            case LEARNING: learningPanel = new LearningPanel(); break;
            case TIPS: tips(); break;
            case ABOUT: about(); break;
        }
    }

    private TextView text(String label, int size, int color) {
        TextView view = s.text(label, size, color);
        view.setIncludeFontPadding(true);
        return view;
    }

    private TextView left(String label, int size, int color) {
        TextView view = text(label, size, color);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        return view;
    }

    private void group(String label) { add(left(label, HEADING_SP, s.accent()), 22); }

    private void menu(Screen screen, String detail) {
        String name = screen.title;
        boolean top = screen == Screen.SETUP;
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(s.key(s.keySurface(), 14));
        row.setPadding(s.dp(14), s.dp(12), s.dp(12), s.dp(12));
        row.setMinimumHeight(s.dp(top ? 76 : 56));
        if (top) {
            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.mark);
            row.addView(icon, s.dp(38), s.dp(38));
        }
        LinearLayout labels = new LinearLayout(this);
        labels.setGravity(Gravity.CENTER_VERTICAL);
        if (top) labels.setPadding(s.dp(8), 0, 0, 0);
        row.addView(labels, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView title = left(name, HEADING_SP, s.ink());
        TextView value = text(detail + "  ›", SECONDARY_SP, top ? s.accent() : s.muted());
        if (!detail.isEmpty() && (getResources().getConfiguration().fontScale > 1.3f
                || getResources().getConfiguration().screenWidthDp < 320)) {
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(title, MATCH_PARENT, WRAP_CONTENT);
            value.setGravity(Gravity.START);
            labels.addView(value, MATCH_PARENT, WRAP_CONTENT);
        } else {
            labels.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
            value.setMaxWidth(s.dp(128));
            labels.addView(value, WRAP_CONTENT, WRAP_CONTENT);
        }
        row.setOnClickListener(view -> open(screen));
        add(row, top ? 0 : 5);
    }

    private Runnable settingRow(InputSettings.Setting item, View control, Runnable update) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(s.key(s.keySurface(), 14));
        row.addView(control, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView reset = text("恢复默认", SECONDARY_SP, s.accent());
        reset.setMinHeight(s.dp(48));
        reset.setMaxWidth(s.dp(96));
        reset.setPadding(s.dp(4), 0, s.dp(12), 0);
        row.addView(reset, WRAP_CONTENT, WRAP_CONTENT);
        Runnable refresh = () -> {
            update.run();
            reset.setVisibility(item.modified(settings) ? View.VISIBLE : View.GONE);
        };
        reset.setOnClickListener(view -> {
            item.reset(settings);
            refresh.run();
        });
        refresh.run();
        add(row, 5);
        return refresh;
    }

    private void toggle(String label, InputSettings.Flag flag) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setTextSize(HEADING_SP);
        control.setSingleLine(false);
        control.setIncludeFontPadding(true);
        control.setTextColor(s.ink());
        control.setMinHeight(s.dp(56));
        control.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        Runnable refresh = settingRow(flag, control, () -> control.setChecked(flag.read(settings)));
        control.setOnCheckedChangeListener((button, checked) -> {
            if (checked == flag.read(settings)) return;
            flag.save(settings, checked);
            refresh.run();
        });
    }

    private void home() {
        menu(Screen.SETUP, status.label);
        menu(Screen.INPUT, "");
        menu(Screen.LEARNING, InputSettings.LEARNING.read(settings) ? "已开启" : "已关闭");
        menu(Screen.PHRASES, "");
        menu(Screen.WORDS, "");
        menu(Screen.ABOUT, "");
    }

    private void inputSettings() {
        sizeMenu("键盘行高", InputSettings.ROW_HEIGHT, null);
        sizeMenu("候选字号", InputSettings.CANDIDATE_SIZE, null);
        toggle("句首自动大写", InputSettings.UPPER);
        toggle("删错恢复拼音", InputSettings.RESTORE_PINYIN);
        toggle("算式自动计算", InputSettings.AUTO_CALCULATE);
        TextView reset = button("恢复全部默认设置", s.keySurface(), s.accent());
        DialogInterface.OnClickListener answer = (dialog, which) -> {
            if (InputSettings.resetAll(settings, which == DialogInterface.BUTTON_POSITIVE)) {
                render();
                Toast.makeText(this, "已恢复默认设置", Toast.LENGTH_SHORT).show();
            }
        };
        reset.setOnClickListener(view -> show(dialog("只恢复设置，不删除任何数据，确定恢复默认吗？")
                .setNegativeButton("取消", answer).setPositiveButton("恢复默认", answer)));
        add(reset, 22);
    }

    private void sizeMenu(String title, InputSettings.Size size, String message) {
        LinearLayout control = new LinearLayout(this);
        control.setGravity(Gravity.CENTER_VERTICAL);
        control.setMinimumHeight(s.dp(56));
        control.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        control.addView(left(title, HEADING_SP, s.ink()), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView value = text("", SECONDARY_SP, s.muted());
        control.addView(value, WRAP_CONTENT, WRAP_CONTENT);
        Runnable refresh = settingRow(size, control, () -> value.setText(size.read(settings) + "  ›"));
        control.setOnClickListener(view -> editNumber(title, size, message, refresh));
    }

    private void editNumber(String title, InputSettings.Size size, String message, Runnable refresh) {
        String range = size.min + "–" + size.max;
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(s.dp(24), s.dp(8), s.dp(24), 0);
        if (message != null) note(content, message);
        EditText number = field(content, range + " 的整数");
        // Request a numeric keyboard without silently filtering invalid pasted text.
        number.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        number.setText(String.valueOf(size.read(settings)));
        number.selectAll();
        if (size == InputSettings.ROW_HEIGHT) {
            number.setSelectAllOnFocus(true);
            number.setImeOptions(EditorInfo.IME_ACTION_DONE);
            number.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) {
                    InputSettings.editRowHeight(settings, text.toString(), false);
                    refresh.run();
                }
            });
            AlertDialog live = show(dialog(title + "（" + range + "）").setView(content).setPositiveButton("完成", null));
            Runnable finish = () -> {
                String input = number.getText().toString();
                String actual = String.valueOf(InputSettings.editRowHeight(settings, input, true));
                if (!actual.equals(input)) number.setText(actual);
                refresh.run();
            };
            number.setOnFocusChangeListener((view, focused) -> { if (!focused) finish.run(); });
            live.setOnDismissListener(dialog -> finish.run());
            number.setOnEditorActionListener((view, action, event) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                live.dismiss();
                return true;
            });
            number.requestFocus();
            number.post(() -> getSystemService(InputMethodManager.class).showSoftInput(number, InputMethodManager.SHOW_IMPLICIT));
            return;
        }
        AlertDialog.Builder builder = dialog(title).setView(content)
                .setNegativeButton("取消", null).setPositiveButton("保存", null);
        AlertDialog dialog = show(builder);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!size.save(settings, number.getText().toString())) {
                number.setError("请输入 " + range + " 的整数");
                return;
            }
            dialog.dismiss();
            refresh.run();
        });
    }

    private void enableButton() {
        TextView enable = button(status.enableStep() ? "1　启用输入法" : "管理已启用的输入法",
                status.enableStep() ? s.accent() : s.guideSecondary(),
                status.enableStep() ? s.onAccent() : s.accent());
        enable.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); }
            catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        add(enable, 12);
    }

    private void switchButton() {
        TextView pick = button("2　切换到九宫格", status.enableStep() ? s.guideSecondary() : s.accent(),
                status.enableStep() ? s.accent() : s.onAccent());
        pick.setOnClickListener(v -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        add(pick, 10);
    }

    private void setup() {
        group(status.label);
        enableButton();
        switchButton();
    }

    private void tips() {
        for (String block : SETTINGS_HELP.split("\n\n")) topic(block);
        for (String block : OVERVIEW.split("\n\n")) topic(block);
    }

    private void topic(String block) {
        String[] lines = block.split("\n");
        group(lines[0]);
        for (int index = 1; index < lines.length; index++) add(left(lines[index], BODY_SP, s.ink()), 12);
    }

    private void renderPins() {
        pinRows.removeAllViews();
        java.util.Set<String> entries = pins.all();
        if (entries.isEmpty()) note(pinRows, "还没有置顶的词。");
        else note(pinRows, "取消后对所有编码生效。");
        for (String word : entries) {
            LinearLayout row = textRow(pinRows, word);
            action(row, "取消置顶", s.accent(), view -> {
                int position = pinRows.indexOfChild(row);
                Runnable undo = pins.removeEverywhere(word);
                offerUndo(pinRows, position, "已取消置顶", undo, this::renderPins);
            });
        }
    }

    private final class LearningPanel {
        private final WordFrequency data = WordFrequency.get(getNoBackupFilesDir());
        private final EditText search = input("搜索已学词");
        private final LinearLayout rows;
        private final TextView clear;
        private List<WordFrequency.Entry> entries;
        private int index;

        LearningPanel() {
            search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
            search.setPrivateImeOptions(InputPolicy.LEARNED_SEARCH);
            if (android.os.Build.VERSION.SDK_INT >= 29)
                search.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
            add(search, 12);
            toggle("词频学习", InputSettings.LEARNING);
            add(left("关闭后保留已学词。", SECONDARY_SP, s.muted()), 6);
            sizeMenu("学习词靠前数量", InputSettings.PROMOTIONS, "填 0 时只计数。");
            sizeMenu("满几次生效", InputSettings.THRESHOLD, null);
            rows = section();
            clear = confirm("清空全部已学词", () -> {
                data.clear();
                refresh();
            });
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) { showPage(0); }
            });
            refresh();
        }

        private void refresh() {
            entries = data.entries();
            showPage(index);
        }

        private void showPage(int requestedPage) {
            LearnedPage result = new LearnedPage(entries, search.getText().toString(), requestedPage);
            index = result.index;
            clear.setVisibility(result.rows.isEmpty() ? View.GONE : View.VISIBLE);
            if (result.emptyMessage != null) {
                rows.removeAllViews();
                note(rows, result.emptyMessage);
                return;
            }
            heading(rows, result.heading, false);
            if (result.last > 0) {
                LinearLayout nav = new LinearLayout(GuideActivity.this);
                nav.setGravity(Gravity.CENTER_VERTICAL);
                if (index > 0) action(nav, "上一页", s.accent(), view -> showPage(index - 1));
                nav.addView(text((index + 1) + " / " + (result.last + 1), SECONDARY_SP, s.muted()),
                        new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
                if (index < result.last) action(nav, "下一页", s.accent(), view -> showPage(index + 1));
                rows.addView(nav, MATCH_PARENT, WRAP_CONTENT);
            }
            for (WordFrequency.Entry entry : result.rows) {
                LinearLayout row = textRow(rows, entry.word + "  ·  " + entry.count + " 次"
                        + (entry.english() ? "" : "\n" + entry.reading));
                action(row, "删除", s.muted(), view -> {
                    int position = rows.indexOfChild(row);
                    data.delete(entry.key);
                    refresh();
                    offerUndo(rows, position, "已删除", () -> data.restore(entry), this::refresh);
                });
            }
        }
    }

    private AlertDialog.Builder dialog(String label) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(HEADING_SP);
        title.setPadding(s.dp(24), s.dp(20), s.dp(24), s.dp(8));
        return new AlertDialog.Builder(this).setCustomTitle(title);
    }

    private AlertDialog show(AlertDialog.Builder builder) {
        AlertDialog dialog = builder.show();
        for (int action : new int[]{AlertDialog.BUTTON_POSITIVE, AlertDialog.BUTTON_NEGATIVE, AlertDialog.BUTTON_NEUTRAL}) {
            Button button = dialog.getButton(action);
            if (button != null) {
                button.setTextSize(BODY_SP);
                button.setSingleLine(false);
            }
        }
        return dialog;
    }

    private TextView confirm(String label, Runnable clear) {
        TextView row = button(label, s.keySurface(), s.accent());
        row.setOnClickListener(view -> show(dialog(label + "？")
                .setNegativeButton("取消", null).setPositiveButton("清除", (dialog, which) -> {
                    clear.run();
                    Toast.makeText(this, "已" + label, Toast.LENGTH_SHORT).show();
                })));
        add(row, 10);
        return row;
    }

    private void about() {
        menu(Screen.TIPS, "");
        group("关于");
        add(left(getString(R.string.app_name), BODY_SP, s.ink()), 8);
        add(left(VERSION, SECONDARY_SP, s.muted()), 8);
        add(left("离线运行，不申请权限。", SECONDARY_SP, s.muted()), 8);
        group("本机数据");
        add(left("剪贴板历史可能包含敏感内容。", SECONDARY_SP, s.muted()), 8);
        confirm("清除剪贴板历史", () -> LocalTexts.History.shared(
                getSharedPreferences(LocalTexts.CLIPS, MODE_PRIVATE)).clear());
        confirm("清除最近符号", () -> RecentSymbols.clear(getSharedPreferences("symbols", MODE_PRIVATE)));
    }

    private LinearLayout section() {
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        add(rows, 24);
        return rows;
    }

    private void heading(LinearLayout rows, String label, boolean create) {
        rows.removeAllViews();
        LinearLayout header = new LinearLayout(this);
        TextView title = left(label, HEADING_SP, s.ink());
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (create) {
            TextView plus = button("新增", s.guideSecondary(), s.accent());
            plus.setOnClickListener(v -> editWord(-1, null));
            header.addView(plus, s.dp(76), WRAP_CONTENT);
        }
        rows.addView(header, MATCH_PARENT, WRAP_CONTENT);
    }

    private TextView note(LinearLayout rows, String message) {
        TextView label = left(message, SECONDARY_SP, s.muted());
        label.setPadding(0, s.dp(6), 0, s.dp(6));
        rows.addView(label, MATCH_PARENT, WRAP_CONTENT);
        return label;
    }

    private void renderWords() {
        List<PersonalWords.Entry> entries = personal.words();
        heading(wordRows, "我的词语  " + entries.size(), true);
        note(wordRows, "全拼时优先显示。");
        for (int i = 0; i < entries.size(); i++) {
            int index = i;
            PersonalWords.Entry entry = entries.get(i);
            LinearLayout row = wordRow(wordRows, entry);
            View.OnClickListener open = v -> editWord(index, entry);
            row.getChildAt(0).setOnClickListener(open);
            action(row, "编辑", s.accent(), open);
            action(row, "删除", s.muted(), view -> {
                int position = wordRows.indexOfChild(row);
                Runnable undo = personal.delete(index);
                renderWords();
                offerUndo(wordRows, position, "已删除", undo, this::renderWords);
            });
        }
    }

    private void renderHidden() {
        List<PersonalWords.Entry> entries = personal.hidden();
        heading(hiddenRows, "已隐藏的词  " + entries.size(), false);
        if (entries.isEmpty()) note(hiddenRows, "还没有隐藏的词。");
        for (PersonalWords.Entry entry : entries) {
            LinearLayout row = wordRow(hiddenRows, entry);
            action(row, "恢复", s.accent(), view -> {
                int position = hiddenRows.indexOfChild(row);
                Runnable undo = personal.restore(entry);
                offerUndo(hiddenRows, position, "已恢复", undo, this::renderHidden);
            });
        }
    }

    private LinearLayout wordRow(LinearLayout rows, PersonalWords.Entry entry) {
        return textRow(rows, entry.word + "\n" + entry.reading);
    }

    private LinearLayout textRow(LinearLayout rows, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(s.dp(60));
        TextView label = left(text, BODY_SP, s.ink());
        label.setPadding(0, s.dp(8), 0, s.dp(8));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        rows.addView(row, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }

    private void action(LinearLayout row, String label, int color, View.OnClickListener listener) {
        TextView button = text(label, BODY_SP, color);
        button.setOnClickListener(listener);
        button.setMinHeight(s.dp(48));
        button.setMaxWidth(s.dp(100));
        button.setMinWidth(s.dp(58));
        row.addView(button, WRAP_CONTENT, WRAP_CONTENT);
    }

    private void offerUndo(LinearLayout rows, int position, String message, Runnable undo, Runnable refresh) {
        if (undo == null) return;
        LinearLayout notice = new LinearLayout(this);
        notice.setGravity(Gravity.CENTER_VERTICAL);
        notice.addView(left(message, SECONDARY_SP, s.muted()), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        action(notice, "撤销", s.accent(), view -> {
            view.setEnabled(false);
            undo.run();
            refresh.run();
        });
        rows.addView(notice, Math.min(position, rows.getChildCount()), new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
    }

    private EditText input(String hint) {
        EditText input = new EditText(this);
        input.setTextSize(BODY_SP);
        input.setHint(hint);
        input.setSingleLine();
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        return input;
    }

    private EditText field(LinearLayout rows, String hint) {
        EditText input = input(hint);
        rows.addView(input, MATCH_PARENT, WRAP_CONTENT);
        return input;
    }

    private void editWord(int index, PersonalWords.Entry entry) {
        if (readings == null) {
            try (InputStream sounds = getAssets().open("rime/spellings.tsv");
                 InputStream best = getAssets().open("character-readings.tsv")) {
                readings = new PersonalWords.Readings(sounds, best);
            } catch (IOException ignored) {
                Toast.makeText(this, "无法读取拼音表", Toast.LENGTH_SHORT).show();
                return;
            }
        }
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(s.dp(20), s.dp(10), s.dp(20), 0);
        EditText word = field(content, "词语（必填，1–16 字）");
        EditText sound = field(content, "拼音（空格分隔）");
        sound.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        TextView help = note(content, "留空时点保存可自动注音。");
        if (entry != null) {
            word.setText(entry.word);
            word.setSelection(word.length());
            sound.setText(entry.reading);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog = show(dialog(index < 0 ? "新增词语" : "编辑词语").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            word.setError(null);
            sound.setError(null);
            PersonalWords.Result result = personal.save(readings, index,
                    word.getText().toString(), sound.getText().toString());
            switch (result.status) {
                case SAVED:
                    dialog.dismiss();
                    renderWords();
                    return;
                case BAD_WORD:
                    word.requestFocus();
                    word.setError("请输入 1–16 个汉字、字母或数字");
                    return;
                case PREVIEW:
                    sound.setText(result.reading);
                    sound.setSelection(sound.length());
                    help.setText("请核对读音后再保存。");
                    sound.requestFocus();
                    return;
                case DUPLICATE:
                    sound.setText(result.reading);
                    sound.requestFocus();
                    sound.setError("相同词语和拼音已存在");
                    return;
                case BAD_READING:
                    sound.setText(result.reading);
                    sound.setSelection(sound.length());
                    sound.requestFocus();
                    sound.setError("拼音音节无效，请检查分隔空格。");
                    return;
                case NEED_READING:
                    sound.requestFocus();
                    sound.setError("无法自动注音，请手动填写拼音");
            }
        });
    }

    private void renderPhrases() {
        phraseRows.removeAllViews();
        LinearLayout header = new LinearLayout(this);
        String title = "常用语  " + phrases.size() + " / " + LocalTexts.Phrases.LIMIT;
        TextView count = left(title, HEADING_SP, s.ink());
        header.addView(count, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView create = button("新增", s.guideSecondary(), s.accent());
        boolean room = phrases.size() < LocalTexts.Phrases.LIMIT;
        create.setEnabled(room);
        create.setAlpha(room ? 1f : 0.5f);
        create.setOnClickListener(v -> editPhrase(-1));
        header.addView(create, s.dp(76), WRAP_CONTENT);
        phraseRows.addView(header, MATCH_PARENT, WRAP_CONTENT);

        for (int i = 0; i < phrases.size(); i++) {
            int index = i;
            LinearLayout row = textRow(phraseRows, phrases.text(index));
            row.getChildAt(0).setOnClickListener(v -> editPhrase(index));
            action(row, "编辑", s.accent(), v -> editPhrase(index));
            action(row, "删除", s.muted(), view -> {
                int position = phraseRows.indexOfChild(row);
                Runnable undo = phrases.delete(index);
                renderPhrases();
                offerUndo(phraseRows, position, "已删除", undo, this::renderPhrases);
            });
        }
    }

    private void editPhrase(int index) {
        EditText field = new EditText(this);
        field.setTextSize(BODY_SP);
        field.setHint("请输入常用语，最多 500 字");
        field.setMinLines(2);
        field.setMaxLines(6);
        field.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (index >= 0) {
            field.setText(phrases.text(index));
            field.setSelection(field.length());
        }
        FrameLayout content = new FrameLayout(this);
        content.setPadding(s.dp(20), s.dp(10), s.dp(20), 0);
        content.addView(field, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog = show(dialog(index < 0 ? "新增常用语" : "编辑常用语")
                .setView(content)
                .setNegativeButton("取消", null).setPositiveButton("保存", null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = field.getText().toString();
            if (index < 0 ? phrases.add(text) : phrases.edit(index, text)) {
                dialog.dismiss();
                renderPhrases();
            } else {
                field.setError("内容不能为空，最多 500 字");
            }
        });
    }

    private TextView button(String text, int bg, int fg) {
        TextView v = text(text, HEADING_SP, fg);
        v.setBackground(s.key(bg, 15));
        v.setMinHeight(s.dp(56));
        return v;
    }

    private void add(View view, int space) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = s.dp(space);
        page.addView(view, p);
    }

    @Override public void onPause() {
        candidates.unregisterOnSharedPreferenceChangeListener(hiddenChanged);
        super.onPause();
    }

    @Override public void onResume() {
        super.onResume();
        // The same IME can hide a candidate while editing a word on this page.
        candidates.registerOnSharedPreferenceChangeListener(hiddenChanged);
        status = readStatus();
        render();
    }

    private GuideStatus readStatus() {
        String id = null;
        for (InputMethodInfo info : getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (getPackageName().equals(info.getPackageName())) id = info.getId();
        return GuideStatus.of(id, Settings.Secure.getString(getContentResolver(),
                Settings.Secure.DEFAULT_INPUT_METHOD));
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        // The input picker can close without restarting the activity.
        if (focused && (current == Screen.HOME || current == Screen.SETUP)) {
            GuideStatus next = readStatus();
            if (status != next) {
                status = next;
                render();
            }
        }
    }
}
