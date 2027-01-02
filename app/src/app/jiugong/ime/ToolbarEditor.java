package app.jiugong.ime;

import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.*;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static app.jiugong.ime.InputSettings.Tools;

/** Advanced settings list. The keyboard shares its drag handling and icons. */
final class ToolbarEditor extends ScrollView implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Style s;
    private final SharedPreferences settings;
    private final LinearLayout list;

    ToolbarEditor(Style style, SharedPreferences settings) {
        super(style.context);
        s = style;
        this.settings = settings;
        setMotionEventSplittingEnabled(false);
        list = new LinearLayout(s.context);
        list.setMotionEventSplittingEnabled(false);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(s.dp(8), 0, s.dp(8), s.dp(6));
        addView(list, MATCH_PARENT, WRAP_CONTENT);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        settings.registerOnSharedPreferenceChangeListener(this);
        render();
    }

    @Override protected void onDetachedFromWindow() {
        settings.unregisterOnSharedPreferenceChangeListener(this);
        super.onDetachedFromWindow();
    }

    @Override public void onSharedPreferenceChanged(SharedPreferences store, String key) {
        if (key == null || InputSettings.TOOLBAR.equals(key)) render();
    }

    static int icon(String name) {
        switch (name) {
            case "菜单": return R.drawable.tool_menu;
            case "收起": return R.drawable.tool_hide;
            case "常用语": return R.drawable.tool_phrases;
            case "剪贴板": return R.drawable.tool_clip;
            case "选择": return R.drawable.tool_select;
            case "功能速览": return R.drawable.tool_overview;
            case "键盘调节": return R.drawable.tool_adjust;
            case "设置": return R.drawable.tool_settings;
            case "清除剪贴板历史": return R.drawable.tool_clear_clip;
            case "清除最近符号": return R.drawable.tool_clear_symbols;
            case "标记问题": return R.drawable.tool_mark;
            default: throw new IllegalArgumentException(name);
        }
    }

    private void render() {
        list.removeAllViews();
        Tools tools = new Tools(settings);
        List<String> visible = tools.visible();
        heading("已添加");
        Order added = new Order(s, settings, this);
        list.addView(added, MATCH_PARENT, WRAP_CONTENT);
        for (String name : tools.added()) row(added, name, true, visible.contains(name));
        if (tools.added().size() < Tools.LIBRARY.size()) heading("未添加");
        for (String name : Tools.LIBRARY) if (!tools.added().contains(name)) row(list, name, false, false);
    }

    private void heading(String title) {
        TextView label = s.text(title, 14, s.muted());
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setMinHeight(s.dp(36));
        list.addView(label, MATCH_PARENT, WRAP_CONTENT);
    }

    private void row(LinearLayout parent, String name, boolean added, boolean visible) {
        LinearLayout row = new LinearLayout(s.context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(s.round(s.keySurface(), 10));
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        slot.bottomMargin = s.dp(4);
        parent.addView(row, slot);
        TextView label = s.text(name, 15, added && !visible ? s.muted() : s.ink());
        label.setMinHeight(s.dp(48));
        label.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        label.setPadding(s.dp(10), s.dp(4), s.dp(4), s.dp(4));
        android.graphics.drawable.Drawable image = s.context.getDrawable(icon(name)).mutate();
        image.setTint(added && !visible ? s.muted() : s.accent());
        image.setBounds(0, 0, s.dp(22), s.dp(22));
        label.setCompoundDrawablesRelative(image, null, null, null);
        label.setCompoundDrawablePadding(s.dp(8));
        row.addView(label, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
        if (added) ((Order) parent).bind(row, label, name);
        if (Tools.required(name)) {
            row.addView(s.text("常驻", 14, s.muted()), s.dp(60), WRAP_CONTENT);
        } else if (added) {
            button(row, visible ? "隐藏" : "显示", name, () -> new Tools(settings).show(name, !visible));
            button(row, "移除", name, () -> new Tools(settings).remove(name));
        } else button(row, "添加", name, () -> new Tools(settings).add(name));
    }

    private void button(LinearLayout row, String title, String name, Runnable action) {
        TextView button = s.text(title, 14, s.accent());
        button.setMinHeight(s.dp(48));
        button.setMinWidth(s.dp(52));
        button.setBackground(s.key(0, 8));
        button.setContentDescription(title + name);
        button.setFocusable(true);
        button.setOnClickListener(v -> { if (v.isAttachedToWindow()) action.run(); });
        row.addView(button, WRAP_CONTENT, WRAP_CONTENT);
    }

    /** Slots stay attached during a drag. Only the release changes the stored order. */
    static final class Order extends LinearLayout {
        private final SharedPreferences settings;
        private final ScrollView scroll;
        private final Style s;
        private final List<View> slots = new ArrayList<>();
        private final int[] location = new int[2];
        private GradientDrawable landing;
        Consumer<String> onHold;
        int statusWidth;
        private int from = -1, to;
        private float down, finger, grab;
        private boolean single, dragging;
        private final Runnable autoScroll = this::preview;

        Order(Style style, SharedPreferences settings, ScrollView scroll) {
            super(style.context);
            s = style;
            this.settings = settings;
            this.scroll = scroll;
            setOrientation(scroll == null ? HORIZONTAL : VERTICAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setMotionEventSplittingEnabled(false);
        }

        void enterEditor() {
            // Reorder the existing children, never detach the long-press touch target.
            onHold = null;
            statusWidth = 0;
            TextView status = (TextView) getChildAt(1);
            status.setText("");
            bringChildToFront(status);
            for (View slot : slots) bringChildToFront(slot);
            bringChildToFront(findViewWithTag("收起"));
        }

        void bind(View slot, View handle, String name) {
            if (scroll != null || !Tools.required(name)) slots.add(slot);
            slot.setTag(name);
            handle.setFocusable(true);
            handle.setHapticFeedbackEnabled(false);
            handle.setOnLongClickListener(v -> {
                if (!isAttachedToWindow()) return true;
                if (onHold != null) onHold.accept(name);
                if (!single || !isAttachedToWindow() || onHold != null || !slots.contains(slot)) return true;
                slot.animate().cancel();
                from = to = slots.indexOf(slot);
                grab = down - position(slot);
                requestDisallowInterceptTouchEvent(true);
                landing = s.round(s.guideSecondary(), scroll == null ? 24 : 10);
                landing.setStroke(s.dp(2), s.accent(), s.dp(5), s.dp(3));
                highlight(slot, false);
                slot.setTranslationZ(s.dp(6));
                slot.setScaleX(scroll == null ? 1.12f : 1.02f);
                slot.setScaleY(1.10f);
                KeyFeedback.vibrate(slot, InputSettings.VIBRATION.read(settings), settings);
                invalidate();
                return true;
            });
            if (slots.contains(slot)) handle.setAccessibilityDelegate(new AccessibilityDelegate() {
                @Override public void onInitializeAccessibilityNodeInfo(View v, AccessibilityNodeInfo info) {
                    super.onInitializeAccessibilityNodeInfo(v, info);
                    if (onHold != null) return;
                    int i = slots.indexOf(slot);
                    if (i > 0) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button1, scroll == null ? "左移" : "上移"));
                    if (i + 1 < slots.size()) info.addAction(new AccessibilityNodeInfo.AccessibilityAction(android.R.id.button2, scroll == null ? "右移" : "下移"));
                }

                @Override public boolean performAccessibilityAction(View v, int action, Bundle args) {
                    if (action != android.R.id.button1 && action != android.R.id.button2)
                        return super.performAccessibilityAction(v, action, args);
                    int target = slots.indexOf(slot) + (action == android.R.id.button1 ? -1 : 1);
                    if (onHold != null || !v.isAttachedToWindow() || target < 0 || target >= slots.size() || from >= 0) return false;
                    move(name, target);
                    return true;
                }
            });
        }

        private void highlight(View slot, boolean saved) {
            GradientDrawable ring = s.round((s.accent() & 0xffffff) | 0x33000000, scroll == null ? 24 : 10);
            ring.setStroke(s.dp(3), s.accent());
            slot.setForeground(ring);
            if (saved) slot.postDelayed(() -> {
                if (slot.getForeground() == ring) slot.setForeground(null);
            }, 650);
        }

        private View move(String name, int end) {
            // apply() rebuilds both orders on the UI thread. Highlight the replacement, not the detached slot.
            ViewGroup host = (ViewGroup) getParent();
            Tools tools = new Tools(settings);
            String target = (String) slots.get(end).getTag();
            if (scroll == null) tools.moveShortcut(name, target);
            else tools.move(name, target, false);
            View saved = host.findViewWithTag(name);
            if (saved != null) highlight(saved, true);
            return saved;
        }

        private void settle(View slot, float x) {
            slot.setX(x);
            slot.setScaleX(1.12f);
            slot.setScaleY(1.10f);
            slot.animate().translationX(0).scaleX(1).scaleY(1).setDuration(110);
        }

        @Override protected void dispatchDraw(Canvas canvas) {
            if (from >= 0) {
                View dragged = slots.get(from), target = slots.get(to);
                int y = scroll != null && to > from ? target.getBottom() - dragged.getHeight() : target.getTop();
                landing.setBounds(target.getLeft(), y, target.getRight(), y + dragged.getHeight());
                landing.draw(canvas);
            }
            super.dispatchDraw(canvas);
        }

        @Override protected void onMeasure(int width, int height) {
            if (scroll == null && getChildCount() > 1) {
                // Keep both required icons on screen even with every shortcut enabled.
                int available = MeasureSpec.getSize(width) - getPaddingLeft() - getPaddingRight();
                int pitch = (available - Math.min(statusWidth, available / 5)) / (getChildCount() - 1);
                int margin = Math.max(0, Math.min(s.dp(4), (pitch - s.dp(44)) / 2));
                for (int i = 0; i < getChildCount(); i++) {
                    LayoutParams lp = (LayoutParams) getChildAt(i).getLayoutParams();
                    if (lp.weight != 0) continue;
                    lp.width = Math.max(1, Math.min(s.dp(44), pitch - 2 * margin));
                    lp.leftMargin = lp.rightMargin = margin;
                }
            }
            super.onMeasure(width, height);
        }

        private int position(View v) { return scroll == null ? v.getLeft() : v.getTop(); }
        private int size(View v) { return scroll == null ? v.getWidth() : v.getHeight(); }
        private void shift(View v, float delta) {
            if (scroll == null) v.setTranslationX(delta);
            else v.setTranslationY(delta);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            finger = scroll == null ? event.getRawX() : event.getRawY();
            if (action == MotionEvent.ACTION_DOWN) {
                single = true;
                dragging = false;
                getLocationOnScreen(location);
                down = finger - location[scroll == null ? 0 : 1];
            } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
                // Also cancel the child's pending click if the second finger beat the long press.
                MotionEvent abort = MotionEvent.obtain(event);
                abort.setAction(MotionEvent.ACTION_CANCEL);
                cancel();
                super.dispatchTouchEvent(abort);
                abort.recycle();
                return true;
            } else if (action == MotionEvent.ACTION_CANCEL) {
                cancel();
            }
            if (from >= 0 && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) preview();
            boolean handled = super.dispatchTouchEvent(event);
            if (action == MotionEvent.ACTION_UP && from >= 0) {
                int start = from, end = to;
                View original = slots.get(start);
                float x = original.getX();
                cancel();
                if (!isAttachedToWindow()) return handled;
                View saved = start == end ? original : move((String) original.getTag(), end);
                if (scroll == null && saved != null) {
                    if (saved.isLaidOut()) settle(saved, x);
                    else saved.addOnLayoutChangeListener(new OnLayoutChangeListener() {
                        @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                            v.removeOnLayoutChangeListener(this);
                            settle(v, x);
                        }
                    });
                }
            } else if (action == MotionEvent.ACTION_UP) single = false;
            return handled;
        }

        private void preview() {
            if (from < 0) return;
            removeCallbacks(autoScroll);
            getLocationOnScreen(location);
            // Pinning the two ends may relayout a custom bar under a stationary finger.
            if (scroll == null && !dragging && Math.abs(finger - location[0] - down)
                    <= ViewConfiguration.get(getContext()).getScaledTouchSlop()) return;
            dragging = true;
            View dragged = slots.get(from);
            float pos = finger - location[scroll == null ? 0 : 1] - grab;
            float center = pos + size(dragged) / 2f;
            View last = slots.get(slots.size() - 1);
            pos = Math.max(position(slots.get(0)), Math.min(pos, position(last) + size(last) - size(dragged)));
            shift(dragged, pos - position(dragged));
            int previousSlot = to;
            to = 0;
            for (int i = 1; i < slots.size(); i++) {
                View previous = slots.get(i - 1);
                if (center < (position(previous) + size(previous) + position(slots.get(i))) / 2f) break;
                to = i;
            }
            if (to != previousSlot) {
                KeyFeedback.vibrate(dragged, InputSettings.VIBRATION.read(settings), settings);
                for (int i = 0; i < slots.size(); i++) {
                    if (i == from) continue;
                    int dest = Tools.previewSlot(i, from, to);
                    if (dest == Tools.previewSlot(i, from, previousSlot)) continue;
                    // Wrapped labels can produce unequal row heights; move by the gap left by the drag.
                    View slot = slots.get(i);
                    ViewPropertyAnimator slide = slot.animate().setDuration(110);
                    if (scroll == null) slide.translationX(position(slots.get(dest)) - position(slot));
                    else slide.translationY((dest - i) * (size(dragged) + ((LayoutParams) dragged.getLayoutParams()).bottomMargin));
                }
                invalidate();
            }
            if (scroll == null) return;
            scroll.getLocationOnScreen(location);
            float y = finger - location[1];
            int edge = Math.min(s.dp(44), scroll.getHeight() / 4);
            int step = y < edge && to > 0 ? -s.dp(6) : y > scroll.getHeight() - edge && to + 1 < slots.size() ? s.dp(6) : 0;
            if (step != 0 && scroll.canScrollVertically(step)) {
                scroll.scrollBy(0, step);
                postOnAnimation(autoScroll);
            }
        }

        private void cancel() {
            single = false;
            if (from < 0) return;
            removeCallbacks(autoScroll);
            requestDisallowInterceptTouchEvent(false);
            View dragged = slots.get(from);
            dragged.setForeground(null);
            dragged.setTranslationZ(0);
            dragged.setScaleX(1);
            dragged.setScaleY(1);
            for (View slot : slots) {
                slot.animate().cancel();
                shift(slot, 0);
            }
            from = -1;
            landing = null;
            invalidate();
        }

        @Override protected void onDetachedFromWindow() { cancel(); super.onDetachedFromWindow(); }
        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (!focused) cancel();
        }
    }
}
