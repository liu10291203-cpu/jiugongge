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
    static final String OVERVIEW =
            "点 1 分词，长按 1 输入 1。点 0 输入 0。长按九键 2–9，左右滑选大写字母、数字或小写字母，默认选数字。滑出选择带上下边界松手取消。\n"
            + "拼音时选小写锁定一个字母，选大写或数字会转换整串。大写和数字状态下点键续写，选小写只加一个字母。点候选或按空格上屏原文，上屏后退格只删一个字符。\n"
            + "点 123 进数字页，可直输数字、小数点和半角冒号。左列直接点 +、−、×、÷，上下滑动找更多运算符。电话框可直接点 *、#、+、-。点「返回」回原页。\n"
            + "中文页左列上下滑动找标点或音节。没在拼字时，长按左列的「 或 『 输入成对括号（）或【】，长按 」 或 』 输入右括号。\n"
            + "没在拼字时，左右滑动空格移动光标。\n"
            + "用超级简拼，按 64 可选「你好」。\n"
            + "横滑查看已输拼音，点拼音改切分。点候选或按空格选词后，在同一输入框原位置立即按退格恢复拼音。移动光标、改变选区或无法确认位置时只做普通退格。\n"
            + "长按候选词会打开菜单，再点「置顶」「取消置顶」或「隐藏此词」。★ 和隐藏只对当前编码生效。可在引导页恢复隐藏的词。\n"
            + "英文页长按字母，滑选大写、角标或小写，松手直接输入，Shift 状态不变。\n"
            + "英文页双击 Shift 锁定大写，再点解除。普通文本框从中文页点「中/英」进入临时英文，输入字母后按空格回中文。地址、网址等直输框不会自动返回。\n"
            + "符号页「最近使用」只收录普通文本框中从符号页成功输入的符号。直输框不显示旧项，也不记录。\n"
            + "空闲时，在键盘顶栏打开剪贴板或常用语。工具菜单可分别清除剪贴板历史和最近符号。";
    private Style s;
    private LinearLayout page;
    private TextView enable, status;
    private LinearLayout phraseRows, wordRows, hiddenRows;
    private PersonalWords personal;
    private SharedPreferences candidates;
    private final SharedPreferences.OnSharedPreferenceChangeListener hiddenChanged = (prefs, key) -> {
        if (PersonalWords.HIDDEN.equals(key)) renderHidden();
    };
    private PersonalWords.Readings readings;
    private LocalTexts.Phrases phrases;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        s = new Style(this);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER);
        page.setPadding(s.dp(26), s.dp(36), s.dp(26), s.dp(36));
        scroll.addView(page, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.mark);
        page.addView(icon, s.dp(76), s.dp(76));
        add(s.text(getString(R.string.app_name), 28, s.ink()), 20);
        status = s.text("", 15, s.muted());
        add(status, 9);
        enable = button("1　启用输入法", s.accent(), s.onAccent());
        enable.setOnClickListener(v -> {
            try { startActivity(new Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)); }
            catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
        });
        add(enable, 38);
        TextView pick = button("2　切换到九宫格", s.guideSecondary(), s.accent());
        pick.setOnClickListener(v -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        add(pick, 12);
        TextView note = s.text("在系统设置中打开「九宫格输入法」，再返回这里切换。键盘右上角的「收起」可隐藏键盘。"
                + "\n点「符号」进入符号页。点联想词可接着输入。", 15, s.muted());
        note.setGravity(Gravity.START);
        note.setLineSpacing(s.dp(4),1);
        add(note, 22);
        add(s.text("功能速览", 18, s.ink()), 22);
        TextView overview = s.text(OVERVIEW, 15, s.muted());
        overview.setGravity(Gravity.START);
        overview.setLineSpacing(s.dp(4), 1);
        add(overview, 10);
        Switch autoUpper = new Switch(this);
        autoUpper.setText("句首自动大写");
        autoUpper.setTextSize(15);
        autoUpper.setTextColor(s.ink());
        autoUpper.setChecked(getSharedPreferences("settings", MODE_PRIVATE)
                .getBoolean("auto_upper", true));
        autoUpper.setOnCheckedChangeListener((button, checked) ->
                getSharedPreferences("settings", MODE_PRIVATE).edit()
                        .putBoolean("auto_upper", checked).apply());
        add(autoUpper, 8);
        TextView privacy = s.text("剪贴板只在普通文本框输入且键盘可见时收录新复制的文字，跳过系统标记为敏感的内容。本机最多保留 20 条，未置顶的记录满 24 小时清除。", 14, s.muted());
        privacy.setGravity(Gravity.START);
        add(privacy, 12);
        phrases = new LocalTexts.Phrases(getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE));
        phraseRows = new LinearLayout(this);
        phraseRows.setOrientation(LinearLayout.VERTICAL);
        add(phraseRows, 24);
        renderPhrases();
        candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        personal = new PersonalWords(candidates);
        wordRows = section();
        hiddenRows = section();
        renderWords();
        add(s.text("版本 0.1.36  ·  37", 13, s.muted()), 36);
        setContentView(scroll);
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
        header.addView(title, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        if (create) {
            TextView plus = button("新增", s.guideSecondary(), s.accent());
            plus.setOnClickListener(v -> editWord(-1, null));
            header.addView(plus, s.dp(76), MATCH_PARENT);
        }
        rows.addView(header, MATCH_PARENT, s.dp(48));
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
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(s.dp(60));
        TextView label = s.text(entry.word + "\n" + entry.reading, 16, s.ink());
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(0, s.dp(8), 0, s.dp(8));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        rows.addView(row, MATCH_PARENT, WRAP_CONTENT);
        return row;
    }

    private void action(LinearLayout row, String label, int color, View.OnClickListener listener) {
        TextView button = s.text(label, 15, color);
        button.setOnClickListener(listener);
        row.addView(button, s.dp(54), s.dp(48));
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
                default:
                    sound.requestFocus();
                    sound.setError(result.status == PersonalWords.Status.NEED_READING
                            ? "无法自动注音，请手动填写拼音" : "拼音音节无效，请用空格分隔");
            }
        });
    }

    private void renderPhrases() {
        phraseRows.removeAllViews();
        LinearLayout header = new LinearLayout(this);
        String title = "常用语  " + phrases.size() + " / " + LocalTexts.Phrases.LIMIT;
        TextView count = s.text(title, 17, s.ink());
        count.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        header.addView(count, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        TextView create = button("新增", s.guideSecondary(), s.accent());
        boolean room = phrases.size() < LocalTexts.Phrases.LIMIT;
        create.setEnabled(room);
        create.setAlpha(room ? 1f : 0.5f);
        create.setOnClickListener(v -> editPhrase(-1));
        header.addView(create, s.dp(76), MATCH_PARENT);
        phraseRows.addView(header, MATCH_PARENT, s.dp(48));

        for (int i = 0; i < phrases.size(); i++) {
            int index = i;
            LinearLayout row = new LinearLayout(this);
            TextView text = s.text(phrases.text(i), 16, s.ink());
            text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            text.setMaxLines(2);
            text.setEllipsize(android.text.TextUtils.TruncateAt.END);
            text.setOnClickListener(v -> editPhrase(index));
            row.addView(text, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
            TextView edit = s.text("编辑", 15, s.accent());
            edit.setOnClickListener(v -> editPhrase(index));
            row.addView(edit, s.dp(54), MATCH_PARENT);
            TextView remove = s.text("删除", 15, s.muted());
            remove.setOnClickListener(v -> new AlertDialog.Builder(this)
                    .setTitle("删除这条常用语？").setNegativeButton("取消", null)
                    .setPositiveButton("删除", (dialog, which) -> {
                        phrases.delete(index);
                        renderPhrases();
                    }).show());
            row.addView(remove, s.dp(54), MATCH_PARENT);
            phraseRows.addView(row, MATCH_PARENT, s.dp(60));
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
        v.setMinHeight(s.dp(56));
        return v;
    }

    private void add(View view, int space) {
        int max = getResources().getDisplayMetrics().widthPixels - s.dp(52);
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
        renderHidden();
        boolean on = false;
        for (InputMethodInfo info : getSystemService(InputMethodManager.class).getEnabledInputMethodList())
            if (getPackageName().equals(info.getPackageName())) on = true;
        status.setText(on ? "已启用，可在系统列表中切换" : "离线九键拼音  ·  尚未启用");
        enable.setText(on ? "管理已启用的输入法" : "1　启用输入法");
    }
}
