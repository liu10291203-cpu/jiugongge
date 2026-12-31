package app.jiugong.ime;

import java.util.*;
import android.content.SharedPreferences;
import org.json.*;
import static app.jiugong.ime.LayoutGrid.*;

public final class LayoutEditorTest {
    private static int passed;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS 布局编辑 " + name);
        passed++;
    }

    private static void defaults() {
        KeyLayout layout = new KeyLayout();
        String[] chinese = {SIDE,"分词","组:ABC","组:DEF","退格", SIDE,"组:GHI","组:JKL","组:MNO","重输",
                SIDE,"组:PQRS","组:TUV","组:WXYZ","数:0", "符号","数字","空格","英文","回车"};
        String[] numbers = {SIDE,"数:1","数:2","数:3","退格", SIDE,"数:4","数:5","数:6","空格",
                SIDE,"数:7","数:8","数:9","标点::", "符号","返回","数:0","标点:.","回车"};
        check(Arrays.equals(layout.page(ZH).keys, chinese), "中文逐格含侧栏和底行");
        check(Arrays.equals(layout.page(NUM).keys, numbers), "数字逐格含侧栏和底行");
        List<String> english = new ArrayList<>();
        for (char letter : "qwertyuiopasdfghjkl!zxcvbnm".toCharArray())
            english.add(letter == '!' ? "大写" : "字母:" + letter);
        Collections.addAll(english, "退格", "符号", "数字", "标点:,", "空格", "标点:.", "中文", "回车");
        check(english.equals(Arrays.asList(layout.page(EN).keys)), "英文逐格含错列和底行");
        List<String> symbols = new ArrayList<>();
        for (String symbol : SymbolLayout.pages("默认", Collections.emptyList()).get(0))
            symbols.add(symbol.equals("删除") ? "退格" : "标点:" + symbol);
        check(symbols.equals(Arrays.asList(layout.page(SYM).keys)), "符号逐格含删除");
        for (String id : IDS) check(layout.custom(id) == null, id + " 未编辑短路");
        check(layout.check().hard.isEmpty() && layout.check().soft.isEmpty(), "默认无警告");
        KeyLayout draft = new KeyLayout(layout);
        draft.set(ZH, 1, "数:3");
        check(draft.page(ZH).keys[1].equals("数:3") && layout.custom(ZH) == null, "点选及未保存隔离");
        draft.swap(EN, 0, 1);
        check(draft.page(EN).keys[1].equals("字母:q") && draft.page(EN).keys[0].equals("字母:w"), "拖动互换");
        draft.reset(EN);
        check(draft.custom(EN) == null && draft.custom(ZH) != null, "恢复单页");
        draft.resetAll();
        check(draft.same(layout), "恢复全部");
    }

    private static List<KeyLayout.Offer> fill(KeyLayout draft, String id, int... cells) {
        List<KeyLayout.Offer> offers = Collections.emptyList();
        for (int cell : cells) offers = draft.set(id, cell, "空格");
        return offers;
    }

    private static void shapes() {
        KeyLayout draft = new KeyLayout();
        check(fill(draft, SYM, 1, 12).isEmpty(), "对角不连通");
        KeyLayout.Offer corner = fill(draft, SYM, 11).get(0);
        check(corner.cells.equals(Arrays.asList(1,11,12)) && draft.merge(corner), "四连通 L 合并");
        LayoutGeometry geo = new LayoutGeometry(SYM, 354, KeyboardGrid.rowDp(false), 1);
        check(geo.outline(corner.cells).size() == 6 && geo.main(corner.cells) == 11, "L 六角及重心主格");
        check(hit(draft, geo, 1, 11, 12) && !hit(draft, geo, 1, 2), "L 命中不吞外接矩形空位");
        check(!draft.swap(SYM, 1, 2) && !draft.swap(SYM, 2, 11), "拒绝拖出或拖入大键");
        KeyLayout.Offer join = fill(draft, SYM, 10, 21).get(0);
        check(join.join && draft.merge(join) && draft.page(SYM).groups.size() == 1, "并入已有大键");
        check(geo.outline(join.cells).size() == 12 && hit(draft, geo, 1,10,11,12,21), "十字轮廓与五格命中");
        draft.set(SYM, 10, "回车");
        check(join.cells.stream().allMatch(cell -> draft.page(SYM).keys[cell].equals("回车")), "整块换键");
        draft.split(SYM, 11);
        check(draft.page(SYM).groups.isEmpty() && draft.page(SYM).keys[1].equals("回车")
                && draft.offers(SYM, 11).isEmpty(), "拆分保键且抑制");
        KeyLayout.Offer larger = draft.set(SYM, 22, "回车").get(0);
        draft.ignore(larger);
        check(draft.offers(SYM, 1).isEmpty() && !draft.set(SYM, 23, "回车").isEmpty(), "精确集合抑制及变化失效");
        draft.resetAll();
        KeyLayout.Offer ring = fill(draft, SYM, 0,1,2,10,12,20,21,22).get(0);
        check(!draft.merge(ring) && draft.page(SYM).groups.isEmpty(), "拒绝带洞环");
        draft.resetAll();
        draft.set(SYM, 0, "回车"); draft.set(SYM, 1, "空格");
        draft.set(SYM, 8, "回车"); draft.set(SYM, 9, "空格");
        draft.swap(SYM, 1, 8);
        check(draft.offers(SYM, 1, 8).size() == 2, "一次互换两块且去重");
        draft.resetAll();
        fill(draft, ZH, 0, 5, 10);
        check(draft.custom(ZH) == null && !draft.swap(ZH, 0, 1) && !draft.swap(ZH, 1, 10), "滚动列不可改不可换");
        draft.set(ZH, 15, "回车");
        check(draft.set(ZH, 16, "回车").isEmpty(), "左下独立键不能跨列合并");
        check(fill(draft, EN, 0, 10).size() == 1 && fill(draft, EN, 1).get(0).cells.size() == 3, "英文错列按共享边连通");
    }

    private static boolean hit(KeyLayout layout, LayoutGeometry geo, int... cells) {
        List<Integer> group = layout.page(SYM).group(cells[0]);
        LayoutGeometry.Region region = geo.new Region(group);
        for (int cell : cells) {
            LayoutGeometry.Box box = geo.boxes[cell];
            if (!region.contains((box.left + box.right) / 2f - region.bounds.left,
                    (box.top + box.bottom) / 2f - region.bounds.top)) return false;
        }
        return true;
    }

    private static void safety() {
        KeyLayout draft = new KeyLayout();
        for (String id : IDS) {
            for (String key : Arrays.asList("退格", "回车", "空格")) {
                if (!key.equals("退格") && (id.equals(NUM) || id.equals(SYM))) continue;
                int cell = Arrays.asList(draft.page(id).keys).indexOf(key);
                draft.set(id, cell, "数:0");
                check(!draft.check().hard.isEmpty(), id + " L1 " + key);
                draft.resetAll();
            }
        }
        draft.set(NUM,16,"数:0");
        check(!draft.check().hard.isEmpty(), "数字和符号互返陷阱");
        draft.resetAll(); draft.set(ZH,18,"数:0");
        check(!draft.check().hard.isEmpty(), "中文无法前往英文");
        draft.resetAll(); draft.set(EN,33,"数:0");
        check(!draft.check().hard.isEmpty(), "英文无法回中文");
        draft.resetAll(); draft.set(ZH,16,"数:0");
        check(draft.check().hard.isEmpty() && !draft.check().soft.isEmpty(), "绕行英文到数字仅 L2");
        draft.set(ZH,2,"数:0"); draft.set(EN,0,"数:0"); draft.set(NUM,1,"数:0"); draft.set(EN,19,"数:0");
        String warning = draft.check().soft.toString();
        check(draft.check().hard.isEmpty() && warning.contains("ABC") && warning.contains("q")
                && warning.contains("1") && warning.contains("大写"), "L2 列缺字母组、字母、数字和辅助键");
        draft.resetAll(); draft.swap(EN, 1, 2);
        KeyLayout.Page bad = draft.page(ZH);
        bad.keys[4] = "空格";
        draft.repair();
        check(draft.custom(ZH) == null && draft.custom(EN) != null, "损坏 L1 按页回退");
        bad.keys[4] = "退格";
        check(!draft.restore(ZH, "old", bad.keys, bad.groups), "网格签名拒绝");
        check(!draft.restore(ZH, signature(ZH), bad.keys, Arrays.asList(Arrays.asList(1,2))), "异键组拒绝");
        bad.keys[1] = bad.keys[7];
        check(!draft.restore(ZH, signature(ZH), bad.keys, Arrays.asList(Arrays.asList(1,7))), "非连通组拒绝");
        check(!draft.restore(ZH, signature(ZH), bad.keys, Arrays.asList(Arrays.asList(0,5))), "禁编组拒绝");
        bad.keys[1] = "不存在";
        check(!draft.restore(ZH, signature(ZH), bad.keys, bad.groups), "未知键拒绝");
        draft.resetAll();
        draft.set(EN, 28, "数:2"); draft.set(EN, 29, "数:3");
        check(draft.check().hard.isEmpty() && draft.check().soft.toString().contains("直输框"), "直输框无中文绕行时显式警告");
    }

    private static void coverage() {
        KeyLayout draft = new KeyLayout();
        for (String id : IDS) {
            for (String key : LayoutGrid.defaults(id)) if (!SIDE.equals(key) && !library(id).contains(key))
                throw new AssertionError(id + " 缺少默认键 " + key);
            for (int width : new int[]{320, 360, 640, 900}) {
                for (float density : new float[]{1f, 1.5f, 2.625f, 3f}) {
                    int padded = Math.round(width * density) - 2 * Math.round(KeyboardGrid.PAD_DP * density);
                    int height = Math.round(KeyboardGrid.rowDp(width > 500) * density);
                    LayoutGeometry geo = new LayoutGeometry(id, padded, height, density);
                    if (!SYM.equals(id)) {
                        PinyinGrid standard = new PinyinGrid(height, density, EN.equals(id));
                        LayoutGeometry.Box first = geo.boxes[0];
                        if (first.top != standard.top(0) || first.bottom - first.top != standard.keyHeight())
                            throw new AssertionError("编辑页与实际按键高度不一致 " + id);
                    }
                    for (int cell = 0; cell < geo.boxes.length; cell++) {
                        LayoutGeometry.Box box = geo.boxes[cell];
                        if (geo.hit((box.left + box.right) / 2, (box.top + box.bottom) / 2) != cell)
                            throw new AssertionError(id + " 中心命中 " + cell);
                        for (int next : neighbors(id, cell)) {
                            if (geo.outline(Arrays.asList(cell, next)).isEmpty())
                                throw new AssertionError(id + " " + cell + "-" + next + " " + width + "dp @" + density);
                        }
                    }
                }
            }
            check(true, id + " 默认键均在库，横竖屏四宽度四密度逐边轮廓与格心");
        }
        LayoutGeometry.Point center = new LayoutGeometry.Point(5, 5);
        check(center.radius(new LayoutGeometry.Point(5, 6), new LayoutGeometry.Point(25, 5), 10) == 0
                && center.radius(new LayoutGeometry.Point(5, 11), new LayoutGeometry.Point(25, 5), 10) == 3,
                "过短边直角与短边限幅");
        KeyLayout.Offer joined = fill(draft, SYM, 0,1,2).get(0);
        draft.merge(joined);
        KeyLayout copy = new KeyLayout(draft);
        copy.resetRegion(SYM, 1);
        check(copy.custom(SYM) == null && draft.page(SYM).group(1).size() == 3, "整区恢复且草稿不共享组修改");
        String[] keys = draft.page(SYM).keys;
        check(!copy.restore(SYM, signature(SYM), keys, Arrays.asList(Arrays.asList(0,1), Arrays.asList(1,2))), "重叠组拒绝");
        check(!copy.restore(SYM, signature(SYM), keys, Arrays.asList(Arrays.asList(0,30))), "越界组拒绝");
        check(!copy.restore(SYM, signature(SYM), Arrays.copyOf(keys,29), Collections.emptyList()), "格数不符拒绝");
        check(copy.restore(SYM, signature(SYM), keys, Arrays.asList(Arrays.asList(2,1,0))) && copy.same(draft), "合并组无序输入规范化回读");
        fill(draft, SYM, 10,12,20,21,22);
        check(!copy.restore(SYM, signature(SYM), keys, Arrays.asList(Arrays.asList(0,1,2,10,12,20,21,22)))
                && copy.custom(SYM) == null, "导入带洞整页回退");
        draft.resetAll();
        draft.swap(SYM, 1, 2);
        draft.set(EN, 33, "数:2");
        draft.repair();
        check(draft.custom(SYM) != null && draft.custom(EN) == null && draft.check().hard.isEmpty(), "读盘断路回退且保留正常页");
    }

    private static void mergedDelete() {
        LayoutGeometry geometry = new LayoutGeometry(SYM, 354, KeyboardGrid.rowDp(false), 1);
        LayoutGeometry.Region region = geometry.new Region(Arrays.asList(6, 16, 17));
        int width = region.bounds.right - region.bounds.left, height = region.bounds.bottom - region.bounds.top;
        int seam = geometry.tiles[16].top - region.bounds.top;
        int left = (geometry.tiles[6].right - region.bounds.left) / 2;
        int right = (geometry.tiles[17].left - region.bounds.left + width) / 2;
        DeleteSwipe swipe = new DeleteSwipe(5, 24, 8);
        check(!swipe.start(right, seam - 1, width, height, region) && !swipe.tracking(),
                "合并退格凹口不能按下，手势容差不扩大初始热区");
        check(swipe.start(left, 30, width, height, region) && swipe.tracking()
                && DeleteSwipe.DELETE.equals(swipe.finish(left, -8)) && !swipe.tracking()
                && swipe.start(left, 30, width, height, region) && DeleteSwipe.DELETE.equals(swipe.finish(left, -40)),
                "合并退格上滑达标后滑出键外松手仍删除");
        check(swipe.start(right, height - 30, width, height, region)
                && DeleteSwipe.UNDO.equals(swipe.finish(right, height + 8))
                && swipe.start(right, height - 30, width, height, region) && DeleteSwipe.UNDO.equals(swipe.finish(right, height + 40)),
                "合并退格下滑达标后滑出键外松手仍撤回");
        check(swipe.start(right, seam + 30, width, height, region)
                && DeleteSwipe.DELETE.equals(swipe.finish(right, seam - 8))
                && swipe.start(right, seam + 30, width, height, region) && DeleteSwipe.DELETE.equals(swipe.finish(right, seam - 40)),
                "合并退格凹口按下无效，达标后滑出轮廓松手仍删除");
        swipe.start(right, seam + 1, width, height, region);
        swipe.move(right, seam - 1);
        check(!swipe.longPress() && !swipe.tracking() && swipe.start(left, 30, width, height, region)
                && swipe.longPress() && !swipe.tracking(), "合并退格移入凹口不启动长按，已连删不放宽边界");
    }

    private static void regions() {
        for (int width : new int[]{314, 354, 714}) {
            LayoutGeometry geometry = new LayoutGeometry(SYM, width, KeyboardGrid.rowDp(width > 600), 1);
            for (List<Integer> group : Arrays.asList(Arrays.asList(6,16,17), Arrays.asList(6,15,16,17,26))) {
                LayoutGeometry.Region region = geometry.new Region(group);
                for (int cell = 0; cell < geometry.boxes.length; cell++) {
                    LayoutGeometry.Box box = geometry.boxes[cell];
                    boolean hit = region.contains((box.left + box.right) / 2f - region.bounds.left,
                            (box.top + box.bottom) / 2f - region.bounds.top);
                    if (hit != group.contains(cell)) throw new AssertionError("大键误判 " + group + " " + cell);
                }
                LayoutGeometry.Box tile = geometry.tiles[16];
                check(region.contains(tile.right - region.bounds.left, tile.top + 5 - region.bounds.top)
                        && region.main == 16 && region.corners.size() == (group.size() == 3 ? 6 : 12),
                        "非原点大键 " + group.size() + " 格局部坐标、内缝及全部凹角外格 " + width);
            }
        }
        KeyLayout draft = new KeyLayout();
        KeyLayout.Offer original = fill(draft, SYM, 0,1).get(0);
        draft.ignore(original);
        check(!fill(draft, SYM, 8,9).isEmpty() && !fill(draft, EN, 0,1).isEmpty(), "抑制不串同键异块和跨页同格");
        draft.set(SYM, 0, "回车"); draft.set(SYM, 1, "回车");
        check(!draft.offers(SYM, 0).isEmpty() && !draft.merge(original), "抑制不串异键，过期确认无效");
        fill(draft, SYM, 0,1);
        check(!draft.offers(SYM, 0).isEmpty(), "抑制块变化再还原也重新询问");
        draft.resetAll();
        KeyLayout.Offer left = fill(draft, SYM, 0,1).get(0);
        draft.merge(left);
        draft.merge(fill(draft, SYM, 3,4).get(0));
        KeyLayout.Offer bridge = fill(draft, SYM, 2).get(0);
        check(bridge.join && draft.merge(bridge) && draft.page(SYM).groups.size() == 1
                && draft.page(SYM).group(4).size() == 5, "桥接两段大键并入同一组");
        draft.resetAll();
        draft.set(ZH, 1, "空格"); draft.set(ZH, 2, "空格");
        check(draft.set(ZH, 14, "回车").size() == 1 && draft.offers(ZH, 14).get(0).cells.equals(Arrays.asList(14,19)),
                "增量扫描不重提无关旧块");
    }

    private static void persistence() throws JSONException {
        SharedPreferences prefs = new SharedPreferences();
        String symbolName = InputSettings.LAYOUT + SYM, englishName = InputSettings.LAYOUT + EN;
        KeyLayout draft = new KeyLayout();
        draft.swap(EN, 3, 4);
        draft.merge(fill(draft, SYM, 6,16,17).get(0));
        check(prefs.writes == 0 && LayoutStore.read(prefs) == null, "草稿变更与合并不写设置");
        check(LayoutStore.save(prefs, draft) && prefs.writes == 1 && prefs.getAll().size() == 2
                && prefs.getString(symbolName, null) != null && prefs.getString(englishName, null) != null,
                "四页一次提交且只存已改页");
        KeyLayout before = LayoutStore.read(prefs);
        check(before.same(draft) && before.custom(ZH) == null && before.custom(NUM) == null, "真实存储适配器回读合并组和两页短路");
        draft.split(SYM, 16); draft.set(ZH, 4, "空格");
        check(!LayoutStore.save(prefs, draft) && prefs.writes == 1 && LayoutStore.read(prefs).same(before),
                "L1 拒绝整份，未保存拆分不污染生效配置");
        draft.reset(ZH);
        check(!draft.check().soft.isEmpty() && LayoutStore.save(prefs, draft) && LayoutStore.read(prefs).same(draft)
                && !LayoutStore.read(prefs).offers(SYM, 6).isEmpty(), "L2 可保存，拆分抑制不落盘");
        String valid = prefs.getString(symbolName, null);
        for (String field : Arrays.asList("version", "pageId", "signature", "groups", "keys")) {
            JSONObject broken = new JSONObject(valid).put(field, "无效");
            prefs.edit().putString(symbolName, broken.toString()).apply();
            KeyLayout read = LayoutStore.read(prefs);
            check(read.custom(SYM) == null && read.custom(EN) != null, "损坏字段仅退该页 " + field);
        }
        prefs.edit().putString(symbolName, "{broken").apply();
        check(LayoutStore.read(prefs).custom(SYM) == null && LayoutStore.read(prefs).custom(EN) != null,
                "解析异常保留其余页");
        prefs.edit().putInt(symbolName, 7).apply();
        check(LayoutStore.read(prefs).custom(SYM) == null && LayoutStore.read(prefs).custom(EN) != null,
                "偏好值类型损坏保留其余页");
        draft.reset(SYM);
        check(LayoutStore.save(prefs, draft) && prefs.getAll().size() == 1 && LayoutStore.read(prefs).same(draft), "保存单页恢复清除对应记录");
        draft.resetAll();
        check(LayoutStore.save(prefs, draft) && prefs.getAll().isEmpty() && LayoutStore.read(prefs) == null, "保存全局恢复重新全短路");
    }

    public static void main(String[] args) throws Exception {
        defaults(); shapes(); coverage(); safety(); regions(); mergedDelete(); persistence();
        for (String id : IDS) System.out.println("layout_keys " + id + "=" + library(id).size());
        System.out.println("LayoutEditorTest passed=" + passed + " failed=0 skipped=0");
    }
}
