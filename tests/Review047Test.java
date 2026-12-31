package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** Regression tests for small fixes made during review-047. */
public final class Review047Test {
    private static int count;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS " + name);
        count++;
    }

    private static PersonalWords.Readings sampleReadings() throws IOException {
        String spellings = "23\tce\n744\tshi\n946\txin\n24\tci\n";
        String characters = "ce\t测\nshi\t试\nxin\t新\nci\t词\n";
        return new PersonalWords.Readings(
                new ByteArrayInputStream(spellings.getBytes(StandardCharsets.US_ASCII)),
                new ByteArrayInputStream(characters.getBytes(StandardCharsets.UTF_8)));
    }

    private static void testPersonalWordsSaveBounds() throws IOException {
        SharedPreferences prefs = new SharedPreferences();
        PersonalWords pw = new PersonalWords(prefs);
        PersonalWords.Readings table = sampleReadings();

        PersonalWords.Result r1 = pw.save(table, 5, "测试", "ce shi");
        check(r1.status == PersonalWords.Status.SAVED && pw.words().size() == 1
                && pw.words().get(0).word.equals("测试"),
                "PersonalWords.save 空列表越界索引安全追加不崩溃");

        PersonalWords.Result r2 = pw.save(table, 99, "新词", "xin ci");
        check(r2.status == PersonalWords.Status.SAVED && pw.words().size() == 2
                && pw.words().get(0).word.equals("新词") && pw.words().get(1).word.equals("测试"),
                "PersonalWords.save 非空列表越界索引安全追加不崩溃");

        PersonalWords.Result r3 = pw.save(table, 1, "测试", "ce shi");
        check(r3.status == PersonalWords.Status.SAVED && pw.words().size() == 2
                && pw.words().get(1).word.equals("测试"),
                "PersonalWords.save 正常范围内索引仍原位更新");

        pw.delete(-1);
        pw.delete(99);
        check(pw.words().size() == 2, "PersonalWords.delete 越界索引保持列表不变");
    }

    private static void testLocalTextsBounds() {
        SharedPreferences clipStore = new SharedPreferences();
        LocalTexts.History history = new LocalTexts.History(clipStore);
        int writes = clipStore.writes;
        history.toggle(-1);
        history.toggle(0);
        history.delete(-1);
        history.delete(0);
        check(history.size() == 0 && clipStore.writes == writes,
                "LocalTexts.History 空列表越界 toggle/delete 不崩溃且不写盘");

        history.add("第一条");
        writes = clipStore.writes;
        history.toggle(-1);
        history.toggle(1);
        history.toggle(99);
        history.delete(-1);
        history.delete(1);
        history.delete(99);
        check(history.size() == 1 && history.text(0).equals("第一条") && !history.pinned(0)
                && clipStore.writes == writes,
                "LocalTexts.History 非空列表越界 toggle/delete 不崩溃且不脏写");

        SharedPreferences phraseStore = new SharedPreferences();
        LocalTexts.Phrases phrases = new LocalTexts.Phrases(phraseStore);
        int before = phrases.size();
        writes = phraseStore.writes;
        boolean negEdit = phrases.edit(-1, "合法");
        boolean highEdit = phrases.edit(before, "合法");
        phrases.delete(-1);
        phrases.delete(before);
        phrases.delete(999);
        check(!negEdit && !highEdit && phrases.size() == before && phraseStore.writes == writes,
                "LocalTexts.Phrases 越界 edit/delete 返回安全且不崩溃不写盘");
    }

    private static void testDynamicEnterFitAndToolMenuFit() throws IOException {
        int keyWidth = 50;
        int keyHeight = 56;
        for (float scale : new float[]{1.5f, 2f}) {
            float basePx = KeyboardGrid.LABEL_SP * scale;
            float lineHeight = basePx * 1.15f;
            float fitTwo = KeyboardGrid.fit(basePx, basePx * 2f, lineHeight, keyWidth, keyHeight);
            float fitThree = KeyboardGrid.fit(basePx, basePx * 3f, lineHeight, keyWidth, keyHeight);
            check(fitTwo == Math.min(basePx, 24) && fitThree < fitTwo && fitThree * 3f <= keyWidth - 2,
                    "50dp 回车标签在 2 字「确认」与 3 字「下一项」切换时字号正确缩放与还原 @" + scale + "x");
        }

        int confirmSlotWidth = (320 - 3 * 8) * 2 / 3 - 16;
        float menuBase = 15f * 2.0f;
        float menuHeight = menuBase * 1.15f;
        float fitConfirm = KeyboardGrid.fit(menuBase, menuBase * 9f, menuHeight, confirmSlotWidth, keyHeight);
        check(fitConfirm < menuBase && fitConfirm * 9f <= confirmSlotWidth,
                "工具菜单确认清除按钮在 2.0x 大字体下按 2/3 权重自动缩放不溢出");

        String keyboardSrc = Files.readString(Path.of("app/src/app/jiugong/ime/Keyboard.java"), StandardCharsets.UTF_8);
        check(keyboardSrc.contains("if (refitEnter != null) refitEnter.run();")
                && keyboardSrc.contains("basePaint.measureText(text)"),
                "Keyboard.setEnterLabel 与 fitLabel 已改为按当前文本动态重测与重算字号");
        String menu = keyboardSrc.substring(keyboardSrc.indexOf("void showToolMenu()"), keyboardSrc.indexOf("void showOverview()"));
        String[] actions = {"剪贴板", "常用语", "选择", "功能速览", "清除剪贴板历史", "清除最近符号", "键盘调节", "设置"};
        String[] icons = {"clip", "phrases", "select", "overview", "clear_clip", "clear_symbols", "adjust", "settings"};
        int previous = -1;
        for (int index = 0; index < actions.length; index++) {
            String entry = "grid.addView(new MenuCard(\"" + actions[index] + "\", R.drawable.tool_" + icons[index] + ", " + actions[index].startsWith("清除") + "))";
            int position = menu.indexOf(entry);
            check(position > previous, "菜单卡片顺序、图标与确认类型：" + actions[index]);
            previous = position;
        }
        check(menu.split("grid\\.addView\\(").length == 9 && !menu.contains("\"工具\"") && !menu.contains("new Space"),
                "工具网格无标题、无补位视图，八张卡片填满两行");
        check(menu.contains("setBackground(s.key(s.keySurface(), 12))") && menu.contains("icon.setColorFilter(s.accent())")
                && menu.contains("setGravity(Gravity.CENTER)") && menu.indexOf("addView(icon, image)") < menu.indexOf("addView(label,")
                && menu.contains("label = s.text(action, MenuGrid.LABEL_SP, s.ink())") && !menu.contains("setEllipsize"),
                "深浅主题共用圆角卡片，居中图标在上、文字在下且不省略");
        check(menu.contains("if (clear) confirmClear(action);") && menu.contains("else listener.key(action);")
                && menu.contains("menuAction(confirm, \"取消\", s.ink(), 1f, \"工具返回\")")
                && menu.contains("menuAction(confirm, \"确认\" + action, s.accent(), 2f, action)")
                && menu.contains("fitted(title, 15, color)"),
                "普通卡片按原名直达，仅两个清除入口先确认，取消走工具返回且确认文字自适应");
    }

    private static void testMenuGrid() {
        check(Keyboard.MenuGrid.COLUMNS == 4 && Keyboard.MenuGrid.ROWS == 2 && Keyboard.MenuGrid.GAP_DP == 8,
                "工具菜单固定四列两行，内外间距 8dp");
        for (int width : new int[]{280, 320, 360, 393, 480, 720}) {
            boolean even = true, fits = true;
            for (int row : new int[]{36, 45, 50, 58, 62, 78}) {
                int height = 4 * row + KeyboardGrid.PAD_DP + KeyboardGrid.BOTTOM_DP;
                Keyboard.MenuGrid grid = new Keyboard.MenuGrid(width, height, 1f);
                for (int index = 0; index < 8; index++) {
                    even &= grid.left(index) == grid.left(0) + index % 4 * (grid.cardWidth + 8)
                            && grid.top(index) == grid.top(0) + index / 4 * (grid.cardHeight + 8);
                }
                even &= grid.left(0) >= 8 && grid.top(0) >= 8
                        && Math.abs(width - grid.left(3) - grid.cardWidth - grid.left(0)) <= 1
                        && Math.abs(height - grid.top(7) - grid.cardHeight - grid.top(0)) <= 1;
                for (float scale : new float[]{1f, 1.5f, 2f}) {
                    float base = Keyboard.MenuGrid.LABEL_SP * scale;
                    for (String action : new String[]{"剪贴板", "常用语", "选择", "功能速览", "清除剪贴板历史", "清除最近符号", "键盘调节", "设置"}) {
                        int length = action.length();
                        float size = grid.fit(base, base * length, base * 1.2f, 1);
                        boolean split = action.startsWith("清除") && Keyboard.MenuGrid.wrap(size, base);
                        if (split) size = grid.fit(base, base * (length - 2), base * 1.2f, 2);
                        fits &= size > 0 && size * (split ? length - 2 : length) <= grid.cardWidth - 4
                                && size * 1.2f * (split ? 2 : 1) <= grid.cardHeight - 32;
                        if (width == 360 && row == 62 && scale == 1 && length == 7) fits &= split && size == 14;
                        if (width == 720 && scale == 1) fits &= !split;
                    }
                }
            }
            check(even && fits, "工具卡片等大居中、末行左对齐，横竖屏与 1–2 倍字号标签适配 @" + width);
        }
    }

    private static void testHeightGeometry() {
        for (boolean wide : new boolean[]{false, true}) {
            for (float density : new float[]{1f, 1.5f, 2.625f, 3f}) {
                int lineHeight = Math.round(CandidateBox.EXPANDED_ROW_DP * density);
                int header = Math.round(CandidateBox.EXPANDED_HEADER_DP * density);
                int padding = Math.round(KeyboardGrid.PAD_DP * density) + Math.round(KeyboardGrid.BOTTOM_DP * density);
                int minBody = 4 * Math.round(InputSettings.rowDp(50, wide) * density) + padding;
                boolean consistent = InputSettings.CANDIDATE_HEIGHT.fallback == 50 && PinyinGrid.ROWS == 4;
                for (int value = 50; value <= 78; value++) {
                    int pitch = Math.round(InputSettings.rowDp(value, wide) * density);
                    PinyinGrid keys = new PinyinGrid(pitch, density);
                    int body = 4 * pitch + padding;
                    for (int bar = 40; bar <= 80; bar++) {
                        int toolbar = Math.round(KeyboardGrid.toolbarDp(wide, bar) * density);
                        int top = Math.round(CandidateBox.pinyinRowDp(bar) * density);
                        int lower = Math.round(bar * density) - top;
                        int expanded = CandidateBox.expandedBodyHeight(pitch, padding, toolbar, header);
                        int viewport = CandidateBox.expandedViewport(expanded, lineHeight);
                        consistent &= toolbar == Math.round((bar + (wide ? 0 : 16)) * density)
                                && Math.abs(top - bar * density * 0.36f) <= density
                                && Math.abs(lower - bar * density * 0.64f) <= density + 1
                                && expanded + header == body + toolbar
                                && viewport >= 3 * lineHeight && viewport % lineHeight == 0
                                && viewport <= expanded && expanded - viewport < lineHeight;
                    }
                    int line = Math.round(Keyboard.heightControlLineDp(wide) * density);
                    consistent &= pitch == Math.round((wide ? Math.round(value * 45f / 58) : value) * density)
                            && keys.top(3) - keys.top(0) == 3 * pitch
                            && keys.sideHeight() - keys.keyHeight() == 2 * pitch
                            && 3 * line <= minBody && 2 * line + Math.round(36 * density) <= minBody;
                }
                check(consistent, "29 档行高 × 41 档候选栏，折叠展开同总高、展开整行、调节面板容纳最低行高 " + wide + " @" + density);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        testPersonalWordsSaveBounds();
        testLocalTextsBounds();
        testDynamicEnterFitAndToolMenuFit();
        testMenuGrid();
        testHeightGeometry();
        System.out.println("Review047Test passed=" + count);
    }
}
