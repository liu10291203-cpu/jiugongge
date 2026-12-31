package app.jiugong.ime;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.util.*;

import static android.view.ViewGroup.LayoutParams.*;
import static app.jiugong.ime.LayoutGrid.*;

public final class LayoutEditorActivity extends Activity {
    private static final int TITLE_SP = 20, HEADING_SP = 17, BODY_SP = 16, SECONDARY_SP = 14;
    private Style style;
    private SharedPreferences settings;
    private KeyLayout saved, draft;
    private String id = ZH;
    private Keyboard keyboard;
    private Preview preview;
    private LinearLayout tabs;
    private TextView status, save;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        style = new Style(this);
        settings = getSharedPreferences("settings", MODE_PRIVATE);
        saved = LayoutStore.read(settings);
        if (saved == null) saved = new KeyLayout();
        draft = (KeyLayout) getLastNonConfigurationInstance();
        if (draft == null) draft = new KeyLayout(saved);
        if (state != null && IDS.contains(state.getString("page"))) id = state.getString("page");
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        LinearLayout content = column();
        scroll.addView(content, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout bar = row(content);
        bar.addView(button("‹ 返回", this::onBackPressed), style.dp(78), WRAP_CONTENT);
        bar.addView(style.text("布局编辑", TITLE_SP, style.ink()), weight());
        save = button("保存", this::save);
        bar.addView(save, style.dp(78), WRAP_CONTENT);
        tabs = row(content);
        for (String page : IDS) tabs.addView(button(title(page), () -> { id = page; refresh(); }), weight());
        keyboard = new Keyboard(this, action -> {}, new CandidateBox());
        preview = new Preview();
        content.addView(preview, MATCH_PARENT, WRAP_CONTENT);
        status = style.text("", SECONDARY_SP, style.muted());
        status.setPadding(style.dp(14), style.dp(12), style.dp(14), style.dp(12));
        status.setGravity(Gravity.START);
        content.addView(status, MATCH_PARENT, WRAP_CONTENT);
        LinearLayout resets = row(content);
        resets.addView(button("恢复本页默认", () -> reset(false)), weight());
        resets.addView(button("恢复全部默认", () -> reset(true)), weight());
        setContentView(scroll);
        refresh();
    }

    @Override public Object onRetainNonConfigurationInstance() { return draft; }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("page", id);
        super.onSaveInstanceState(state);
    }

    private LinearLayout column() {
        LinearLayout result = new LinearLayout(this);
        result.setOrientation(LinearLayout.VERTICAL);
        result.setBackgroundColor(style.surface());
        return result;
    }
    private LinearLayout row(LinearLayout parent) {
        LinearLayout result = new LinearLayout(this);
        result.setGravity(Gravity.CENTER_VERTICAL);
        result.setPadding(style.dp(6), style.dp(5), style.dp(6), style.dp(5));
        parent.addView(result, MATCH_PARENT, WRAP_CONTENT);
        return result;
    }
    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1); }
    private TextView button(String label, Runnable click) {
        TextView result = style.text(label, BODY_SP, style.accent());
        result.setMinHeight(style.dp(46));
        result.setBackground(style.key(style.surface(), 12));
        result.setOnClickListener(view -> click.run());
        return result;
    }
    private void select(LinearLayout row, int index) {
        for (int position = 0; position < row.getChildCount(); position++) {
            TextView item = (TextView) row.getChildAt(position);
            item.setSelected(index == position);
            item.setTextColor(item.isSelected() ? style.onAccent() : style.ink());
            item.setBackground(style.key(item.isSelected() ? style.accent() : style.surface(), 12));
        }
    }
    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_SHORT).show(); }

    private void refresh() {
        select(tabs, IDS.indexOf(id));
        keyboard.preview(draft, id, settings);
        preview.requestLayout();
        preview.invalidate();
        KeyLayout.Check check = draft.check();
        boolean hard = !check.hard.isEmpty();
        List<String> warnings = hard ? check.hard : check.soft;
        status.setTextColor(hard ? style.danger() : style.muted());
        status.setText(warnings.isEmpty() ? "轻点换键，拖动互换" : TextUtils.join("；", warnings));
        save.setEnabled(!draft.same(saved));
        save.setAlpha(save.isEnabled() ? 1f : 0.45f);
    }

    @Override public void onBackPressed() {
        if (draft.same(saved)) { finish(); return; }
        new AlertDialog.Builder(this).setMessage("布局尚未保存，要放弃修改吗？")
                .setNegativeButton("继续编辑", null).setPositiveButton("放弃", (dialog, which) -> finish()).show();
    }

    private void reset(boolean all) {
        new AlertDialog.Builder(this).setMessage(all ? "恢复全部页面的默认布局？" : "恢复本页默认布局？")
                .setNegativeButton("取消", null).setPositiveButton("恢复", (dialog, which) -> {
                    if (all) draft.resetAll(); else draft.reset(id);
                    refresh();
                }).show();
    }

    private void save() {
        KeyLayout.Check check = draft.check();
        if (!check.hard.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("暂时无法保存").setMessage(TextUtils.join("\n", check.hard))
                    .setPositiveButton("继续编辑", null).show();
        } else if (!check.soft.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("确认保存布局？").setMessage(TextUtils.join("\n", check.soft))
                    .setNegativeButton("继续编辑", null).setPositiveButton("仍要保存", (dialog, which) -> commit()).show();
        } else commit();
    }

    private void commit() {
        if (!LayoutStore.save(settings, draft)) { toast("布局未保存"); return; }
        toast("布局已保存");
        finish();
    }

    private void edit(int cell) {
        if (draft.page(id).group(cell).size() == 1) { choose(cell); return; }
        new AlertDialog.Builder(this).setItems(new String[]{"拆分为单格", "整块换键", "恢复该区域默认"}, (dialog, which) -> {
            if (which == 0) { draft.split(id, cell); refresh(); }
            else if (which == 1) preview.post(() -> choose(cell));
            else changed(draft.resetRegion(id, cell));
        }).show();
    }

    private void choose(int cell) {
        Map<String, List<String>> categories = new LinkedHashMap<>();
        for (String key : library(id)) {
            String category = key.startsWith("组:") || key.equals("分词") ? "九键" : key.startsWith("字母:") ? "字母"
                    : key.startsWith("数:") ? "数字" : key.startsWith("标点:") ? "符号" : "功能";
            if (!categories.containsKey(category)) categories.put(category, new ArrayList<>());
            categories.get(category).add(key);
        }
        LinearLayout panel = column(), header = row(panel);
        GridView grid = new GridView(this);
        grid.setHorizontalSpacing(style.dp(5));
        grid.setVerticalSpacing(style.dp(5));
        grid.setPadding(style.dp(10), style.dp(5), style.dp(10), style.dp(10));
        panel.addView(grid, MATCH_PARENT, Math.min(style.dp(310), getResources().getDisplayMetrics().heightPixels / 2));
        AlertDialog picker = new AlertDialog.Builder(this).setView(panel).setNegativeButton("取消", null).create();
        for (String category : categories.keySet()) {
            int index = header.getChildCount();
            List<String> keys = categories.get(category);
            header.addView(button(category, () -> {
                select(header, index);
                grid.setNumColumns(category.equals("功能") || category.equals("九键") ? 3 : 5);
                grid.setAdapter(new BaseAdapter() {
                    @Override public int getCount() { return keys.size(); }
                    @Override public String getItem(int position) { return keys.get(position); }
                    @Override public long getItemId(int position) { return position; }
                    @Override public View getView(int position, View convert, ViewGroup parent) {
                        String key = getItem(position);
                        boolean active = draft.page(id).keys[cell].equals(key);
                        TextView item = style.text(label(key), HEADING_SP, active ? style.onAccent() : style.ink());
                        item.setMinHeight(style.dp(50));
                        item.setBackground(style.key(active ? style.accent() : style.keySurface(), 10));
                        return item;
                    }
                });
                grid.setOnItemClickListener((parent, view, position, item) -> {
                    picker.dismiss();
                    changed(draft.set(id, cell, keys.get(position)));
                });
            }), weight());
        }
        header.getChildAt(0).performClick();
        picker.show();
    }

    private void changed(List<KeyLayout.Offer> offers) {
        refresh();
        if (!offers.isEmpty()) preview.post(() -> ask(new ArrayDeque<>(offers)));
    }

    private void ask(Deque<KeyLayout.Offer> pending) {
        if (pending.isEmpty() || isFinishing() || isDestroyed()) return;
        KeyLayout.Offer offer = pending.remove();
        if (!offer.id.equals(id)) return;
        if (!draft.page(id).validGroup(offer.cells)) {
            toast("无法合并带孔的按键");
            preview.post(() -> ask(pending));
            return;
        }
        CheckBox skip = new CheckBox(this);
        skip.setTextSize(SECONDARY_SP);
        skip.setText("这组按键不再询问");
        String title = offer.join ? "并入已有的「" + label(offer.key) + "」大键？"
                : "合并相邻的 " + offer.cells.size() + " 个「" + label(offer.key) + "」键？";
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(skip)
                .setNegativeButton("不合并", (answer, which) -> { if (skip.isChecked()) draft.ignore(offer); })
                .setPositiveButton("合并", (answer, which) -> {
                    if (!draft.merge(offer)) toast("无法合并带孔的按键");
                    refresh();
                }).create();
        dialog.setOnDismissListener(answer -> preview.post(() -> ask(pending)));
        dialog.show();
    }

    private final class Preview extends FrameLayout {
        final int inset = style.dp(KeyboardGrid.PAD_DP);
        final int slop = ViewConfiguration.get(LayoutEditorActivity.this).getScaledTouchSlop();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        LayoutGeometry geometry;
        float downX, downY;
        int from = -1, over = -1;
        boolean dragging;

        Preview() {
            super(LayoutEditorActivity.this);
            keyboard.view.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            addView(keyboard.view, MATCH_PARENT, WRAP_CONTENT);
        }

        @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
            super.onLayout(changed, left, top, right, bottom);
            geometry = keyboard.previewGeometry(id);
        }

        @Override public boolean onInterceptTouchEvent(MotionEvent event) { return true; }

        @Override public boolean onTouchEvent(MotionEvent event) {
            float horizontal = event.getX(), vertical = event.getY();
            int cell = geometry.hit(horizontal - inset, vertical - inset);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (cell < 0) return false;
                    getParent().requestDisallowInterceptTouchEvent(true);
                    from = over = cell;
                    downX = horizontal;
                    downY = vertical;
                    dragging = false;
                    break;
                case MotionEvent.ACTION_MOVE:
                    dragging |= Math.hypot(horizontal - downX, vertical - downY) > slop;
                    over = cell;
                    break;
                case MotionEvent.ACTION_UP:
                    if (from >= 0) {
                        if (locked(id, from) || cell >= 0 && locked(id, cell)) toast("滚动列不可编辑");
                        else if (dragging || from != cell) {
                            if (draft.page(id).group(from).size() > 1 || cell >= 0 && draft.page(id).group(cell).size() > 1)
                                toast("请先拆分大键");
                            else if (cell >= 0 && draft.swap(id, from, cell)) changed(draft.offers(id, from, cell));
                        } else edit(from);
                    }
                    end();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    end();
                    break;
            }
            invalidate();
            return true;
        }

        private void end() {
            from = over = -1;
            getParent().requestDisallowInterceptTouchEvent(false);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            super.dispatchDraw(canvas);
            if (geometry == null) return;
            canvas.save();
            canvas.translate(inset, inset);
            if (locked(id, 0)) {
                LayoutGeometry.Box top = geometry.boxes[0];
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(style.panel());
                paint.setAlpha(190);
                canvas.drawRoundRect(top.left, top.top, top.right, geometry.boxes[10].bottom, style.dp(10), style.dp(10), paint);
                float center = top.right - style.dp(12), base = top.top + style.dp(13), unit = style.dp(4);
                paint.setColor(style.muted());
                canvas.drawRoundRect(center - unit * 1.3f, base, center + unit * 1.3f, base + 2 * unit, 2, 2, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(style.dp(2));
                canvas.drawArc(center - unit, base - 1.5f * unit, center + unit, base + 1.5f * unit, 180, 180, false, paint);
            }
            if (from >= 0) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(style.dp(2));
                paint.setColor(style.accent());
                for (int cell : new int[]{from, over}) if (cell >= 0) {
                    LayoutGeometry.Box box = geometry.boxes[cell];
                    canvas.drawRoundRect(box.left, box.top, box.right, box.bottom, style.dp(10), style.dp(10), paint);
                }
            }
            canvas.restore();
        }
    }
}
