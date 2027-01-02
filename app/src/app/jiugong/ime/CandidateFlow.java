package app.jiugong.ime;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

/** Measured, ordered rows inside the expanded vertical ScrollView. */
final class CandidateFlow extends ViewGroup {
    private final int lineHeight, dividerWidth;
    private final Paint divider = new Paint(), stripe = new Paint();
    private final StripMetrics.Gesture gesture = new StripMetrics.Gesture();
    private final int slop;

    CandidateFlow(Style s, int lineHeight) {
        super(s.context);
        slop = ViewConfiguration.get(s.context).getScaledTouchSlop();
        this.lineHeight = lineHeight;
        stripe.setColor(s.candidateStripe());
        divider.setColor(s.candidateDivider());
        dividerWidth = Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f));
    }

    // The parent ScrollView gets first refusal. A jump straight to UP, or a
    // drag it didn't take, must still cancel the cell's click and long click.
    @Override public boolean onInterceptTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) gesture.start(e.getY());
        if (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP) {
            gesture.move(e.getY(), slop);
            if (gesture.dragged()) return true;
        }
        return super.onInterceptTouchEvent(e);
    }

    private static final class Cell extends LayoutParams {
        final CandidateBox.Kind kind;
        boolean alternate;
        int x, y;

        Cell(CandidateBox.Kind kind) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            this.kind = kind;
        }
    }

    void add(View item, CandidateBox.Kind kind) {
        addView(item, new Cell(kind));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        CandidateBox.Flow flow = new CandidateBox.Flow(width);
        int itemWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
        int itemHeight = MeasureSpec.makeMeasureSpec(lineHeight, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            Cell cell = (Cell) child.getLayoutParams();
            if (cell.kind != CandidateBox.Kind.PHRASE) child.measure(itemWidth, itemHeight);
            flow.place(child.getMeasuredWidth(), cell.kind);
            cell.alternate = flow.alternate;
            cell.x = flow.left;
            cell.y = flow.row * lineHeight;
            if (cell.kind == CandidateBox.Kind.PHRASE) {
                int exactWidth = MeasureSpec.makeMeasureSpec(flow.width, MeasureSpec.EXACTLY);
                child.measure(exactWidth, MeasureSpec.makeMeasureSpec(2 * lineHeight, MeasureSpec.AT_MOST));
                if (child.getMeasuredHeight() > lineHeight) {
                    flow.row++;
                    child.measure(exactWidth, MeasureSpec.makeMeasureSpec(2 * lineHeight, MeasureSpec.EXACTLY));
                } else child.measure(exactWidth, itemHeight);
            }
        }
        int rows = getChildCount() == 0 ? 0 : flow.row + 1;
        setMeasuredDimension(width, resolveSize(rows * lineHeight + getPaddingBottom(), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            Cell cell = (Cell) child.getLayoutParams();
            child.layout(cell.x, cell.y, cell.x + child.getMeasuredWidth(), cell.y + child.getMeasuredHeight());
        }
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        // Paint behind transparent keys, including the unused part of a short row.
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            Cell cell = (Cell) child.getLayoutParams();
            if (cell.alternate && cell.x == 0)
                canvas.drawRect(0, cell.y, getWidth(), cell.y + lineHeight, stripe);
        }
        super.dispatchDraw(canvas);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!child.isClickable()) continue; // Loading and empty-state labels are not candidates.
            int right = child.getRight(), bottom = child.getBottom();
            canvas.drawRect(right - dividerWidth, child.getTop(), right, bottom, divider);
            // Each row starts at x=0, even when there is spare room at the right edge.
            if (child.getLeft() == 0)
                canvas.drawRect(0, bottom - dividerWidth, getWidth(), bottom, divider);
        }
    }
}
