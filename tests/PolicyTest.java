package app.jiugong.ime;
import static android.text.InputType.*;

public final class PolicyTest {
    public static void main(String[] args) {
        int count=0;
        if (NavigationPadding.resolveBottom(48, 96) != 48
                || NavigationPadding.resolveBottom(0, 96) != 0
                || NavigationPadding.resolveBottom(-1, 96) != 96
                || NavigationPadding.resolveBottom(-1, -1) != 0)
            throw new AssertionError("navigation bottom padding");
        System.out.println("PASS 窗口边衬优先且零导航栏不留空白");
        count++;
        int collapsed = CandidateBox.COLLAPSED_HEIGHT_DP;
        int header = CandidateBox.EXPANDED_HEADER_DP;
        if (CandidateBox.PINYIN_ROW_DP != 20 || CandidateBox.CANDIDATE_ROW_DP != 40 || collapsed != 60)
            throw new AssertionError("collapsed pinyin and candidate rows");
        System.out.println("PASS 折叠拼音 " + CandidateBox.PINYIN_ROW_DP + " + 候选 "
                + CandidateBox.CANDIDATE_ROW_DP + " = " + collapsed + "dp");
        count++;
        int emptyHeight = collapsed + 4 * 62 + 7;
        int expandedHeight = header + CandidateBox.expandedBodyHeight(62, 7, collapsed, header);
        int wideHeight = collapsed + 4 * 45 + 7;
        int wideExpanded = header + CandidateBox.expandedBodyHeight(45, 7, collapsed, header);
        CandidateBox box = new CandidateBox();
        box.update(false, 0);
        box.toggle();
        if (box.expanded() || emptyHeight != 315 || wideHeight != 247)
            throw new AssertionError("idle candidate height");
        System.out.println("PASS 空组合竖屏 " + emptyHeight + "dp，横屏 " + wideHeight + "dp");
        count++;
        box.update(true, 40);
        box.toggle();
        if (!box.expanded() || header != 44 || expandedHeight != emptyHeight || wideExpanded != wideHeight)
            throw new AssertionError("expanded viewport size");
        System.out.println("PASS 40 项折叠与展开竖屏 " + emptyHeight + "/" + expandedHeight
                + "dp，横屏 " + wideHeight + "/" + wideExpanded + "dp，展开顶行 " + header + "dp");
        count++;
        if (CandidateBox.EXPANDED_ROW_DP != 44 || CandidateBox.ERASE_WIDTH_DP != 64
                || CandidateBox.ERASE_HEIGHT_DP != 52 || CandidateBox.ERASE_MARGIN_DP != 6)
            throw new AssertionError("expanded candidate or erase dimensions");
        System.out.println("PASS 展开候选行高 44dp，浮动退格键 64×52dp、右下边距 6dp");
        count++;
        for (boolean wide : new boolean[]{false, true}) {
            int visible = wide ? 4 : 6;
            for (int dpi = 120; dpi <= 640; dpi++) {
                float scale = dpi / 160f;
                int h = Math.round(KeyboardGrid.rowDp(wide) * scale);
                int padding = Math.round(KeyboardGrid.PAD_DP * scale) + Math.round(KeyboardGrid.BOTTOM_DP * scale);
                int body = CandidateBox.expandedBodyHeight(h, padding,
                        Math.round(collapsed * scale), Math.round(header * scale));
                int line = Math.round(CandidateBox.EXPANDED_ROW_DP * scale);
                int viewport = CandidateBox.expandedViewport(body, line);
                int remainder = body - viewport;
                if (viewport != visible * line || remainder < 0 || remainder >= line
                        || body + Math.round(header * scale) != 4 * h + padding + Math.round(collapsed * scale))
                    throw new AssertionError("expanded rows at " + dpi + "dpi, wide=" + wide);
                int rightHeight = body - Math.min(Math.round(4 * scale), remainder);
                int inset = Math.round(CandidateBox.ERASE_HEIGHT_DP * scale)
                        + Math.round(CandidateBox.ERASE_MARGIN_DP * scale);
                int deleteTop = rightHeight - inset;
                if (rightHeight < viewport || deleteTop >= viewport || deleteTop < line)
                    throw new AssertionError("floating erase must overlap the initial viewport at " + dpi);
                for (int rows = 1; rows <= 40; ++rows) {
                    int scrollEnd = StripMetrics.end(rows * line + inset, viewport);
                    int lastBottom = rows * line - scrollEnd;
                    if (lastBottom > viewport || lastBottom - line < 0 || lastBottom > deleteTop)
                        throw new AssertionError("last candidate clipped at " + dpi + "dpi, rows=" + rows);
                }
            }
            System.out.println("PASS " + (wide ? "横屏四行" : "竖屏六行") + " 120–640dpi 逐档取满整行，顶部允许浮键覆盖，1–40 行滚到底末行完整且避开浮键");
            count++;
        }
        box.update(true, 0);
        box.update(true, 3);
        if (!box.expanded()) throw new AssertionError("query collapsed panel");
        box.toggle();
        if (box.expanded()) throw new AssertionError("collapse");
        box.toggle();
        box.update(false, 0);
        if (box.expanded()) throw new AssertionError("commit");
        System.out.println("PASS 等待与筛选保持展开，手动或清空收起");
        count++;
        CandidateBox.Flow flow = new CandidateBox.Flow(240);
        flow.place(100, true);
        flow.place(50, false);
        if (flow.left != 100 || flow.row != 0) throw new AssertionError("variable item width");
        flow.place(90, false);
        if (flow.left != 150 || flow.row != 0) throw new AssertionError("exact fit");
        flow.place(40, false);
        if (flow.left != 0 || flow.row != 1) throw new AssertionError("line wrap");
        flow.place(60, true);
        if (flow.left != 0 || flow.row != 2) throw new AssertionError("group wrap");
        System.out.println("PASS 长短词按实测宽度同行、溢出或换组另起一行");
        count++;
        if (!Punctuation.values().equals("，。？！、：；…—「」『』《》“”‘’·～（）%¥")
                || !Punctuation.scroll(0, 1).equals("。")
                || !Punctuation.scroll(0, -1).equals("，")
                || !Punctuation.scroll(999, 1).equals("¥")
                || !Punctuation.scroll(0, 0).equals("，"))
            throw new AssertionError("punctuation scroll");
        System.out.println("PASS 标点列可滚动并点选常用中文标点");
        count++;
        String[] items = Punctuation.items();
        if (items.length != 25) throw new AssertionError("punctuation count");
        for (int i = 0; i < items.length; ++i)
            if (!items[i].equals(Punctuation.scroll(0, i)) || items[i].length() != 1)
                throw new AssertionError("punctuation item " + i);
        System.out.println("PASS 左列 25 项标点逐项核对顺序和内容");
        count++;
        for (int type : new int[]{TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD, TYPE_NULL,
                TYPE_CLASS_NUMBER, TYPE_CLASS_PHONE, TYPE_CLASS_DATETIME}) {
            if (InputPolicy.chineseAllowed(type)) throw new AssertionError("privacy " + type);
            System.out.println("PASS 禁用拼音 inputType=" + type);
            count++;
        }
        if (!InputPolicy.chineseAllowed(TYPE_CLASS_TEXT | TYPE_TEXT_FLAG_MULTI_LINE)
                || !InputPolicy.chineseAllowed(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EDIT_TEXT))
            throw new AssertionError("normal fields");
        System.out.println("PASS 普通与网页文本允许中文");
        count++;
        if (!InputPolicy.numeric(TYPE_CLASS_NUMBER | TYPE_NUMBER_VARIATION_PASSWORD)
                || InputPolicy.numeric(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD))
            throw new AssertionError("initial keypad");
        System.out.println("PASS 直输类型的初始布局");
        count++;
        System.out.println("PolicyTest passed=" + count);
    }
}
