package app.jiugong.ime;

import java.util.*;

final class LayoutGrid {
    static final String ZH = "pinyin", EN = "letters", NUM = "numbers", SYM = "symbols";
    static final String SIDE = "滚动列";
    static final List<String> IDS = Arrays.asList(ZH, EN, NUM, SYM);
    static final List<String> TITLES = Arrays.asList("中文", "英文", "数字", "符号");
    static final String[] NINE = {"分词", "组:ABC", "组:DEF", "组:GHI", "组:JKL", "组:MNO", "组:PQRS", "组:TUV", "组:WXYZ"};
    private static final Map<String, String[]> DEFAULTS = new LinkedHashMap<>();
    private static final Map<String, Set<String>> LIBRARY = new HashMap<>();
    private static final Map<String, List<List<Integer>>> NEIGHBORS = new HashMap<>();
    static final Map<String, String> HOLDS = new LinkedHashMap<>();

    static {
        DEFAULTS.put(ZH, new String[]{SIDE,NINE[0],NINE[1],NINE[2],"退格", SIDE,NINE[3],NINE[4],NINE[5],"重输",
                SIDE,NINE[6],NINE[7],NINE[8],"数:0", "符号","数字","空格","英文","回车"});
        List<String> letters = new ArrayList<>();
        for (int row = 0; row < 3; row++) {
            if (row == 2) letters.add("大写");
            for (int col = 0; col < EnglishGrid.letterCount(row); col++) {
                String key = "字母:" + EnglishGrid.letter(row, col, false);
                letters.add(key);
                HOLDS.put(key, EnglishGrid.hold(row, col));
            }
        }
        Collections.addAll(letters, "退格", "符号", "数字", "标点:,", "空格", "标点:.", "中文", "回车");
        DEFAULTS.put(EN, letters.toArray(new String[0]));
        String[] numbers = new String[20];
        for (int row = 0; row < 4; row++) {
            numbers[row * 5] = row == 3 ? "符号" : SIDE;
            for (int col = 1; col < 5; col++) {
                String key = KeyboardGrid.numberAction(row, col);
                numbers[row * 5 + col] = key.length() != 1 ? key : (Character.isDigit(key.charAt(0)) ? "数:" : "标点:") + key;
            }
        }
        DEFAULTS.put(NUM, numbers);
        List<String> symbols = new ArrayList<>();
        for (String symbol : SymbolLayout.grid("默认")) symbols.add("删除".equals(symbol) ? "退格" : "标点:" + symbol);
        DEFAULTS.put(SYM, symbols.toArray(new String[0]));
        Set<String> marks = new LinkedHashSet<>();
        for (String category : SymbolLayout.categories()) marks.addAll(SymbolLayout.grid(category));
        marks.addAll(SymbolLayout.grid("默认"));
        marks.remove("删除");
        Collections.addAll(marks, Punctuation.items());
        Collections.addAll(marks, KeyboardGrid.numberSide(false));
        for (String id : IDS) {
            Set<String> keys = new LinkedHashSet<>(Arrays.asList("回车", "退格", "空格"));
            if (ZH.equals(id)) keys.add("重输");
            if (EN.equals(id)) keys.add("大写");
            if (NUM.equals(id)) keys.add("返回");
            for (String target : IDS) if (!id.equals(target)) keys.add(title(target));
            if (ZH.equals(id)) Collections.addAll(keys, NINE);
            for (int digit = 0; digit < 10; digit++) keys.add("数:" + digit);
            keys.addAll(HOLDS.keySet());
            for (String mark : marks) keys.add("标点:" + mark);
            LIBRARY.put(id, Collections.unmodifiableSet(keys));
        }
    }

    static String title(String id) { return TITLES.get(IDS.indexOf(id)); }
    static String[] defaults(String id) { return DEFAULTS.get(id).clone(); }
    static Set<String> library(String id) { return LIBRARY.get(id); }
    static boolean locked(String id, int cell) { return SIDE.equals(DEFAULTS.get(id)[cell]); }
    static String label(String key) {
        if (key.equals("退格")) return "删除";
        return key.substring(key.indexOf(':') + 1);
    }

    static String signature(String id) {
        String rows = EN.equals(id) ? "10,9,9,7" : SYM.equals(id) ? "10,10,10" : "5,5,5,5";
        return id + "/" + rows + "/" + DEFAULTS.get(id).length;
    }

    static List<Integer> neighbors(String id, int cell) {
        if (!NEIGHBORS.containsKey(id)) {
            LayoutGeometry geometry = new LayoutGeometry(id, 354, KeyboardGrid.rowDp(false), 1);
            List<List<Integer>> links = new ArrayList<>();
            for (int from = 0; from < geometry.tiles.length; from++) {
                List<Integer> adjacent = new ArrayList<>();
                links.add(adjacent);
                if (locked(id, from) || ZH.equals(id) && from == 15) continue;
                for (int to = 0; to < from; to++) {
                    if (locked(id, to) || ZH.equals(id) && to == 15) continue;
                    if (geometry.tiles[from].touches(geometry.tiles[to])) {
                        adjacent.add(to);
                        links.get(to).add(from);
                    }
                }
            }
            NEIGHBORS.put(id, links);
        }
        return NEIGHBORS.get(id).get(cell);
    }
}
