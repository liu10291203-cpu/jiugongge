package app.jiugong.ime;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.*;
import android.widget.*;
import static android.view.ViewGroup.LayoutParams.*;

/** One native horizontal scroller per row. Decorations occupy no additional layout space. */
final class ReadingStrip extends HorizontalScrollView {
    final LinearLayout items;
    private final Style style;
    private final boolean pinyin;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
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
        if (!pinyin && count > 1) {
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
        return intercept || (action == MotionEvent.ACTION_UP && gesture.dragged());
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        int width = getWidth(), x = getScrollX(), height = getHeight();
        int range = StripMetrics.end(items.getWidth(), width);
        if (range == 0) return;
        if (pinyin) {
            if (!StripMetrics.ellipsis(x)) return;
            TextView first = (TextView) items.getChildAt(0);
            paint.set(first.getPaint());
            float w = paint.measureText("…");
            paint.setColor(style.surface());
            canvas.drawRect(x, 0, x + w, height, paint);
            paint.setColor(style.accent());
            canvas.drawText("…", x, first.getBaseline(), paint);
            return;
        }
        int line = style.dp(1);
        float p = StripMetrics.progress(x, range);
        float thumb = width * (width / (float) items.getWidth());
        float start = x + (width - thumb) * p;
        paint.setColor(style.muted());
        paint.setAlpha(64);
        canvas.drawRect(x, height - line, x + width, height, paint);
        paint.setColor(style.accent());
        canvas.drawRect(start, height - 2 * line, start + thumb, height, paint);
        // A solid stop at either limit distinguishes arrival from a nearby scroll position.
        if (p == 0f || p == 1f) {
            int edge = p == 0f ? x : x + width - 2 * line;
            canvas.drawRect(edge, height - 6 * line, edge + 2 * line, height, paint);
        }
    }
}
