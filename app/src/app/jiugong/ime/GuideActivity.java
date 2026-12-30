package app.jiugong.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.*;

public final class GuideActivity extends Activity {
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
            + "左列可逐个选字母。如果点字母只改了第一个声母，长按该字母锁定，再选下一位。\n"
            + "点关联字 → 接着输入。有关联字时，按退格或重输只收起关联字，再退格删字。\n"
            + "无关联字时，「删错恢复拼音」默认开启。选词后在同一输入框原位置立即按退格恢复拼音，关掉则直接删字。\n"
            + "移动光标、改变选区或无法确认位置 → 无关联字时只做普通退格。\n"
            + "开启词频学习后，一串全拼分段选完也能学整词。至少点选一段，最后可按空格。\n"
            + "单字和整词学满 3 次可在全拼时靠前，首选不变。例如打 94 显示 yi 时，学过的「字」也可靠前。可在输入设置调整靠前数量。\n"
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
            + "点数字页左列 → 输入 +、−、×、÷。\n"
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
            + "置顶 ★ 或隐藏 → 只对当前编码生效。\n"
            + "打开「已隐藏的词」 → 逐条恢复。\n"
            + "在「置顶的词」里取消置顶 → 移除该词在所有编码下的置顶。\n\n"
            + "移动光标\n"
            + "没在拼字时左右滑动空格 → 移动光标。";
    private static final String VERSION = "版本 0.1.46  ·  47";
    private enum Screen {
        HOME(""), SETUP("启用与切换"), LEARNING("词频学习"), PHRASES("常用语"),
        WORDS("我的词语"), HIDDEN("已隐藏的词"), PINS("置顶的词"), TIPS("使用技巧"), ABOUT("关于");
        final String title;
        Screen(String title) { this.title = title; }
    }

    private Style s;
    private ScrollView scroll;
    private LinearLayout page, phraseRows, wordRows, hiddenRows;
    private Screen current = Screen.HOME;
    private GuideStatus status;
    private PersonalWords personal;
    private CandidatePins pins;
    private SharedPreferences candidates, settings;
    private final SharedPreferences.OnSharedPreferenceChangeListener hiddenChanged = (prefs, key) -> {
        if (current == Screen.HIDDEN) renderHidden();
        else if (current == Screen.PINS || current == Screen.HOME) render();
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
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_HORIZONTAL);
        page.setPadding(s.dp(18), s.dp(24), s.dp(18), s.dp(24));
        scroll.addView(page, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        personal = new PersonalWords(candidates);
        pins = new CandidatePins(candidates);
        phrases = new LocalTexts.Phrases(getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE));
        if (saved != null) current = Screen.valueOf(saved.getString("screen", Screen.HOME.name()));
        setContentView(scroll);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("screen", current.name());
        super.onSaveInstanceState(out);
    }

    private int learnedPage;
    private void open(Screen screen) {
        learnedPage = 0;
        current = screen;
        render();
        scroll.scrollTo(0, 0);
    }

    @Override public void onBackPressed() {
        if (current == Screen.HOME) super.onBackPressed();
        else open(Screen.HOME);
    }

    private void render() {
        page.removeAllViews();
        phraseRows = wordRows = hiddenRows = null;
        if (current != Screen.HOME) {
            LinearLayout bar = new LinearLayout(this);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            action(bar, "‹ 返回", s.accent(), v -> open(Screen.HOME));
            TextView title = s.text(current.title, 21, s.ink());
            title.setGravity(Gravity.START);
            title.setPadding(s.dp(12), 0, 0, 0);
            bar.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            add(bar, 0);
        }
        switch (current) {
            case HOME: home(); break;
            case SETUP: setup(); break;
            case PHRASES: phraseRows = section(); renderPhrases(); break;
            case WORDS: wordRows = section(); renderWords(); break;
            case HIDDEN: hiddenRows = section(); renderHidden(); break;
            case PINS: renderPins(); break;
            case LEARNING: learning(); break;
            case TIPS: tips(); break;
            case ABOUT: about(); break;
        }
    }

    private TextView left(String text, int size, int color) {
        TextView label = s.text(text, size, color);
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setIncludeFontPadding(true);
        return label;
    }

    private void group(String label) { add(left(label, 14, s.accent()), 22); }

    private void menu(Screen screen, String detail) {
        menu(screen.title, detail, screen == Screen.SETUP, v -> open(screen));
    }

    private void menu(String name, String detail, boolean top, View.OnClickListener click) {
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
        TextView title = left(top ? getString(R.string.app_name) : name, top ? 18 : 16, s.ink());
        if (top) title.setPadding(s.dp(8), 0, 0, 0);
        row.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView value = s.text(detail + "  ›", 14, top ? s.accent() : s.muted());
        value.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        value.setMaxWidth(s.dp(128));
        value.setIncludeFontPadding(true);
        row.addView(value, WRAP_CONTENT, WRAP_CONTENT);
        row.setOnClickListener(click);
        add(row, top ? 0 : 5);
    }

    private Switch toggle(String label, boolean checked) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setTextSize(16);
        control.setTextColor(s.ink());
        control.setMinHeight(s.dp(56));
        control.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        control.setBackground(s.key(s.keySurface(), 14));
        control.setChecked(checked);
        add(control, 5);
        return control;
    }

    private void home() {
        menu(Screen.SETUP, status.label);
        if (status.enableStep()) enableButton();
        if (status.switchStep()) switchButton();
        group("输入设置");
        toggle("句首自动大写", settings.getBoolean("auto_upper", true))
                .setOnCheckedChangeListener((button, checked) ->
                        settings.edit().putBoolean("auto_upper", checked).apply());
        toggle("删错恢复拼音", settings.getBoolean(InputSettings.RESTORE, true))
                .setOnCheckedChangeListener((button, checked) ->
                        settings.edit().putBoolean(InputSettings.RESTORE, checked).apply());
        menu(Screen.LEARNING, learningEnabled() ? "已开启" : "已关闭");
        menu("学习词靠前数量", String.valueOf(InputSettings.limit(settings)), false, v -> editLimit());
        group("我的内容");
        menu(Screen.PHRASES, phrases.size() + " 条");
        menu(Screen.WORDS, personal.words().size() + " 条");
        menu(Screen.HIDDEN, personal.hidden().size() + " 条");
        menu(Screen.PINS, pins.all().size() + " 条");
        group("帮助");
        menu(Screen.TIPS, "");
        menu(Screen.ABOUT, "");
        add(s.text(VERSION, 13, s.muted()), 22);
    }

    private void editLimit() {
        LinearLayout content = new LinearLayout(this);
        content.setPadding(s.dp(24), s.dp(8), s.dp(24), 0);
        EditText number = field(content, "0–50 的整数");
        // Request a numeric keyboard without silently filtering invalid pasted text.
        number.setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        number.setText(String.valueOf(InputSettings.limit(settings)));
        number.selectAll();
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("学习词靠前数量")
                .setMessage("单字和整词共用名额，可填 0–50。填 0 暂停靠前和补入，继续计数。")
                .setView(content).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!InputSettings.saveLimit(settings, number.getText().toString())) {
                number.setError("请输入 0–50 的整数");
                return;
            }
            dialog.dismiss();
            render();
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
        add(left("在系统设置中打开「九宫格输入法」，再返回这里切换。键盘右上角的「收起」可隐藏键盘。"
                + "\n点「符号」进入符号页。点关联字可接着输入。", 15, s.muted()), 18);
    }

    private void tips() {
        for (String block : OVERVIEW.split("\n\n")) {
            String[] lines = block.split("\n");
            group(lines[0]);
            for (int i = 1; i < lines.length; i++) add(left(lines[i], 15, s.ink()), 12);
        }
    }

    private void renderPins() {
        LinearLayout rows = section();
        java.util.Set<String> entries = pins.all();
        if (entries.isEmpty()) note(rows, "还没有置顶的词。");
        else note(rows, "取消后，这个词在所有编码下都不再置顶。");
        for (String word : entries) {
            LinearLayout row = textRow(rows, word);
            action(row, "取消置顶", s.accent(), v -> pins.removeEverywhere(word));
        }
    }

    private boolean learningEnabled() { return settings.getBoolean(WordFrequency.ENABLED, false); }

    private void learning() {
        WordFrequency data = WordFrequency.get(getNoBackupFilesDir());
        toggle("词频学习", learningEnabled()).setOnCheckedChangeListener((button, checked) ->
                settings.edit().putBoolean(WordFrequency.ENABLED, checked).apply());
        add(left("默认关闭。仅在本机保存常选词、完整拼音和选中次数，不存句子和上下文。"
                + "全拼点选非首选词，或将一串全拼分段选完，可学习最多 6 字的词。"
                + "分段时至少点选一次，末段可用空格，标点带出的末段不算。"
                + "单字和整词学满 3 次后，全拼按键匹配时可靠前，首选不变。按次数从多到少，同次整词优先。"
                + "单字和整词共用靠前数量，默认 5，可填 0–50，设为 0 仍计数。关闭后暂停记录和排序，保留已学词。", 15, s.muted()), 12);
        List<WordFrequency.Entry> entries = data.entries();
        group("已学 " + entries.size() + " 条");
        if (entries.isEmpty()) {
            add(left("还没有学过的词。", 15, s.muted()), 12);
            return;
        }
        confirm("全部清空", () -> {
            data.clear();
            open(Screen.LEARNING);
        });
        // Keep view creation bounded even with a full store at large font scales.
        int perPage = 50;
        int last = (entries.size() - 1) / perPage;
        learnedPage = Math.min(learnedPage, last);
        if (last > 0) {
            LinearLayout nav = new LinearLayout(this);
            nav.setGravity(Gravity.CENTER_VERTICAL);
            if (learnedPage > 0) action(nav, "上一页", s.accent(), v -> { learnedPage--; render(); });
            nav.addView(s.text((learnedPage + 1) + " / " + (last + 1), 14, s.muted()),
                    new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            if (learnedPage < last) action(nav, "下一页", s.accent(), v -> { learnedPage++; render(); });
            add(nav, 8);
        }
        LinearLayout rows = section();
        int start = learnedPage * perPage;
        for (int i = start; i < Math.min(start + perPage, entries.size()); i++) {
            WordFrequency.Entry entry = entries.get(i);
            LinearLayout row = textRow(rows, entry.word + "  ·  " + entry.count + " 次\n" + entry.reading);
            action(row, "删除", s.muted(), v -> {
                data.delete(entry.key);
                render();
            });
        }
    }

    private void confirm(String label, Runnable clear) {
        TextView row = button(label, s.keySurface(), s.accent());
        row.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(label + "？")
                .setNegativeButton("取消", null).setPositiveButton("清除", (dialog, which) -> {
                    clear.run();
                    Toast.makeText(this, "已" + label, Toast.LENGTH_SHORT).show();
                }).show());
        add(row, 10);
    }

    private void about() {
        group(getString(R.string.app_name));
        add(left(VERSION, 14, s.muted()), 8);
        add(left("离线运行，不申请任何权限。默认不记录选词，学习可选、只存本机。", 15, s.ink()), 12);
        group("剪贴板隐私");
        add(left(CLIPBOARD_INFO, 15, s.ink()), 10);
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
        TextView title = s.text(label, 17, s.ink());
        title.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (create) {
            TextView plus = button("新增", s.guideSecondary(), s.accent());
            plus.setOnClickListener(v -> editWord(-1, null));
            header.addView(plus, s.dp(76), WRAP_CONTENT);
        }
        rows.addView(header, MATCH_PARENT, WRAP_CONTENT);
    }

    private TextView note(LinearLayout rows, String message) {
        TextView label = s.text(message, 14, s.muted());
        label.setGravity(Gravity.START);
        label.setPadding(0, s.dp(6), 0, s.dp(6));
        rows.addView(label, MATCH_PARENT, WRAP_CONTENT);
        return label;
    }

    private void renderWords() {
        List<PersonalWords.Entry> entries = personal.words();
        heading(wordRows, "我的词语  " + entries.size(), true);
        note(wordRows, "输入完整拼音时优先显示，简拼请展开候选查看。只保存你主动添加的词。");
        for (int i = 0; i < entries.size(); i++) {
            int index = i;
            PersonalWords.Entry entry = entries.get(i);
            LinearLayout row = wordRow(wordRows, entry);
            View.OnClickListener open = v -> editWord(index, entry);
            row.getChildAt(0).setOnClickListener(open);
            action(row, "编辑", s.accent(), open);
            action(row, "删除", s.muted(), v -> new AlertDialog.Builder(this)
                    .setTitle("删除这个词语？").setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> {
                        personal.delete(index);
                        renderWords();
                    }).show());
        }
    }

    private void renderHidden() {
        List<PersonalWords.Entry> entries = personal.hidden();
        heading(hiddenRows, "已隐藏的词  " + entries.size(), false);
        if (entries.isEmpty()) note(hiddenRows, "还没有隐藏的词。");
        for (PersonalWords.Entry entry : entries) {
            LinearLayout row = wordRow(hiddenRows, entry);
            action(row, "恢复", s.accent(), v -> personal.restore(entry));
        }
    }

    private LinearLayout wordRow(LinearLayout rows, PersonalWords.Entry entry) {
        return textRow(rows, entry.word + "\n" + entry.reading);
    }

    private LinearLayout textRow(LinearLayout rows, String text) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(s.dp(60));
        TextView label = left(text, 16, s.ink());
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(0, s.dp(8), 0, s.dp(8));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        rows.addView(row, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }

    private void action(LinearLayout row, String label, int color, View.OnClickListener listener) {
        TextView button = s.text(label, 15, color);
        button.setOnClickListener(listener);
        button.setMinHeight(s.dp(48));
        button.setIncludeFontPadding(true);
        button.setMaxWidth(s.dp(100));
        button.setMinWidth(s.dp(58));
        row.addView(button, WRAP_CONTENT, WRAP_CONTENT);
    }

    private EditText field(LinearLayout rows, String hint) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setSingleLine();
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26)
            input.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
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
        EditText sound = field(content, "拼音，如 liu a tan");
        sound.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        TextView help = note(content, "音节之间用空格隔开。拼音留空时，点保存可自动填入，再核对读音。");
        if (entry != null) {
            word.setText(entry.word);
            word.setSelection(word.length());
            sound.setText(entry.reading);
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(index < 0 ? "新增词语" : "编辑词语").setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.show();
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
                    help.setText("已填入拼音，请核对或修改后再点保存。");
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
                    sound.setError("拼音音节无效，请用空格分隔。纯汉字词每字一个音节。");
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
        TextView count = s.text(title, 17, s.ink());
        count.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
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
            LinearLayout row = new LinearLayout(this);
            TextView text = s.text(phrases.text(i), 16, s.ink());
            text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            text.setPadding(0, s.dp(8), 0, s.dp(8));
            text.setOnClickListener(v -> editPhrase(index));
            row.addView(text, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            TextView edit = s.text("编辑", 15, s.accent());
            edit.setOnClickListener(v -> editPhrase(index));
            edit.setMinHeight(s.dp(48));
            row.addView(edit, s.dp(62), WRAP_CONTENT);
            TextView remove = s.text("删除", 15, s.muted());
            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("删除这条常用语？").setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> {
                        phrases.delete(index);
                        renderPhrases();
                    }).show());
            remove.setMinHeight(s.dp(48));
            row.addView(remove, s.dp(62), WRAP_CONTENT);
            row.setMinimumHeight(s.dp(60));
            row.setGravity(Gravity.CENTER_VERTICAL);
            phraseRows.addView(row, MATCH_PARENT, WRAP_CONTENT);
        }
    }

    private void editPhrase(int index) {
        EditText field = new EditText(this);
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
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(index < 0 ? "新增常用语" : "编辑常用语")
                .setView(content)
                .setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.show();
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
        TextView v = s.text(text, 17, fg);
        v.setBackground(s.key(bg, 15));
        v.setIncludeFontPadding(true);
        v.setMinHeight(s.dp(56));
        return v;
    }

    private void add(View view, int space) {
        int max = getResources().getDisplayMetrics().widthPixels - s.dp(36);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(Math.min(max, s.dp(400)), WRAP_CONTENT);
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
