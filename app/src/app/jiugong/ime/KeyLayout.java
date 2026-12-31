package app.jiugong.ime;

import java.util.*;
import java.util.stream.Collectors;
import static app.jiugong.ime.LayoutGrid.*;

final class KeyLayout {
    static final class Page {
        final String id;
        final String[] keys;
        final List<List<Integer>> groups = new ArrayList<>();

        Page(String id) { this.id = id; keys = defaults(id); }
        Page(Page other) {
            id = other.id;
            keys = other.keys.clone();
            groups.addAll(other.groups);
        }

        List<Integer> group(int cell) {
            for (List<Integer> group : groups) if (group.contains(cell)) return group;
            return Collections.singletonList(cell);
        }

        List<Integer> connected(int start, List<Integer> limit) {
            Set<Integer> found = new TreeSet<>();
            ArrayDeque<Integer> pending = new ArrayDeque<>();
            found.add(start);
            pending.add(start);
            while (!pending.isEmpty()) {
                for (int next : neighbors(id, pending.remove())) {
                    if ((limit == null || limit.contains(next)) && keys[next].equals(keys[start]) && found.add(next))
                        pending.add(next);
                }
            }
            return Collections.unmodifiableList(new ArrayList<>(found));
        }

        boolean validGroup(List<Integer> cells) {
            return cells.size() > 1 && connected(cells.get(0), cells).equals(cells)
                    && !new LayoutGeometry(id, 354, KeyboardGrid.rowDp(false), 1).outline(cells).isEmpty();
        }
    }

    static final class Offer {
        final String id, key;
        final List<Integer> cells;
        final boolean join;
        Offer(Page page, int start) {
            id = page.id;
            key = page.keys[start];
            cells = page.connected(start, null);
            join = cells.stream().anyMatch(cell -> page.group(cell).size() > 1);
        }
        @Override public boolean equals(Object other) {
            if (!(other instanceof Offer)) return false;
            Offer that = (Offer) other;
            return id.equals(that.id) && key.equals(that.key) && cells.equals(that.cells);
        }
        @Override public int hashCode() { return Objects.hash(id, key, cells); }
    }

    private final Map<String, Page> pages = new LinkedHashMap<>();
    private final Set<Offer> ignored = new HashSet<>();

    KeyLayout() { for (String id : IDS) pages.put(id, new Page(id)); }
    KeyLayout(KeyLayout source) {
        for (String id : IDS) pages.put(id, new Page(source.page(id)));
    }

    Page page(String id) { return pages.get(id); }
    Page custom(String id) {
        Page page = page(id);
        return page.groups.isEmpty() && Arrays.equals(page.keys, defaults(id)) ? null : page;
    }
    boolean same(KeyLayout other) {
        for (String id : IDS) {
            Page left = page(id), right = other.page(id);
            if (!Arrays.equals(left.keys, right.keys) || left.groups.size() != right.groups.size()
                    || !left.groups.containsAll(right.groups)) return false;
        }
        return true;
    }

    void reset(String id) {
        pages.put(id, new Page(id));
        ignored.removeIf(offer -> offer.id.equals(id));
    }
    void resetAll() { for (String id : IDS) reset(id); }

    private void changed(Page page, int cell) {
        ignored.removeIf(offer -> offer.id.equals(page.id) && (offer.cells.contains(cell)
                || offer.key.equals(page.keys[cell]) && !Collections.disjoint(neighbors(page.id, cell), offer.cells)));
    }

    List<Offer> set(String id, int cell, String key) {
        Page page = page(id);
        if (locked(id, cell) || !library(id).contains(key) || page.keys[cell].equals(key)) return Collections.emptyList();
        for (int member : page.group(cell)) {
            page.keys[member] = key;
            changed(page, member);
        }
        return offers(id, cell);
    }

    boolean swap(String id, int from, int to) {
        Page page = page(id);
        if (locked(id, from) || locked(id, to) || page.group(from).size() > 1 || page.group(to).size() > 1
                || page.keys[from].equals(page.keys[to])) return false;
        String key = page.keys[from];
        page.keys[from] = page.keys[to];
        page.keys[to] = key;
        changed(page, from);
        changed(page, to);
        return true;
    }

    List<Offer> offers(String id, int... changed) {
        Page page = page(id);
        List<Offer> offers = new ArrayList<>();
        for (int cell : changed) {
            if (locked(id, cell)) continue;
            Offer offer = new Offer(page, cell);
            if (offer.cells.size() > page.group(cell).size() && !ignored.contains(offer) && !offers.contains(offer))
                offers.add(offer);
        }
        return offers;
    }

    void ignore(Offer offer) { ignored.add(offer); }

    boolean merge(Offer offer) {
        Page page = page(offer.id);
        if (!offer.equals(new Offer(page, offer.cells.get(0))) || !page.validGroup(offer.cells)) return false;
        page.groups.removeIf(group -> offer.cells.contains(group.get(0)));
        page.groups.add(offer.cells);
        return true;
    }

    void split(String id, int cell) {
        Page page = page(id);
        if (page.groups.remove(page.group(cell))) ignore(new Offer(page, cell));
    }

    List<Offer> resetRegion(String id, int cell) {
        Page page = page(id);
        List<Integer> region = page.group(cell);
        page.groups.remove(region);
        String[] original = defaults(id);
        int[] updated = new int[region.size()];
        int count = 0;
        for (int member : region) {
            page.keys[member] = original[member];
            changed(page, member);
            updated[count++] = member;
        }
        return offers(id, updated);
    }

    boolean restore(String id, String grid, String[] keys, List<List<Integer>> groups) {
        reset(id);
        Page candidate = new Page(id);
        if (!signature(id).equals(grid) || keys.length != candidate.keys.length) return false;
        for (int cell = 0; cell < keys.length; cell++) {
            if (locked(id, cell) ? !SIDE.equals(keys[cell]) : !library(id).contains(keys[cell])) return false;
            candidate.keys[cell] = keys[cell];
        }
        Set<Integer> seen = new HashSet<>();
        for (List<Integer> group : groups) {
            for (int cell : group)
                if (cell < 0 || cell >= keys.length || locked(id, cell) || !seen.add(cell)) return false;
            List<Integer> cells = new ArrayList<>(group);
            Collections.sort(cells);
            if (!candidate.validGroup(cells)) return false;
            candidate.groups.add(Collections.unmodifiableList(cells));
        }
        pages.put(id, candidate);
        return true;
    }

    static final class Check {
        final List<String> hard = new ArrayList<>(), soft = new ArrayList<>();
    }

    Check check() {
        Check result = new Check();
        for (String id : IDS) {
            Set<String> missing = new LinkedHashSet<>(Arrays.asList(defaults(id)));
            missing.removeAll(Arrays.asList(page(id).keys));
            List<String> characters = new ArrayList<>(), auxiliary = new ArrayList<>();
            for (String key : missing) {
                if (key.equals("退格") || (id.equals(ZH) || id.equals(EN)) && (key.equals("回车") || key.equals("空格")))
                    result.hard.add(title(id) + "缺少" + label(key));
                else if (TITLES.contains(key) || key.equals("返回")) result.soft.add(title(id) + "缺少直达键：" + key);
                else if (key.startsWith("组:") || key.startsWith("字母:") || key.startsWith("数:")) characters.add(label(key));
                else auxiliary.add(label(key));
            }
            if (!characters.isEmpty()) result.soft.add(title(id) + "缺字符：" + characters.stream().collect(Collectors.joining("、")));
            if (!auxiliary.isEmpty()) result.soft.add(title(id) + "缺辅助键：" + auxiliary.stream().collect(Collectors.joining("、")));
        }
        checkRoutes(result, false);
        checkRoutes(result, true);
        return result;
    }

    private void checkRoutes(Check result, boolean direct) {
        String home = direct ? EN : ZH;
        List<String> warnings = direct ? result.soft : result.hard;
        String prefix = direct ? "直输框：" : "";
        Map<String, Set<String>> edges = new LinkedHashMap<>();
        Set<String> reachable = new HashSet<>();
        ArrayDeque<String> pending = new ArrayDeque<>();
        pending.add(home);
        while (!pending.isEmpty()) {
            String state = pending.remove();
            if (edges.containsKey(state)) continue;
            String id = state.split("/", 2)[0];
            reachable.add(id);
            Set<String> next = new LinkedHashSet<>();
            if (SYM.equals(id)) next.add(state.substring(SYM.length() + 1));
            for (String key : page(id).keys) {
                switch (key) {
                    case "中文": next.add(home); break;
                    case "英文": next.add(EN); break;
                    case "数字": next.add(NUM + "/" + (ZH.equals(id) ? ZH : EN)); break;
                    case "返回": next.add(state.substring(NUM.length() + 1)); break;
                    case "符号": next.add(SYM + "/" + state); break;
                }
            }
            edges.put(state, next);
            pending.addAll(next);
        }
        for (String id : IDS) if (!(direct && ZH.equals(id)) && !reachable.contains(id))
            warnings.add(prefix + title(home) + "无法到达" + title(id));
        Set<String> back = new HashSet<>(Collections.singleton(home));
        boolean progress;
        do {
            progress = false;
            for (Map.Entry<String, Set<String>> edge : edges.entrySet())
                if (!Collections.disjoint(back, edge.getValue())) progress |= back.add(edge.getKey());
        } while (progress);
        Set<String> blocked = new LinkedHashSet<>();
        for (String state : edges.keySet()) if (!back.contains(state)) blocked.add(title(state.split("/", 2)[0]));
        if (!blocked.isEmpty()) warnings.add(prefix + blocked.stream().collect(Collectors.joining("、")) + "无法返回" + title(home));
    }

    void repair() {
        if (check().hard.isEmpty()) return;
        for (int count = 1; count <= IDS.size(); count++) {
            for (int mask = 1; mask < 1 << IDS.size(); mask++) {
                if (Integer.bitCount(mask) != count) continue;
                KeyLayout trial = new KeyLayout(this);
                for (int index = 0; index < IDS.size(); index++) if ((mask & (1 << index)) != 0) trial.reset(IDS.get(index));
                if (trial.check().hard.isEmpty()) {
                    pages.putAll(trial.pages);
                    return;
                }
            }
        }
    }
}
