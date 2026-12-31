package app.jiugong.ime;

import java.util.Arrays;

public final class KeyboardGridTest {
    private static int count;

    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        System.out.println("PASS " + label);
        count++;
    }

    private static void fits(String label, int width, int height) {
        fits(label, KeyboardGrid.LABEL_SP, width, height);
    }

    private static void fits(String label, int size, int width, int height) {
        // A full em per character, including the slash, bounds ordinary sans CJK labels.
        float fitted = KeyboardGrid.fit(size, size * label.length(), size * 1.3f, width, height);
        check(fitted >= 11 && fitted * label.length() < width, label + " 保守宽度 "
                + fitted * label.length() + " < " + width + " 高 " + height + " " + board);
    }

    private static String board;

    private static void pinyin() {
        board = "拼音";
        PinyinGrid grid = new PinyinGrid(KeyboardGrid.rowDp(false), 1);
        grid.setWidth(360 - 2 * KeyboardGrid.PAD_DP);
        float middle = (332 - 2 * 50) / 3f;
        float[] main = {50, middle, middle, middle, 50};
        int[] bottom = {50, 36, 160, 36, 50};
        check(Arrays.stream(bottom).sum() + 4 * 5 == 352
                && close(grid.right(4, true) - grid.left(0, true), 352),
                "中文底行五键与四条 5dp 缝总宽 352");
        for (boolean last : new boolean[]{false, true}) {
            float previous = 0;
            for (int col = 0; col < 5; col++) {
                float x = KeyboardGrid.PAD_DP + grid.left(col, last);
                float end = KeyboardGrid.PAD_DP + grid.right(col, last);
                float expected = last ? bottom[col] : main[col];
                check(close(end - x, expected)
                        && Math.abs(x - previous - (col == 0 ? 4 : 5)) < .001f,
                        (last ? "底行" : "九键") + "第 " + (col + 1) + " 列宽 " + expected + "，边距/列缝正确");
                previous = end;
            }
            check(Math.abs(360 - previous - 4) < .001f, "右侧留白 4dp，底行=" + last);
        }
        check(grid.left(0, true) == grid.left(0, false) && grid.right(0, true) == grid.right(0, false)
                        && grid.left(4, true) == grid.left(4, false) && grid.right(4, true) == grid.right(4, false),
                "符号与标点、回车与右列的左右边缘分别对齐");
        check(keyWidth(grid, 1, false) == 77 && keyWidth(grid, 2, false) == 78
                        && keyWidth(grid, 3, false) == 77,
                "360dp @1x 九键中三列按共边取整为 77、78、77，不丢余量");
        check(grid.sideHeight() == 171 && grid.top(3) - grid.top(0) - grid.sideHeight() == 3,
                "标点 171dp，与符号键相隔 3dp");
        for (int i = 0; i < 4; i++) {
            check(grid.cellHeight(i) == (i == 0 ? 42 : 43) && grid.cellHeight(i + 4) == grid.cellHeight(i),
                    "标点格 " + i + " 含分隔线高 42 或 43dp");
            check(grid.keyHeight() == 55 && grid.top(i) == 1 + i * 58,
                    "右列第 " + (i + 1) + " 键高 55dp，行距 3dp");
        }
        int right = keyWidth(grid, 4, false);
        fits("重输", right, 55);
        fits("符号", keyWidth(grid, 0, true), 55);
        fits("下一项", keyWidth(grid, 4, true), 55);
        fits("0", 21, right, 55);
        fits("PQRS", 18, keyWidth(grid, 1, false), 55 - KeyboardGrid.hintDp(false) - 2);
        fits("WXYZ", 18, keyWidth(grid, 3, false), 55 - KeyboardGrid.hintDp(false) - 2);
        fits("123", keyWidth(grid, 1, true), 55);
        fits("空格", keyWidth(grid, 2, true) - 2 * 13, 55);
        int lang = keyWidth(grid, 3, true);
        fits("中", 16, lang - 12, 24);
        fits("英", 13, lang - 12, 20);
        for (boolean wide : new boolean[]{false, true}) {
            for (float density : new float[]{1, 2, 2.5f, 2.625f, 2.75f, 3, 5}) {
                int pitch = Math.round(KeyboardGrid.rowDp(wide) * density);
                PinyinGrid g = new PinyinGrid(pitch, density);
                int viewport = 0;
                for (int i = 0; i < 4; i++) viewport += g.cellHeight(i);
                check(viewport == 3 * pitch - Math.round(2.5f * density)
                                && Math.abs(g.keyHeight() / density - (wide ? 42.5f : 55.5f)) <= .5f,
                        "横屏=" + wide + "，四格齐三行，键高正确 @" + density + "x");
                for (int screen : new int[]{320, 360, 640}) {
                    int width = Math.round(screen * density);
                    int pad = Math.round(KeyboardGrid.PAD_DP * density);
                    g.setWidth(width - 2 * pad);
                    float scale = (width / density - 28) / 332;
                    float next = 4;
                    boolean aligned = true;
                    for (int col = 0; col < 5; col++) {
                        float expected = main[col] * scale;
                        aligned &= close((pad + g.left(col, false)) / density, next)
                                && close((pad + g.right(col, false)) / density, next + expected)
                                && keyWidth(g, col, false) == Math.round((next + expected) * density)
                                        - Math.round(next * density);
                        next += expected + 5;
                        int x = Math.round(g.left(col, true)), end = Math.round(g.right(col, true));
                        if (col == 0 || col == 4)
                            aligned &= x == Math.round(g.left(col, false)) && end == Math.round(g.right(col, false));
                        if (col == 1 || col == 3)
                            aligned &= close((g.right(col, true) - g.left(col, true)) / density, 36);
                        if (col == 2)
                            aligned &= close((g.right(col, true) - g.left(col, true)) / density, 232 * scale - 72);
                        if (col > 0)
                            aligned &= Math.abs((g.left(col, true) - g.right(col - 1, true)) / density - 5) < .001f
                                    && Math.abs((g.left(col, false) - g.right(col - 1, false)) / density - 5) < .001f;
                        if (screen == 360) {
                            aligned &= close((g.right(col, false) - g.left(col, false)) / density, main[col])
                                    && close((g.right(col, true) - g.left(col, true)) / density, bottom[col])
                                    && Math.abs((end - x) / density - bottom[col]) <= .5f;
                        }
                    }
                    check(aligned && close(next - 5, width / density - 4),
                            screen + "dp 九键两侧同比缩放、中三列平分、上下列共边，底行宽度和列缝 @" + density + "x，横屏=" + wide);
                }
            }
        }
    }

    private static int keyWidth(PinyinGrid grid, int col, boolean bottom) {
        return Math.round(grid.right(col, bottom)) - Math.round(grid.left(col, bottom));
    }

    private static void numbers() {
        board = "数字";
        check(PinyinGrid.ROWS == 4 && PinyinGrid.COLUMNS == 5 && KeyboardGrid.SIDE_ROWS == 3,
                "中数两页沿用四行，左上滚动列占三行、左下单键和右侧十六格");
        check(KeyboardGrid.numberSide(false).length == 25 && KeyboardGrid.numberSide(true).length == 25,
                "数字和电话滚动列与基线等长，首屏仍显示四项");
        check(String.join("", KeyboardGrid.numberSide(false)).equals("+−×/=%()[]<>;±≠≤≥√^÷*{}π∞"),
                "数字默认仅交换第 4 位 / 和第 20 位 ÷，不加反斜杠");
        String[][] expectedRows = {
                {"1", "2", "3", "退格"},
                {"4", "5", "6", "空格"},
                {"7", "8", "9", ":"},
                {"返回", "0", ".", "回车"}
        };
        for (int row = 0; row < 4; row++) {
            for (int col = 1; col <= 4; col++) {
                check(java.util.Objects.equals(expectedRows[row][col - 1], KeyboardGrid.numberAction(row, col)),
                        "数字键位第 " + (row + 1) + " 行第 " + col + " 格");
            }
        }
        PinyinGrid grid = new PinyinGrid(KeyboardGrid.rowDp(false), 1);
        grid.setWidth(360 - 2 * KeyboardGrid.PAD_DP);
        float end = 0;
        float middle = (332 - 2 * 50) / 3f;
        int[] roundedWidths = {50, 77, 78, 77, 50};
        for (int col = 0; col < 5; col++) {
            float left = KeyboardGrid.PAD_DP + grid.numberLeft(col);
            float right = KeyboardGrid.PAD_DP + grid.numberRight(col);
            int pixels = Math.round(right) - Math.round(left);
            float expected = col == 0 || col == 4 ? 50 : middle;
            check(close(left - end, col == 0 ? 4 : 5) && close(right - left, expected)
                        && pixels == roundedWidths[col],
                    "数字四行共用第 " + (col + 1) + " 列宽 " + expected + "，边距或列缝及取整正确");
            end = right;
        }
        check(end == 356 && grid.numberLeft(0) == grid.left(0, false)
                        && grid.numberRight(0) == grid.right(0, true)
                        && grid.numberLeft(4) == grid.left(4, true) && grid.numberRight(4) == grid.right(4, true),
                "数字四行左右留白各 4，符号与回车的两条边均与中文底行对齐");
        for (int i = 0; i < 4; ++i) {
            check(grid.top(i) == 1 + i * 58 && grid.keyHeight() == 55 && grid.cellHeight(i) == (i == 0 ? 42 : 43),
                    "数字第 " + (i + 1) + " 行键高 55、行距 3，符号格高 42 或 43");
        }
        PinyinGrid doubled = new PinyinGrid(116, 2);
        doubled.setWidth(2 * (360 - 2 * KeyboardGrid.PAD_DP));
        int[] doubledWidths = {100, 155, 154, 155, 100};
        for (int row = 0; row < 4; row++) {
            for (int col = 1; col <= 4; col++) {
                int pixels = Math.round(doubled.numberRight(col)) - Math.round(doubled.numberLeft(col));
                check(pixels == doubledWidths[col] && doubled.keyHeight() == 111 && doubled.top(row) == 2 + 116 * row,
                        "360dp @2x 数字第 " + (row + 1) + " 行「" + KeyboardGrid.numberAction(row, col)
                                + "」与主区对齐，尺寸 " + doubledWidths[col] + "×111px");
            }
        }
        int side = Math.round(grid.numberRight(0) - grid.numberLeft(0));
        check(grid.sideHeight() == 171 && grid.top(3) - grid.top(0) - grid.sideHeight() == 3
                        && side == 50 && grid.keyHeight() == 55,
                "数字左列整块 171，与 50×55 符号键间隔 3");
        check(grid.top(2) - grid.top(1) == grid.keyHeight() + 3
                        && "空格".equals(KeyboardGrid.numberAction(1,4))
                        && ":".equals(KeyboardGrid.numberAction(2,4)),
                "冒号与空格同列，独立等高且相隔 3dp");
        fits("符号", side, 55);
        for (String mark : new String[]{"+","−","×","/","÷","*","#","-"}) fits(mark, 21, side, 42);
        int rightWidth = Math.round(grid.numberRight(4)) - Math.round(grid.numberLeft(4));
        fits(":", 21, rightWidth, 55);
        fits("0", 21, roundedWidths[2], 55);
        fits(".", 21, roundedWidths[3], 55);
        fits("返回", roundedWidths[1], 55);
        fits("空格", rightWidth - 2 * 13, 55);
        fits("下一项", rightWidth, 55);
        for (boolean wide : new boolean[]{false, true}) {
            for (float density : new float[]{1, 2, 2.5f, 2.625f, 2.75f, 3, 5}) {
                int pitch = Math.round(KeyboardGrid.rowDp(wide) * density);
                int pad = Math.round(KeyboardGrid.PAD_DP * density);
                PinyinGrid g = new PinyinGrid(pitch, density);
                for (int screen : new int[]{320, 360, 640}) {
                    int width = Math.round(screen * density);
                    g.setWidth(width - 2 * pad);
                    float scale = (width / density - 28) / 332;
                    float previous = 0;
                    boolean aligned = g.keyHeight() == pitch - Math.round(2.5f * density);
                    boolean sameEdges = true;
                    for (int col = 0; col < 5; ++col) {
                        float left = (pad + g.numberLeft(col)) / density;
                        float right = (pad + g.numberRight(col)) / density;
                        float expected = (col == 0 || col == 4 ? 50 : middle) * scale;
                        aligned &= Math.abs(left - previous - (col == 0 ? 4 : 5)) < .001f
                                && Math.abs(right - left - expected) < .001f;
                        sameEdges &= close(g.numberLeft(col), g.left(col, false))
                                && close(g.numberRight(col), g.right(col, false))
                                && Math.round(g.numberLeft(col)) == Math.round(g.left(col, false))
                                && Math.round(g.numberRight(col)) == Math.round(g.right(col, false));
                        previous = right;
                    }
                    check(aligned && Math.abs(width / density - previous - 4) < .001f,
                            screen + "dp 数字左右列按 50:332 缩放，中间三等分，缝隙与留白不变 @" + density + "x，横屏=" + wide);
                    check(sameEdges, screen + "dp 数字页五列与中文主区取整前后逐边对齐 @" + density + "x，横屏=" + wide);
                }
            }
        }
    }

    private static boolean close(float actual, float expected) {
        return Math.abs(actual - expected) < .001f;
    }

    private static void english() {
        board = "英文";
        String[] baseline = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
        int keys = 0;
        for (int row = 0; row < 4; row++) {
            keys += EnglishGrid.columns(row);
            if (row == 3) continue;
            check(EnglishGrid.letterCount(row) == baseline[row].length(), "英文字母行格数 " + row);
            for (int i = 0; i < baseline[row].length(); ++i) {
                check(EnglishGrid.letter(row, i, false).equals(baseline[row].substring(i, i+1)),
                        "英文基线字母位置 " + row + "/" + (i + (row == 2 ? 1 : 0)));
            }
        }
        check(keys == 35, "英文四行 10、9、9、7 共 35 格");
        float a = 30.7f, b = 48.55f, space = 102.1f;
        float[][] widths = {
                {a,a,a,a,a,a,a,a,a,a}, {a,a,a,a,a,a,a,a,a},
                {b,a,a,a,a,a,a,a,b}, {b,a,a,space,a,a,b}
        };
        EnglishGrid grid = new EnglishGrid(1);
        grid.setWidth(360 - 2 * KeyboardGrid.PAD_DP);
        for (int row = 0; row < 4; row++) {
            int n = widths[row].length;
            float inset = row == 1 ? 17.85f : 0;
            float start = grid.left(row, 0) + KeyboardGrid.PAD_DP;
            float end = grid.right(row, n - 1) + KeyboardGrid.PAD_DP;
            check(EnglishGrid.columns(row) == n && close(start, 4 + inset)
                            && close(end, 356 - inset) && close(end - start + 2 * inset, 352),
                    "英文第 " + (row+1) + " 行含两端空位 352，左右留白 4，内缩各 " + inset);
            for (int col = 0; col < n; col++) {
                float left = grid.left(row, col), right = grid.right(row, col);
                check(close(right - left, widths[row][col])
                                && (col == 0 || close(left - grid.right(row, col - 1), 5))
                                && close(left + grid.right(row, n - 1 - col), 360 - 2 * KeyboardGrid.PAD_DP),
                        "英文第 " + (row+1) + " 行第 " + (col+1) + " 键宽 " + widths[row][col] + "，列缝 5，镜像对齐");
            }
        }
        for (boolean wide : new boolean[]{false, true}) {
            int pitch = KeyboardGrid.rowDp(wide);
            PinyinGrid rows = new PinyinGrid(pitch, 1, true);
            int height = rows.keyHeight();
            for (int row = 0; row < 4; row++) {
                check(height == (wide ? 39 : 52) && rows.top(row) == 3 + row * (height + 6),
                        "英文行高 " + height + "，行距 6，第 " + (row+1) + " 行");
            }
            int cap = KeyboardGrid.hintDp(wide);
            // Use full ems even for punctuation. The hint reserves 4dp on the right.
            fits("W", wide ? 16 : 20, 30, height - cap - 2);
            fits(",", 21, 30, height);
            fits(".", 21, 30, height);
            fits("符号", 48, height);
            fits("下一项", 48, height);
            int hintSize = wide ? 10 : 12;
            float hint = KeyboardGrid.fit(hintSize, hintSize, hintSize * 1.3f, 26, cap);
            check(hint < 26 && hint * 1.3f <= cap, "英文单字符角标不越界，横屏=" + wide);
            check(grid.right(2, 8) - grid.left(2, 8) >= 27 && grid.right(2, 0) - grid.left(2, 0) >= 26
                    && height >= 26, "英文宽档容纳退格和大小写图标，横屏=" + wide);
            int room = height - 12, top = Math.round(room * 13f / 29);
            for (int width : new int[]{26, 30, 31, 59}) {
                for (float scale : new float[]{1, 1.6f}) {
                    float zh = KeyboardGrid.fit(13 * scale, 16 * scale, 13 * scale * 1.3f, width - 12, top);
                    float en = KeyboardGrid.fit(16 * scale, 16 * scale, 16 * scale * 1.3f, width - 12, room - top);
                    check(zh < en && en < width - 12 && zh * 1.3f <= top && en * 1.3f <= room - top,
                            "英文中英键两字不越界，英大中小，键宽 " + width + " 字号 " + scale + " 横屏=" + wide);
                }
            }
            float digits = KeyboardGrid.fit(16, 3 * 16, 21, 30, height);
            check(3 * digits < 30 && 1.3f * digits <= height, "英文 123 不越界，横屏=" + wide);
        }
        for (float density : new float[]{1, 2, 2.5f, 2.625f, 2.75f, 3, 5}) {
            int pitch = Math.round(KeyboardGrid.rowDp(false) * density);
            PinyinGrid nine = new PinyinGrid(pitch, density);
            PinyinGrid letters = new PinyinGrid(pitch, density, true);
            float mmPerPixel = 25.4f / (160 * density);
            check(Math.abs(nine.keyHeight() * mmPerPixel - 8.8f) < .12f
                            && Math.abs(letters.keyHeight() * mmPerPixel - 8.2f) < .12f
                            && letters.top(3) - letters.top(0) == 3 * pitch,
                    "默认九键和英文键帽高度及四行间距 @" + density);
            EnglishGrid g = new EnglishGrid(density);
            int pad = Math.round(KeyboardGrid.PAD_DP * density);
            for (int screen : new int[]{320, 360, 411, 640}) {
                int px = Math.round(screen * density);
                g.setWidth(px - 2 * pad);
                float dp = px / density;
                float letter = (dp - 8 - 9 * 5) / 10;
                for (int row = 0; row < 4; row++) {
                    float inset = row == 1 ? (letter + 5) / 2 : 0;
                    float next = 4 + inset;
                    boolean aligned = true;
                    for (int col = 0; col < widths[row].length; col++) {
                        float w = widths[row][col];
                        float expected = w == a ? letter : w == b ? 1.5f * letter + 2.5f : 3 * letter + 10;
                        float left = g.left(row, col), right = g.right(row, col);
                        aligned &= close((pad + left) / density, next) && close((right - left) / density, expected);
                        // Shared edges round once. At mdpi a 30.7dp key can occupy 30 or 31 pixels.
                        int pixels = Math.round(right) - Math.round(left);
                        aligned &= Math.abs(Math.round(left) - left) <= .5f && Math.abs(Math.round(right) - right) <= .5f
                                && Math.abs(pixels - expected * density) < 1;
                        if (screen == 360 && density >= 2) aligned &= Math.abs(pixels / density - w) <= .5f;
                        next = (pad + right) / density + 5;
                    }
                    check(aligned && close(next - 5, dp - 4 - inset),
                            screen + "dp 英文第 " + (row+1) + " 行三档键距同比，固定缝、留白和像素边界 @" + density);
                }
            }
        }
    }

    private static void strips() {
        StripMetrics.Position pos = new StripMetrics.Position();
        pos.save(false, true, 0, 0);
        check(pos.restore(0, 620) == 620, "新组合拼音默认跟尾");
        pos.save(true, true, 117, 620);
        pos.save(true, true, 0, 0);
        check(pos.restore(0, 740) == 117, "同组合主回包与补查连续刷新不覆盖横滚位置");
        pos.save(true, true, 740, 740);
        check(pos.restore(740, 800) == 800, "拼音本来在末端才跟随延长");
        // Simulate an edit while viewing the middle, then a new split arriving before layout.
        for (int content : new int[]{1260, 1248, 1235}) {
            pos.save(false, true, 320, 900);
            pos.save(true, true, 0, 0);
            int x = pos.restore(0, StripMetrics.end(content, 275));
            check(x > 0 && x + 275 == content && pos.restore(x, content - 275) == x,
                    "长拼音输入、退格、改音后末段可见，重复布局保位 " + content);
        }
        pos.save(true, false, 216, 480);
        check(pos.restore(0, 900) == 216, "展开补查与置顶刷新保持纵滚位置");
        pos.save(true, false, 216, 480);
        check(pos.restore(0, 120) == 120, "列表缩短只夹取到合法范围");
        pos.save(true, false, 220, 220);
        check(pos.restore(0, 440) == 440, "展开列表已到底时跟随新增行");
        pos.save(false, false, 220, 220);
        check(pos.restore(220, 440) == 0, "新输入重置展开列表");
        pos.save(true, false, 0, 0);
        check(pos.restore(0, 440) == 0, "展开加载占位转实列表停在开头");
        int[] natural = {46, 68, 90};
        int[] fits = natural.clone();
        StripMetrics.peek(204, fits, new int[]{22,44,66}, 22);
        check(Arrays.equals(fits, natural), "整行放得下时保留全部候选自然宽度");
        // Sweep exact boundaries, both padding zones, and the middle of a glyph.
        for (int scale : new int[]{1,2,3}) {
            for (int[] row : new int[][]{{46,46,46,46,46,46,46,46,46,46},
                    {68,90,46,112,68,90,46,134}, {512,46,68}, {68,512,46}}) {
                boolean exposed = true;
                for (int viewport = 240 * scale; viewport <= 380 * scale; viewport++) {
                    int[] widths = Arrays.stream(row).map(n -> n * scale).toArray();
                    int[] ink = Arrays.stream(row).map(n -> (n - 24) * scale).toArray();
                    StripMetrics.peek(viewport, widths, ink, 22 * scale);
                    int left = widths[0];
                    boolean partial = false;
                    for (int i = 1; i < widths.length; ++i) {
                        int pad = (widths[i] - ink[i]) / 2;
                        if (left + pad < viewport && viewport < left + widths[i] - pad) partial = true;
                        left += widths[i];
                    }
                    boolean room = viewport >= (row[0] + 12 + 11) * scale;
                    exposed &= left > viewport && widths[0] >= row[0] * scale
                            && (room ? partial : widths[0] == row[0] * scale);
                }
                check(exposed, "能露下个候选时保留露头，首选不缩宽 " + row[0] + "/" + row[1] + " @" + scale);
            }
            for (int chars : new int[]{12, 30, 96}) {
                int first = (24 + 22 * chars) * scale, viewport = 280 * scale;
                int[] widths = {first, 46 * scale};
                StripMetrics.peek(viewport, widths, new int[]{first - 24 * scale, 22 * scale}, 22 * scale);
                int end = StripMetrics.end(widths[0] + widths[1], viewport);
                int tail = first - viewport;
                pos.save(true, false, tail, end);
                check(widths[0] == first && tail > 0 && tail <= end
                        && pos.restore(0, end) + viewport == first,
                        "长首选横滑可到末字且同码刷新保位 " + chars + " 字 @" + scale);
            }
        }
        int range = StripMetrics.end(960, 280);
        for (int x : new int[]{0, range / 2, range}) {
            pos.save(true, false, x, range);
            int restored = pos.restore(0, range);
            check(range == 680 && restored == x && !StripMetrics.ellipsis(false, restored),
                    "可横滑候选行刷新保位且不叠加绘制，偏移 " + x);
        }
        check(StripMetrics.ellipsis(true, 680) && StripMetrics.ellipsis(true, 1)
                && !StripMetrics.ellipsis(true, 0) && StripMetrics.end(200,280) == 0,
                "长拼音跟随末端，前文隐藏才显示省略，滑回开头消失");
        StripMetrics.Gesture g = new StripMetrics.Gesture();
        g.start(10); g.move(14, 8);
        check(!g.dragged(), "音节轻点容许自然抖动");
        g.move(30, 8); g.move(10, 8);
        check(g.dragged(), "横滑即使回到起点也取消点击");
        g.start(80); g.move(40, 8);
        check(g.dragged(), "向左快速滑动不触发改切分");
        g.start(40);
        check(!g.dragged(), "横滑后新手势仍可点选音节");
    }

    public static void main(String[] args) {
        check(KeyboardGrid.rowDp(false) == 58 && KeyboardGrid.rowDp(true) == 45,
                "默认竖屏行高 58dp，横屏 45dp");
        pinyin();
        numbers();
        english();
        strips();
        int gap = 2 * KeyboardGrid.MARGIN_DP;
        for (int width : new int[]{320, 360, 640}) {
            int pad = width - 2 * KeyboardGrid.PAD_DP;
            check((pad - 10 * gap) / 10 >= 24, width + "dp 符号十列有完整图标空间，较窄处按比例缩放");
        }
        check(Arrays.equals(Arrays.copyOf(Punctuation.items(), 4), new String[]{"，", "。", "？", "！"})
                && Punctuation.items().length == 25, "标点首屏顺序与总数");
        for (boolean wide : new boolean[]{false, true}) {
            int row = KeyboardGrid.rowDp(wide);
            int toolbar = KeyboardGrid.toolbarDp(wide, CandidateBox.COLLAPSED_HEIGHT_DP);
            check(row == (wide ? 45 : 58) && toolbar == (wide ? 50 : 66),
                    "按键行高不变，默认工具栏高度 " + toolbar);
            int total = toolbar + 4 * row + KeyboardGrid.PAD_DP + KeyboardGrid.BOTTOM_DP;
            check(CandidateBox.COLLAPSED_HEIGHT_DP == 50 && total == (wide ? 237 : 305), "含候选框高度 " + total);
            PinyinGrid base = new PinyinGrid(row, 1);
            int face = base.keyHeight();
            int room = face - KeyboardGrid.hintDp(wide) - 2;
            check(room >= (wide ? 20 : 25), "角标下主标签可用高度 " + room);
            int viewport = base.sideHeight();
            check(viewport == 3 * face + 2 * (row - face), "左列与三行齐高 " + viewport);
            for (int density : new int[]{1, 2, 3}) {
                int pixels = viewport * density, line = density;
                int sum = 3 * line;
                for (int i = 0; i < 4; i++) sum += KeyboardGrid.sideHeight(pixels, i, line);
                check(sum == pixels && KeyboardGrid.sideHeight(pixels, 4, line) > 0,
                        "首屏四项含三条细线恰好填满 " + pixels + "px");
            }
        }
        System.out.println("KeyboardGridTest passed=" + count);
    }
}
