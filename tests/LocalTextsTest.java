package app.jiugong.ime;

import android.content.SharedPreferences;
import static app.jiugong.ime.LocalTexts.*;

public final class LocalTextsTest {
    private static int count;
    static void check(boolean ok, String rule) {
        if (!ok) throw new AssertionError(rule);
        System.out.println("PASS " + rule);
        count++;
    }

    public static void main(String[] args) {
        SharedPreferences data = new SharedPreferences();
        History h = new History(data);
        String symbol = new String(Character.toChars(0x1f642));
        check(!h.add(null) && !h.add("") && h.size() == 0, "剪贴板忽略无文字和零长度条目");
        String whitespace = " \t\n\u3000";
        check(h.add(whitespace) && new History(data).text(0).equals(whitespace), "复制的空格、缩进及换行也原样保留");
        h.clear();
        for (String unit : new String[]{"字", symbol}) {
            String limit = unit.repeat(10_000);
            check(h.add(limit) && new History(data).text(0).equals(limit), "剪贴板接受并重载 10000 码点，单字长度 " + unit.length());
            check(!h.add(limit + unit) && h.size() == 1 && h.text(0).equals(limit),
                    "剪贴板整条拒绝 10001 码点，单字长度 " + unit.length());
            h.clear();
        }
        data.edit().putInt("count", 1).putString("text0", "old").putLong("time0", 1L).putBoolean("pin0", false).apply();
        h = new History(data);
        h.add("new");
        h = new History(data);
        check(h.size() == 2 && h.text(1).equals("old") && !h.pinned(1) && !data.getAll().containsKey("time0"),
                "旧版未置顶记录跨天和重载都不过期，保存时移除旧时间戳");
        h.clear();
        h.add("a");
        h.add("b");
        h.add("c");
        h.add("a");
        check(h.size() == 3 && h.text(0).equals("a") && h.text(1).equals("c") && h.text(2).equals("b"),
                "重复复制移到最前，消除旧位置，其余顺序不变");
        h.toggle(0);
        h.add("b");
        int writes = data.writes;
        h.add("b");
        h = new History(data);
        check(h.size() == 3 && h.pinned(0) && h.text(0).equals("a") && h.text(1).equals("b")
                && h.text(2).equals("c") && data.writes == writes,
                "重复复制排在置顶下方第一位，相同首条补收不重复写盘");
        h.toggle(1);
        h.add("a");
        check(h.size() == 3 && h.pinned(0) && h.pinned(1) && h.text(0).equals("a") && h.text(1).equals("b"),
                "重复制置顶内容仍在置顶区且仅保留一条");
        for (int i=0; i<97; i++) h.add("#"+i);
        check(h.size() == 100 && h.text(2).equals("#96") && h.text(99).equals("c"), "含置顶满 100 条时尚未淘汰");
        h.add("#0");
        check(h.size() == 100 && h.text(2).equals("#0") && h.text(99).equals("c"), "满额重复复制不误删末条");
        h.add("#97");
        h = new History(data);
        check(h.size()==100 && h.pinned(0) && h.pinned(1) && h.text(2).equals("#97") && h.text(3).equals("#0")
                && h.text(99).equals("#1"), "第 101 条淘汰最旧未置顶并排在置顶区下方");
        for (int i=2; i<100; i++) h.toggle(i);
        java.util.Map<String, ?> pinned = data.getAll();
        check(!h.add("x") && h.size()==100 && h.pinned(99) && data.getAll().equals(pinned),
                "100 条全置顶时拒收新条，原记录不变");
        h.toggle(0);
        check(!h.pinned(99) && h.pinned(98), "取消置顶移至普通区首条");
        h.delete(99);
        check(new History(data).size()==99, "删除持久化");
        h.clear();
        check(new History(data).size()==0, "清空包含置顶且持久化");
        data = new SharedPreferences();
        Phrases p = new Phrases(data);
        check(p.size()>=3 && p.size()<=5, "首次使用预置少量常用语");
        while (p.size()>0) p.delete(0);
        p = new Phrases(data);
        check(p.size()==0, "删完示例后重载不复活");
        check(!p.add("  ") && !p.add(null) && !p.add(symbol.repeat(501))
                && p.add(symbol.repeat(500)) && p.size()==1, "常用语拒绝空白与超长，最多 500 码点");
        check(!p.edit(0, "a".repeat(501)) && p.text(0).equals(symbol.repeat(500))
                && p.edit(0, "a\n b\t") && new Phrases(data).text(0).equals("a\n b\t"), "编辑校验并原样保存换行和制表符");
        for (int i=1; i<100; i++) if (!p.add(String.valueOf(i))) throw new AssertionError();
        check(!p.add("x") && p.edit(99,"z") && new Phrases(data).size()==100, "常用语达到 100 条后只允许编辑或删除");
        p.delete(99);
        check(p.add("x") && new Phrases(data).text(99).equals("x"), "常用语删除后可再新增");
        System.out.println("LocalTextsTest passed=" + count);
    }
}
