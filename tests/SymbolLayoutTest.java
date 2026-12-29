package app.jiugong.ime;

import java.util.*;

public final class SymbolLayoutTest {
    static int count;
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        count++;
        System.out.println("PASS " + name);
    }
    public static void main(String[] args) {
        List<String> categories = SymbolLayout.categories();
        check(categories.equals(Arrays.asList("返回", "最近使用", "中", "英", "括号类", "货币类",
                "运算类", "中文数字", "带圈数字", "序号", "拼音符号")), "符号分类顺序");
        check(SymbolLayout.grid("默认").equals(Arrays.asList("[", "]", "{", "}", "÷", "%", "^", "*", "+", "=",
                "/", "-", "\\", ":", "_", "(", ")", "#", "&", "@", "\"", "/", "123.", "·", ",", "?", "!", "…", "'", "删除")),
                "默认符号网格顺序");
        check(SymbolLayout.grid("最近使用").isEmpty(), "最近使用初始为空");
        check(SymbolLayout.grid("中").equals(SymbolLayout.grid("中文"))
                && SymbolLayout.grid("英").equals(SymbolLayout.grid("英文")), "中英分类映射标点集合");
        List<String> recent = Collections.emptyList();
        for (int i = 0; i < 35; i++) recent = SymbolLayout.record(recent, "符" + i);
        check(recent.size() == 30 && recent.get(0).equals("符34") && recent.get(29).equals("符5"),
                "最近使用最多 30 条且新项在前");
        recent = SymbolLayout.record(recent, "符10");
        check(recent.size() == 30 && recent.get(0).equals("符10") && !recent.subList(1, recent.size()).contains("符10"),
                "最近使用去重并刷新位置");
        check(SymbolLayout.grid("不存在").equals(SymbolLayout.grid("默认")), "未知分类回退默认网格");
        List<String> all = new ArrayList<>();
        for (String name : Arrays.asList("默认", "最近使用", "中", "英", "括号类", "货币类", "运算类",
                "中文数字", "带圈数字", "序号", "拼音符号")) {
            List<String> contents = new ArrayList<>();
            for (List<String> page : SymbolLayout.pages(name, recent)) {
                if (page.size() != 30 || !page.get(29).equals("删除") || Collections.frequency(page, "删除") != 1)
                    throw new AssertionError(name);
                for (String cell : page) if (!cell.isEmpty() && !"删除".equals(cell)) contents.add(cell);
            }
            List<String> expected = new ArrayList<>("最近使用".equals(name) ? recent : SymbolLayout.grid(name));
            expected.remove("删除");
            check(contents.equals(expected), name + " 每页三行十列、一个删除键、无丢项");
            all.addAll(contents);
        }
        check(SymbolLayout.pages("最近使用", Collections.emptyList()).get(0).get(29).equals("删除")
                && SymbolLayout.pages("最近使用", recent).size() == 2, "最近使用为空和满 30 项时保留删除键");
        check(all.containsAll(Arrays.asList("（","）","%","¥","*","#","@","﹙","﹚","~","|","`","÷","×","€","ü")),
                "常用符号与配对括号齐全");
        check(SymbolLayout.pages("默认", Collections.emptyList()).get(0).containsAll(Arrays.asList("*", "#", "+")),
                "电话框可从默认符号页选星号、井号和加号");
        check(SymbolLayout.grid("默认").containsAll(Arrays.asList("-", "/", "÷", "=")),
                "数字页移除运算列后默认符号页仍提供运算符");
        System.out.println("SymbolLayoutTest passed=" + count);
    }
}
