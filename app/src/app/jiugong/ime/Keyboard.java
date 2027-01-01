package app.jiugong.ime;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import java.util.function.Consumer;
import android.widget.*;
import java.util.*;

import static android.media.AudioManager.*;
import static android.view.ViewGroup.LayoutParams.*;
import static app.jiugong.ime.JiugongService.Mode;

final class Keyboard {
    interface Listener { void key(String action); }
    final LinearLayout view;
    private final Style s;
    private final Listener listener;
    private final KeyFeedback feedback;
    private final LinearLayout toolbar, pad;
    private int height, candidateHeightDp, candidateSp, expandedSp;
    private boolean wide;
    private PinyinGrid pinyinGrid, englishRows;
    private SideColumn side, expandedSide;
    private LinearLayout expandedBody;
    private ScrollView expandedScroll, textScroll;
    private final StripMetrics.Position expandedPosition = new StripMetrics.Position();
    private ReadingStrip reading, candidates, abbreviationStrip;
    private String[] lastCandidates = {};
    private String barInput;
    private PopupMenu candidateMenu;
    private boolean barLoading;
    private boolean touching;
    private boolean singleTouch, barLiteral;
    private float fingerX, fingerY;
    private SelectionStrip selection;
    private LinearLayout overlay;
    private Runnable pendingBar;
    private CandidateFlow flow;
    List<CandidatePanel.Item> expandedItems = Collections.emptyList();
    private LinearLayout toolBody, clipEditor;
    private EditText clipField;
    private ImageView activeIcon;
    private TextView selectionToggle, copyButton, cutButton;
    private TextView heightValue;
    private Runnable refitHeight;
    private final int systemNavigationBarHeight;
    private final BackspaceRepeat repeat;
    private boolean deleteSwipe;
    private DeleteKey activeDelete, expandedDelete;
    private TextView deleteNotice;
    private final CandidateBox candidateBox;
    private String enterLabel = "回车";
    private boolean composing;
    private String readingText = "";
    String readingText() { return readingText; }
    private TextView pinyinEnter;
    private Runnable refitEnter;
    private String symbolCategory = "默认";
    private String[] sideSymbols;
    private List<String> recentSymbols = Collections.emptyList();
    private KeyLayout layouts;
    private final Map<TextView, Runnable> editedEnter = new LinkedHashMap<>();
    private boolean directStrip;

    Keyboard(Context context, Listener listener, CandidateBox candidateBox) {
        this.listener = listener;
        feedback = new KeyFeedback(context.getSharedPreferences("settings", Context.MODE_PRIVATE),
                new AndroidFeedback(context)::play);
        s = new Style(context);
        this.candidateBox = candidateBox;
        systemNavigationBarHeight = readNavigationBarHeight(context);
        view = new LinearLayout(context) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) touching = singleTouch = true;
                fingerX = event.getX();
                fingerY = event.getY();
                String choice = null;
                if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN) {
                    singleTouch = false;
                    cancelDelete();
                    closeStrip();
                } else if (selection != null && action == MotionEvent.ACTION_MOVE) {
                    int old = selection.selected();
                    selection.move(fingerX, fingerY);
                    if (selection.selected() != old) highlight();
                } else if (selection != null && action == MotionEvent.ACTION_UP) {
                    choice = selection.finish(fingerX, fingerY);
                    if (choice != null) feedback.sound(FX_KEYPRESS_STANDARD);
                    if (directStrip && choice != null && choice.startsWith("英文长按/"))
                        choice = "直输/" + choice.substring(5);
                    closeStrip();
                }
                boolean handled = super.dispatchTouchEvent(event);
                if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL || !handled) {
                    touching = false;
                    closeStrip();
                    if (choice != null) listener.key(choice);
                    // Let Android dispatch the original child's posted click first.
                    if (pendingBar != null) post(() -> {
                        if (!touching && pendingBar != null) pendingBar.run();
                    });
                }
                return handled;
            }

            @Override public void onWindowFocusChanged(boolean focused) {
                super.onWindowFocusChanged(focused);
                if (!focused) {
                    touching = false;
                    closeStrip();
                    cancelDelete();
                    repeat.stop();
                    if (pendingBar != null) pendingBar.run();
                }
            }
        };
        view.setOrientation(LinearLayout.VERTICAL);
        repeat = new BackspaceRepeat(listener, view::postDelayed, view::removeCallbacks);
        view.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { v.requestApplyInsets(); }
            @Override public void onViewDetachedFromWindow(View v) { stopTouch(); }
        });
        view.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        view.setBackgroundColor(s.surface());
        applyBottomPadding(view, -1);
        view.setOnApplyWindowInsetsListener((v, insets) -> {
            applyBottomPadding(v, insets == null ? -1 : insets.getSystemWindowInsetBottom());
            return insets;
        });
        toolbar = column();
        toolbar.setBackgroundColor(s.panel());
        pad = column();
        int inset = s.dp(KeyboardGrid.PAD_DP);
        pad.setPadding(inset, inset, inset, s.dp(KeyboardGrid.BOTTOM_DP));
        view.addView(toolbar, MATCH_PARENT, WRAP_CONTENT);
        view.addView(pad, MATCH_PARENT, WRAP_CONTENT);
    }

    boolean themeChanged(int uiMode) { return s.themeChanged(uiMode); }

    boolean updateSizes(int portraitDp, int barDp, int sizeSp) {
        Resources resources = s.context.getResources();
        boolean landscape = resources.getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int nextHeight = s.dp(InputSettings.rowDp(portraitDp, landscape));
        boolean resize = height != nextHeight || wide != landscape || candidateHeightDp != barDp;
        if (!resize && candidateSp == sizeSp) return false;
        candidateSp = sizeSp;
        expandedSp = InputSettings.expandedSp(sizeSp);
        if (resize) {
            wide = landscape;
            height = nextHeight;
            candidateHeightDp = barDp;
            float density = resources.getDisplayMetrics().density;
            pinyinGrid = new PinyinGrid(height, density);
            englishRows = new PinyinGrid(height, density, true);
            if (expandedBody != null) view.removeView(expandedBody);
            buildExpandedPanel();
        }
        return true;
    }

    private static int readNavigationBarHeight(Context context) {
        Resources resources = context.getResources();
        int id = resources.getIdentifier("navigation_bar_height", "dimen", "android");
        return id == 0 ? 0 : resources.getDimensionPixelSize(id);
    }

    private void applyBottomPadding(View target, int windowInsetBottom) {
        target.setPadding(target.getPaddingLeft(), target.getPaddingTop(), target.getPaddingRight(),
                NavigationPadding.resolveBottom(windowInsetBottom, systemNavigationBarHeight));
    }

    void stopTouch() {
        if (candidateMenu != null) candidateMenu.dismiss();
        cancelDelete();
        dismissDeleteHint();
        touching = false;
        closeStrip();
        pendingBar = null;
        repeat.stop();
    }

    void clear() {
        stopTouch();
        composing = false;
        barInput = null;
        lastCandidates = new String[0];
        readingText = "";
        reading = candidates = abbreviationStrip = null;
        showPanel(false);
        toolbar.removeAllViews();
    }

    private LinearLayout column() {
        LinearLayout c = new LinearLayout(s.context);
        c.setOrientation(LinearLayout.VERTICAL);
        return c;
    }

    private LinearLayout row(LinearLayout parent, int h) {
        LinearLayout r = new LinearLayout(s.context);
        r.setGravity(Gravity.CENTER_VERTICAL);
        parent.addView(r, MATCH_PARENT, h);
        return r;
    }

    private void bindPress(View target, int effect, View.OnTouchListener gesture) {
        feedback.bind(target, effect, gesture);
    }

    private void bindTap(View target) {
        bindPress(target, FX_KEY_CLICK, null);
    }

    private static int keyEffect(String action) {
        switch (action) {
            case "空格": case "选择/空格": return FX_KEYPRESS_SPACEBAR;
            case "退格": case "选择/退格": case "行高/删除": return FX_KEYPRESS_DELETE;
            case "回车": case "选择/回车": return FX_KEYPRESS_RETURN;
            default: return action.startsWith("选择/") || action.startsWith("行高/") || "候选切换".equals(action)
                    ? FX_KEY_CLICK : FX_KEYPRESS_STANDARD;
        }
    }

    private void bindKey(View v, int bg, String action) {
        v.setBackground(s.key(bg, 10));
        v.setElevation(s.dp(1));
        v.setFocusable(true);
        int effect = keyEffect(action);
        if ("无动作".equals(action)) v.setSoundEffectsEnabled(false);
        else if (effect != FX_KEYPRESS_DELETE) bindPress(v, effect, null);
        // Enter uses the platform's single click on release, with no repeat timer.
        v.setOnClickListener(button -> listener.key(action));
    }

    private void item(LinearLayout row, View v, float weight, int bg, String action) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, MATCH_PARENT, weight);
        int margin = s.dp(KeyboardGrid.MARGIN_DP);
        lp.setMargins(margin, margin, margin, margin);
        bindKey(v, bg, action);
        row.addView(v, lp);
    }

    private void erase(LinearLayout r, float weight) {
        item(r, eraseKey(), weight, s.alt(), "退格");
    }

    private ImageView eraseKey() {
        return eraseKey("退格");
    }

    void enableDeleteSwipe(boolean enabled) {
        if (deleteSwipe == enabled) return;
        cancelDelete();
        deleteSwipe = enabled;
        if (expandedDelete != null) expandedDelete.describe();
    }

    private void dismissDeleteHint() {
        if (deleteNotice != null) toolbar.getOverlay().remove(deleteNotice);
        deleteNotice = null;
    }

    void deleteHint(String message) {
        dismissDeleteHint();
        TextView notice = s.text(message, 15, s.ink());
        notice.setBackgroundColor(s.surface());
        notice.setGravity(Gravity.CENTER);
        notice.measure(View.MeasureSpec.makeMeasureSpec(toolbar.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(toolbar.getHeight(), View.MeasureSpec.EXACTLY));
        notice.layout(0, 0, toolbar.getWidth(), toolbar.getHeight());
        toolbar.getOverlay().add(notice);
        deleteNotice = notice;
        toolbar.postDelayed(() -> { if (deleteNotice == notice) dismissDeleteHint(); }, 1000);
    }

    private void cancelDelete() {
        if (activeDelete == null) return;
        DeleteKey back = activeDelete;
        activeDelete = null;
        back.removeCallbacks(back.hold);
        back.swipe.cancel();
        back.target.setPressed(false);
        back.invalidate();
        repeat.stop();
    }

    private final class DeleteKey extends ImageView {
        private View target = this;
        final DeleteSwipe swipe = new DeleteSwipe(ViewConfiguration.get(s.context).getScaledTouchSlop(),
                s.dp(24), s.dp(8));
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Runnable hold = () -> {
            if (activeDelete == this && singleTouch && isShown() && swipe.longPress()) target.performLongClick();
        };

        DeleteKey() {
            super(s.context);
            paint.setColor(s.ink());
            paint.setTextAlign(Paint.Align.CENTER);
        }

        void describe() {
            setContentDescription(deleteSwipe ? "退格，长按连续删除，上滑清空全部，下滑撤回上次删除" : "退格，长按连续删除");
        }

        @Override protected void onDraw(Canvas canvas) {
            String face = swipe.face();
            if (face.isEmpty()) {
                super.onDraw(canvas);
                return;
            }
            paint.setFakeBoldText(face.length() > 1);
            paint.setTextSize(Math.min(s.dp(20), Math.min(getHeight() * .7f, getWidth() * .45f)));
            canvas.drawText(face, getWidth() / 2f, (getHeight() - paint.ascent() - paint.descent()) / 2f, paint);
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (!focused) {
                cancelLongPress();
                cancelDelete();
                repeat.stop();
            }
        }

        boolean touch(View button, MotionEvent event) {
            float touchX = event.getX(), touchY = event.getY();
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                cancelDelete();
                dismissDeleteHint();
                target = button;
                if (!singleTouch || !swipe.start(touchX, touchY, target.getWidth(), target.getHeight(),
                        LayoutBoard.bindDeleteArea(target, swipe))) return true;
                activeDelete = this;
                target.getParent().requestDisallowInterceptTouchEvent(true);
                repeat.down(target);
                target.setPressed(true);
                postDelayed(hold, ViewConfiguration.getLongPressTimeout());
            } else if (activeDelete == this) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_MOVE:
                        if (swipe.repeating()) {
                            if (!repeat.move(target, touchX, touchY, target.getWidth(), target.getHeight())) cancelDelete();
                        } else {
                            swipe.move(touchX, touchY);
                            if (!swipe.face().isEmpty()) removeCallbacks(hold);
                            invalidate();
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                        String action = swipe.finish(touchX, touchY);
                        cancelDelete();
                        if ("退格".equals(action)) target.performClick();
                        else if (action != null) listener.key(action);
                        break;
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_CANCEL:
                        cancelDelete();
                        break;
                }
            }
            return true;
        }
    }

    private DeleteKey eraseKey(String action) {
        DeleteKey back = new DeleteKey();
        back.setImageResource(R.drawable.erase);
        back.setColorFilter(s.ink());
        back.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        if ("退格".equals(action)) back.describe();
        else back.setContentDescription("退格，长按连续删除");
        bindRepeat(back, action);
        return back;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindRepeat(View back, String action) {
        back.setOnFocusChangeListener((v, focused) -> {
            if (!focused) {
                v.cancelLongPress();
                if (LayoutBoard.anchor(v) == activeDelete) cancelDelete();
                repeat.stop();
            }
        });
        back.setOnLongClickListener(v -> {
            repeat.longPress(v, action);
            return true;
        });
        bindPress(back, keyEffect(action), (v, event) -> {
            if (deleteSwipe && "退格".equals(action)) return ((DeleteKey) LayoutBoard.anchor(v)).touch(v, event);
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    repeat.down(v);
                    break;
                case MotionEvent.ACTION_MOVE:
                    if (repeat.move(v, event.getX(), event.getY(), v.getWidth(), v.getHeight())) break;
                    // Cancel the platform's pending tap/long-click even within touch slop.
                    return cancelPress(v, event);
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    repeat.stop();
                    break;
            }
            return false;
        });
    }

    private void closeStrip() {
        if (overlay != null) view.getOverlay().remove(overlay);
        overlay = null;
        selection = null;
    }

    private void highlight() {
        for (int i = 0; i < overlay.getChildCount(); i++) {
            TextView cell = (TextView) overlay.getChildAt(i);
            boolean active = i == selection.selected();
            cell.setTextColor(active ? s.onAccent() : s.ink());
            cell.setBackgroundColor(active ? s.accent() : s.keySurface());
        }
    }

    private void bindStrip(View key, String labels, String tap) {
        feedback.bindStrip(key);
        key.setOnClickListener(v -> {
            feedback.sound(FX_KEYPRESS_STANDARD);
            listener.key(tap);
        });
        key.setOnLongClickListener(v -> {
            if (!touching || !singleTouch || !v.isShown()) return true;
            v = LayoutBoard.anchor(v);
            android.graphics.Rect bounds = new android.graphics.Rect(0, 0, v.getWidth(), v.getHeight());
            view.offsetDescendantRectToMyCoords(v, bounds);
            int bottom = bounds.top - s.dp(2);
            if (bottom <= 0 || view.getWidth() <= 0) return true;
            closeStrip();
            SelectionStrip strip = new SelectionStrip(labels, view.getWidth(), bounds.centerX(),
                    bottom, s.dp(44), s.dp(46), fingerX,
                    ViewConfiguration.get(s.context).getScaledTouchSlop(), bounds.bottom, s.dp(72), s.dp(5));
            selection = strip;
            overlay = new LinearLayout(s.context);
            overlay.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
            overlay.setBackground(s.round(s.keySurface(), 9));
            overlay.setClipToOutline(true);
            overlay.setElevation(s.dp(6));
            for (int i = 0; i < labels.length(); ++i) {
                int width = strip.edge(i + 1) - strip.edge(i);
                TextView cell = s.text(labels.substring(i, i + 1), 21, s.ink());
                fitRow(cell, strip.height);
                fitLabel(cell);
                if (i > 0) {
                    ColorDrawable rule = new ColorDrawable(s.muted());
                    rule.setAlpha(64);
                    cell.setForeground(new InsetDrawable(rule, 0, s.dp(7), width - s.dp(1), s.dp(7)));
                }
                overlay.addView(cell, width, strip.height);
            }
            highlight();
            overlay.measure(View.MeasureSpec.makeMeasureSpec(strip.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(strip.height, View.MeasureSpec.EXACTLY));
            overlay.layout(strip.left, strip.top, strip.left + strip.width, bottom);
            view.getOverlay().add(overlay);
            return true;
        });
    }

    // In initials fallback a short lowercase tap changes only the first initial.
    private void bindLetterLock(TextView button, String value) {
        if (Composition.isStripDigit(value)) {
            button.setContentDescription("数字 " + value + "，点按锁定");
            return;
        }
        if (value.length() != 1 || InitialFallback.keyOf(Character.toLowerCase(value.charAt(0))) == 0) return;
        button.setContentDescription("字母 " + value + "，长按锁定");
        button.setOnLongClickListener(v -> {
            listener.key("锁字母/" + value);
            return true;
        });
    }

    // 右列的数字和标点随功能列着色，空格和回车单独配色。
    private int gridInputColor(int column) {
        return column == PinyinGrid.COLUMNS - 1 ? s.alt() : s.keySurface();
    }

    private void t9(GridBoard board, int n, String abc) {
        FrameLayout key = new FrameLayout(s.context);
        key.setContentDescription(n + " " + abc + (n == 1 ? "，长按输入1" : "，长按滑选字母或数字"));
        boolean compact = wide;
        keyFace(key, abc, compact ? 14 : 18, Integer.toString(n));
        board.key(key, 1 + (n - 1) % 3, (n - 1) / 3, s.keySurface(), n == 1 ? "分词" : Integer.toString(n));
        if (n != 1) bindStrip(key, SelectionStrip.nine((char) ('0' + n)), Integer.toString(n));
        else key.setOnLongClickListener(v -> {
            listener.key("长按/1");
            return true;
        });
    }

    private void keyFace(FrameLayout key, String text, int size, String hint) {
        boolean compact = wide;
        int cap = s.dp(KeyboardGrid.hintDp(compact));
        TextView value = fitted(text, size, s.ink());
        value.setPadding(0, cap + s.dp(2), 0, 0);
        key.addView(value, MATCH_PARENT, MATCH_PARENT);
        if (hint == null || hint.isEmpty()) return;
        hint(key, hint);
    }

    private void spaceFace(FrameLayout key) {
        TextView value = fitted("空格", KeyboardGrid.LABEL_SP, s.ink());
        // Keep the label on the same centre line as the adjacent function keys.
        int inset = s.dp(13);
        value.setPadding(inset, 0, inset, 0);
        key.addView(value, MATCH_PARENT, MATCH_PARENT);
    }

    private void hint(FrameLayout key, String hint) {
        boolean compact = wide;
        int cap = s.dp(KeyboardGrid.hintDp(compact));
        TextView digit = fitted(hint, compact ? 10 : 12, s.ink());
        digit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        digit.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH_PARENT, cap, Gravity.TOP | Gravity.END);
        lp.setMargins(0, s.dp(2), s.dp(4), 0);
        key.addView(digit, lp);
    }

    /** The two panels share the same data source and click behavior. */
    private final class SideColumn {
        private final ScrollView scroll;
        private final LinearLayout itemsView;
        private final boolean expanded;
        private List<String> items = Collections.emptyList();
        private boolean punctuation;
        private int lockCount;
        private boolean chosen;

        SideColumn(boolean expanded) {
            this.expanded = expanded;
            scroll = new ScrollView(s.context);
            scroll.setFillViewport(true);
            scroll.setVerticalScrollBarEnabled(false);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
            itemsView = new LinearLayout(s.context);
            itemsView.setOrientation(LinearLayout.VERTICAL);
            scroll.addView(itemsView, MATCH_PARENT, WRAP_CONTENT);
            scroll.setBackground(s.round(s.alt(), 10));
            scroll.setClipToOutline(true);
        }

        private void rebuild() {
            itemsView.removeAllViews();
            CandidateBox.SyllableRows rows = expanded ? new CandidateBox.SyllableRows(
                    scroll.getLayoutParams().height, items.size(), s.dp(CandidateBox.EXPANDED_ROW_DP)) : null;
            int line = s.dp(1);
            int count = items.size() + (punctuation ? 1 : 0);
            for (int index = 0; index < count; ++index) {
                boolean customize = index == items.size();
                String value = customize ? "自定义" : items.get(index);
                TextView button = s.text(value, customize ? 14 : punctuation ? 21 : value.length() >= 5 ? 13 : 15,
                        customize || chosen ? s.accent() : s.ink());
                button.setIncludeFontPadding(true);
                fitLabel(button);
                button.setContentDescription(customize ? "自定义符号" : (punctuation ? "标点 " : "音节 ") + value + (chosen ? "，已选" : ""));
                button.setBackground(s.key(s.alt(), 0));
                String action = punctuation ? KeyboardGrid.markAction(value) : chosen ? "解锁/" + index : "音/" + value;
                bindTap(button);
                button.setOnClickListener(v -> listener.key(action));
                if (!punctuation && !chosen) bindLetterLock(button, value);
                String alternate = punctuation ? Punctuation.alternate(value) : null;
                if (alternate != null) {
                    button.setContentDescription("标点 " + value + "，长按输入" + alternate);
                    button.setOnLongClickListener(v -> {
                        listener.key(alternate);
                        return true;
                    });
                }
                int cellHeight = expanded ? rows.cellHeight(index) : pinyinGrid.cellHeight(index);
                if (index > 0) {
                    // Draw inside the scrolling cell so the rule consumes none of its height.
                    ColorDrawable rule = new ColorDrawable(s.muted());
                    rule.setAlpha(64);
                    button.setForeground(new InsetDrawable(rule, s.dp(8), 0, s.dp(8), cellHeight - line));
                }
                itemsView.addView(button, MATCH_PARENT, cellHeight);
            }
        }

        void update(Composition c) {
            if (c.empty() || c.isLiteral()) showPunctuation();
            else setItems(false, c.stripOptions(), c.lockedCount(), c.fullyLocked());
        }

        void showPunctuation() {
            setItems(true, Arrays.asList(sideSymbols), 0, false);
        }

        void showNumbers(boolean phone) {
            setItems(true, Arrays.asList(KeyboardGrid.numberSide(phone, sideSymbols)), 0, false);
        }

        private void setItems(boolean marks, List<String> next, int locks, boolean selected) {
            if (punctuation == marks && items.equals(next) && lockCount == locks && chosen == selected) return;
            punctuation = marks;
            items = next;
            lockCount = locks;
            chosen = selected;
            rebuild();
            scroll.scrollTo(0, 0);
        }
    }

    private TextView fitted(String text, int size, int color) {
        TextView v = s.text(text, size, color);
        fitLabel(v);
        return v;
    }

    private void fitLabel(TextView v) {
        fitLabel(v, 1f);
    }

    private Runnable fitLabel(TextView v, float widthShare) {
        v.setSingleLine();
        // Always measure from the original size so a wider window or shorter label restores it on API 24 too.
        float size = v.getTextSize();
        android.graphics.Paint basePaint = new android.graphics.Paint(v.getPaint());
        basePaint.setTextSize(size);
        float textHeight;
        if (v.getIncludeFontPadding()) {
            android.graphics.Paint.FontMetricsInt metrics = basePaint.getFontMetricsInt();
            textHeight = metrics.bottom - metrics.top;
        } else {
            textHeight = basePaint.getFontSpacing();
        }
        Runnable apply = () -> {
            String text = v.getText().toString();
            if (text.isEmpty()) return;
            int w = v.getWidth() - v.getCompoundPaddingLeft() - v.getCompoundPaddingRight();
            int h = v.getHeight() - v.getCompoundPaddingTop() - v.getCompoundPaddingBottom();
            if (w <= 2 || h <= 0) return;
            float textWidth = basePaint.measureText(text) / widthShare;
            int room = v.getIncludeFontPadding() ? h - 2 : h;
            float fitted = KeyboardGrid.fit(size, textWidth, textHeight, w, room);
            if (Math.abs(v.getTextSize() - fitted) > 0.5f)
                v.setTextSize(TypedValue.COMPLEX_UNIT_PX, fitted);
        };
        v.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> apply.run());
        return apply;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void bindSpace(View key) {
        SpaceSwipe swipe = new SpaceSwipe(s.dp(16), listener);
        key.setContentDescription("空格，左右滑动移动光标");
        bindPress(key, FX_KEYPRESS_SPACEBAR, (v, event) -> {
            float x = event.getX(), y = event.getY();
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    swipe.start(x, y, composing);
                    v.setPressed(true);
                    break;
                case MotionEvent.ACTION_MOVE:
                    v.setPressed(swipe.move(x, y));
                    break;
                case MotionEvent.ACTION_UP:
                    v.setPressed(false);
                    if (swipe.finish(x, y)) v.performClick();
                    break;
                case MotionEvent.ACTION_POINTER_DOWN:
                case MotionEvent.ACTION_CANCEL:
                    swipe.cancel();
                    v.setPressed(false);
                    break;
            }
            return true;
        });
    }

    /** Pinyin and numbers share row positions and the three-row punctuation column. */
    private final class GridBoard extends FrameLayout {
        private final LayoutParams[][] cells = new LayoutParams[PinyinGrid.ROWS][PinyinGrid.COLUMNS];

        private final boolean numbers;

        GridBoard(boolean numbers) {
            super(s.context);
            this.numbers = numbers;
        }

        void place(View v, int col, int row) {
            int h = col == 0 && row == 0 ? pinyinGrid.sideHeight() : pinyinGrid.keyHeight();
            LayoutParams lp = new LayoutParams(0, h, Gravity.TOP | Gravity.START);
            lp.topMargin = pinyinGrid.top(row);
            cells[row][col] = lp;
            addView(v, lp);
        }

        void key(View v, int col, int row, int bg, String action) {
            bindKey(v, bg, action);
            place(v, col, row);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            pinyinGrid.setWidth(MeasureSpec.getSize(widthSpec));
            for (int row = 0; row < cells.length; row++) {
                boolean bottom = row == cells.length - 1;
                for (int col = 0; col < cells[row].length; col++) {
                    LayoutParams lp = cells[row][col];
                    if (lp == null) continue;
                    float left = numbers ? pinyinGrid.numberLeft(col) : pinyinGrid.left(col, bottom);
                    float right = numbers ? pinyinGrid.numberRight(col) : pinyinGrid.right(col, bottom);
                    lp.leftMargin = Math.round(left);
                    lp.width = Math.round(right) - lp.leftMargin;
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private void pinyinLayout() {
        GridBoard board = new GridBoard(false);
        pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS);
        side = new SideColumn(false);
        board.place(side.scroll, 0, 0);
        String[] keys = {"分词", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"};
        for (int i = 0; i < keys.length; i++) t9(board, i + 1, keys[i]);
        board.key(eraseKey(), 4, 0, s.alt(), "退格");
        TextView retype = fitted("重输", KeyboardGrid.LABEL_SP, s.ink());
        board.key(retype, 4, 1, s.alt(), "重输");
        board.key(fitted("0", 21, s.ink()), 4, 2, s.alt(), "0");
        pinyinEnter = s.text(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent());
        refitEnter = fitLabel(pinyinEnter, 1f);
        board.key(pinyinEnter, 4, 3, s.accent(), "回车");
        bottomPinyin(board);
    }

    private void bottomPinyin(GridBoard board) {
        board.key(fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 0, 3, s.alt(), "符号");
        board.key(fitted("123", KeyboardGrid.LABEL_SP, s.ink()), 1, 3, s.alt(), "数字");

        FrameLayout space = new FrameLayout(s.context);
        spaceFace(space);
        board.key(space, 2, 3, s.keySurface(), "空格");
        bindSpace(space);

        FrameLayout language = new FrameLayout(s.context);
        language.setContentDescription("中/英，切换到英文");
        int inset = s.dp(6);
        int room = pinyinGrid.keyHeight() - 2 * inset;
        int upper = Math.round(room * 16f / (16 + 13));
        languageLabel(language, "中", 16, s.ink(), Gravity.TOP | Gravity.START, upper, inset);
        languageLabel(language, "英", 13, s.ink(), Gravity.BOTTOM | Gravity.END, room - upper, inset);
        board.key(language, 3, 3, s.alt(), "英文");
    }

    private void languageLabel(FrameLayout key, String text, int size, int color, int gravity, int h, int inset) {
        TextView label = fitted(text, size, color);
        languageLabel(key, label, gravity, h, inset);
    }

    private void languageLabel(FrameLayout key, TextView label, int gravity, int h, int inset) {
        label.setGravity(gravity);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(MATCH_PARENT, h, gravity);
        lp.setMargins(inset, inset, inset, inset);
        key.addView(label, lp);
    }

    private void numbersLayout(boolean phone) {
        GridBoard board = new GridBoard(true);
        pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS);
        SideColumn marks = new SideColumn(false);
        marks.showNumbers(phone);
        board.place(marks.scroll, 0, 0);
        board.key(fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 0, 3, s.alt(), "符号");
        for (int row = 0; row < PinyinGrid.ROWS; row++) {
            for (int col = 1; col < PinyinGrid.COLUMNS; col++) {
                String action = KeyboardGrid.numberAction(row, col);
                if ("退格".equals(action)) {
                    board.key(eraseKey(), col, row, s.alt(), action);
                } else if ("空格".equals(action)) {
                    FrameLayout space = new FrameLayout(s.context);
                    spaceFace(space);
                    board.key(space, col, row, s.keySurface(), action);
                    bindSpace(space);
                } else if ("返回".equals(action) || "回车".equals(action)) {
                    boolean enter = "回车".equals(action);
                    String label = enter ? enterLabel : "返回";
                    board.key(fitted(label, KeyboardGrid.LABEL_SP, enter ? s.onAccent() : s.ink()),
                            col, row, enter ? s.accent() : s.alt(), action);
                } else {
                    board.key(fitted(action, 21, s.ink()), col, row, gridInputColor(col), action);
                }
            }
        }
    }

    private final class EnglishBoard extends FrameLayout {
        private final EnglishGrid grid = new EnglishGrid(s.context.getResources().getDisplayMetrics().density);
        private final LayoutParams[][] cells = new LayoutParams[PinyinGrid.ROWS][];

        EnglishBoard() {
            super(s.context);
            for (int row = 0; row < cells.length; row++) cells[row] = new LayoutParams[EnglishGrid.columns(row)];
        }

        void key(View key, int row, int col, int bg, String action) {
            bindKey(key, bg, action);
            LayoutParams lp = new LayoutParams(0, englishRows.keyHeight(), Gravity.TOP | Gravity.START);
            lp.topMargin = englishRows.top(row);
            cells[row][col] = lp;
            addView(key, lp);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            grid.setWidth(MeasureSpec.getSize(widthSpec));
            for (int row = 0; row < cells.length; row++) {
                for (int col = 0; col < cells[row].length; col++) {
                    LayoutParams lp = cells[row][col];
                    lp.leftMargin = Math.round(grid.left(row, col));
                    lp.width = Math.round(grid.right(row, col)) - lp.leftMargin;
                }
            }
            super.onMeasure(widthSpec, heightSpec);
        }
    }

    private ImageView shiftKey(boolean upper, boolean locked) {
        ImageView arrow = new ImageView(s.context);
        arrow.setImageResource(locked ? R.drawable.shift_locked : upper ? R.drawable.shift_upper : R.drawable.shift_lower);
        arrow.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        arrow.setColorFilter(s.ink());
        arrow.setContentDescription(locked ? "大写锁定" : upper ? "小写" : "大写");
        return arrow;
    }

    private void lettersLayout(boolean chinese, boolean upper, boolean locked) {
        EnglishBoard board = new EnglishBoard();
        pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS);
        for (int row = 0; row < 3; row++) {
            if (row == 2) board.key(shiftKey(upper, locked), 2, 0, s.alt(), "大写");
            for (int i = 0; i < EnglishGrid.letterCount(row); i++) {
                String text = EnglishGrid.letter(row, i, upper);
                String hold = EnglishGrid.hold(row, i);
                FrameLayout key = new FrameLayout(s.context);
                keyFace(key, text, wide ? 16 : 20, hold);
                board.key(key, row, row == 2 ? i + 1 : i, s.keySurface(), text);
                if (!hold.isEmpty()) bindStrip(key, SelectionStrip.english(text, hold), text);
            }
        }
        board.key(eraseKey(), 2, 8, s.alt(), "退格");
        bottomLetters(board, chinese);
    }

    private void bottomLetters(EnglishBoard board, boolean chinese) {
        board.key(fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 3, 0, s.alt(), "符号");
        board.key(fitted("123", KeyboardGrid.LABEL_SP, s.ink()), 3, 1, s.alt(), "数字");
        board.key(fitted(",", 21, s.ink()), 3, 2, s.keySurface(), ",");
        FrameLayout space = new FrameLayout(s.context);
        spaceFace(space);
        board.key(space, 3, 3, s.keySurface(), "空格");
        bindSpace(space);
        board.key(fitted(".", 21, s.ink()), 3, 4, s.keySurface(), ".");

        FrameLayout language = new FrameLayout(s.context);
        language.setContentDescription(chinese ? "中/英，切换到中文" : "中/英");
        int inset = s.dp(6);
        int room = englishRows.keyHeight() - 2 * inset;
        int upper = Math.round(room * 13f / (16 + 13));
        // Keep the secondary glyph smaller even when both would hit the same width limit.
        TextView secondary = s.text("中", 13, s.ink());
        fitLabel(secondary, 13f / 16);
        languageLabel(language, secondary, Gravity.TOP | Gravity.START, upper, inset);
        languageLabel(language, "英", 16, s.ink(), Gravity.BOTTOM | Gravity.END, room - upper, inset);
        board.key(language, 3, 5, s.alt(), chinese ? "中文" : "英文");
        board.key(fitted(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent()), 3, 6, s.accent(), "回车");
    }

    private void symbolKey(LinearLayout row, String symbol) {
        if ("删除".equals(symbol)) {
            erase(row, 1);
            return;
        }
        String action = symbol.isEmpty() ? "无动作" : "符号/" + symbol;
        TextView key = fitted(symbol, symbol.length() > 2 ? 14 : 21, s.ink());
        item(row, key, 1, s.keySurface(), action);
    }

    private void symbolsLayout() {
        ScrollView scroll = new ScrollView(s.context);
        LinearLayout pages = column();
        scroll.addView(pages, MATCH_PARENT, WRAP_CONTENT);
        pad.addView(scroll, MATCH_PARENT, 3 * height);
        for (List<String> grid : SymbolLayout.pages(symbolCategory, recentSymbols)) {
            for (int i = 0; i < 3; ++i) {
                LinearLayout r = row(pages, height);
                for (int j = 0; j < 10; ++j) symbolKey(r, grid.get(i * 10 + j));
            }
        }
        LinearLayout categories = row(pad, height);
        LinearLayout strip = strip(categories);
        strip.setBackgroundColor(s.alt());
        for (String category : SymbolLayout.categories())
            label(strip, category, 13, category.equals(symbolCategory) ? s.accent() : s.ink(),
                    "返回".equals(category) ? "符号返回" : "符号分类/" + category, Gravity.CENTER_VERTICAL);
    }

    void layout(Mode mode, boolean chinese, boolean upper, boolean shiftLocked,
                String[] sideSymbols, String symbolCategory, List<String> recentSymbols, boolean phone) {
        clear();
        this.sideSymbols = sideSymbols;
        this.symbolCategory = symbolCategory == null ? "默认" : symbolCategory;
        this.recentSymbols = recentSymbols == null ? Collections.emptyList() : new ArrayList<>(recentSymbols);
        pad.removeAllViews();
        pinyinEnter = null;
        refitEnter = null;
        editedEnter.clear();
        directStrip = false;
        if (layouts != null) {
            String id = mode == Mode.PINYIN ? LayoutGrid.ZH : mode == Mode.LETTERS ? LayoutGrid.EN
                    : mode == Mode.NUMBERS ? LayoutGrid.NUM : LayoutGrid.SYM;
            KeyLayout.Page custom = layouts.custom(id);
            if (custom != null) {
                customLayout(custom, chinese, upper, shiftLocked, phone);
                return;
            }
        }
        if (mode == Mode.PINYIN) pinyinLayout();
        else if (mode == Mode.NUMBERS) numbersLayout(phone);
        else if (mode == Mode.LETTERS) lettersLayout(chinese, upper, shiftLocked);
        else symbolsLayout();
    }

    void setEnterLabel(String label) {
        enterLabel = label == null || label.isEmpty() ? "回车" : label;
        for (Map.Entry<TextView, Runnable> item : editedEnter.entrySet()) {
            if (enterLabel.contentEquals(item.getKey().getText())) continue;
            item.getKey().setText(enterLabel);
            item.getValue().run();
        }
        if (pinyinEnter != null && !enterLabel.contentEquals(pinyinEnter.getText())) {
            pinyinEnter.setText(enterLabel);
            if (refitEnter != null) refitEnter.run();
        }
    }

    void loadLayouts(SharedPreferences settings) { layouts = LayoutStore.read(settings); }

    void preview(KeyLayout draft, String id, SharedPreferences settings) {
        layouts = draft;
        view.setOnApplyWindowInsetsListener(null);
        view.setPadding(0, 0, 0, 0);
        updateSizes(InputSettings.ROW_HEIGHT.read(settings), InputSettings.CANDIDATE_HEIGHT.read(settings),
                InputSettings.CANDIDATE_SIZE.read(settings));
        Mode mode = LayoutGrid.ZH.equals(id) ? Mode.PINYIN : LayoutGrid.EN.equals(id) ? Mode.LETTERS
                : LayoutGrid.NUM.equals(id) ? Mode.NUMBERS : Mode.SYMBOLS;
        SymbolColumn column = mode == Mode.NUMBERS ? InputSettings.NUMBER_SYMBOLS : InputSettings.CHINESE_SYMBOLS;
        layout(mode, true, false, false, column.read(settings), "默认", Collections.emptyList(), false);
        if (mode == Mode.PINYIN) side.showPunctuation();
    }

    LayoutGeometry previewGeometry(String id) {
        return new LayoutGeometry(id, pad.getWidth() - pad.getPaddingLeft() - pad.getPaddingRight(), height,
                s.context.getResources().getDisplayMetrics().density);
    }

    private void customLayout(KeyLayout.Page page, boolean chinese, boolean upper, boolean locked, boolean phone) {
        boolean symbols = LayoutGrid.SYM.equals(page.id);
        directStrip = !LayoutGrid.EN.equals(page.id);
        if (symbols && !"默认".equals(symbolCategory)) {
            symbolsLayout();
            LinearLayout categories = (LinearLayout) pad.getChildAt(1);
            HorizontalScrollView scroll = (HorizontalScrollView) categories.getChildAt(0);
            LinearLayout strip = (LinearLayout) scroll.getChildAt(0);
            TextView home = label(strip, "默认", 13, s.ink(), "符号分类/默认", Gravity.CENTER_VERTICAL);
            strip.removeView(home);
            strip.addView(home, 1);
            return;
        }
        LayoutBoard board = new LayoutBoard(s, page, height);
        pad.addView(board, MATCH_PARENT, height * (symbols ? 3 : 4));
        if (LayoutGrid.ZH.equals(page.id) || LayoutGrid.NUM.equals(page.id)) {
            SideColumn column = new SideColumn(false);
            board.place(0, column.scroll, s.alt());
            if (LayoutGrid.ZH.equals(page.id)) side = column;
            else column.showNumbers(phone);
        }
        for (int cell = 0; cell < page.keys.length; cell++) {
            if (LayoutGrid.locked(page.id, cell) || page.group(cell).get(0) != cell) continue;
            customKey(board, page, cell, chinese, upper, locked);
        }
        if (symbols) {
            LinearLayout categories = strip(row(pad, height));
            categories.setBackgroundColor(s.alt());
            for (String category : SymbolLayout.categories())
                label(categories, category, 13, s.ink(), "返回".equals(category) ? "符号返回" : "符号分类/" + category,
                        Gravity.CENTER_VERTICAL);
        }
    }

    private void customKey(LayoutBoard board, KeyLayout.Page page, int cell, boolean chinese, boolean upper, boolean locked) {
        String key = page.keys[cell], text = LayoutGrid.label(key), action = key, choices = null;
        boolean english = LayoutGrid.EN.equals(page.id), pinyin = LayoutGrid.ZH.equals(page.id);
        int color = s.keySurface();
        View face;
        if ("退格".equals(key)) {
            face = eraseKey();
            color = s.alt();
        } else if ("大写".equals(key)) {
            face = shiftKey(upper, locked);
            color = s.alt();
        } else if ("空格".equals(key)) {
            face = fitted("空格", KeyboardGrid.LABEL_SP, s.ink());
        } else if ("分词".equals(key) || key.startsWith("组:")) {
            int digit = Arrays.asList(LayoutGrid.NINE).indexOf(key) + 1;
            FrameLayout nine = new FrameLayout(s.context);
            keyFace(nine, text, wide ? 14 : 18, Integer.toString(digit));
            nine.setContentDescription(digit + " " + text);
            if (digit != 1) {
                action = Integer.toString(digit);
                choices = SelectionStrip.nine((char) ('0' + digit));
            }
            face = nine;
        } else if (key.startsWith("字母:")) {
            FrameLayout letter = new FrameLayout(s.context);
            if (english && upper) text = text.toUpperCase(Locale.ROOT);
            String hint = LayoutGrid.HOLDS.get(key);
            keyFace(letter, text, wide ? 16 : 20, hint);
            choices = SelectionStrip.english(text, hint);
            action = english ? text : "直输/" + text;
            face = letter;
        } else if (key.startsWith("数:") || key.startsWith("标点:")) {
            if (pinyin || LayoutGrid.NUM.equals(page.id)) color = gridInputColor(cell % PinyinGrid.COLUMNS);
            if (key.startsWith("数:")) action = pinyin ? "直输/" + text : text;
            else action = LayoutGrid.SYM.equals(page.id) ? "符号/" + text : KeyboardGrid.markAction(text);
            face = fitted(text, text.length() > 2 ? 14 : 21, s.ink());
        } else if ((pinyin && key.equals("英文")) || (english && key.equals("中文"))) {
            face = customLanguage(pinyin, chinese);
            color = s.alt();
            if (!chinese && key.equals("中文")) action = "英文";
        } else if ("回车".equals(key)) {
            TextView enter = s.text(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent());
            editedEnter.put(enter, fitLabel(enter, 1f));
            face = enter;
            color = s.accent();
        } else {
            if (key.equals("数字")) text = "123";
            color = s.alt();
            if (!chinese && key.equals("中文")) action = text = "英文";
            face = fitted(text, KeyboardGrid.LABEL_SP, s.ink());
        }
        View target = board.place(cell, face, color);
        bindKey(target, color, action);
        if (target != face) {
            target.setBackground(null);
            target.setElevation(0);
            target.setWillNotDraw(false);
            if (key.equals("退格")) bindRepeat(target, action);
        }
        if (choices != null) bindStrip(target, choices, action);
        if (key.equals("分词")) target.setOnLongClickListener(button -> { listener.key("长按/1"); return true; });
        if (key.equals("空格")) bindSpace(target);
    }

    private View customLanguage(boolean pinyin, boolean chinese) {
        FrameLayout language = new FrameLayout(s.context);
        language.setContentDescription(pinyin ? "中/英，切换到英文" : chinese ? "中/英，切换到中文" : "中/英");
        int inset = s.dp(6), room = (pinyin ? pinyinGrid : englishRows).keyHeight() - 2 * inset;
        int upper = Math.round(room * (pinyin ? 16f : 13f) / 29);
        TextView first = s.text("中", pinyin ? 16 : 13, s.ink());
        fitLabel(first, pinyin ? 1f : 13f / 16);
        languageLabel(language, first, Gravity.TOP | Gravity.START, upper, inset);
        languageLabel(language, "英", pinyin ? 13 : 16, s.ink(), Gravity.BOTTOM | Gravity.END,
                room - upper, inset);
        return language;
    }

    private LinearLayout strip(LinearLayout parent) {
        HorizontalScrollView scroll = new HorizontalScrollView(s.context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout inner = new LinearLayout(s.context);
        inner.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(inner, WRAP_CONTENT, MATCH_PARENT);
        parent.addView(scroll, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        return inner;
    }

    private TextView label(LinearLayout r, String title, int size, int color, String action, int verticalGravity) {
        TextView v = s.text(title, size, color);
        v.setSingleLine();
        v.setGravity(Gravity.CENTER_HORIZONTAL | verticalGravity);
        v.setPadding(s.dp(12), 0, s.dp(12), 0);
        if (action != null) {
            v.setMinWidth(s.dp(CandidateBox.MIN_WORD_DP));
            v.setBackground(s.key(0, 9));
            bindTap(v);
            v.setOnClickListener(button -> listener.key(action));
        }
        r.addView(v, WRAP_CONTENT, MATCH_PARENT);
        return v;
    }

    private void buildExpandedPanel() {
        int bodyHeight = CandidateBox.expandedBodyHeight(height, pad.getPaddingTop() + pad.getPaddingBottom(),
                s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp)), s.dp(CandidateBox.EXPANDED_HEADER_DP));
        expandedBody = row(view, bodyHeight);
        expandedBody.setGravity(Gravity.TOP);
        expandedBody.setVisibility(View.GONE);
        int bottomPadding = s.dp(4);
        expandedBody.setPadding(s.dp(3), 0, s.dp(3), 0);
        int lineHeight = s.dp(CandidateBox.EXPANDED_ROW_DP);
        int viewport = CandidateBox.expandedViewport(bodyHeight, lineHeight);
        FrameLayout right = new FrameLayout(s.context);
        right.setBackgroundColor(s.keySurface());
        LinearLayout.LayoutParams rightParams = new LinearLayout.LayoutParams(0, MATCH_PARENT, 3.82f);
        // Keep the old bottom inset unless rounding the individual dp sizes would cost a row.
        rightParams.bottomMargin = Math.min(bottomPadding, bodyHeight - viewport);
        FrameLayout.LayoutParams eraseParams = new FrameLayout.LayoutParams(
                s.dp(CandidateBox.ERASE_WIDTH_DP), s.dp(CandidateBox.ERASE_HEIGHT_DP),
                Gravity.RIGHT | Gravity.BOTTOM);
        eraseParams.rightMargin = eraseParams.bottomMargin = s.dp(CandidateBox.ERASE_MARGIN_DP);

        expandedSide = new SideColumn(true);
        LinearLayout left = column();
        int margin = s.dp(KeyboardGrid.MARGIN_DP);
        LinearLayout.LayoutParams sideParams = new LinearLayout.LayoutParams(0, MATCH_PARENT, 0.82f);
        sideParams.setMargins(margin, margin, margin, rightParams.bottomMargin);
        int columnHeight = bodyHeight - sideParams.topMargin - sideParams.bottomMargin;
        int syllableHeight = CandidateBox.syllableViewport(columnHeight, eraseParams.height, eraseParams.bottomMargin);
        left.addView(expandedSide.scroll, MATCH_PARENT, syllableHeight);
        TextView returnKey = fitted("返回", KeyboardGrid.LABEL_SP, s.ink());
        bindKey(returnKey, s.alt(), "候选切换");
        LinearLayout.LayoutParams returnParams = new LinearLayout.LayoutParams(MATCH_PARENT, eraseParams.height);
        returnParams.topMargin = returnParams.bottomMargin = eraseParams.bottomMargin;
        left.addView(returnKey, returnParams);
        expandedBody.addView(left, sideParams);

        expandedBody.addView(right, rightParams);
        expandedScroll = new ScrollView(s.context) {
            @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
                super.onLayout(changed, l, t, r, b);
                if (getHeight() > 0) scrollTo(0, expandedPosition.restore(getScrollY(),
                        StripMetrics.end(flow.getHeight(), getHeight())));
            }
        };
        flow = new CandidateFlow(s, lineHeight);
        // Only the content scrolls past the key. The viewport still starts with full rows.
        flow.setPadding(0, 0, 0, eraseParams.height + eraseParams.bottomMargin);
        expandedScroll.addView(flow, MATCH_PARENT, WRAP_CONTENT);
        right.addView(expandedScroll, MATCH_PARENT, viewport);

        // Keep the delete target attached throughout a long press, including async refreshes.
        ImageView back = eraseKey();
        expandedDelete = (DeleteKey) back;
        bindKey(back, s.alt(), "退格");
        right.addView(back, eraseParams);
    }

    private void showPanel(boolean expanded) {
        if (toolBody != null) {
            stopTouch();
            view.removeView(toolBody);
            toolBody = null;
            textScroll = null;
            selectionToggle = copyButton = cutButton = null;
            heightValue = null;
            refitHeight = null;
            if (activeIcon != null) tintTool(activeIcon, false);
            activeIcon = null;
        }
        pad.setVisibility(expanded ? View.GONE : View.VISIBLE);
        expandedBody.setVisibility(expanded ? View.VISIBLE : View.GONE);
        if (!expanded) {
            expandedItems = Collections.emptyList();
            flow.removeAllViews();
        }
    }

    void openTool(String name) {
        stopTouch();
        showPanel(false);
        pad.setVisibility(View.GONE);
        activeIcon = toolbar.findViewWithTag(name);
        if (activeIcon != null) tintTool(activeIcon, true);
        toolBody = column();
        view.addView(toolBody, MATCH_PARENT, toolHeight());
    }

    private int toolHeight() { return 4 * height + pad.getPaddingTop() + pad.getPaddingBottom(); }

    void showTexts(TextPanel panel, TextPanel.Listener actions) {
        int previous = textScroll == null ? 0 : textScroll.getScrollY();
        toolBody.removeAllViews();
        ScrollView scroll = new ScrollView(s.context);
        textScroll = scroll;
        String paneTitle = panel.clipboard ? "剪贴板" : "常用语";
        if (android.os.Build.VERSION.SDK_INT >= 28) scroll.setAccessibilityPaneTitle(paneTitle);
        else scroll.setContentDescription(paneTitle);
        scroll.setFillViewport(true);
        LinearLayout rows = column();
        rows.setPadding(0, pad.getPaddingTop(), 0, pad.getPaddingBottom());
        rows.setGravity(Gravity.CENTER_VERTICAL);
        scroll.addView(rows, MATCH_PARENT, WRAP_CONTENT);
        toolBody.addView(scroll, MATCH_PARENT, MATCH_PARENT);
        if (panel.size() == 0) {
            String hint = panel.clipboard ? "暂无剪贴板记录，复制文本后在此查看" : "暂无常用语，请在引导页添加";
            rows.addView(s.text(hint, 15, s.muted()), MATCH_PARENT, s.dp(60));
        } else {
            rows.setGravity(Gravity.TOP);
            int toggleSize = s.dp(40);
            for (int i = 0; i < panel.size(); i++) {
                int index = i;
                FrameLayout line = new FrameLayout(s.context);
                rows.addView(line, MATCH_PARENT, s.dp(58));
                line.setPadding(s.dp(5), s.dp(2), s.dp(5), s.dp(2));
                TextView text = s.text(panel.label(i), 16, s.ink());
                text.setMaxLines(2);
                text.setEllipsize(android.text.TextUtils.TruncateAt.END);
                text.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
                // Keep both lines outside the entire corner touch target, including in RTL.
                text.setPadding(s.dp(12), 0, panel.clipboard ? toggleSize : s.dp(8), 0);
                text.setBackground(s.key(s.keySurface(), 9));
                bindTap(text);
                text.setOnClickListener(v -> actions.click(panel, TextPanel.Action.SELECT, index));
                line.addView(text, MATCH_PARENT, MATCH_PARENT);
                if (panel.clipboard) {
                    TextView toggle = s.text(panel.triangle(i), 13, s.accent());
                    toggle.setGravity(Gravity.TOP | Gravity.RIGHT);
                    toggle.setPadding(0, s.dp(6), s.dp(8), 0);
                    toggle.setContentDescription(panel.description(i));
                    toggle.setBackground(s.key(0, 9));
                    bindTap(toggle);
                    toggle.setOnClickListener(v -> actions.click(panel, TextPanel.Action.TOGGLE, index));
                    line.addView(toggle, new FrameLayout.LayoutParams(toggleSize, toggleSize, Gravity.TOP | Gravity.RIGHT));
                    if (panel.expanded(i)) {
                        LinearLayout buttons = row(rows, s.dp(54));
                        clipAction(buttons, panel.pinned(i) ? "取消置顶" : "置顶", R.drawable.clip_pin,
                                panel, actions, TextPanel.Action.PIN, i);
                        clipAction(buttons, "编辑", R.drawable.clip_edit, panel, actions, TextPanel.Action.EDIT, i);
                        clipAction(buttons, "复制", R.drawable.clip_copy, panel, actions, TextPanel.Action.COPY, i);
                        clipAction(buttons, "删除", R.drawable.clip_delete, panel, actions, TextPanel.Action.DELETE, i);
                        // Keep the tapped row and its actions visible, even at the bottom edge.
                        scroll.post(() -> scroll.scrollTo(0, Math.min(line.getTop(),
                                Math.max(previous, buttons.getBottom() - scroll.getHeight()))));
                    }
                }
            }
        }
        if (previous > 0 && !panel.hasExpanded()) scroll.post(() -> scroll.scrollTo(0, previous));
    }

    private void clipAction(LinearLayout row, String title, int drawable, TextPanel panel,
                            TextPanel.Listener actions, TextPanel.Action action, int index) {
        int color = action == TextPanel.Action.DELETE ? s.danger() : s.accent();
        LinearLayout button = column();
        button.setGravity(Gravity.CENTER);
        button.setContentDescription(title);
        button.setBackground(s.key(0, 9));
        ImageView icon = new ImageView(s.context);
        icon.setImageResource(drawable);
        icon.setColorFilter(color);
        button.addView(icon, s.dp(20), s.dp(20));
        button.addView(fitted(title, 14, color), MATCH_PARENT, s.dp(22));
        bindTap(button);
        button.setOnClickListener(v -> actions.click(panel, action, index));
        row.addView(button, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
    }

    // Keep the IME's own pad and composition bar. This field never asks Android
    // for another keyboard or needs an application/dialog window.
    InputConnection beginClipEdit(String text, Consumer<String> finish) {
        LinearLayout editor = new LinearLayout(s.context);
        editor.setGravity(Gravity.CENTER_VERTICAL);
        editor.setBackgroundColor(s.surface());
        clipEditor = editor;
        EditText field = new EditText(s.context);
        clipField = field;
        field.setContentDescription("编辑剪贴板内容");
        field.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setShowSoftInputOnFocus(false);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setTextSize(16);
        field.setTextColor(s.ink());
        field.setBackground(s.round(s.keySurface(), 9));
        field.setPadding(s.dp(8), s.dp(5), s.dp(8), s.dp(5));
        field.setVerticalScrollBarEnabled(true);
        field.setText(text);
        field.setSelection(field.length());
        TextView cancel = label(editor, "取消", 15, s.muted(), null, Gravity.CENTER_VERTICAL);
        editor.addView(field, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
        TextView save = label(editor, "保存", 15, s.accent(), null, Gravity.CENTER_VERTICAL);
        bindTap(cancel);
        bindTap(save);
        cancel.setOnClickListener(v -> { if (editor == clipEditor) finish.accept(null); });
        save.setOnClickListener(v -> { if (editor == clipEditor) finish.accept(field.getText().toString()); });
        editor.setPadding(0, s.dp(4), 0, s.dp(4));
        view.addView(editor, 0, new LinearLayout.LayoutParams(MATCH_PARENT, s.dp(84)));
        field.requestFocus();
        return field.onCreateInputConnection(new EditorInfo());
    }

    void clipKey(int code) {
        if (clipField == null) return;
        clipField.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        clipField.dispatchKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    String clipDraft() { return clipField.getText().toString(); }

    void endClipEdit() {
        view.removeView(clipEditor);
        clipEditor = null;
        clipField = null;
    }

    void feedback(String message) {
        Toast.makeText(s.context, message, Toast.LENGTH_SHORT).show();
    }

    void showSelection() {
        toolBody.setPadding(s.dp(3), pad.getPaddingTop(), s.dp(3), pad.getPaddingBottom());
        LinearLayout main = row(toolBody, 3 * height);
        FrameLayout left = new FrameLayout(s.context);
        main.addView(left, new LinearLayout.LayoutParams(0, MATCH_PARENT, 20));
        FrameLayout disk = new FrameLayout(s.context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int diameter = Math.min(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec));
                int size = MeasureSpec.makeMeasureSpec(diameter, MeasureSpec.EXACTLY);
                for (int i = 0; i < getChildCount(); i++) {
                    ViewGroup.LayoutParams lp = getChildAt(i).getLayoutParams();
                    lp.width = lp.height = diameter / 3;
                }
                super.onMeasure(size, size);
            }
        };
        disk.setBackground(s.round(s.keySurface(), 200));
        disk.setElevation(s.dp(1));
        FrameLayout.LayoutParams bounds = new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER);
        int gap = s.dp(KeyboardGrid.MARGIN_DP);
        bounds.setMargins(gap, gap, gap, gap);
        left.addView(disk, bounds);
        direction(disk, "上", Gravity.TOP | Gravity.CENTER_HORIZONTAL, 0);
        direction(disk, "右", Gravity.RIGHT | Gravity.CENTER_VERTICAL, 90);
        direction(disk, "下", Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL, 180);
        direction(disk, "左", Gravity.LEFT | Gravity.CENTER_VERTICAL, 270);
        selectionToggle = fitted("选择", 15, s.ink());
        selectionToggle.setFocusable(true);
        bindTap(selectionToggle);
        selectionToggle.setOnClickListener(v -> listener.key("选择/选择模式"));
        disk.addView(selectionToggle, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));

        LinearLayout right = column();
        main.addView(right, new LinearLayout.LayoutParams(0, MATCH_PARENT, 14));
        LinearLayout first = row(right, height);
        editButton(first, "粘贴");
        item(first, eraseKey("选择/退格"), 1, s.alt(), "选择/退格");
        LinearLayout second = row(right, height);
        copyButton = editButton(second, "复制");
        editButton(second, "剪贴板");
        LinearLayout third = row(right, height);
        cutButton = editButton(third, "剪切");
        editButton(third, "空格");
        LinearLayout bottom = row(toolBody, height);
        String[] bottomActions = new String[]{"开头", "句首", "句尾", "结尾", "全选", "回车"};
        for (int i = 0; i < bottomActions.length; i++)
            editButton(bottom, bottomActions[i], i < 4 ? 5 : 7, i == 5);
    }

    private void direction(FrameLayout disk, String action, int gravity, int angle) {
        ImageView arrow = new ImageView(s.context);
        arrow.setImageResource(R.drawable.direction);
        arrow.setColorFilter(s.ink());
        arrow.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        arrow.setRotation(angle);
        arrow.setContentDescription("向" + action + "，长按连续移动");
        arrow.setBackground(s.key(0, 80));
        arrow.setFocusable(true);
        arrow.setOnClickListener(v -> listener.key("选择/" + action));
        bindRepeat(arrow, "选择/" + action);
        disk.addView(arrow, new FrameLayout.LayoutParams(0, 0, gravity));
    }

    private TextView editButton(LinearLayout row, String action) {
        return editButton(row, action, 1, false);
    }

    private TextView editButton(LinearLayout row, String action, float weight, boolean accent) {
        TextView button = fitted(action, 16, accent ? s.onAccent() : s.ink());
        item(row, button, weight, accent ? s.accent() : s.keySurface(), "选择/" + action);
        return button;
    }

    void updateSelection(boolean extending, boolean selected) {
        if (selectionToggle == null) return;
        selectionToggle.setSelected(extending);
        selectionToggle.setTextColor(extending ? s.onAccent() : s.ink());
        selectionToggle.setBackground(s.key(extending ? s.accent() : s.alt(), 80));
        enableSelectionAction(copyButton, selected);
        enableSelectionAction(cutButton, selected);
    }

    private void enableSelectionAction(TextView button, boolean enabled) {
        button.setEnabled(enabled);
        button.setClickable(enabled);
        button.setTextColor(enabled ? s.ink() : s.muted());
        button.setAlpha(enabled ? 1f : 0.55f);
    }

    void showToolMenu() {
        FrameLayout grid = new FrameLayout(s.context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                MenuGrid layout = new MenuGrid(MeasureSpec.getSize(widthSpec), MeasureSpec.getSize(heightSpec),
                        getResources().getDisplayMetrics().density);
                for (int index = 0; index < getChildCount(); index++) {
                    MenuCard card = (MenuCard) getChildAt(index);
                    LayoutParams cell = (LayoutParams) card.getLayoutParams();
                    cell.gravity = Gravity.TOP | Gravity.LEFT;
                    cell.width = layout.cardWidth;
                    cell.height = layout.cardHeight;
                    cell.leftMargin = layout.left(index);
                    cell.topMargin = layout.top(index);
                    card.fit(layout);
                }
                super.onMeasure(widthSpec, heightSpec);
            }
        };
        grid.addView(new MenuCard("剪贴板", R.drawable.tool_clip, false));
        grid.addView(new MenuCard("常用语", R.drawable.tool_phrases, false));
        grid.addView(new MenuCard("选择", R.drawable.tool_select, false));
        grid.addView(new MenuCard("功能速览", R.drawable.tool_overview, false));
        grid.addView(new MenuCard("清除剪贴板历史", R.drawable.tool_clear_clip, true));
        grid.addView(new MenuCard("清除最近符号", R.drawable.tool_clear_symbols, true));
        grid.addView(new MenuCard("键盘调节", R.drawable.tool_adjust, false));
        grid.addView(new MenuCard("设置", R.drawable.tool_settings, false));
        toolBody.addView(grid, MATCH_PARENT, MATCH_PARENT);
    }

    static final class MenuGrid {
        static final int COLUMNS = 4, ROWS = 2, GAP_DP = 8, LABEL_SP = 14, ICON_DP = 24, ICON_GAP_DP = 4;
        final int cardWidth, cardHeight;
        private final int gap, start, inset, labelWidth, labelHeight;

        MenuGrid(int width, int height, float density) {
            gap = Math.round(GAP_DP * density);
            cardWidth = (width - (COLUMNS + 1) * gap) / COLUMNS;
            cardHeight = (height - (ROWS + 1) * gap) / ROWS;
            start = (width - COLUMNS * cardWidth - (COLUMNS - 1) * gap) / 2;
            inset = (height - ROWS * cardHeight - (ROWS - 1) * gap) / 2;
            labelWidth = cardWidth - Math.round(4 * density);
            labelHeight = cardHeight - Math.round((ICON_DP + ICON_GAP_DP + 8) * density);
        }

        int left(int index) { return start + index % COLUMNS * (cardWidth + gap); }
        int top(int index) { return inset + index / COLUMNS * (cardHeight + gap); }

        float fit(float size, float textWidth, float lineHeight, int lines) {
            return KeyboardGrid.fit(size, textWidth, lines * lineHeight, labelWidth, labelHeight);
        }

        static boolean wrap(float fitted, float base) { return fitted < base * 12 / LABEL_SP; }
    }

    private final class MenuCard extends LinearLayout {
        private final String action, wrapped;
        private final TextView label;
        private final android.graphics.Paint paint;

        MenuCard(String action, int drawable, boolean clear) {
            super(s.context);
            this.action = action;
            wrapped = clear ? "清除\n" + action.substring(2) : null;
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            setBackground(s.key(s.keySurface(), 12));
            setFocusable(true);
            setContentDescription(action);
            ImageView icon = new ImageView(s.context);
            icon.setImageResource(drawable);
            icon.setColorFilter(s.accent());
            int size = s.dp(MenuGrid.ICON_DP);
            LayoutParams image = new LayoutParams(size, size);
            image.bottomMargin = s.dp(MenuGrid.ICON_GAP_DP);
            addView(icon, image);
            label = s.text(action, MenuGrid.LABEL_SP, s.ink());
            paint = new android.graphics.Paint(label.getPaint());
            addView(label, MATCH_PARENT, WRAP_CONTENT);
            bindTap(this);
            setOnClickListener(button -> {
                if (clear) confirmClear(action);
                else listener.key(action);
            });
        }

        void fit(MenuGrid grid) {
            float base = paint.getTextSize();
            float size = grid.fit(base, paint.measureText(action), paint.getFontSpacing(), 1);
            boolean split = wrapped != null && MenuGrid.wrap(size, base);
            if (split) size = grid.fit(base, paint.measureText(action, 2, action.length()), paint.getFontSpacing(), 2);
            String text = split ? wrapped : action;
            if (!text.contentEquals(label.getText())) label.setText(text);
            if (size != label.getTextSize()) label.setTextSize(TypedValue.COMPLEX_UNIT_PX, size);
        }
    }

    private void confirmClear(String action) {
        toolBody.removeAllViews();
        toolBody.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout confirm = row(toolBody, Math.max(height, s.dp(48)));
        confirm.setPadding(s.dp(8), 0, s.dp(8), 0);
        menuAction(confirm, "取消", s.ink(), 1f, "工具返回");
        menuAction(confirm, "确认" + action, s.accent(), 2f, action);
    }

    private void menuAction(LinearLayout confirm, String title, int color, float weight, String action) {
        TextView button = fitted(title, 15, color);
        button.setPadding(s.dp(8), 0, s.dp(8), 0);
        button.setBackground(s.key(s.keySurface(), 12));
        button.setFocusable(true);
        bindTap(button);
        button.setOnClickListener(view -> listener.key(action));
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, MATCH_PARENT, weight);
        if (confirm.getChildCount() > 0) slot.setMarginStart(s.dp(8));
        confirm.addView(button, slot);
    }

    static int heightControlLineDp(boolean wide) { return wide ? 48 : 60; }

    void showHeightPanel(String text, boolean filling) {
        stopTouch();
        toolBody.removeAllViews();
        toolBody.setGravity(Gravity.CENTER_VERTICAL);
        toolBody.setPadding(s.dp(5), 0, s.dp(5), 0);
        int line = s.dp(heightControlLineDp(wide));
        String range = InputSettings.ROW_HEIGHT.min + "–" + InputSettings.ROW_HEIGHT.max;
        if (filling) {
            LinearLayout header = row(toolBody, line);
            header.addView(fitted("行高 " + range, 14, s.ink()), new LinearLayout.LayoutParams(0, MATCH_PARENT, 1.5f));
            heightButton(header, text, 20, null);
            heightButton(header, "删除", 15, "删除");
            heightButton(header, "完成", 15, "完成");
            for (String digits : new String[]{"12345", "67890"}) {
                LinearLayout keys = row(toolBody, line);
                for (int index = 0; index < digits.length(); index++) {
                    String digit = digits.substring(index, index + 1);
                    heightButton(keys, digit, 20, digit);
                }
            }
        } else {
            toolBody.addView(fitted("键盘行高（" + range + "），点数值填写", 16, s.ink()), MATCH_PARENT, s.dp(36));
            LinearLayout controls = row(toolBody, line);
            heightButton(controls, "−", 24, "减");
            heightButton(controls, text, 22, "填写");
            heightButton(controls, "+", 24, "加");
            LinearLayout actions = row(toolBody, line);
            heightButton(actions, "返回", 15, "返回");
            heightButton(actions, "恢复默认", 15, "默认");
        }
        previewHeight(text);
    }

    private void heightButton(LinearLayout row, String title, int size, String action) {
        boolean value = action == null || action.equals("填写");
        TextView button = s.text(title, size, value ? s.onAccent() : s.ink());
        button.setBackground(s.key(value ? s.accent() : s.keySurface(), 12));
        Runnable refit = fitLabel(button, 1f);
        if (value) {
            heightValue = button;
            refitHeight = refit;
        }
        if (action != null) {
            String key = "行高/" + action;
            button.setFocusable(true);
            bindPress(button, keyEffect(key), null);
            button.setOnClickListener(view -> listener.key(key));
            if (action.equals("加") || action.equals("减")) {
                button.setContentDescription(action.equals("加") ? "增大键盘行高" : "减小键盘行高");
                bindRepeat(button, key);
            }
        }
        int margin = s.dp(3);
        LinearLayout.LayoutParams slot = new LinearLayout.LayoutParams(0, MATCH_PARENT, 1);
        slot.setMargins(margin, margin, margin, margin);
        row.addView(button, slot);
    }

    void previewHeight(String text) {
        if (heightValue == null) return;
        ViewGroup.LayoutParams panel = toolBody.getLayoutParams();
        if (panel.height != toolHeight()) {
            panel.height = toolHeight();
            toolBody.setLayoutParams(panel);
        }
        heightValue.setText(text.isEmpty() ? "—" : text);
        heightValue.setContentDescription("键盘行高" + text + (heightValue.isClickable() ? "，点按填写" : ""));
        refitHeight.run();
    }

    void showOverview() {
        toolBody.removeAllViews();
        ScrollView scroll = new ScrollView(s.context);
        TextView text = s.text(GuideActivity.OVERVIEW, 15, s.ink());
        text.setGravity(Gravity.START);
        text.setPadding(s.dp(16), s.dp(8), s.dp(16), s.dp(12));
        text.setLineSpacing(s.dp(5), 1);
        scroll.addView(text, MATCH_PARENT, WRAP_CONTENT);
        toolBody.addView(scroll, MATCH_PARENT, MATCH_PARENT);
    }

    boolean expanded() { return candidateBox.expanded(); }

    private void tintTool(ImageView icon, boolean active) {
        icon.setSelected(active);
        icon.setColorFilter(active ? s.onAccent() : s.muted());
        icon.setBackground(s.key(active ? s.accent() : s.keySurface(), 24));
    }

    private void tool(LinearLayout top, int drawable, String action, String description) {
        ImageView icon = new ImageView(s.context);
        icon.setImageResource(drawable);
        icon.setTag(action);
        tintTool(icon, false);
        icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        icon.setContentDescription(description);
        bindTap(icon);
        icon.setOnLongClickListener(v -> true);
        icon.setFocusable(true);
        icon.setOnClickListener(v -> listener.key(action));
        int size = s.dp(44);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, Math.min(size, top.getLayoutParams().height));
        lp.setMargins(s.dp(4), 0, s.dp(4), 0);
        top.addView(icon, lp);
    }

    private TextView abbreviation(LocalTexts.Phrases.Entry entry, boolean expanded,
                                  Consumer<LocalTexts.Phrases.Entry> choose) {
        String preview = expanded ? entry.text : CandidateBox.abbreviationPreview(entry.text);
        SpannableString title = new SpannableString("缩 " + preview);
        title.setSpan(new RelativeSizeSpan(0.65f), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setSpan(new ForegroundColorSpan(s.accent()), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        TextView label = s.text("", expanded ? expandedSp : candidateSp, s.ink());
        label.setText(title);
        label.setGravity(Gravity.START | (expanded ? Gravity.CENTER_VERTICAL : Gravity.TOP));
        label.setMaxLines(expanded ? 2 : 1);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMinWidth(s.dp(CandidateBox.MIN_WORD_DP));
        label.setPadding(s.dp(8), 0, s.dp(8), 0);
        label.setBackground(s.key(0, 9));
        label.setOnClickListener(button -> choose.accept(entry));
        guardBounds(label);
        return label;
    }

    void bar(Mode mode, Composition c, String[] words, ExpandedCandidates more,
             boolean loading, boolean failed, String[] suggestions, boolean toolsAllowed, List<String> pins,
             FrequencyRanking ranking, Calculation calculation, List<LocalTexts.Phrases.Entry> abbreviations,
             Consumer<LocalTexts.Phrases.Entry> chooseAbbreviation) {
        boolean same = !c.empty() && c.isLiteral() == barLiteral && c.input().equals(barInput);
        if (same && touching) {
            pendingBar = () -> bar(mode, c, words, more, loading, failed, suggestions, toolsAllowed, pins, ranking,
                    calculation, abbreviations, chooseAbbreviation);
            return;
        }
        pendingBar = null;
        if (!same && candidateMenu != null) candidateMenu.dismiss();
        barLoading = loading;
        barInput = c.empty() ? null : c.input();
        barLiteral = c.isLiteral();
        composing = !c.empty();
        // A lookup clears the real candidates first. Keep showing the previous
        // set until the new one lands, so the bar does not flash a status line
        // on every key. Taps on the retained set are ignored by the service,
        // whose own candidate list is already empty.
        String[] visibleWords = words;
        if (c.empty() || barLiteral) lastCandidates = new String[0];
        else if (words.length > 0) lastCandidates = words;
        else if (loading) visibleWords = lastCandidates;
        else lastCandidates = new String[0];
        boolean wasExpanded = candidateBox.expanded();
        candidateBox.update(!c.empty() && !barLiteral, words.length + abbreviations.size() + (more == null ? 0 : more.extraEnds.size()));
        boolean expanded = candidateBox.expanded();
        if (wasExpanded && !expanded) {
            cancelDelete();
            repeat.stop();
        }
        showPanel(expanded);
        if (mode == Mode.PINYIN) (expanded ? expandedSide : side).update(c);
        boolean reuse = same && reading != null && expanded == (candidates == null)
                && (expanded || (abbreviationStrip == null) == abbreviations.isEmpty());
        if (!reuse) {
            toolbar.removeAllViews();
            reading = candidates = abbreviationStrip = null;
        }
        int collapsedHeight = s.dp(candidateHeightDp);
        int toolbarHeight = s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp));
        // 联想、算式和折叠候选共用内容高度，竖屏余量平分到上下两侧。
        boolean idle = c.empty() && suggestions.length == 0 && calculation == null;
        int extra = idle || expanded ? 0 : toolbarHeight - collapsedHeight;
        toolbar.setPadding(0, extra / 2, 0, extra - extra / 2);
        if (c.empty()) {
            readingText = "";
            LinearLayout top = row(toolbar, idle ? toolbarHeight : collapsedHeight);
            if (mode == Mode.PINYIN && suggestions.length > 0) {
                LinearLayout list = strip(top);
                for (String suffix : suggestions)
                    label(list, suffix, 21, s.ink(), "联想/" + suffix, Gravity.CENTER_VERTICAL);
                return;
            }
            if (mode == Mode.NUMBERS && calculation != null) {
                LinearLayout list = strip(top);
                for (Calculation.Choice choice : calculation.choices)
                    label(list, choice.text, candidateSp, choice == calculation.choices.get(0) ? s.ink() : s.muted(),
                            choice.action, Gravity.CENTER_VERTICAL);
                return;
            }
            top.setBackgroundColor(s.panel());
            top.setPadding(s.dp(6), 0, s.dp(6), 0);
            if (toolsAllowed) tool(top, R.drawable.tool_menu, "菜单", "工具菜单");
            String title = "";
            if (mode == Mode.PINYIN && failed) title = "拼音加载失败";
            if (mode == Mode.PINYIN && loading) title = "正在准备拼音…";
            TextView status = s.text(title, 15, s.muted());
            status.setSingleLine();
            status.setEllipsize(android.text.TextUtils.TruncateAt.END);
            status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
            status.setPadding(s.dp(9), 0, 0, 0);
            top.addView(status, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
            if (toolsAllowed) {
                tool(top, R.drawable.tool_clip, "剪贴板", "剪贴板");
                tool(top, R.drawable.tool_phrases, "常用语", "常用语");
                tool(top, R.drawable.tool_select, "选择", "选择");
            }
            tool(top, R.drawable.tool_hide, "收起", "收起键盘");
            return;
        }

        int topHeight = s.dp(expanded ? CandidateBox.EXPANDED_HEADER_DP : CandidateBox.pinyinRowDp(candidateHeightDp));
        if (!reuse) {
            LinearLayout top = row(toolbar, topHeight);
            top.setBaselineAligned(false);
            reading = new ReadingStrip(s, true);
            top.addView(reading, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
            if (expanded) candidateArrow(top);
            else {
                TextView clear = label(top, "清空", 13, s.muted(), "清空", Gravity.CENTER_VERTICAL);
                fitRow(clear, topHeight);
                LinearLayout lower = row(toolbar, collapsedHeight - topHeight);
                lower.setBackgroundColor(s.panel());
                if (!abbreviations.isEmpty()) {
                    abbreviationStrip = new ReadingStrip(s, false);
                    abbreviationStrip.previews = true;
                    lower.addView(abbreviationStrip, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
                }
                candidates = new ReadingStrip(s, false);
                lower.addView(candidates, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1));
                if (!barLiteral) candidateArrow(lower);
            }
        }
        String display = c.display(words, more, loading, pins);
        readingText = display;
        reading.refill(reuse);
        LinearLayout segments = reading.items;
        segments.setPadding(s.dp(9), 0, s.dp(4), 0);
        String[] parts = display.split("'");
        for (int i = 0; i < parts.length; i++) {
            final int index = i;
            String title = (i == 0 ? "" : "'") + parts[i]
                    + (i == parts.length - 1 && display.endsWith("'") ? "'" : "");
            TextView pinyin = s.text(title, 13, s.accent());
            pinyin.setGravity(Gravity.CENTER);
            pinyin.setPadding(0, 0, 0, 0);
            pinyin.setSingleLine();
            pinyin.setBackground(s.key(0, 6));
            if (barLiteral) {
                pinyin.setContentDescription(title);
            } else if (c.inFallback()) {
                pinyin.setContentDescription("简拼 " + parts[i]);
            } else {
                pinyin.setContentDescription("改选第" + (index + 1) + "音节 " + parts[i]);
                pinyin.setOnClickListener(v -> listener.key("改音/" + index));
            }
            fitRow(pinyin, topHeight);
            segments.addView(pinyin, WRAP_CONTENT, MATCH_PARENT);
        }
        String status = loading ? "" : failed ? "拼音加载失败，请切换输入法" : "暂无候选，请调整拼音";
        if (expanded) {
            expandedPosition.save(reuse, false, expandedScroll.getScrollY(),
                    StripMetrics.end(flow.getHeight(), expandedScroll.getHeight()));
            flow.removeAllViews();
            int line = s.dp(CandidateBox.EXPANDED_ROW_DP);
            expandedItems = CandidatePanel.project(c, visibleWords, more, pins);
            for (LocalTexts.Phrases.Entry entry : abbreviations)
                flow.add(abbreviation(entry, true, chooseAbbreviation), true, CandidateBox.Kind.PHRASE);
            if (abbreviations.isEmpty() && expandedItems.isEmpty() && !status.isEmpty())
                flow.add(fitRow(s.text(status, 15, s.muted()), line), true, CandidateBox.Kind.FLOW);
            CandidatePanel.Item previous = null;
            boolean highlighted = false;
            for (CandidatePanel.Item item : expandedItems) {
                String word = item.word;
                boolean first = !highlighted && visibleWords.length > 0 && word.equals(visibleWords[0]);
                highlighted |= first;
                TextView v = s.text(word, expandedSp, first ? s.accent() : s.ink());
                v.setSingleLine();
                v.setEllipsize(android.text.TextUtils.TruncateAt.END);
                v.setMinWidth(s.dp(CandidateBox.MIN_WORD_DP));
                v.setBackground(s.key(0, 9));
                CandidateBox.Kind kind = CandidateBox.kind(word);
                int pad = s.dp(kind == CandidateBox.Kind.SINGLE ? 2 : 12);
                v.setPadding(pad, 0, pad, 0);
                v.setOnClickListener(button -> listener.key(item.action()));
                bindPin(v, word, pins, more);
                guardBounds(v);
                flow.add(v, item.startsGroup(previous), kind);
                previous = item;
            }
        } else {
            candidates.refill(reuse);
            if (abbreviationStrip != null) {
                abbreviationStrip.refill(reuse);
                for (LocalTexts.Phrases.Entry entry : abbreviations)
                    abbreviationStrip.items.addView(abbreviation(entry, false, chooseAbbreviation), WRAP_CONTENT, MATCH_PARENT);
                candidates.setVisibility(visibleWords.length == 0 ? View.GONE : View.VISIBLE);
            }
            int line = collapsedHeight - topHeight - 2 * s.dp(1);
            LinearLayout list = candidates.items;
            if (abbreviations.isEmpty() && visibleWords.length == 0 && !status.isEmpty())
                fitRow(label(list, status, 15, s.muted(), null, Gravity.TOP), line);
            for (int i = 0; i < visibleWords.length; i++) {
                TextView v = label(list, visibleWords[i], candidateSp, i == 0 ? s.ink() : s.muted(),
                        "词/" + visibleWords[i], Gravity.TOP);
                if (!barLiteral) bindPin(v, visibleWords[i], pins, more);
                else v.setOnLongClickListener(button -> true); // Do not pin or turn a hold into a tap.
                guardBounds(v);
            }
        }
    }

    private TextView fitRow(TextView label, int room) {
        if (label.isClickable()) guardBounds(label);
        label.setSingleLine();
        label.setIncludeFontPadding(true);
        android.graphics.Rect bounds = new android.graphics.Rect();
        String text = label.getText().toString();
        while (label.getTextSize() > 1) {
            android.graphics.Paint.FontMetricsInt fm = label.getPaint().getFontMetricsInt();
            label.getPaint().getTextBounds(text, 0, text.length(), bounds);
            int measured = Math.max(fm.bottom, bounds.bottom) - Math.min(fm.top, bounds.top);
            if (measured <= room) break;
            label.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    Math.max(1, (float) Math.floor(label.getTextSize() * room / measured)));
        }
        return label;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void guardBounds(TextView key) {
        // Disallow the normal tap slop across a neighbouring syllable, clear or candidate row.
        bindPress(key, FX_KEY_CLICK, (v, event) -> {
            int action = event.getActionMasked();
            if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)
                    && (event.getX() < 0 || event.getX() >= v.getWidth()
                    || event.getY() < 0 || event.getY() >= v.getHeight())) {
                return cancelPress(v, event);
            }
            return false;
        });
    }

    @SuppressLint("ClickableViewAccessibility")
    private static boolean cancelPress(View key, MotionEvent event) {
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        key.onTouchEvent(cancel);
        cancel.recycle();
        return true;
    }

    private void bindPin(TextView view, String word, List<String> pins, ExpandedCandidates more) {
        boolean pinned = pins.contains(word);
        boolean canPin = !WordFrequency.isEnglish(word) || candidateBox.pairedEnglish.contains(word)
                || more != null && more.customExact.contains(word);
        if (pinned) view.setText("★" + word);
        view.setContentDescription(word + (pinned ? "，已置顶" : "") + "，长按打开候选菜单");
        view.setOnLongClickListener(v -> {
            // The previous row can still be visible while a new lookup is in progress.
            if (barLoading || barInput == null) return true;
            String code = barInput;
            PopupMenu menu = new PopupMenu(s.context, v);
            if (canPin)
                menu.getMenu().add(0, 1, 0, pinned ? "取消置顶" : "置顶");
            menu.getMenu().add(0, 2, 1, "隐藏此词");
            menu.setOnMenuItemClickListener(item -> {
                if (menu == candidateMenu && code.equals(barInput) && !barLoading) {
                    if (item.getItemId() == 1) listener.key("置顶/" + word);
                    else listener.key("隐藏/" + word);
                }
                return true;
            });
            menu.setOnDismissListener(closed -> {
                if (candidateMenu == closed) candidateMenu = null;
            });
            candidateMenu = menu;
            menu.show();
            return true;
        });
    }

    private void candidateArrow(LinearLayout row) {
        ImageView arrow = new ImageView(s.context);
        arrow.setImageResource(R.drawable.candidate_arrow);
        arrow.setColorFilter(s.accent());
        arrow.setScaleType(ImageView.ScaleType.CENTER);
        arrow.setRotation(candidateBox.expanded() ? 180f : 0f);
        arrow.setContentDescription(candidateBox.expanded() ? "收起候选" : "展开候选");
        arrow.setBackground(s.key(candidateBox.expanded() ? s.alt() : 0, 9));
        bindTap(arrow);
        arrow.setOnClickListener(v -> listener.key("候选切换"));
        row.addView(arrow, s.dp(48), MATCH_PARENT);
    }

    void toggleCandidates() {
        repeat.stop();
        candidateBox.toggle();
    }
}
