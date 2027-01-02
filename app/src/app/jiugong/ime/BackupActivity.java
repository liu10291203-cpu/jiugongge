package app.jiugong.ime;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.provider.DocumentsContract;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.io.*;
import java.util.*;

import static android.view.ViewGroup.LayoutParams.*;

public final class BackupActivity extends Activity {
    private static final int CREATE = 71, OPEN = 72;
    private enum Page { HOME, EXPORT, PICKING, WORK, UNLOCK, PREVIEW, SAVED, UNDO }
    private interface Work { Runnable run() throws IOException; }

    private static final class Session {
        final BackupApplication app;
        final Handler main = new Handler(Looper.getMainLooper());
        final File directory;
        BackupActivity owner;
        Page page = Page.HOME;
        String message = "", name;
        char[] password;
        BackupOptions options = new BackupOptions();
        long time;
        File source, shared;
        BackupFile.Header header;
        BackupData before, incoming;
        BackupData.Plan plan;

        Session(BackupApplication app) {
            this.app = app;
            directory = BackupFileProvider.directory(app);
            app.worker.execute(() -> BackupFileProvider.clean(app));
        }

        void clearPassword() {
            if (password != null) Arrays.fill(password, '\0');
            password = null;
        }

        void reset() {
            clearPassword();
            options = new BackupOptions();
            before = incoming = null;
            header = null;
            plan = null;
            if (source != null) source.delete();
            source = null;
        }

        void show(Page next, String note) {
            if (next == Page.HOME || next == Page.SAVED) reset();
            page = next;
            message = note;
            if (owner != null) owner.render();
        }

        void background(String progress, Page retry, Work work) {
            if (page == Page.WORK) return;
            show(Page.WORK, progress);
            app.worker.execute(() -> {
                try {
                    Runnable finish = work.run();
                    main.post(() -> { clearPassword(); finish.run(); });
                } catch (IOException error) {
                    main.post(() -> {
                        clearPassword();
                        show(retry, error.getMessage() == null ? "操作失败，请重试" : error.getMessage());
                    });
                } catch (RuntimeException error) {
                    main.post(() -> show(Page.HOME, "无法处理备份，请检查文件与可用空间"));
                }
            });
        }

        void export(Uri destination) {
            background(password.length == 0 ? "正在写入备份…" : "正在加锁并写入…", Page.HOME, () -> {
                File folder = new File(directory, "share-" + UUID.randomUUID());
                File copy = new File(folder, name);
                boolean recorded;
                try {
                    if (!folder.mkdirs()) throw new IOException("无法创建临时文件");
                    before.validate(app.readings());
                    try (FileOutputStream output = new FileOutputStream(copy)) {
                        BackupFile.write(output, before, password, time, app.version);
                    }
                    BackupFile.inspect(copy);
                    recorded = app.reminder.deliver(copy, app.getContentResolver().openOutputStream(destination, "wt"));
                } catch (IOException | RuntimeException error) {
                    copy.delete();
                    boolean deleted = removeDocument(app, destination);
                    String reason = error instanceof IOException && error.getMessage() != null
                            && error.getMessage().contains("上限") ? "数据超出上限" : "导出失败，请检查存储空间或更换位置";
                    throw new IOException(reason + (deleted ? "" : "；请检查并删除未写完的文件"));
                }
                return () -> {
                    shared = copy;
                    show(Page.SAVED, recorded ? "备份已导出" : "备份已导出，但日期记录失败");
                };
            });
        }

        void open(Uri uri) {
            source = new File(directory, "selected.tmp");
            background("正在校验文件…", Page.HOME, () -> {
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("无法创建临时目录");
                try (InputStream input = app.getContentResolver().openInputStream(uri)) {
                    BackupFile.copy(input, source);
                }
                BackupFile.Header checked = BackupFile.inspect(source);
                return () -> {
                    header = checked;
                    if (checked.locked) show(Page.UNLOCK, "");
                    else preview();
                };
            });
        }

        boolean capture() {
            try {
                before = app.store.snapshot(true);
                return true;
            } catch (IOException error) {
                show(Page.HOME, error.getMessage());
                return false;
            }
        }

        void preview() {
            if (!capture()) return;
            page = Page.PREVIEW;
            background(header.locked ? "正在解锁并校验…" : "正在预演合并…", header.locked ? Page.UNLOCK : Page.HOME, () -> {
                PersonalWords.Readings table = app.readings();
                BackupData data = BackupFile.read(source, password, table);
                BackupData.Plan merged = BackupData.merge(before, data);
                app.store.validateTarget(merged.target, table);
                return () -> {
                    incoming = data;
                    plan = merged;
                    show(Page.PREVIEW, "");
                };
            });
        }

        void apply(boolean undo) {
            if (undo && !capture()) return;
            background(undo ? "正在撤销…" : "正在保存导入前快照…", Page.HOME, () -> {
                PersonalWords.Readings table = app.readings();
                BackupData target = undo ? app.store.previous(table) : plan.target;
                app.store.prepare(before, target, table);
                return () -> {
                    try {
                        app.store.commit(before, target, undo);
                        show(Page.HOME, undo ? "已撤销上次导入" : "合并完成");
                    } catch (IOException error) { show(Page.HOME, error.getMessage()); }
                };
            });
        }
    }

    private Style style;
    private LinearLayout page;
    private Session state;
    private EditText secret;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        style = new Style(this);
        state = (Session) getLastNonConfigurationInstance();
        if (state == null) state = new Session((BackupApplication) getApplication());
        state.owner = this;
        render();
    }

    @Override public Object onRetainNonConfigurationInstance() {
        if (secret != null) takePassword();
        state.owner = null;
        return state;
    }

    @Override protected void onDestroy() {
        if (state.owner == this) {
            state.owner = null;
            if (state.page != Page.WORK) state.reset();
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (state.page == Page.WORK || state.page == Page.PICKING) return;
        if (state.page == Page.HOME) finish();
        else state.show(Page.HOME, "");
    }

    private void takePassword() {
        state.clearPassword();
        state.password = new char[secret.length()];
        secret.getText().getChars(0, secret.length(), state.password, 0);
        secret.getText().clear();
    }

    private void password(String hint) {
        secret = new EditText(this);
        secret.setHint(hint);
        secret.setTextSize(16);
        secret.setTextColor(style.ink());
        secret.setHintTextColor(style.muted());
        secret.setSingleLine(true);
        secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        secret.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        secret.setSaveEnabled(false);
        if (Build.VERSION.SDK_INT >= 26) secret.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        if (Build.VERSION.SDK_INT >= 29) secret.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO);
        if (state.password != null) {
            secret.setText(state.password, 0, state.password.length);
            secret.setSelection(secret.length());
            state.clearPassword();
        }
        page.addView(secret, MATCH_PARENT, WRAP_CONTENT);
    }

    private TextView label(String text, int size, int color) {
        TextView view = style.text(text, size, color);
        view.setIncludeFontPadding(true);
        view.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        view.setPadding(0, style.dp(9), 0, style.dp(9));
        page.addView(view, MATCH_PARENT, WRAP_CONTENT);
        return view;
    }

    private void action(String text, boolean primary, Runnable clicked) {
        Page expected = state.page;
        TextView view = label(text, 17, primary ? style.onAccent() : style.accent());
        view.setBackground(style.key(primary ? style.accent() : style.keySurface(), 14));
        view.setGravity(Gravity.CENTER);
        view.setMinHeight(style.dp(54));
        ((LinearLayout.LayoutParams) view.getLayoutParams()).topMargin = style.dp(10);
        view.setOnClickListener(button -> { if (state.page == expected) clicked.run(); });
    }

    private void render() {
        secret = null;
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(style.surface());
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        int space = style.dp(18);
        page.setPadding(space, space, space, space);
        int width = Math.min(getResources().getDisplayMetrics().widthPixels, style.dp(436));
        scroll.addView(page, new ScrollView.LayoutParams(width, WRAP_CONTENT, Gravity.CENTER_HORIZONTAL));
        setContentView(scroll);
        if (state.page != Page.WORK && state.page != Page.PICKING) {
            TextView back = label("‹ 返回", 16, style.accent());
            back.setMinHeight(style.dp(48));
            back.setOnClickListener(view -> onBackPressed());
        }
        label("备份", 20, style.ink());
        if (!state.message.isEmpty()) label(state.message, 16, style.accent());
        switch (state.page) {
            case HOME:
                label(state.app.reminder.status(), 14, style.muted());
                action("导出备份", true, () -> {
                    if (state.capture()) state.show(Page.EXPORT, "");
                });
                action("导入备份", false, () -> pick(OPEN));
                if (state.app.store.hasUndo()) action("撤销上次导入", false, () -> state.show(Page.UNDO, ""));
                break;
            case EXPORT:
                label("确认导出内容", 17, style.ink());
                label(state.before.summary().replace("未包含", "0"), 16, style.ink());
                CheckBox memory = new CheckBox(this);
                memory.setText("包含上屏组合记录和纠错对");
                memory.setTextSize(16);
                memory.setTextColor(style.ink());
                memory.setMinHeight(style.dp(48));
                state.options.bindMemory(memory);
                page.addView(memory, MATCH_PARENT, WRAP_CONTENT);
                CheckBox include = new CheckBox(this);
                include.setText("包含剪贴板历史");
                include.setTextSize(16);
                include.setTextColor(style.ink());
                include.setMinHeight(style.dp(48));
                include.setChecked(state.options.includeClips);
                page.addView(include, MATCH_PARENT, WRAP_CONTENT);
                TextView advice = label("剪贴板可能含敏感内容，建议加锁。", 14, style.danger());
                advice.setVisibility(state.options.includeClips ? View.VISIBLE : View.GONE);
                include.setOnCheckedChangeListener((view, checked) -> {
                    state.options.includeClips = checked;
                    advice.setVisibility(checked ? View.VISIBLE : View.GONE);
                });
                password("加锁口令（可选）");
                label("留空不加锁。口令忘了，备份将无法恢复。", 14, style.muted());
                action("确认导出，选择位置", true, () -> {
                    takePassword();
                    state.options.apply(state.before);
                    state.time = System.currentTimeMillis();
                    state.name = "jiugongge-backup-" + BackupReminder.date(state.time, "yyyyMMdd")
                            + (state.password.length == 0 ? ".jgb" : ".jgbl");
                    pick(CREATE);
                });
                break;
            case UNLOCK:
                metadata();
                password("输入口令");
                action("解锁并预览", true, () -> { takePassword(); state.preview(); });
                break;
            case PREVIEW:
                metadata();
                label(state.incoming.summary(), 16, style.ink());
                label(state.plan.preview(), 14, style.muted());
                label("两端合并，次数取高，隐藏优先于置顶。", 14, style.muted());
                action("确认合并", true, () -> state.apply(false));
                break;
            case UNDO:
                label("还原到上次导入前。导入后的新增和修改也会撤销，包括剪贴板历史。", 16, style.ink());
                action("确认撤销", true, () -> state.apply(true));
                break;
            case SAVED:
                label(state.name, 16, style.ink());
                action("分享备份", true, this::share);
                action("完成", false, () -> state.show(Page.HOME, ""));
                break;
            case WORK: case PICKING:
                page.addView(new ProgressBar(this), MATCH_PARENT, WRAP_CONTENT);
                break;
        }
    }

    private void metadata() {
        BackupFile.Header header = state.header;
        label((header.locked ? "已加锁" : "未加锁") + " · 版本 " + header.app, 17, style.ink());
        label("导出于 " + BackupReminder.date(header.time, "yyyy-MM-dd HH:mm"), 16, style.ink());
        if (header.formatVersion > BackupFile.VERSION) label("来自新版，部分新数据将被忽略。", 14, style.danger());
    }

    private void pick(int request) {
        boolean create = request == CREATE;
        Intent intent = new Intent(create ? Intent.ACTION_CREATE_DOCUMENT : Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE).setType(create ? BackupFileProvider.MIME : "*/*");
        if (create) intent.putExtra(Intent.EXTRA_TITLE, state.name);
        state.show(Page.PICKING, "请选择文件或位置");
        try { startActivityForResult(intent, request); }
        catch (ActivityNotFoundException | SecurityException error) { state.show(Page.HOME, "无法打开系统文件选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != CREATE && request != OPEN) return;
        Uri uri = data == null ? null : data.getData();
        if (result != RESULT_OK || uri == null) { state.show(Page.HOME, ""); return; }
        if (state.page != Page.PICKING) {
            if (request == CREATE) state.app.worker.execute(() -> removeDocument(state.app, uri));
            state.show(Page.HOME, "任务已中断，请重试");
        } else if (request == CREATE) state.export(uri);
        else state.open(uri);
    }

    private static boolean removeDocument(Context context, Uri uri) {
        try { return DocumentsContract.deleteDocument(context.getContentResolver(), uri); }
        catch (IOException | RuntimeException error) { return false; }
    }

    private void share() {
        if (!state.shared.isFile()) { state.show(Page.HOME, "临时副本已清理，原备份不受影响"); return; }
        Uri uri = BackupFileProvider.uri(state.shared);
        Intent send = new Intent(Intent.ACTION_SEND).setType(BackupFileProvider.MIME)
                .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newUri(getContentResolver(), state.name, uri));
        try { startActivity(Intent.createChooser(send, "分享备份")); }
        catch (ActivityNotFoundException | SecurityException error) { state.show(Page.SAVED, "没有可用的分享应用"); }
    }
}
