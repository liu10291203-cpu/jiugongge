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
        long day = 86400000L;
        check(!h.add(null, false, 1) && !h.add("", false, 1) && !h.add(" \n\u3000", false, 1)
                && !h.add("a", true, 1) && !h.add(symbol.repeat(2001), false, 1)
                && h.size() == 0, "剪贴板拒绝空白、敏感标记与超过 2000 字的文本");
        check(h.add(symbol.repeat(2000), false, 10) && h.size() == 1, "剪贴板按 Unicode 码点接受 2000 字");
        h.clear();
        h.add("a", false, 10);
        h.add("b", false, 12);
        h.add("a", false, 15);
        check(h.size() == 2 && h.text(0).equals("a") && h.nextExpiry() == 12 + day, "重复复制移至最近并刷新时间");
        h.toggle(0, 16);
        h.add("a", false, 17);
        h = new History(data);
        check(h.pinned(0) && h.size() == 2 && !h.purge(11 + day) && h.purge(12 + day)
                && h.size() == 1 && !h.purge(90 * day) && h.nextExpiry() == Long.MAX_VALUE,
                "重载和重复制保留置顶，未置顶满 24 小时清除，置顶长期保留");
        for (int i=0; i<25; i++) h.add("#"+i, false, 100*day+i);
        h = new History(data);
        check(h.size()==20 && h.pinned(0) && h.text(1).equals("#24") && h.text(19).equals("#6"),
                "含置顶最多 20 条，淘汰最旧未置顶");
        for (int i=1; i<20; i++) h.toggle(i, 100*day+30);
        check(!h.add("x", false, 100*day+31) && h.size()==20, "全部置顶时新复制不覆盖已有条目");
        h.toggle(0, 100*day+32);
        check(!h.pinned(19) && h.nextExpiry()==101*day+32, "取消置顶恢复过期计时");
        h.delete(19);
        check(new History(data).size()==19, "删除持久化");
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
