package app.jiugong.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.inputmethod.*;
import android.widget.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.File;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.*;

public final class GuideActivity extends Activity {
    static final String EXTRA_SYMBOL_TAB = "symbol_tab";
    private static final int SYMBOL_TAB_CHINESE = 0;
    private static final int SYMBOL_TAB_NUMBER = 1;
    private static final int TITLE_SP = 20;
    private static final int HEADING_SP = 17;
    private static final int BODY_SP = 16;
    private static final int SECONDARY_SP = 14;
    private static final String SETTINGS_HELP =
            "启用与切换\n"
            + "在系统设置中打开「九宫格输入法」，再返回这里切换。\n\n"
            + "词频学习\n"
            + "默认开启，只存本机。保存词、读音或按键串、聚合权重、活跃日和相邻两词的搭配，不保存逐次输入流水；独立按键流水可在日志页关闭、清空或单独导出。同次上屏的中文整段计一次，选段和预览不计。上屏 4 秒未回删或继续输入下一词才计次。\n"
            + "分段造词 10 分钟内只计一次，草稿 14 天过期。快速删光、重敲同码改选才降权；手动选回可恢复。久不用的学习记录逐渐淡出。\n"
            + "整句学习最多 64 字、96 键。超过 64 字仍可上屏，整句不计次。全拼点选非首选词也能学习。把一串全拼分段选完还可自动造词。自动造词最多 6 字，至少点选一次，末段可用空格，标点带出的末段不算。\n"
            + "在拼音栏按「确认」成功输入 2–32 个小写英文字母就记一次，包括 nihao 和选字后的剩余字母。点选英文词不计次。\n"
            + "直输框和禁止学习的输入框不记录、不显示学习词。关闭后暂停记录和排序，保留已学词。删除后可重新学习。\n"
            + "在「学到了什么」按词或拼音查找，删除词也会删除相关搭配。可一键清空全部已学词。\n\n"
            + "学习词靠前\n"
            + "中英文默认满 1 次生效，可在「词频学习」里改为 1–10 次，已学词也按新次数判断。\n"
            + "中文按九键数字串匹配，分词不同也能命中。英文按完整键位匹配。同一按键串下，单字、词、整句、造词、已生效的搭配和已学英文一起排序。\n"
            + "置顶优先。短输入时，达标词全部排在未学候选前，按次数从高到低排列。次数相同先看有效权重，再看最近使用。误选降权的词会让位。连续输入 14–56 键全拼时，已学整句和词典精确首选优先。整句胜出后，学过的开头单字仍可在后面的候选中选择。\n"
            + "关闭「学习词靠前」会暂停靠前和补入，继续计数。\n\n"
            + "我的词语\n"
            + "输入完整拼音时优先显示在未学候选中，简拼请展开候选查看。只保存你主动添加的词。\n"
            + "音节之间用空格隔开，如 liu a tan。纯汉字词每字一个音节。\n"
            + "拼音留空时，点保存可自动填入，核对或修改读音后再点保存。\n\n"
            + "本机隐私\n"
            + "离线运行，仅震动权限。学习默认开启，可关闭，只存本机，不保存逐次输入流水；独立按键流水默认开启，可关闭，仅普通文本框记录并滚动保留 7 天、最多 5 MB，直输和终端不记内容，不进备份，导出前会提示含输入内容。普通诊断日志不记输入内容；手动打开详细诊断后，普通文本框会记录按键串和候选文字。";
    private static final String CLIPBOARD_INFO =
            "在普通文本框里，键盘可见时复制的纯文本都会收录，包括标为敏感的内容。"
            + "网页、网址、邮箱和禁用个性化学习的文本框也可收录，密码、终端和直输框不收录。打开键盘或剪贴板面板时，会补收系统剪贴板当前的文字。清空历史后只收新复制的文字，不清除系统剪贴板。\n"
            + "每条最多 1 万字，最多保留 100 条，不过期。新复制、点用或编辑保存后移到最前，满了移除末条。\n"
            + "历史只存本机。点文字输入全文。长按条目可编辑或删除，删除需要再次确认。\n"
            + "长按条目点「智能提取」，可在本机识别取件码、验证码、链接、手机号和快递单号。点一项只输入该结果。未识别到内容时会提示。\n"
            + "验证码直接显示原文。请留意旁观者，点「智能提取」可单独输入验证码。\n"
            + "在面板里编辑，保存只改原条目，取消放弃改动。要清空历史，请在工具菜单点「清除剪贴板历史」并确认。";
    static final String OVERVIEW =
            "打字更快\n"
            + "点 1 分词，长按 1 输入 1 → 分开音节或输入数字。\n"
            + "按 64 → 用超级简拼选「你好」。\n"
            + "横滑拼音 → 查看已输拼音。\n"
            + "点拼音 → 改切分。\n"
            + "一次选完直接上屏。分段时点候选或按空格选词。还有拼音时，已选的部分先留在候选栏，按退格可退回上一段重选。选完最后一段，整句自动上屏。输入标点会用首选词补齐余下的拼音，再输入标点。\n"
            + "拼音选词上屏后，横滑候选栏可选常用标点和 8 个 emoji，点 × 收起。继续打字时自动收起，直输框不显示。可在「输入设置」关闭默认开启的「标点和 emoji 联想」。\n"
            + "还有拼音时，按回车键「确认」输入栏里剩下的字母，保留大小写，自动去掉分隔符。已选的汉字保留。松开再按才换行、发送或搜索。\n"
            + "按 86536，在左列依次点 t、o、ken，按「确认」输入 token。按 94374486536，先选 zhe、shi，点「这是」，再同样操作就能输入这是token。\n"
            + "「全拼长句补充候选」和「拼装候选智能排序」默认开启。连续输入较长的全拼时，展开栏里的整句也能排到首位，顶部拼音跟随首选。关闭智能排序后，整句仍可补在第三位。\n"
            + "「输入设置」里的「九键英文候选」默认开启。按 277 可选 app，按 4355 可补全 hello。优先显示已打全的词，长词接近打完才补全。空格输入首选。关闭后不再显示词库英文和已学英文。\n"
            + "开启词频学习后，默认设置下，用「确认」输入 token 满 1 次，再按 86536 可点选 token。\n"
            + "左列可逐个选小写或大写字母。如果点小写字母只改了第一个声母，长按该字母锁定，再选下一位。\n"
            + "左列小写和大写字母之间显示当前键的数字。点数字锁定这一位，按「确认」原样输入，也可继续打拼音，选词时一起输入。\n"
            + "点关联字 → 接着输入。有关联字时，按退格或重输只收起关联字，再退格删字。\n"
            + "无关联字时，「删错恢复拼音」默认开启。选词后在同一输入框原位置立即按退格恢复拼音，关掉则直接删字。\n"
            + "移动光标、改变选区或无法确认位置 → 无关联字时只做普通退格。\n"
            + "开启词频学习后，一串全拼分段选完也能学整词。至少点选一段，最后可按空格。\n"
            + "单字和整词达到生效次数后，按相同数字串可靠前。例如打 94 显示 yi 时，学过的「字」也可靠前。可在「词频学习」调整生效次数或关闭靠前。\n"
            + "点顶栏的剪贴板、常用语或选择 → 连续操作，再点同一图标回键盘。\n"
            + "长按顶栏图标打开工具库。点加号添加，点减号移除，长按左右拖动排序，点勾返回。可在「输入设置」里隐藏入口或调整全部图标顺序。\n"
            + "在常用语面板点「新增常用语」，长按条目可编辑、上移、下移或删除。可连续移动，删除需要再次确认。正文可换行，缩写选填。编辑时可从剪贴板或常用语连续插入，取消或收起键盘会放弃草稿。\n"
            + "打开选择工具 → 点圆盘中心「选择」，用方向键或句首、句尾选字，再点中心保留选区。\n"
            + "打开工具菜单 → 分别清除剪贴板历史和最近符号。\n"
            + "点「收起」 → 隐藏键盘。\n\n"
            + "剪贴板\n"
            + CLIPBOARD_INFO + "\n\n"
            + "输入字母和数字\n"
            + "点 0 → 输入 0。\n"
            + "长按九键 2–9，左右滑 → 选大写字母、数字或小写字母，默认选数字。\n"
            + "按键附近也能横滑。向上滑远离选择带或向下滑远离按键，高亮消失后松手 → 取消选择。滑回可继续选。\n"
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
            + "点候选栏右侧箭头展开。单字、词和长句按宽度自动换行，常用语单独成行。\n"
            + "上下滑动可找更多候选。点左侧音节可缩小范围，右下角可退格。\n\n"
            + "改候选\n"
            + "长按候选词会打开菜单 → 点「置顶」「取消置顶」或「隐藏此词」。\n"
            + "有两种写法的英文词可分别置顶或隐藏。仅靠学习出现的英文词只能隐藏，恢复后可重学。\n"
            + "置顶 ★ 或隐藏 → 只对当前编码生效。\n"
            + "打开「我的词语」 → 「已隐藏的词」 → 逐条恢复。\n"
            + "在「我的词语」 → 「置顶的词」里取消置顶 → 移除该词在所有编码下的置顶。\n\n"
            + "标记问题和导出日志\n"
            + "在菜单点「标记问题」，看到「已标记问题」就记好了。长按顶栏图标进工具库，可把它加到顶栏。\n"
            + "要复现选词问题，可先在「日志与诊断」打开详细诊断。复现后点「导出日志」，只分享给信任的人。\n\n"
            + "忘记学习\n"
            + "在候选栏或展开列表中长按已学过的词，点「忘记学习」。会删除这个词各个读音的词频、同名整句、自动造词、相关搭配和误选降权记录，立即重新排序。置顶和自定义词保留，以后再选还能重新学习。\n\n"
            + "移动光标\n"
            + "没在拼字时左右滑动空格 → 移动光标。\n"
            + "上滑退格键清空全部正文和正在拼写的内容，下滑一次全部恢复。点删或长按连删也可逐次下滑撤回。切换输入框或关闭键盘后撤回记录清空。";
    private static final String DATA_INFO =
            "全部本地保存\n"
            + "输入法没有网络权限，不会主动上传数据。导出备份或分享日志时，文件去哪里由你选择。\n\n"
            + "学习数据\n"
            + "开启词频学习后，输入法在本机私有目录保存学过的词或整句、读音或按键串、次数、排序权重和活跃日期。还会记下分段学到的新词、相邻两词的搭配和误选后降低的排名。学习记录不含应用名，也不保存逐次输入流水；独立按键流水单独管理。\n\n"
            + "日志与诊断\n"
            + "普通日志记按键和候选计算耗时、切页、退格、长按、删除手势、问题标记和崩溃位置，不记按键串、候选文字或上屏内容。两档日志都包含设备厂商和型号、Android 版本、输入法版本和部分设置。\n"
            + "手动打开详细诊断后，普通文本框还会记录按键串、候选数量和前 20 项候选文字、选中名次及选后删除情况。密码、直输、网页和禁止个性化学习的输入框只记耗时。详细诊断最长开启 24 小时，生成导出文件后自动关闭。关闭不会删除已有日志。\n"
            + "日志留在本机，最多保留 7 天，合计不超过 5 MiB。旧版详细日志可能含有输入的文字，请谨慎分享。\n\n"
            + "剪贴板和常用语\n"
            + "两者分别保存在本机应用的私有存储中。剪贴板历史最多 100 条，每条最多 1 万字，不自动过期。常用语最多 100 条，每条最多 500 个字符，可另存 2 到 8 个字母的缩写。\n\n"
            + "备份\n"
            + "在「备份」点「导出备份」，可带走学习记录、我的词语、隐藏词、置顶词、输入设置和常用语。剪贴板历史需要在导出前单独勾选。学习草稿、权重过低的记录、日志、详细诊断开关和截止时间、最近使用符号不会放进备份。导入时会与本机数据合并。\n\n"
            + "清空和导出\n"
            + "在「词频学习」点「清空全部已学词」。只想忘记一个词，可长按候选点「忘记学习」。常用语和我的词语可在各自页面逐条删除。\n"
            + "在键盘工具菜单里点「清除剪贴板历史」或「清除最近符号」。\n"
            + "在「日志与诊断」点「导出日志」生成临时文件，选择分享给谁。点「清空日志」会删除本机日志和临时分享文件。已另存或发给别人的副本不受影响。";
    private static final String VERSION = "版本 0.1.89  ·  90";
    private enum Screen {
        HOME(""), SETUP("启用与切换"), INPUT("输入设置"), LOGS("日志与诊断"), DATA("数据说明"), LEARNING("词频学习"), PHRASES("常用语"),
        WORDS("我的词语"), HIDDEN("已隐藏的词"), PINS("置顶的词"), LEXICON("分类词库"),
        SYMBOLS("侧边栏符号"), BACKUP("备份"), TIPS("使用说明"), ABOUT("帮助与关于");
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
    private LexiconPanel lexiconPanel;
    private Screen current = Screen.HOME;
    private int symbolTab = SYMBOL_TAB_CHINESE;
    private SymbolColumn.Editor symbolEditor;
    private LinearLayout symbolRows;
    private LinearLayout symbolUndoBar;
    private TextView symbolCount;
    private final Handler symbolHandler = new Handler();
    private final Runnable undoExpiry = this::clearSymbolUndo;
    private boolean symbolEditing;
    private SymbolDrag symbolDrag;
    private AlertDialog symbolDialog;
    private GuideStatus status;
    private PersonalWords personal;
    private CandidatePins pins;
    private SharedPreferences candidates, settings;
    private final SharedPreferences.OnSharedPreferenceChangeListener hiddenChanged = (prefs, key) -> {
        if (learningPanel != null) learningPanel.refresh();
        else if (lexiconPanel != null) lexiconPanel.refreshCounts();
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
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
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
        root.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        symbolUndoBar = new LinearLayout(this);
        symbolUndoBar.setGravity(Gravity.CENTER_VERTICAL);
        symbolUndoBar.setPadding(s.dp(14), 0, s.dp(8), 0);
        symbolUndoBar.setBackground(s.key(s.guideSecondary(), 12));
        symbolUndoBar.setVisibility(View.GONE);
        root.addView(symbolUndoBar, MATCH_PARENT, WRAP_CONTENT);
        candidates = getSharedPreferences("candidate_pins", MODE_PRIVATE);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        personal = new PersonalWords(candidates);
        pins = new CandidatePins(candidates);
        if (saved != null) {
            current = Screen.valueOf(saved.getString("screen", Screen.HOME.name()));
            symbolTab = validSymbolTab(saved.getInt(EXTRA_SYMBOL_TAB, SYMBOL_TAB_CHINESE));
        } else if (Intent.ACTION_APPLICATION_PREFERENCES.equals(getIntent().getAction())) {
            if (getIntent().hasExtra(EXTRA_SYMBOL_TAB)) {
                current = Screen.SYMBOLS;
                symbolTab = validSymbolTab(getIntent().getIntExtra(EXTRA_SYMBOL_TAB, SYMBOL_TAB_CHINESE));
            } else current = Screen.INPUT;
        }
        setContentView(root);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (Intent.ACTION_APPLICATION_PREFERENCES.equals(intent.getAction())) {
            if (intent.hasExtra(EXTRA_SYMBOL_TAB)) {
                symbolTab = validSymbolTab(intent.getIntExtra(EXTRA_SYMBOL_TAB, SYMBOL_TAB_CHINESE));
                open(Screen.SYMBOLS);
            } else open(Screen.INPUT);
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        cancelSymbolDrag();
        out.putString("screen", current.name());
        out.putInt(EXTRA_SYMBOL_TAB, symbolTab);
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
        symbolHandler.removeCallbacks(detailExpiry);
        cancelSymbolDrag();
        clearSymbolUndo();
        symbolEditor = null;
        if (symbolDialog != null) {
            symbolDialog.dismiss();
            symbolDialog = null;
        }
        releaseLexicon();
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
            if (current == Screen.SYMBOLS) {
                action(bar, "编辑", s.accent(), view -> {
                    if (symbolDrag != null) return;
                    symbolEditing = !symbolEditing;
                    ((TextView) view).setText(symbolEditing ? "完成" : "编辑");
                    renderSymbolRows();
                });
            }
            add(bar, 0);
        }
        switch (current) {
            case HOME: home(); break;
            case SETUP: setup(); break;
            case INPUT: inputSettings(); break;
            case LOGS: logSettings(); break;
            case DATA: dataInfo(); break;
            case PHRASES:
                phrases = new LocalTexts.Phrases(getSharedPreferences(LocalTexts.PHRASES, MODE_PRIVATE));
                phraseRows = section(); renderPhrases(); break;
            case WORDS:
                menu(Screen.HIDDEN, personal.hidden().size() + " 条");
                menu(Screen.PINS, pins.all().size() + " 条");
                wordRows = section();
                renderWords();
                break;
            case HIDDEN: hiddenRows = section(); renderHidden(); break;
            case PINS: pinRows = section(); renderPins(); break;
            case SYMBOLS: renderSymbols(); break;
            case LEARNING: learningPanel = new LearningPanel(); break;
            case LEXICON: lexiconPanel = new LexiconPanel(); break;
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
        boolean top = screen == Screen.SETUP;
        LinearLayout row = menuRow(screen.title, detail, top, screen == Screen.BACKUP);
        row.setOnClickListener(view -> {
            if (screen == Screen.BACKUP) startActivity(new Intent(this, BackupActivity.class));
            else open(screen);
        });
        add(row, top ? 0 : 5);
    }

    private LinearLayout menuRow(String name, String detail, boolean top, boolean stackDetail) {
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
        if (!detail.isEmpty() && (stackDetail || getResources().getConfiguration().fontScale > 1.3f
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
        return row;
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
        toggle(label, flag, () -> flag.read(settings), checked -> flag.save(settings, checked));
    }

    private void toggle(String label, InputSettings.Setting setting, java.util.function.BooleanSupplier read,
                        java.util.function.Consumer<Boolean> save) {
        Switch control = new Switch(this);
        control.setText(label);
        control.setTextSize(HEADING_SP);
        control.setSingleLine(false);
        control.setIncludeFontPadding(true);
        control.setTextColor(s.ink());
        control.setMinHeight(s.dp(56));
        control.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        Runnable refresh = settingRow(setting, control, () -> control.setChecked(read.getAsBoolean()));
        control.setOnCheckedChangeListener((button, checked) -> {
            if (checked == read.getAsBoolean()) return;
            save.accept(checked);
            refresh.run();
        });
    }

    private void home() {
        menu(Screen.SETUP, status.label);
        menu(Screen.INPUT, "");
        menu(Screen.LOGS, "只存本机");
        menu(Screen.DATA, "学习、日志和备份");
        menu(Screen.LEARNING, InputSettings.LEARNING.read(settings) ? "已开启" : "已关闭");
        menu(Screen.PHRASES, "");
        menu(Screen.WORDS, "");
        menu(Screen.LEXICON, "");
        menu(Screen.SYMBOLS, "");
        menu(Screen.BACKUP, ((BackupApplication) getApplication()).reminder.status());
        menu(Screen.ABOUT, "");
    }

    private int validSymbolTab(int tab) {
        return tab == SYMBOL_TAB_NUMBER ? SYMBOL_TAB_NUMBER : SYMBOL_TAB_CHINESE;
    }

    private SymbolColumn symbolColumn() {
        return symbolTab == SYMBOL_TAB_NUMBER ? InputSettings.NUMBER_SYMBOLS : InputSettings.CHINESE_SYMBOLS;
    }

    private void renderSymbols() {
        symbolEditor = symbolColumn().edit(settings);
        symbolEditing = false;

        LinearLayout tabs = new LinearLayout(this);
        tabs.setGravity(Gravity.CENTER_VERTICAL);
        tabs.setWeightSum(2);
        tabs.addView(symbolTab(SYMBOL_TAB_CHINESE, "9键侧边栏"), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        tabs.addView(symbolTab(SYMBOL_TAB_NUMBER, "数字侧边栏"), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        add(tabs, 8);

        symbolCount = left("", HEADING_SP, s.ink());
        add(symbolCount, 12);

        symbolRows = new LinearLayout(this);
        symbolRows.setOrientation(LinearLayout.VERTICAL);
        add(symbolRows, 6);
        TextView add = button("＋添加符号", s.keySurface(), s.accent());
        add.setOnClickListener(v -> {
            if (symbolDrag == null) showSymbolAddPanel();
        });
        add(add, 12);

        TextView reset = button("恢复当前列默认设置", s.keySurface(), s.accent());
        reset.setOnClickListener(v -> {
            if (symbolDrag != null) return;
            symbolDialog = show(dialog("只恢复当前“" + (symbolTab == SYMBOL_TAB_NUMBER ? "数字侧边栏" : "9键侧边栏")
                    + "”，不影响另一列，确定恢复默认吗？")
                    .setNegativeButton("取消", null).setPositiveButton("恢复默认", (d, which) -> {
                        symbolEditor.reset();
                        open(Screen.SYMBOLS);
                        Toast.makeText(this, "已恢复当前列默认设置", Toast.LENGTH_SHORT).show();
                    }));
        });
        add(reset, 18);
        renderSymbolRows();
    }

    private View symbolTab(int tab, String label) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(s.dp(6), s.dp(6), s.dp(6), s.dp(6));
        card.setBackground(s.key(tab == symbolTab ? s.guideSecondary() : s.keySurface(), 14));
        KeyboardPreview preview = new KeyboardPreview(tab == SYMBOL_TAB_NUMBER);
        card.addView(preview, new LinearLayout.LayoutParams(MATCH_PARENT, s.dp(66)));
        TextView title = text(label, HEADING_SP, tab == symbolTab ? s.accent() : s.ink());
        title.setMinHeight(s.dp(48));
        card.addView(title, MATCH_PARENT, WRAP_CONTENT);
        card.setContentDescription(label + (tab == symbolTab ? "，已选中" : ""));
        card.setSelected(tab == symbolTab);
        card.setOnClickListener(v -> {
            if (symbolDrag != null || tab == symbolTab) return;
            symbolTab = tab;
            open(Screen.SYMBOLS);
        });
        return card;
    }

    private void renderSymbolRows() {
        if (symbolRows == null || symbolEditor == null) return;
        symbolRows.removeAllViews();
        symbolCount.setText(symbolColumn().title() + "  " + symbolCapacity());
        for (int i = 0; i < symbolEditor.items.size(); i++) addSymbolRow(i, symbolEditor.items.get(i));
    }

    private void addSymbolRow(int index, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(s.dp(14), 0, 0, 0);
        row.setMinimumHeight(s.dp(56));
        row.setBackground(s.key(s.keySurface(), 10));
        TextView remove = text("×", TITLE_SP, s.danger());
        remove.setContentDescription("删除 " + value);
        remove.setMinWidth(s.dp(52));
        remove.setMinHeight(s.dp(48));
        remove.setVisibility(symbolEditing ? View.VISIBLE : View.GONE);
        remove.setOnClickListener(v -> deleteSymbol(index));
        row.addView(remove, WRAP_CONTENT, MATCH_PARENT);
        TextView label = left(value, BODY_SP, s.ink());
        label.setContentDescription(value + "，第 " + (index + 1) + " 个符号");
        label.setMinHeight(s.dp(48));
        label.setFocusable(true);
        boolean canMoveDown = index + 1 < symbolEditor.items.size();
        label.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                if (index > 0) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, "上移"));
                if (canMoveDown)
                    info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button2, "下移"));
            }

            @Override public boolean performAccessibilityAction(View host, int action, Bundle args) {
                if (action != android.R.id.button1 && action != android.R.id.button2)
                    return super.performAccessibilityAction(host, action, args);
                int destination = action == android.R.id.button1 ? index - 1 : index + 1;
                if (!host.isAttachedToWindow() || symbolDrag != null || !symbolEditor.move(index, destination)) return false;
                renderSymbolRows();
                symbolRows.getChildAt(destination).requestFocus();
                return true;
            }
        });
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView handle = text("⋮⋮", BODY_SP, s.muted());
        handle.setContentDescription("拖动排序 " + value);
        handle.setMinWidth(s.dp(56));
        handle.setMinHeight(s.dp(48));
        handle.setOnTouchListener((v, event) -> symbolHandleTouch(index, row, event));
        row.addView(handle, WRAP_CONTENT, MATCH_PARENT);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        params.topMargin = s.dp(4);
        symbolRows.addView(row, params);
    }

    private void deleteSymbol(int index) {
        if (!symbolEditing || symbolDrag != null || index < 0 || index >= symbolEditor.items.size()) return;
        String error = symbolEditor.deleteAt(index);
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
            return;
        }
        symbolHandler.removeCallbacks(undoExpiry);
        symbolHandler.postDelayed(undoExpiry, 5000);
        renderSymbolRows();
        showSymbolUndoBar();
    }

    private void showSymbolUndoBar() {
        symbolUndoBar.removeAllViews();
        TextView message = left("已删除 " + symbolEditor.pendingDeletes() + " 个符号", SECONDARY_SP, s.ink());
        symbolUndoBar.addView(message, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView undo = text("撤销", HEADING_SP, s.accent());
        undo.setMinHeight(s.dp(48));
        undo.setPadding(s.dp(16), 0, s.dp(16), 0);
        undo.setOnClickListener(v -> undoSymbols());
        symbolUndoBar.addView(undo, WRAP_CONTENT, WRAP_CONTENT);
        symbolUndoBar.setVisibility(View.VISIBLE);
    }

    private void undoSymbols() {
        if (symbolDrag != null || symbolEditor == null || symbolEditor.pendingDeletes() == 0) return;
        int count = symbolEditor.pendingDeletes();
        int restored = symbolEditor.undoDeletes();
        clearSymbolUndo();
        renderSymbolRows();
        Toast.makeText(this, restored == count ? "已撤销删除" : "已满，仅恢复 " + restored + " 个符号", Toast.LENGTH_SHORT).show();
    }

    private void clearSymbolUndo() {
        symbolHandler.removeCallbacks(undoExpiry);
        if (symbolEditor != null) symbolEditor.clearUndo();
        symbolUndoBar.setVisibility(View.GONE);
    }

    private String symbolCapacity() {
        int count = symbolEditor.items.size();
        return count + " / " + SymbolColumn.LIMIT + (count >= SymbolColumn.LIMIT ? "  已满，请先删一个" : "");
    }

    private void showSymbolAddPanel() {
        final SymbolColumn.Editor editor = symbolEditor;
        int initialCount = editor.items.size();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(s.dp(12), s.dp(4), s.dp(12), 0);
        TextView hint = left(symbolCapacity(), SECONDARY_SP, s.muted());
        content.addView(hint, MATCH_PARENT, WRAP_CONTENT);
        HorizontalScrollView categoryScroll = new HorizontalScrollView(this);
        categoryScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout categories = new LinearLayout(this);
        categories.setPadding(0, s.dp(6), 0, s.dp(6));
        categoryScroll.addView(categories, WRAP_CONTENT, WRAP_CONTENT);
        content.addView(categoryScroll, MATCH_PARENT, WRAP_CONTENT);
        GridView grid = new GridView(this);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(s.dp(52));
        grid.setHorizontalSpacing(s.dp(4));
        grid.setVerticalSpacing(s.dp(4));
        content.addView(grid, new LinearLayout.LayoutParams(MATCH_PARENT, s.dp(300), 1));
        class Choices extends BaseAdapter {
            List<String> values;
            @Override public int getCount() { return values.size(); }
            @Override public String getItem(int position) { return values.get(position); }
            @Override public long getItemId(int position) { return position; }
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                String value = getItem(position);
                boolean exists = editor.items.contains(value);
                TextView cell = recycled == null ? text("", BODY_SP, s.ink()) : (TextView) recycled;
                cell.setText(value);
                cell.setTextColor(exists ? s.muted() : s.ink());
                cell.setBackground(s.key(exists ? s.guideSecondary() : s.keySurface(), 8));
                cell.setContentDescription((exists ? "已添加 " : "添加 ") + value);
                cell.setMinHeight(s.dp(52));
                return cell;
            }
        }
        Choices choices = new Choices();
        for (String name : editor.categories()) {
            TextView tab = text(name, SECONDARY_SP, s.ink());
            tab.setBackground(s.key(s.keySurface(), 8));
            tab.setPadding(s.dp(14), 0, s.dp(14), 0);
            tab.setMinWidth(s.dp(48));
            tab.setMinHeight(s.dp(48));
            LinearLayout.LayoutParams tabParams = new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            tabParams.rightMargin = s.dp(6);
            categories.addView(tab, tabParams);
            tab.setOnClickListener(v -> {
                for (int index = 0; index < categories.getChildCount(); index++) {
                    TextView button = (TextView) categories.getChildAt(index);
                    button.setSelected(button == tab);
                    button.setTextColor(button == tab ? s.accent() : s.ink());
                }
                choices.values = editor.grid(name);
                grid.setAdapter(choices);
            });
        }
        categories.getChildAt(0).performClick();
        grid.setOnItemClickListener((parent, view, position, id) -> {
            String value = choices.getItem(position);
            String error = editor.add(value);
            if (error == null) {
                hint.setText(symbolCapacity());
                choices.notifyDataSetChanged();
                renderSymbolRows();
                if (editor.items.size() == SymbolColumn.LIMIT) error = symbolCapacity();
            }
            if (error != null) Toast.makeText(this, error, Toast.LENGTH_SHORT).show();
        });
        symbolDialog = show(dialog("添加符号").setView(content).setNegativeButton("完成", null));
        symbolDialog.setOnDismissListener(closed -> {
            if (symbolDialog == closed) symbolDialog = null;
            if (editor == symbolEditor && editor.items.size() > initialCount)
                symbolRows.post(() -> {
                    if (editor != symbolEditor) return;
                    View last = symbolRows.getChildAt(symbolRows.getChildCount() - 1);
                    Rect bounds = new Rect();
                    last.getDrawingRect(bounds);
                    last.requestRectangleOnScreen(bounds, true);
                });
        });
    }

    private boolean symbolHandleTouch(int index, View row, MotionEvent event) {
        if (symbolDrag != null && symbolDrag.row != row) return true;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (symbolDrag != null || row.getParent() != symbolRows) return false;
                symbolDrag = new SymbolDrag(index, row, event.getRawY());
                symbolRows.requestDisallowInterceptTouchEvent(true);
                row.setElevation(s.dp(5));
                return true;
            case MotionEvent.ACTION_MOVE:
                if (symbolDrag != null) symbolDrag.update(event.getRawY());
                return true;
            case MotionEvent.ACTION_UP:
                SymbolDrag drag = symbolDrag;
                if (drag != null) {
                    drag.update(event.getRawY());
                    cancelSymbolDrag();
                    if (symbolEditor.move(drag.original, drag.target)) renderSymbolRows();
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cancelSymbolDrag();
                return true;
            default:
                return true;
        }
    }

    private void cancelSymbolDrag() {
        if (symbolDrag == null) return;
        scroll.removeCallbacks(symbolDrag);
        symbolDrag.row.setElevation(0);
        symbolDrag = null;
        symbolRows.requestDisallowInterceptTouchEvent(false);
        for (int index = 0; index < symbolRows.getChildCount(); index++)
            symbolRows.getChildAt(index).setTranslationY(0);
    }

    private final class SymbolDrag implements Runnable {
        final int original;
        int target;
        final View row;
        final int[] location = new int[2];
        final float grabOffset;
        float fingerY;
        int step;
        boolean scheduled;

        SymbolDrag(int original, View row, float startY) {
            this.original = original;
            this.target = original;
            this.row = row;
            row.getLocationOnScreen(location);
            grabOffset = startY - location[1];
        }

        void update(float rawY) {
            fingerY = rawY;
            symbolRows.getLocationOnScreen(location);
            float top = rawY - grabOffset - location[1];
            int firstTop = symbolRows.getChildAt(0).getTop();
            int lastTop = symbolRows.getHeight() - row.getHeight();
            row.setTranslationY(Math.max(firstTop, Math.min(top, lastTop)) - row.getTop());
            float center = top + row.getHeight() / 2f;
            target = original;
            for (int index = 0; index < symbolRows.getChildCount(); index++) {
                View child = symbolRows.getChildAt(index);
                if (index < original && center <= child.getBottom()) {
                    target = index;
                    break;
                }
                if (index > original && center >= child.getTop()) target = index;
            }
            int gap = row.getHeight() + ((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin;
            for (int index = 0; index < symbolRows.getChildCount(); index++) {
                if (index == original) continue;
                int shift = index >= target && index < original ? gap : index <= target && index > original ? -gap : 0;
                symbolRows.getChildAt(index).setTranslationY(shift);
            }
            scroll.getLocationOnScreen(location);
            int edge = Math.min(s.dp(72), scroll.getHeight() / 4);
            step = rawY < location[1] + edge && top > firstTop ? -s.dp(8)
                    : rawY > location[1] + scroll.getHeight() - edge && top < lastTop ? s.dp(8) : 0;
            if (!scheduled && step != 0 && scroll.canScrollVertically(step)) {
                scheduled = true;
                scroll.postOnAnimation(this);
            }
        }

        @Override public void run() {
            scheduled = false;
            if (symbolDrag != this || step == 0) return;
            scroll.scrollBy(0, step);
            update(fingerY);
        }
    }

    private final class KeyboardPreview extends View {
        private final boolean number;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        KeyboardPreview(boolean number) {
            super(GuideActivity.this);
            this.number = number;
            setContentDescription(number ? "数字键盘缩略图，左列高亮" : "九键键盘缩略图，左列高亮");
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight(), pad = s.dp(4);
            paint.setColor(s.panel());
            canvas.drawRoundRect(pad, pad, w - pad, h - pad, s.dp(8), s.dp(8), paint);
            float left = w * .16f, top = s.dp(10), bottom = h - s.dp(10);
            float row = (bottom - top) / 4f;
            paint.setColor(s.accent());
            for (int i = 0; i < 4; i++)
                canvas.drawRoundRect(pad * 2, top + i * row, left - pad, top + (i + 1) * row - pad,
                        s.dp(3), s.dp(3), paint);
            paint.setColor(s.muted());
            int columns = number ? 4 : 3;
            float cell = (w - left - s.dp(14)) / columns;
            float keyHeight = (bottom - top) / columns;
            for (int line = 0; line < columns; line++) for (int column = 0; column < columns; column++)
                canvas.drawRoundRect(left + s.dp(5) + column * cell, top + line * keyHeight,
                        left + s.dp(5) + (column + 1) * cell - pad, top + (line + 1) * keyHeight - pad,
                        s.dp(3), s.dp(3), paint);
        }
    }

    private void inputSettings() {
        sizeMenu("键盘行高", InputSettings.ROW_HEIGHT, null);
        sizeMenu("候选栏高度", InputSettings.CANDIDATE_HEIGHT, "拼音行和候选词行的合计高度，单位为 dp。");
        sizeMenu("候选字号", InputSettings.CANDIDATE_SIZE, null);
        vibrationRow();
        sizeMenu("强档振幅", InputSettings.STRONG_AMPLITUDE,
                "仅按键震动选「强」时生效。数值越大震动越强，默认 255。设备不支持调节时使用系统振幅。");
        toggle("按键声音", InputSettings.SOUND);
        TextView layout = button("布局编辑", s.keySurface(), s.accent());
        layout.setOnClickListener(view -> startActivity(new Intent(this, LayoutEditorActivity.class)));
        add(layout, 10);
        TextView toolbar = button("自定义工具栏", s.keySurface(), s.accent());
        toolbar.setOnClickListener(view -> show(dialog("自定义工具栏").setView(new ToolbarEditor(s, settings))
                .setPositiveButton("完成", null)));
        add(toolbar, 10);
        toggle("句首自动大写", InputSettings.UPPER);
        toggle("九键英文候选", InputSettings.ENGLISH);
        toggle("全拼长句补充候选", InputSettings.BEAM);
        toggle("拼装候选智能排序", InputSettings.NEURAL);
        add(left(Calibration.report(settings), SECONDARY_SP, s.muted()), 6);
        if (Calibration.qualified(settings)) toggle("使用已验证的曝光校准", InputSettings.CALIBRATED);
        confirm("重置校准并恢复原排序", () -> Calibration.reset(settings));
        toggle("删错恢复拼音", InputSettings.RESTORE_PINYIN);
        toggle("删除键上下滑", InputSettings.DELETE_SWIPE);
        toggle("算式自动计算", InputSettings.AUTO_CALCULATE);
        toggle("标点和 emoji 联想", InputSettings.QUICK_SYMBOLS);
        TextView reset = button("恢复全部默认设置", s.keySurface(), s.accent());
        DialogInterface.OnClickListener answer = (dialog, which) -> {
            if (InputSettings.resetAll(settings, which == DialogInterface.BUTTON_POSITIVE)) {
                render();
                Toast.makeText(this, "已恢复默认设置", Toast.LENGTH_SHORT).show();
            }
        };
        reset.setOnClickListener(view -> show(dialog("恢复全部默认设置，包括9键和数字两列侧边栏符号、四页键盘布局及工具栏，关闭详细诊断，保留日志、词语和剪贴板等数据。确定恢复吗？")
                .setNegativeButton("取消", answer).setPositiveButton("恢复默认", answer)));
        add(reset, 22);
    }

    private boolean logBusy;
    private Runnable pendingLogShare;
    private final Runnable detailExpiry = () -> {
        if (current == Screen.LOGS && !isFinishing() && !isDestroyed()) render();
    };

    private void scheduleDetailExpiry(DiagnosticLog log) {
        symbolHandler.removeCallbacks(detailExpiry);
        long until = log.detailedUntil();
        if (until > 0) symbolHandler.postDelayed(detailExpiry, Math.max(1, until - System.currentTimeMillis()));
    }

    private void logSettings() {
        BackupApplication app = (BackupApplication) getApplication();
        DiagnosticLog log = app.logs;
        InputTrace trace = app.inputTrace;
        group("日志与诊断");
        add(left(RankingStats.report(settings), BODY_SP, s.ink()), 8);
        add(left("组合记忆开启时比较新旧首选。按实际选词对账，选后删除单列。只保存次数，导入后重新统计。", SECONDARY_SP, s.muted()), 6);
        add(left("诊断日志平时只记按键延迟、候选计算耗时、切页、退格、长按、删除手势、崩溃、版本和部分设置；不保存按键串、候选文字或上屏内容。只存本机，最多 7 天、5 MB，不随备份导出。", BODY_SP, s.ink()), 8);
        add(left("遇到问题时点键盘菜单里的「标记问题」。长按顶栏图标可把它加到顶栏。", BODY_SP, s.ink()), 8);
        add(left("手动打开详细诊断后，普通文本框会记录按键串、候选数量和前 20 项候选文字、选中名次及选后删除情况。密码、直输、网页和禁止个性化学习的输入框只记耗时。最长 24 小时，导出文件生成后自动关闭。关闭后已有记录会保留，可单独清空。", BODY_SP, s.ink()), 8);
        add(left("按键流水与详细诊断分开管理，默认开启，仅普通文本框记录按键顺序、前 5 项候选、实际可见候选及位次、翻页、选择方式或上屏、删除和每键耗时；不记应用名。直输框、终端、密码、网页及禁止个性化学习的输入框不记录内容。手动标记附带界面尺寸、输入框类别与剪贴板收集结果码，终端等受限框也只在标记时附加这些数值。流水仅存本机，滚动保留 7 天，最多 5 MB，不进备份。", BODY_SP, s.ink()), 8);
        Switch traceSwitch = new Switch(this);
        traceSwitch.setText("开启本地按键流水（最多 7 天、5 MB）");
        traceSwitch.setTextSize(HEADING_SP);
        traceSwitch.setTextColor(s.ink());
        traceSwitch.setIncludeFontPadding(true);
        traceSwitch.setMinHeight(s.dp(56));
        traceSwitch.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        traceSwitch.setChecked(trace.enabled());
        traceSwitch.setEnabled(!logBusy);
        traceSwitch.setOnCheckedChangeListener((button, checked) -> trace.setEnabled(checked));
        add(traceSwitch, 5);
        TextView traceExport = button("导出完整按键流水", s.keySurface(), s.accent());
        TextView traceMarked = button("导出最近标记前后 5 分钟", s.keySurface(), s.accent());
        TextView traceClear = button("清空按键流水", s.keySurface(), s.danger());
        traceExport.setEnabled(!logBusy);
        traceMarked.setEnabled(!logBusy);
        traceClear.setEnabled(!logBusy);
        traceExport.setOnClickListener(view -> requestInputTraceExport(app, false));
        traceMarked.setOnClickListener(view -> requestInputTraceExport(app, true));
        traceClear.setOnClickListener(view -> show(dialog("清空本机按键流水？此操作不能撤销。")
                .setNegativeButton("取消", null).setPositiveButton("清空", (d, which) -> clearInputTrace(app))));
        add(traceExport, 8);
        add(traceMarked, 8);
        add(traceClear, 8);
        Switch detail = new Switch(this);
        detail.setText("打开详细诊断（最长 24 小时）");
        detail.setTextSize(HEADING_SP);
        detail.setTextColor(s.ink());
        detail.setIncludeFontPadding(true);
        detail.setMinHeight(s.dp(56));
        detail.setPadding(s.dp(14), s.dp(10), s.dp(14), s.dp(10));
        detail.setChecked(log.detailedEnabled());
        scheduleDetailExpiry(log);
        detail.setOnCheckedChangeListener((button, checked) -> {
            log.setDetailed(checked);
            scheduleDetailExpiry(log);
        });
        add(detail, 5);
        TextView export = button("导出日志", s.keySurface(), s.accent());
        TextView clear = button("清空日志", s.keySurface(), s.danger());
        detail.setEnabled(!logBusy);
        export.setEnabled(!logBusy);
        clear.setEnabled(!logBusy);
        export.setOnClickListener(view -> processLogs(app, false));
        clear.setOnClickListener(view -> show(dialog("清空本机全部日志和临时分享文件？此操作不能撤销。")
                .setNegativeButton("取消", null).setPositiveButton("清空", (d, which) -> processLogs(app, true))));
        add(export, 8);
        add(clear, 8);
    }

    private void processLogs(BackupApplication app, boolean clear) {
        if (logBusy) return;
        logBusy = true;
        render();
        app.worker.execute(() -> {
            boolean cleaned = LogFileProvider.clean(app);
            if (clear) {
                boolean success = app.logs.clear() && cleaned;
                runOnUiThread(() -> {
                    if (logDone()) Toast.makeText(this, success ? "已清空日志" : "未能清空全部日志", Toast.LENGTH_SHORT).show();
                });
                return;
            }
            File folder = new File(LogFileProvider.directory(app), "share-" + java.util.UUID.randomUUID());
            File file = new File(folder, String.format(java.util.Locale.US, "jiugong-log-%tY%<tm%<td-%<tH%<tM%<tS.txt", new java.util.Date()));
            LogStore.Export result = app.logs.export(file);
            Runnable discard = () -> app.worker.execute(() -> { file.delete(); folder.delete(); });
            runOnUiThread(() -> {
                if (!logDone()) { discard.run(); return; }
                if (result == LogStore.Export.FAILED) {
                    discard.run();
                    Toast.makeText(this, "日志暂时无法导出", Toast.LENGTH_SHORT).show();
                } else if (result == LogStore.Export.DETAILED) {
                    pendingLogShare = discard;
                    show(dialog("这份日志包含详细诊断记录，旧版记录可能含有输入文字。请只分享给信任的人。")
                            .setNegativeButton("取消", (d, which) -> discard.run())
                            .setOnCancelListener(d -> discard.run())
                            .setPositiveButton("继续分享", (d, which) -> shareLogs(file, discard)));
                } else shareLogs(file, discard);
            });
        });
    }

    private void requestInputTraceExport(BackupApplication app, boolean marked) {
        if (logBusy) return;
        show(dialog("按键流水包含输入按键、候选文字和上屏内容。导出前请确认只分享给信任的人。")
                .setNegativeButton("取消", null)
                .setPositiveButton("继续导出", (d, which) -> exportInputTrace(app, marked)));
    }

    private void exportInputTrace(BackupApplication app, boolean marked) {
        if (logBusy) return;
        logBusy = true;
        render();
        app.worker.execute(() -> {
            boolean cleaned = LogFileProvider.clean(app);
            File folder = new File(LogFileProvider.directory(app), "share-" + java.util.UUID.randomUUID());
            File file = new File(folder, String.format(java.util.Locale.US,
                    "jiugong-input-trace-%tY%<tm%<td-%<tH%<tM%<tS.txt", new java.util.Date()));
            LogStore.Export result = marked ? app.inputTrace.exportMarked(file, true) : app.inputTrace.export(file, true);
            Runnable discard = () -> app.worker.execute(() -> { file.delete(); folder.delete(); });
            runOnUiThread(() -> {
                if (!logDone()) { discard.run(); return; }
                if (!cleaned || result == LogStore.Export.FAILED) {
                    discard.run();
                    Toast.makeText(this, marked ? "没有可导出的标记片段" : "按键流水暂时无法导出", Toast.LENGTH_SHORT).show();
                } else {
                    pendingLogShare = discard;
                    shareLogs(file, discard);
                }
            });
        });
    }

    private void clearInputTrace(BackupApplication app) {
        if (logBusy) return;
        logBusy = true;
        render();
        app.worker.execute(() -> {
            boolean success = app.inputTrace.clear() && LogFileProvider.clean(app);
            runOnUiThread(() -> {
                if (logDone()) Toast.makeText(this, success ? "已清空按键流水" : "未能清空按键流水", Toast.LENGTH_SHORT).show();
            });
        });
    }

    private boolean logDone() {
        logBusy = false;
        if (isFinishing() || isDestroyed() || current != Screen.LOGS) return false;
        render();
        return true;
    }

    private void shareLogs(File file, Runnable discard) {
        pendingLogShare = null;
        Uri uri = LogFileProvider.uri(file);
        Intent send = new Intent(Intent.ACTION_SEND).setType(LogFileProvider.MIME)
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri("九宫格日志", uri));
        try {
            startActivity(Intent.createChooser(send, "分享日志"));
            // The chooser may preview the file before the recipient opens it.
            symbolHandler.postDelayed(discard, 10 * 60 * 1000L);
        } catch (ActivityNotFoundException | SecurityException error) {
            discard.run();
            Toast.makeText(this, "没有可用的分享应用", Toast.LENGTH_SHORT).show();
        }
    }

    private void vibrationRow() {
        InputSettings.Size vibration = InputSettings.VIBRATION;
        LinearLayout control = new LinearLayout(this);
        control.setOrientation(LinearLayout.VERTICAL);
        control.setPadding(s.dp(14), s.dp(12), s.dp(14), s.dp(10));
        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.addView(left("按键震动", HEADING_SP, s.ink()), new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        TextView value = text("", SECONDARY_SP, s.muted());
        header.addView(value, WRAP_CONTENT, WRAP_CONTENT);
        control.addView(header, MATCH_PARENT, WRAP_CONTENT);
        SeekBar slider = new SeekBar(this);
        slider.setContentDescription("按键震动");
        String[] labels = {"关", "轻", "标准", "强"};
        slider.setMax(labels.length - 1);
        slider.setKeyProgressIncrement(1);
        slider.setHapticFeedbackEnabled(false);
        slider.setProgressTintList(ColorStateList.valueOf(s.accent()));
        slider.setThumbTintList(ColorStateList.valueOf(s.accent()));
        slider.setProgressBackgroundTintList(ColorStateList.valueOf(s.muted()));
        slider.setMinimumHeight(s.dp(48));
        control.addView(slider, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout scale = new LinearLayout(this);
        for (String label : labels) {
            TextView mark = text(label, SECONDARY_SP, s.muted());
            mark.setGravity("强".equals(label) ? Gravity.END : Gravity.START);
            scale.addView(mark, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        }
        control.addView(scale, MATCH_PARENT, WRAP_CONTENT);
        Runnable refresh = settingRow(vibration, control, () -> {
            int level = KeyFeedback.level(vibration.read(settings));
            slider.setProgress(level);
            value.setText(labels[level]);
        });
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            private final KeyFeedback.Preview preview = new KeyFeedback.Preview();
            private boolean dragging;

            @Override public void onStartTrackingTouch(SeekBar bar) { dragging = true; }

            @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                if (!fromUser) return;
                if (progress == KeyFeedback.level(vibration.read(settings))) return;
                int strength = KeyFeedback.strength(progress);
                vibration.save(settings, strength);
                value.setText(labels[progress]);
                if (!dragging) refresh.run();
                else if (preview.change(strength, SystemClock.uptimeMillis()))
                    KeyFeedback.vibrate(bar, strength, settings);
            }

            @Override public void onStopTrackingTouch(SeekBar bar) {
                dragging = false;
                if (preview.finish(SystemClock.uptimeMillis()))
                    KeyFeedback.vibrate(bar, vibration.read(settings), settings);
                refresh.run();
            }
        });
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
        if (size == InputSettings.ROW_HEIGHT || size == InputSettings.CANDIDATE_HEIGHT) {
            number.setSelectAllOnFocus(true);
            number.setImeOptions(EditorInfo.IME_ACTION_DONE);
            number.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) {
                    size.editHeight(settings, text.toString(), false);
                    refresh.run();
                }
            });
            AlertDialog live = show(dialog(title + "（" + range + "）").setView(content).setPositiveButton("完成", null));
            Runnable finish = () -> {
                String input = number.getText().toString();
                String actual = String.valueOf(size.editHeight(settings, input, true));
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
            if (size == InputSettings.STRONG_AMPLITUDE && KeyFeedback.level(InputSettings.VIBRATION.read(settings)) == 3)
                KeyFeedback.vibrate(v, KeyFeedback.strength(3), settings);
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

    private void dataInfo() {
        for (String block : DATA_INFO.split("\n\n")) topic(block);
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

    private EditText searchInput(String hint) {
        EditText search = input(hint);
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setPrivateImeOptions(InputPolicy.LEARNED_SEARCH);
        if (android.os.Build.VERSION.SDK_INT >= 29)
            search.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        return search;
    }

    private final class LearningPanel {
        private final WordFrequency data = WordFrequency.get(getNoBackupFilesDir());
        private final EditText search = searchInput("搜索已学词");
        private final LinearLayout rows;
        private final TextView clear;
        private List<WordFrequency.Entry> entries;
        private int index;

        LearningPanel() {
            toggle("自动学习总开关", InputSettings.LEARNING);
            add(left("关闭后不记录、不应用，仍可删除已学内容。", SECONDARY_SP, s.muted()), 6);
            // Existing settings and backups use 0 for count-only and 1–50 for enabled.
            toggle("学习词靠前", InputSettings.PROMOTIONS, () -> InputSettings.limit(settings) > 0, checked -> {
                InputSettings.saveLimit(settings, checked ? String.valueOf(InputSettings.PROMOTIONS.fallback) : "0");
            });
            sizeMenu("满几次生效", InputSettings.THRESHOLD, null);
            sizeMenu("晋升到个人词表", InputSettings.PROMOTE_WORD,
                    "默认学满 2 次晋升，范围 1–5 次。只影响后续学习，已晋升的词保留。");
            add(left("2–8 字的新词可自动保存在「我的词语」。首选排序仍由学习次数决定，晋升不重复加权。", SECONDARY_SP, s.muted()), 6);
            toggle("上屏组合记忆", InputSettings.MEMORY);
            add(left("连续上屏的词组可用全拼或简拼找回。关闭后停止记录和推荐，保留已有组合。词频优先看最近 90 天，过期后保留历史次数。", SECONDARY_SP, s.muted()), 6);
            confirm("清空组合记录", data::clearMemory);
            add(left("只在本机学习上屏后立即回删的首选和同音改选。纠错证据随时间衰减，默认随个人词库备份。", SECONDARY_SP, s.muted()), 6);
            confirm("清空删改与纠错对", data::clearFeedback);
            group("学到了什么");
            add(search, 12);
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
            data.maintain(InputSettings.THRESHOLD.read(settings));
            entries = data.entries();
            showPage(index);
        }

        private void showPage(int requestedPage) {
            LearnedPage result = new LearnedPage(entries, search.getText().toString(), requestedPage);
            index = result.index;
            clear.setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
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
                LinearLayout row = textRow(rows, entry.title(data.day()));
                action(row, "删除", s.muted(), view -> {
                    int position = rows.indexOfChild(row);
                    List<WordFrequency.Entry> removed = data.delete(entry.key);
                    refresh();
                    offerUndo(rows, position, "已删除", () -> data.restore(removed), this::refresh);
                });
            }
        }
    }

    private final class LexiconPanel {
        private static final int PAGE_SIZE = 100;
        private final LexiconJobs jobs = new LexiconJobs(GuideActivity.this::runOnUiThread);
        private final WordFrequency learned = WordFrequency.get(getNoBackupFilesDir());
        private final EditText search = searchInput("全库搜索：词、全拼或首字母");
        private final LinearLayout groups, rows, defaults;
        private final TextView counts;
        private Lexicon index;

        LexiconPanel() {
            search.setEnabled(false);
            add(search, 12);
            groups = section();
            note(groups, "正在加载词库…");
            rows = section();
            rows.setVisibility(View.GONE);
            defaults = section();
            counts = note(defaults, "");
            TextView restore = button("恢复默认词库", s.keySurface(), s.danger());
            restore.setOnClickListener(view -> confirmRestore());
            defaults.addView(restore, MATCH_PARENT, WRAP_CONTENT);
            refreshCounts();
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
                @Override public void onTextChanged(CharSequence text, int start, int before, int count) {}
                @Override public void afterTextChanged(Editable text) { filter(text.toString().trim()); }
            });
            jobs.load(getAssets()::open, this::loaded);
        }

        private void loaded(Lexicon data) {
            groups.removeAllViews();
            if (data == null || data.size() == 0) {
                note(groups, "暂无可用词库");
                return;
            }
            index = data;
            search.setEnabled(true);
            heading(groups, "按字数浏览 · 共 " + index.size() + " 词", false);
            for (Lexicon.Group group : Lexicon.Group.values()) {
                if (group == Lexicon.Group.IDIOMS) note(groups, "以下为四字词子集，不重复计入总数");
                List<Lexicon.Entry> entries = index.group(group);
                LinearLayout item = menuRow(group.title, entries.size() + " 词", false, false);
                item.setOnClickListener(view -> showPage(group, entries, 0));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
                params.topMargin = s.dp(5);
                groups.addView(item, params);
            }
        }

        private void browsing(boolean active) {
            rows.removeAllViews();
            rows.setVisibility(active ? View.VISIBLE : View.GONE);
            groups.setVisibility(active ? View.GONE : View.VISIBLE);
            defaults.setVisibility(active ? View.GONE : View.VISIBLE);
            scroll.scrollTo(0, 0);
        }

        private void filter(String query) {
            if (index == null) return;
            if (query.isEmpty()) {
                jobs.cancel();
                browsing(false);
                return;
            }
            browsing(true);
            note(rows, "正在搜索全库…");
            jobs.search(index, query, entries -> showPage(null, entries, 0));
        }

        private void showPage(Lexicon.Group group, List<Lexicon.Entry> entries, int pageNumber) {
            browsing(true);
            boolean searching = group == null;
            LinearLayout header = new LinearLayout(GuideActivity.this);
            header.setGravity(Gravity.CENTER_VERTICAL);
            String title = searching ? "全库搜索" : group.title;
            header.addView(left(title + " · " + entries.size() + " 词", HEADING_SP, s.ink()),
                    new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            if (searching) action(header, "清空搜索", s.accent(), view -> search.setText(""));
            else action(header, "全部分组", s.accent(), view -> browsing(false));
            rows.addView(header, MATCH_PARENT, WRAP_CONTENT);
            if (entries.isEmpty()) {
                note(rows, searching ? "没有找到匹配的词" : "本组暂无词条");
                return;
            }
            note(rows, "点词展开或收起全部读音和九键编码");
            navigation(group, entries, pageNumber);
            int start = pageNumber * PAGE_SIZE;
            int end = Math.min(start + PAGE_SIZE, entries.size());
            for (int pos = start; pos < end; pos++) {
                Lexicon.Entry entry = entries.get(pos);
                String label = searching ? entry.word + "　·　" + entry.groupLabel() : entry.word;
                TextView row = left(label, BODY_SP, s.ink());
                row.setMinHeight(s.dp(48));
                row.setPadding(s.dp(10), s.dp(8), s.dp(10), s.dp(8));
                row.setBackground(s.key(pos % 2 == 0 ? s.keySurface() : s.surface(), 10));
                row.setOnClickListener(view -> {
                    row.setSelected(!row.isSelected());
                    StringBuilder content = new StringBuilder(label);
                    if (row.isSelected()) for (Lexicon.Reading reading : entry.readings)
                        content.append('\n').append(reading.display());
                    row.setText(content);
                });
                rows.addView(row, MATCH_PARENT, WRAP_CONTENT);
            }
            navigation(group, entries, pageNumber);
        }

        private void navigation(Lexicon.Group group, List<Lexicon.Entry> entries, int pageNumber) {
            if (entries.size() <= PAGE_SIZE) return;
            int last = (entries.size() - 1) / PAGE_SIZE;
            LinearLayout nav = new LinearLayout(GuideActivity.this);
            nav.setGravity(Gravity.CENTER_VERTICAL);
            if (pageNumber > 0) action(nav, "上一页", s.accent(), view -> showPage(group, entries, pageNumber - 1));
            nav.addView(text((pageNumber + 1) + " / " + (last + 1), SECONDARY_SP, s.muted()),
                    new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            if (pageNumber < last) action(nav, "下一页", s.accent(), view -> showPage(group, entries, pageNumber + 1));
            rows.addView(nav, MATCH_PARENT, WRAP_CONTENT);
        }

        private void refreshCounts() {
            counts.setText("当前已学词 " + learned.size() + " 条 · 已隐藏 " + personal.hidden().size() + " 条");
        }

        private void confirmRestore() {
            if (learned.size() == 0 && personal.hidden().isEmpty()) {
                Toast.makeText(GuideActivity.this, "已是默认状态", Toast.LENGTH_SHORT).show();
                return;
            }
            show(dialog("恢复默认词库？")
                    .setMessage("将清空全部已学词、恢复全部隐藏词，不可撤销。\n\n不影响常用语、我的词语、置顶的词与输入设置。")
                    .setNegativeButton("取消", null)
                    .setPositiveButton("确认恢复", (dialog, which) -> {
                        boolean changed = Lexicon.restoreDefaults(learned, personal);
                        refreshCounts();
                        Toast.makeText(GuideActivity.this, changed ? "已恢复默认词库" : "已是默认状态",
                                Toast.LENGTH_SHORT).show();
                    }));
        }
    }

    private void releaseLexicon() {
        if (lexiconPanel == null) return;
        lexiconPanel.jobs.close();
        lexiconPanel.groups.removeAllViews();
        lexiconPanel.rows.removeAllViews();
        lexiconPanel.index = null;
        lexiconPanel = null;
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
        add(left("离线运行，仅震动权限。", SECONDARY_SP, s.muted()), 8);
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
        WordFrequency data = WordFrequency.get(getNoBackupFilesDir());
        java.util.Map<String,String> learned = data.promoted();
        heading(wordRows, "我的词语  " + (entries.size()+learned.size()), true);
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
        if (!learned.isEmpty()) {
            heading(wordRows, "自动晋升  " + learned.size(), false);
            note(wordRows, "保留读音，不额外加权。删除只移出词表，忘记学习会一并移出。");
            learned.forEach((word, reading) -> {
                LinearLayout row = wordRow(wordRows, new PersonalWords.Entry(word,reading));
                action(row, "删除", s.muted(), view -> {
                    data.removePromoted(word);
                    renderWords();
                });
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
            TextView label = (TextView) row.getChildAt(0);
            String abbr = phrases.abbr(index);
            if (!abbr.isEmpty()) {
                SpannableString titleText = new SpannableString(abbr + "\n" + phrases.text(index));
                titleText.setSpan(new RelativeSizeSpan((float) SECONDARY_SP / BODY_SP), 0, abbr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                titleText.setSpan(new ForegroundColorSpan(s.accent()), 0, abbr.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                label.setText(titleText);
            }
            label.setOnClickListener(v -> editPhrase(index));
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
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(s.dp(20), s.dp(10), s.dp(20), 0);
        content.addView(field, MATCH_PARENT, WRAP_CONTENT);
        EditText abbr = field(content, "缩写（选填，2–8 个拼音字母）");
        abbr.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        TextView hint = note(content, "");
        abbr.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence text, int start, int count, int after) {}
            public void onTextChanged(CharSequence text, int start, int before, int count) {}
            public void afterTextChanged(Editable text) {
                abbr.setError(null);
                String message = phrases.hint(text.toString(), index);
                hint.setText(message);
                hint.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE);
            }
        });
        abbr.setText(index < 0 ? "" : phrases.abbr(index));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
        AlertDialog dialog = show(dialog(index < 0 ? "新增常用语" : "编辑常用语")
                .setView(scroll)
                .setNegativeButton("取消", null).setPositiveButton("保存", null));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = field.getText().toString();
            String value = LocalTexts.Phrases.normalize(abbr.getText().toString());
            if (value == null) {
                abbr.requestFocus();
                abbr.setError(LocalTexts.Phrases.INVALID);
                return;
            }
            if (index < 0 ? phrases.add(text, value) : phrases.edit(index, text, value)) {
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
        symbolHandler.removeCallbacks(detailExpiry);
        cancelSymbolDrag();
        candidates.unregisterOnSharedPreferenceChangeListener(hiddenChanged);
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (pendingLogShare != null) pendingLogShare.run();
        releaseLexicon();
        symbolHandler.removeCallbacks(undoExpiry);
        symbolEditor = null;
        if (symbolDialog != null) symbolDialog.dismiss();
        super.onDestroy();
    }

    @Override public void onResume() {
        super.onResume();
        // The same IME can hide a candidate while editing a word on this page.
        candidates.registerOnSharedPreferenceChangeListener(hiddenChanged);
        status = readStatus();
        if (lexiconPanel != null) lexiconPanel.refreshCounts();
        else if (current != Screen.SYMBOLS || symbolEditor == null) render();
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
