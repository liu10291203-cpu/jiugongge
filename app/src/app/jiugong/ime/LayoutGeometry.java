package app.jiugong.ime;

import java.util.*;
import static app.jiugong.ime.LayoutGrid.*;

final class LayoutGeometry {
    static final class Box {
        final int left, top, right, bottom;
        Box(int left, int top, int right, int bottom) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }
        boolean contains(float horizontal, float vertical) {
            return horizontal >= left && horizontal < right && vertical >= top && vertical < bottom;
        }
        boolean touches(Box other) {
            return (left == other.right || right == other.left) && top < other.bottom && bottom > other.top
                    || (top == other.bottom || bottom == other.top) && left < other.right && right > other.left;
        }
    }

    static final class Point {
        final float horizontal, vertical;
        Point(float horizontal, float vertical) { this.horizontal = horizontal; this.vertical = vertical; }
        float distance(Point other) { return Math.abs(horizontal - other.horizontal) + Math.abs(vertical - other.vertical); }
        float radius(Point before, Point after, float limit) {
            float half = Math.min(distance(before), distance(after)) / 2;
            return half < 1 ? 0 : Math.min(limit, half);
        }
    }

    final Box[] boxes, tiles;
    private final float insetX, insetY;

    final class Region implements DeleteSwipe.Area {
        final List<Integer> cells;
        final Box bounds;
        final int main;
        final List<Point> corners;

        Region(List<Integer> cells) {
            this.cells = cells;
            main = main(cells);
            corners = outline(cells);
            Box first = tiles[cells.get(0)];
            int left = first.left, right = first.right, top = first.top, bottom = first.bottom;
            for (int cell : cells) {
                Box tile = tiles[cell];
                left = Math.min(left, tile.left);
                right = Math.max(right, tile.right);
                top = Math.min(top, tile.top);
                bottom = Math.max(bottom, tile.bottom);
            }
            bounds = new Box(left, top, right, bottom);
        }

        boolean contains(float localX, float localY) {
            return cells.contains(hit(localX + bounds.left, localY + bounds.top));
        }

        @Override public boolean contains(float localX, float localY, int margin) {
            if (margin == 0) return contains(localX, localY);
            for (int cell : cells) {
                Box tile = tiles[cell];
                if (DeleteSwipe.inBox(localX + bounds.left - tile.left, localY + bounds.top - tile.top,
                        tile.right - tile.left, tile.bottom - tile.top, margin)) return true;
            }
            return false;
        }
    }

    LayoutGeometry(String id, int width, int pitch, float density) {
        boolean symbols = SYM.equals(id), english = EN.equals(id);
        PinyinGrid base = new PinyinGrid(pitch, density, english);
        EnglishGrid letters = new EnglishGrid(density);
        base.setWidth(width);
        letters.setWidth(width);
        int margin = Math.round(KeyboardGrid.MARGIN_DP * density);
        insetX = symbols ? margin : 2.5f * density;
        insetY = symbols ? margin : (pitch - base.keyHeight()) / 2f;
        boxes = new Box[defaults(id).length];
        tiles = new Box[boxes.length];
        int cell = 0;
        for (int row = 0; row < (symbols ? 3 : 4); row++) {
            int count = symbols ? 10 : english ? EnglishGrid.columns(row) : 5;
            int remaining = width - 2 * count * margin, start = 0;
            for (int col = 0; col < count; col++, cell++) {
                int top = row * pitch, bottom = top + pitch;
                if (symbols) {
                    int share = remaining / (count - col);
                    int end = start + share + 2 * margin;
                    boxes[cell] = new Box(start + margin, top + margin, end - margin, bottom - margin);
                    tiles[cell] = new Box(start, top, end, bottom);
                    remaining -= share;
                    start = end;
                } else {
                    boolean last = ZH.equals(id) && row == 3;
                    float left = english ? letters.left(row, col) : base.left(col, last);
                    float right = english ? letters.right(row, col) : base.right(col, last);
                    boxes[cell] = new Box(Math.round(left), base.top(row), Math.round(right), base.top(row) + base.keyHeight());
                    tiles[cell] = new Box(Math.round(left - insetX), top, Math.round(right + insetX), bottom);
                }
            }
        }
    }

    int hit(float horizontal, float vertical) {
        for (int cell = 0; cell < tiles.length; cell++) if (tiles[cell].contains(horizontal, vertical)) return cell;
        return -1;
    }

    int main(List<Integer> cells) {
        double area = 0, horizontal = 0, vertical = 0;
        for (int cell : cells) {
            Box box = boxes[cell];
            double weight = (box.right - box.left) * (box.bottom - box.top);
            area += weight;
            horizontal += weight * (box.left + box.right);
            vertical += weight * (box.top + box.bottom);
        }
        double best = Double.MAX_VALUE;
        int result = cells.get(0);
        for (int cell : cells) {
            Box box = boxes[cell];
            double distance = Math.hypot(box.left + box.right - horizontal / area, box.top + box.bottom - vertical / area);
            if (distance < best) { best = distance; result = cell; }
        }
        return result;
    }

    private static void edge(Set<Long> edges, int start, int end) {
        if (!edges.remove(((long) end << 32) | start)) edges.add(((long) start << 32) | end);
    }

    List<Point> outline(List<Integer> cells) {
        TreeSet<Integer> cuts = new TreeSet<>();
        for (int cell : cells) {
            cuts.add(tiles[cell].left);
            cuts.add(tiles[cell].right);
        }
        List<Integer> columns = new ArrayList<>(cuts);
        int stride = columns.size(), pitch = tiles[0].bottom;
        Set<Long> boundary = new HashSet<>();
        for (int cell : cells) {
            Box tile = tiles[cell];
            int start = tile.top / pitch * stride + columns.indexOf(tile.left);
            int end = tile.top / pitch * stride + columns.indexOf(tile.right);
            for (int vertex = start; vertex < end; vertex++) {
                edge(boundary, vertex, vertex + 1);
                edge(boundary, vertex + 1 + stride, vertex + stride);
            }
            edge(boundary, end, end + stride);
            edge(boundary, start + stride, start);
        }
        Map<Integer, Integer> edges = new HashMap<>();
        for (long segment : boundary)
            if (edges.put((int) (segment >>> 32), (int) segment) != null) return Collections.emptyList();
        if (edges.isEmpty()) return Collections.emptyList();
        int first = edges.keySet().iterator().next(), current = first;
        List<Integer> loop = new ArrayList<>();
        do {
            loop.add(current);
            Integer next = edges.remove(current);
            if (next == null) return Collections.emptyList();
            current = next;
        } while (current != first);
        if (!edges.isEmpty()) return Collections.emptyList();
        List<Point> points = new ArrayList<>();
        for (int index = 0; index < loop.size(); index++) {
            int vertex = loop.get(index);
            int incoming = vertex - loop.get((index + loop.size() - 1) % loop.size());
            int outgoing = loop.get((index + 1) % loop.size()) - vertex;
            if (incoming == outgoing) continue;
            int down = Math.abs(incoming) == stride ? incoming : outgoing;
            int right = Math.abs(incoming) == 1 ? incoming : outgoing;
            points.add(new Point(columns.get(vertex % stride) - Math.signum(down) * insetX,
                    vertex / stride * pitch + Math.signum(right) * insetY));
        }
        return points;
    }
}
