package app.jiugong.ime;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.*;
import android.widget.FrameLayout;
import java.util.List;
import static app.jiugong.ime.LayoutGeometry.*;

final class LayoutBoard extends ViewGroup {
    private final Style style;
    private final KeyLayout.Page page;
    private final int pitch;
    private final View[] keys;
    private LayoutGeometry geometry;

    LayoutBoard(Style style, KeyLayout.Page page, int pitch) {
        super(style.context);
        this.style = style;
        this.page = page;
        this.pitch = pitch;
        keys = new View[page.keys.length];
    }

    View place(int cell, View face, int color) {
        List<Integer> group = page.group(cell);
        View target = group.size() == 1 ? face : new Joined(group, face, color, "空格".equals(page.keys[cell]));
        keys[cell] = target;
        addView(target);
        return target;
    }

    static View anchor(View view) { return view instanceof Joined ? ((Joined) view).face : view; }

    static DeleteSwipe.Area bindDeleteArea(View view, DeleteSwipe swipe) {
        if (!(view instanceof Joined)) return null;
        Joined joined = (Joined) view;
        joined.deleteSwipe = swipe;
        return joined.region;
    }

    private Box bounds(int cell) {
        Box box = geometry.boxes[cell];
        if (LayoutGrid.locked(page.id, cell)) return new Box(box.left, box.top, box.right, geometry.boxes[10].bottom);
        if (keys[cell] instanceof Joined) return ((Joined) keys[cell]).region.bounds;
        return box;
    }

    private static int exact(int value) { return MeasureSpec.makeMeasureSpec(Math.max(0, value), MeasureSpec.EXACTLY); }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        boolean resize = geometry == null || width != getMeasuredWidth();
        if (resize) geometry = new LayoutGeometry(page.id, width, pitch, getResources().getDisplayMetrics().density);
        setMeasuredDimension(width, height);
        for (int cell = 0; cell < keys.length; cell++) {
            View key = keys[cell];
            if (key == null) continue;
            if (resize && key instanceof Joined) {
                Joined joined = (Joined) key;
                joined.region = geometry.new Region(joined.cells);
                joined.forceLayout();
            }
            Box box = bounds(cell);
            key.measure(exact(box.right - box.left), exact(box.bottom - box.top));
        }
    }

    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        for (int cell = 0; cell < keys.length; cell++) {
            View key = keys[cell];
            if (key == null) continue;
            Box box = bounds(cell);
            key.layout(box.left, box.top, box.right, box.bottom);
        }
    }

    private final class Joined extends FrameLayout {
        final View face;
        private final List<Integer> cells;
        private LayoutGeometry.Region region;
        private final Path path = new Path();
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;
        private final boolean swipe;
        private DeleteSwipe deleteSwipe;

        Joined(List<Integer> cells, View face, int color, boolean swipe) {
            super(style.context);
            this.cells = cells;
            this.face = face;
            this.color = color;
            this.swipe = swipe;
            face.setOnTouchListener(null);
            face.setOnLongClickListener(null);
            face.setLongClickable(false);
            face.setClickable(false);
            setContentDescription(face.getContentDescription());
            addView(face);
            setWillNotDraw(false);
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            Box box = geometry.boxes[region.main];
            LayoutParams params = (LayoutParams) face.getLayoutParams();
            params.width = box.right - box.left;
            params.height = box.bottom - box.top;
            params.leftMargin = box.left - region.bounds.left;
            params.topMargin = box.top - region.bounds.top;
            super.onMeasure(widthSpec, heightSpec);
            path.reset();
            List<Point> corners = region.corners;
            int count = corners.size();
            for (int index = 0; index < count; index++) {
                Point before = corners.get((index + count - 1) % count);
                Point point = corners.get(index), after = corners.get((index + 1) % count);
                float radius = point.radius(before, after, style.dp(10));
                float horizontal = point.horizontal, vertical = point.vertical;
                float startX = horizontal + Math.signum(before.horizontal - horizontal) * radius;
                float startY = vertical + Math.signum(before.vertical - vertical) * radius;
                if (index == 0) path.moveTo(startX, startY);
                else path.lineTo(startX, startY);
                if (radius > 0) path.quadTo(horizontal, vertical,
                        horizontal + Math.signum(after.horizontal - horizontal) * radius,
                        vertical + Math.signum(after.vertical - vertical) * radius);
            }
            path.close();
            path.offset(-region.bounds.left, -region.bounds.top);
        }

        @Override protected void drawableStateChanged() {
            super.drawableStateChanged();
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(isPressed() ? style.pressed(color) : color);
            canvas.drawPath(path, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1);
            paint.setColor(style.muted());
            paint.setAlpha(48);
            canvas.drawPath(path, paint);
        }

        @Override public boolean dispatchTouchEvent(MotionEvent event) {
            int action = event.getActionMasked();
            if (!region.contains(event.getX(), event.getY())) {
                if (action == MotionEvent.ACTION_DOWN) return false;
                if (!swipe && (deleteSwipe == null || !deleteSwipe.tracking())
                        && (action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP)) {
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    return true;
                }
            }
            return super.dispatchTouchEvent(event);
        }
    }
}
