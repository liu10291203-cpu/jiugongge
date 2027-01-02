package app.jiugong.ime;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

/** One native horizontal scroller per row. Only the pinyin row overlays an ellipsis. */
final class ReadingStrip extends HorizontalScrollView {
    final LinearLayout items;
    private final Style style;
    private final boolean pinyin;
    boolean previews;
    private final Paint paint = new Paint();
    private final StripMetrics.Gesture gesture = new StripMetrics.Gesture();
    private final int slop;
    private final StripMetrics.Position position = new StripMetrics.Position();

    ReadingStrip(Style style, boolean pinyin) {
        super(style.context);
        this.style = style;
        this.pinyin = pinyin;
        slop = ViewConfiguration.get(style.context).getScaledTouchSlop();
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_NEVER);
        items = new LinearLayout(style.context);
        items.setGravity(Gravity.CENTER_VERTICAL);
        addView(items, WRAP_CONTENT, MATCH_PARENT);
    }

    void refill(boolean same) {
        position.save(same, pinyin, getScrollX(), StripMetrics.end(items.getWidth(), getWidth()));
        items.removeAllViews();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int count = items.getChildCount();
        if (previews) {
            int limit = CandidateBox.previewWidth(MeasureSpec.getSize(widthSpec), style.dp(CandidateBox.MIN_WORD_DP), count);
            for (int index = 0; index < count; index++) {
                TextView label = (TextView) items.getChildAt(index);
                if (label.getMaxWidth() != limit) label.setMaxWidth(limit);
            }
        } else if (!pinyin && count > 1) {
            int[] widths = new int[count], ink = new int[count];
            int glyph = 0;
            for (int i = 0; i < count; ++i) {
                TextView label = (TextView) items.getChildAt(i);
                label.measure(MeasureSpec.UNSPECIFIED, heightSpec);
                widths[i] = label.getMeasuredWidth();
                ink[i] = Math.min(widths[i], Math.round(label.getPaint().measureText(label.getText().toString())));
                glyph = Math.round(label.getTextSize());
            }
            StripMetrics.peek(MeasureSpec.getSize(widthSpec), widths, ink, glyph);
            for (int i = 0; i < count; ++i) items.getChildAt(i).getLayoutParams().width = widths[i];
            items.forceLayout();
        }
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
        super.onLayout(changed, l, t, r, b);
        if (getWidth() > 0)
            scrollTo(position.restore(getScrollX(), StripMetrics.end(items.getWidth(), getWidth())), 0);
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) gesture.start(e.getX());
        else gesture.move(e.getX(), slop);
        // The native scroller cancels child presses on drag. Also handle a jump straight to UP.
        boolean intercept = super.onInterceptTouchEvent(e);
        // A candidate can open its menu before UP if the native scroller
        // didn't take the MOVE. Cancel that press as soon as it becomes a drag.
        if (!pinyin && action == MotionEvent.ACTION_MOVE && gesture.dragged()) return true;
        return intercept || (action == MotionEvent.ACTION_UP && gesture.dragged());
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int x = getScrollX();
        if (!StripMetrics.ellipsis(pinyin, x) || items.getWidth() <= getWidth()) return;
        TextView first = (TextView) items.getChildAt(0);
        paint.set(first.getPaint());
        float w = paint.measureText("…");
        paint.setColor(style.panel());
        canvas.drawRect(x, 0, x + w, getHeight(), paint);
        paint.setColor(style.accent());
        canvas.drawText("…", x, first.getBaseline(), paint);
    }
}
