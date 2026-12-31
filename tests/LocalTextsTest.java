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
        data = new SharedPreferences();
        data.edit().putInt("count", 2).putString("text0", "合成甲").putString("text1", "合成乙")
                .putString("abbr1", "dz").apply();
        p = new Phrases(data);
        check(p.size() == 2 && p.text(0).equals("合成甲") && p.abbr(0).isEmpty()
                && p.abbr(1).equals("dz"), "旧格式缺省空缩写，混合格式不丢条目");
        Runnable restore = p.delete(1);
        check(!p.hasAbbreviations() && !data.getAll().containsKey("abbr1"), "删除最后一个绑定清空索引和旧键");
        restore.run();
        check("dz".equals(data.getString("abbr1", "")) && "合成乙".equals(data.getString("text1", "")),
                "常用语删除撤销连同原位置、缩写和正文恢复");
        check(p.hint(" DZ ", 1).equals("dz · 39") && p.hint("dy", 1).equals("dy · 39"),
                "录入实时显示小写及按键，编辑排除自身的同缩写和同按键提示");
        check(p.add("合成丙", "  DZ ") && p.add("合成丁", "dy") && p.abbr(2).equals("dz")
                && new Phrases(data).abbr(2).equals("dz"), "去首尾空格并转小写持久化，同缩写和同按键均可保存");
        check(p.hint("dz", -1).contains("已有 2 条同缩写") && p.hint("dz", 2).contains("已有 1 条同缩写")
                && p.hint("dz", 2).contains("按键相同，打字时会同时出现")
                && !p.hint("dy", 3).contains("同缩写"), "同缩写计数与不同缩写同按键提示同时成立");
        check(p.edit(1, "合成乙", "  ") && p.abbr(1).isEmpty() && new Phrases(data).abbr(1).isEmpty()
                && p.matches("39").size() == 2 && p.add("合成戊", ""), "空缩写可新增和解除绑定，重建索引");
        check(p.add("合成己", "VabcdefZ") && p.matches("82223339").get(0).text.equals("合成己"),
                "允许八位缩写和字母 v");
        int saved = data.writes;
        String kelvin = "\u212Am"; // U+212A lowercases to ASCII k.
        check(!p.add("合成庚", kelvin) && !p.edit(2, "合成庚", kelvin) && data.writes == saved
                && p.matches("56").isEmpty() && p.abbr(2).equals("dz"), "开尔文符号不能当作 K 保存并绑定九键");
        check(p.hint(kelvin, -1).equals(Phrases.INVALID) && p.hint(" KM ", -1).equals("km · 56"),
                "缩写提示区分开尔文符号和大写 K");
        for (String invalid : new String[]{"a", "abcdefghi", "ab1", "a b", "中文", "d-z", "a\nb", "ａｂ"}) {
            check(!p.add("拒绝", invalid) && !p.edit(2, "拒绝", invalid) && data.writes == saved
                    && p.abbr(2).equals("dz"), "非法缩写拒绝保存：" + invalid.replace('\n', '/'));
        }
        data.edit().putString("abbr0", kelvin).apply();
        p = new Phrases(data);
        check(p.text(0).equals("合成甲") && p.abbr(0).isEmpty() && p.matches("56").isEmpty(),
                "重载含开尔文符号的缩写时保留正文，不误挂候选");
        data.edit().putString("abbr0", "d!").apply();
        p = new Phrases(data);
        check(p.text(0).equals("合成甲") && p.abbr(0).isEmpty(), "异常缩写不丢原正文");
        data.edit().putInt("abbr0", 39).apply();
        p = new Phrases(data);
        check(p.text(0).equals("合成甲") && p.abbr(0).isEmpty() && p.matches("39").size() == 2,
                "非字符串缩写按无绑定读取，保留正文及其他有效绑定");
        check(p.edit(0, "合成甲", "　DZ　") && "dz".equals(p.abbr(0)) && p.hint("　", 0).isEmpty(),
                "全角首尾空格也会去掉，纯空格可解绑");
        check(p.edit(0, "更新正文") && new Phrases(data).abbr(0).equals("dz"), "仅编辑正文的旧接口保留缩写");
        Runnable undo = p.delete(0);
        Phrases shifted = new Phrases(data);
        check(shifted.abbr(0).isEmpty() && shifted.abbr(1).equals("dz") && shifted.abbr(2).equals("dy"),
                "删除首项后无绑定与同键条目分别随正文前移");
        undo.run();
        Phrases restored = new Phrases(data);
        check(restored.matches("39").size() == 3 && restored.matches("39").get(0).text.equals("更新正文")
                && restored.abbr(1).isEmpty() && restored.abbr(3).equals("dy"), "撤销后重载恢复原位置和同键顺序");
        System.out.println("LocalTextsTest passed=" + count);
    }
}
