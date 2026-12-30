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

        // Verify tool menu weighted slots fit "清除剪贴板历史"(7 chars) and "确认清除剪贴板历史"(9 chars) at 2.0x font scale.
        int menuRowWidth = 354; // 360dp - 2*3dp pad
        int clearSlotWidth = menuRowWidth / 2 - 16; // weight 1:1 minus 8dp*2 padding = 161dp
        float menuBase = 15f * 2.0f; // 30px at 2.0x font scale
        float menuHeight = menuBase * 1.15f;
        float fitClear = KeyboardGrid.fit(menuBase, menuBase * 7f, menuHeight, clearSlotWidth, keyHeight);
        check(fitClear < menuBase && fitClear * 7f <= clearSlotWidth,
                "工具菜单清除行在 2.0x 大字体下等权槽位自动缩放不溢出");

        int confirmSlotWidth = menuRowWidth * 2 / 3 - 16; // weight 1:2 -> 220dp
        float fitConfirm = KeyboardGrid.fit(menuBase, menuBase * 9f, menuHeight, confirmSlotWidth, keyHeight);
        check(fitConfirm < menuBase && fitConfirm * 9f <= confirmSlotWidth,
                "工具菜单确认清除按钮在 2.0x 大字体下按 2/3 权重自动缩放不溢出");

        // Structural verification that Keyboard.java invokes refitEnter on setEnterLabel and uses menuAction.
        String keyboardSrc = Files.readString(Path.of("app/src/app/jiugong/ime/Keyboard.java"), StandardCharsets.UTF_8);
        check(keyboardSrc.contains("if (refitEnter != null) refitEnter.run();")
                && keyboardSrc.contains("basePaint.measureText(text)"),
                "Keyboard.setEnterLabel 与 fitLabel 已改为按当前文本动态重测与重算字号");
        check(keyboardSrc.contains("menuAction(clear, action, s.accent(), 1f, null)")
                && keyboardSrc.contains("menuAction(confirm, \"确认\" + action, s.accent(), 2f, action)"),
                "Keyboard.showToolMenu 已使用 fitted 等权按钮避免大字体裁切");
    }

    public static void main(String[] args) throws Exception {
        testPersonalWordsSaveBounds();
        testLocalTextsBounds();
        testDynamicEnterFitAndToolMenuFit();
        System.out.println("Review047Test passed=" + count);
    }
}
