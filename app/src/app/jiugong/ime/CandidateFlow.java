package app.jiugong.ime;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.ViewGroup;

/** Variable-width candidate rows inside the expanded vertical ScrollView. */
final class CandidateFlow extends ViewGroup {
    private final int lineHeight, dividerWidth;
    private final Paint divider = new Paint();

    CandidateFlow(Style s, int lineHeight) {
        super(s.context);
        this.lineHeight = lineHeight;
        divider.setColor(s.candidateDivider());
        dividerWidth = Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f));
    }

    private static final class Cell extends LayoutParams {
        final boolean startsGroup;
        int x, y;

        Cell(boolean startsGroup) {
            super(WRAP_CONTENT, WRAP_CONTENT);
            this.startsGroup = startsGroup;
        }
    }

    void add(View item, boolean startsGroup) {
        addView(item, new Cell(startsGroup));
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        CandidateBox.Flow flow = new CandidateBox.Flow(width);
        int itemWidth = MeasureSpec.makeMeasureSpec(width, MeasureSpec.AT_MOST);
        int itemHeight = MeasureSpec.makeMeasureSpec(lineHeight, MeasureSpec.EXACTLY);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            Cell cell = (Cell) child.getLayoutParams();
            child.measure(itemWidth, itemHeight);
            flow.place(child.getMeasuredWidth(), cell.startsGroup);
            cell.x = flow.left;
            cell.y = flow.row * lineHeight;
        }
        int rows = getChildCount() == 0 ? 0 : flow.row + 1;
        setMeasuredDimension(width, resolveSize(rows * lineHeight + getPaddingBottom(), heightSpec));
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            Cell cell = (Cell) child.getLayoutParams();
            child.layout(cell.x, cell.y, cell.x + child.getMeasuredWidth(), cell.y + lineHeight);
        }
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (!child.isClickable()) continue; // Loading and empty-state labels are not candidates.
            int right = child.getRight(), bottom = child.getBottom();
            canvas.drawRect(right - dividerWidth, child.getTop(), right, bottom, divider);
            // Each row starts at x=0, even when a group ends before the right edge.
            if (child.getLeft() == 0)
                canvas.drawRect(0, bottom - dividerWidth, getWidth(), bottom, divider);
        }
    }
}
