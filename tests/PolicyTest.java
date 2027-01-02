package app.jiugong.ime;
import static android.text.InputType.*;

public final class PolicyTest {
    private static void checkSyllables(int available, int count, int minimum, boolean scrollable) {
        CandidateBox.SyllableRows rows = new CandidateBox.SyllableRows(available, count, minimum);
        if (rows.scrollable != scrollable) throw new AssertionError("scroll: " + available + "/" + count);
        int total = 0;
        for (int index = 0; index < count; index++) {
            int height = rows.cellHeight(index);
            if (scrollable ? height != minimum : height < available / count || height > (available + count - 1) / count)
                throw new AssertionError("cell: " + available + "/" + count + " -> " + height);
            total += height;
        }
        if (count > 0 && total != (scrollable ? minimum * count : available))
            throw new AssertionError("syllable column height: " + total);
    }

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
        if (CandidateBox.PINYIN_ROW_DP != 18 || CandidateBox.CANDIDATE_ROW_DP != 32 || collapsed != 50)
            throw new AssertionError("collapsed pinyin and candidate rows");
        System.out.println("PASS 折叠拼音 " + CandidateBox.PINYIN_ROW_DP + " + 候选 "
                + CandidateBox.CANDIDATE_ROW_DP + " = " + collapsed + "dp");
        count++;
        int toolbar = KeyboardGrid.toolbarDp(false, collapsed);
        int emptyHeight = toolbar + 4 * KeyboardGrid.rowDp(false) + 7;
        int expandedHeight = header + CandidateBox.expandedBodyHeight(58, 7, toolbar, header);
        int wideHeight = KeyboardGrid.toolbarDp(true, collapsed) + 4 * KeyboardGrid.rowDp(true) + 7;
        int wideExpanded = header + CandidateBox.expandedBodyHeight(45, 7, collapsed, header);
        CandidateBox box = new CandidateBox();
        box.update(false, 0);
        box.toggle();
        if (box.expanded() || emptyHeight != 305 || wideHeight != 237)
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
        checkSyllables(176, 0, 44, false);
        checkSyllables(175, 4, 44, true);
        checkSyllables(176, 4, 44, false);
        checkSyllables(179, 4, 44, false);
        System.out.println("PASS 空音节不滚动；四格差 1px 滚动、恰满不滚动、多 3px 均摊不留白");
        count++;
        for (boolean wide : new boolean[]{false, true}) {
            int minimumRows = wide ? 4 : 5;
            for (int dpi = 120; dpi <= 640; dpi++) {
                float scale = dpi / 160f;
                int h = Math.round(KeyboardGrid.rowDp(wide) * scale);
                int bar = Math.round(KeyboardGrid.toolbarDp(wide, collapsed) * scale);
                int topRow = Math.round(CandidateBox.pinyinRowDp(collapsed) * scale);
                int wordRow = Math.round(collapsed * scale) - topRow;
                if (bar != Math.round((wide ? 50 : 66) * scale) || topRow + wordRow != Math.round(50 * scale)
                        || Math.abs(wordRow - Math.round(32 * scale)) > 1)
                    throw new AssertionError("候选行高度或工具栏留白错误 @" + dpi);
                int padding = Math.round(KeyboardGrid.PAD_DP * scale) + Math.round(KeyboardGrid.BOTTOM_DP * scale);
                int body = CandidateBox.expandedBodyHeight(h, padding,
                        bar, Math.round(header * scale));
                int line = Math.round(CandidateBox.EXPANDED_ROW_DP * scale);
                int viewport = CandidateBox.expandedViewport(body, line);
                int remainder = body - viewport;
                // Rounding row and padding dimensions independently can fit a sixth portrait row.
                if (viewport < minimumRows * line || viewport > (wide ? 4 : 6) * line
                        || (dpi == 160 && viewport != minimumRows * line)
                        || viewport % line != 0 || remainder < 0 || remainder >= line
                        || body + Math.round(header * scale) != 4 * h + padding + bar)
                    throw new AssertionError("expanded rows at " + dpi + "dpi, wide=" + wide);
                int rightHeight = body - Math.min(Math.round(4 * scale), remainder);
                int inset = Math.round(CandidateBox.ERASE_HEIGHT_DP * scale)
                        + Math.round(CandidateBox.ERASE_MARGIN_DP * scale);
                int deleteTop = rightHeight - inset;
                if (rightHeight < viewport || deleteTop >= viewport || deleteTop < line)
                    throw new AssertionError("floating erase must overlap the initial viewport at " + dpi);
                int top = Math.round(KeyboardGrid.MARGIN_DP * scale);
                int margin = Math.round(CandidateBox.ERASE_MARGIN_DP * scale);
                int keyHeight = Math.round(CandidateBox.ERASE_HEIGHT_DP * scale);
                int available = CandidateBox.syllableViewport(rightHeight - top, keyHeight, margin);
                if (top + available + margin != deleteTop || available <= 0
                        || (dpi == 160 && available != (wide ? 122 : 190)))
                    throw new AssertionError("left return not aligned at " + dpi + "dpi, wide=" + wide);
                checkSyllables(available, 1, line, false);
                checkSyllables(available, 4, line, wide);
                checkSyllables(available, 12, line, true);
                for (int rows = 1; rows <= 40; ++rows) {
                    int scrollEnd = StripMetrics.end(rows * line + inset, viewport);
                    int lastBottom = rows * line - scrollEnd;
                    if (lastBottom > viewport || lastBottom - line < 0 || lastBottom > deleteTop)
                        throw new AssertionError("last candidate clipped at " + dpi + "dpi, rows=" + rows);
                }
            }
            System.out.println("PASS " + (wide ? "横屏四行" : "竖屏五至六行") + " 120–640dpi 逐档取满整行，顶部允许浮键覆盖，1–40 行滚到底末行完整且避开浮键");
            count++;
            System.out.println("PASS " + (wide ? "横屏" : "竖屏") + " 120–640dpi 返回与退格对齐，1/4/12 音节等分或按 44dp 滚动");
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
        flow.place(100, CandidateBox.Kind.FLOW);
        flow.place(50, CandidateBox.Kind.SINGLE);
        if (flow.left != 100 || flow.row != 0) throw new AssertionError("mixed row");
        flow.place(90, CandidateBox.Kind.FLOW);
        if (flow.left != 150 || flow.row != 0) throw new AssertionError("exact fit");
        flow.place(46, CandidateBox.Kind.SINGLE);
        if (flow.left != 0 || flow.row != 1) throw new AssertionError("line wrap");
        flow.place(160, CandidateBox.Kind.FLOW);
        if (flow.left != 46 || flow.row != 1) throw new AssertionError("wide neighbour");
        System.out.println("PASS 不同类型可同行，恰好放满后才换行，半屏以上长词能与邻字共存");
        count++;
        for (int width : new int[]{240, 320, 393, 720}) {
            int viewport = (width - 48) / 2;
            for (int matches : new int[]{1, 2, 100}) {
                int limit = CandidateBox.previewWidth(viewport, CandidateBox.MIN_WORD_DP, matches);
                if (limit < CandidateBox.MIN_WORD_DP || limit > viewport || width - 48 - viewport < CandidateBox.MIN_WORD_DP
                        || matches > 1 && limit + CandidateBox.MIN_WORD_DP > viewport)
                    throw new AssertionError("abbreviation viewport");
            }
            flow = new CandidateBox.Flow(width);
            flow.place(1, CandidateBox.Kind.PHRASE);
            if (flow.width != width || flow.left != 0) throw new AssertionError("short abbreviation");
            flow.place(width * 30, CandidateBox.Kind.PHRASE);
            if (flow.width != width || flow.row != 1) throw new AssertionError("long abbreviation");
            flow.place(60, CandidateBox.Kind.SINGLE);
            if (flow.left != 0 || flow.row != 2) throw new AssertionError("first regular word");
        }
        System.out.println("PASS 缩写横滚限宽保留正常首选，展开短长条目均独占整行且普通候选另起");
        count++;
        if (CandidateBox.kind("𠀀") != CandidateBox.Kind.SINGLE
                || CandidateBox.kind("𠀀我你") != CandidateBox.Kind.FLOW
                || CandidateBox.kind("𠀀我你他") != CandidateBox.Kind.FLOW
                || CandidateBox.kind("ab中文") != CandidateBox.Kind.FLOW
                || CandidateBox.kind("输入法候选长句") != CandidateBox.Kind.FLOW)
            throw new AssertionError("Han code points");
        System.out.println("PASS 扩展汉字只计一次，四字词和混合文本均按实宽排");
        count++;
        for (int width : new int[]{233, 300, 691, 1081}) {
            flow = new CandidateBox.Flow(width);
            int end = 0, row = 0;
            for (int i = 0; i < 200; i++) {
                int measured = new int[]{46, 56, 96, 46, 76, width * 3, 46, 46, 46, 46}[i % 10];
                CandidateBox.Kind kind = measured == 46 ? CandidateBox.Kind.SINGLE : CandidateBox.Kind.FLOW;
                flow.place(measured, kind);
                if (flow.row != row) {
                    if (flow.row != row + 1 || width - end >= measured) throw new AssertionError("early wrap");
                    end = 0;
                    row++;
                }
                if (flow.left != end || flow.width < 46 || flow.width > width - end
                        || flow.width != Math.min(width, measured)) throw new AssertionError("overlap/width");
                end += flow.width;
                for (int scroll : new int[]{0, 17, 44, 137, 219}) {
                    int top = flow.row * 44 - scroll;
                    if (flow.alternate != ((((top + scroll) / 44) & 1) == 1)) throw new AssertionError("striping");
                }
            }
            int viewport = 6 * 44, inset = CandidateBox.ERASE_HEIGHT_DP + CandidateBox.ERASE_MARGIN_DP;
            int bottom = (flow.row + 1) * 44;
            int last = bottom - StripMetrics.end(bottom + inset, viewport);
            if (last > viewport - inset || last - 44 < 0) throw new AssertionError("last hit area");
        }
        System.out.println("PASS 四种宽度各 200 项保持顺序，最小点击宽、无重叠、末行滚到底避开浮键");
        count++;
        flow = new CandidateBox.Flow(300);
        for (int i = 0; i < 6; i++) flow.place(46, CandidateBox.Kind.SINGLE);
        if (flow.row != 0 || flow.left != 230 || flow.alternate) throw new AssertionError("six singles");
        flow.place(96, CandidateBox.Kind.FLOW);
        flow.place(96, CandidateBox.Kind.FLOW);
        flow.place(96, CandidateBox.Kind.FLOW);
        if (flow.row != 1 || flow.left != 192 || !flow.alternate) throw new AssertionError("three idioms");
        System.out.println("PASS 300dp 可放六个单字或三个四字词，实排行交替且滚动不改行色");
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
        count += CalculationChecks.run();
        System.out.println("PolicyTest passed=" + count);
    }
}
