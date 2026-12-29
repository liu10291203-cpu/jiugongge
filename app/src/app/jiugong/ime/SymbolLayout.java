package app.jiugong.ime;

import java.util.*;

/** Static symbol pages shared by the Android keyboard and host assertions. */
final class SymbolLayout {
    private static final List<String> CATEGORIES = Collections.unmodifiableList(Arrays.asList(
            "返回", "最近使用", "中", "英", "括号类", "货币类", "运算类",
            "中文数字", "带圈数字", "序号", "拼音符号"));
    private static final Map<String, List<String>> GRIDS;

    static {
        Map<String, List<String>> grids = new LinkedHashMap<>();
        grids.put("默认", list("[", "]", "{", "}", "÷", "%", "^", "*", "+", "=",
                "/", "-", "\\", ":", "_", "(", ")", "#", "&", "@", "\"", "/", "123.", "·", ",", "?", "!", "…", "'", "删除"));
        grids.put("中文", list("，", "。", "、", "？", "！", "：", "；", "…", "—", "「",
                "」", "『", "』", "《", "》", "“", "”", "‘", "’", "·", "（", "）", "【", "】", "～", "￥", "§", "※", "，", "删除"));
        grids.put("英文", list(",", ".", "?", "!", ":", ";", "'", "\"", "-", "_", "/", "\\", "@", "#", "$", "%", "^", "&", "*", "(", ")", "[", "]", "{", "}", "+", "=", "<", ">", "~", "|", "`", "删除"));
        grids.put("括号类", list("(", ")", "（", "）", "[", "]", "【", "】", "{", "}", "｛", "｝", "<", ">", "《", "》", "「", "」", "『", "』", "‹", "›", "«", "»", "﹁", "﹂", "﹃", "﹄", "﹙", "﹚", "删除"));
        grids.put("货币类", list("¥", "$", "€", "£", "¢", "₽", "₩", "₹", "฿", "₺", "₫", "₴", "₦", "₱", "₡", "₲", "₵", "₸", "₼", "₾", "₿", "﹩", "＄", "￥", "￡", "￠", "€", "¥", "删除"));
        grids.put("运算类", list("+", "-", "×", "÷", "=", "≠", "≈", "≤", "≥", "±", "∞", "∑", "√", "∫", "∂", "∇", "π", "％", "‰", "﹢", "﹣", "／", "＊", "＝", "＜", "＞", "∽", "∝", "删除"));
        grids.put("中文数字", list("〇", "一", "二", "三", "四", "五", "六", "七", "八", "九", "十", "百", "千", "万", "亿", "零", "两", "壹", "贰", "叁", "肆", "伍", "陆", "柒", "捌", "玖", "拾", "佰", "仟", "删除"));
        grids.put("带圈数字", list("①", "②", "③", "④", "⑤", "⑥", "⑦", "⑧", "⑨", "⑩", "⑪", "⑫", "⑬", "⑭", "⑮", "⑯", "⑰", "⑱", "⑲", "⑳", "㉑", "㉒", "㉓", "㉔", "㉕", "㉖", "㉗", "㉘", "㉙", "删除"));
        grids.put("序号", list("Ⅰ", "Ⅱ", "Ⅲ", "Ⅳ", "Ⅴ", "Ⅵ", "Ⅶ", "Ⅷ", "Ⅸ", "Ⅹ", "Ⅺ", "Ⅻ", "㈠", "㈡", "㈢", "㈣", "㈤", "㈥", "㈦", "㈧", "㈨", "㈩", "⒈", "⒉", "⒊", "⒋", "⒌", "⒍", "⒎", "删除"));
        grids.put("拼音符号", list("ā", "á", "ǎ", "à", "ē", "é", "ě", "è", "ī", "í", "ǐ", "ì", "ō", "ó", "ǒ", "ò", "ū", "ú", "ǔ", "ù", "ǖ", "ǘ", "ǚ", "ǜ", "ü", "ń", "ň", "ḿ", "ǹ", "删除"));
        grids.put("中", grids.get("中文"));
        grids.put("英", grids.get("英文"));
        GRIDS = Collections.unmodifiableMap(grids);
    }

    private SymbolLayout() {}

    private static List<String> list(String... values) {
        return Collections.unmodifiableList(Arrays.asList(values));
    }

    static List<String> categories() {
        return CATEGORIES;
    }

    static List<String> grid(String category) {
        if ("最近使用".equals(category) || "返回".equals(category)) return Collections.emptyList();
        List<String> grid = GRIDS.get(category);
        return grid == null ? GRIDS.get("默认") : grid;
    }

    /** Reserve the bottom-right key even on an empty or full recent page. */
    static List<List<String>> pages(String category, List<String> recent) {
        List<String> items = new ArrayList<>("最近使用".equals(category) ? recent : grid(category));
        items.remove("删除");
        List<List<String>> pages = new ArrayList<>();
        for (int start = 0; start == 0 || start < items.size(); start += 29) {
            List<String> page = new ArrayList<>(items.subList(start, Math.min(start + 29, items.size())));
            while (page.size() < 29) page.add("");
            page.add("删除");
            pages.add(page);
        }
        return pages;
    }

    static List<String> record(List<String> recent, String symbol) {
        if (symbol == null || symbol.isEmpty()) return recent == null
                ? Collections.emptyList() : new ArrayList<>(recent);
        ArrayList<String> result = new ArrayList<>(31);
        result.add(symbol);
        if (recent != null) {
            for (String old : recent) {
                if (old != null && !old.isEmpty() && !symbol.equals(old) && result.size() < 30)
                    result.add(old);
            }
        }
        return result;
    }
}
