package app.jiugong.ime;

import android.content.SharedPreferences;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;
import static app.jiugong.ime.TextPanel.Action.*;

final class Build056Checks {
    private static WordFrequency data;
    private static final String ZI = "字\tzi";

    private static void learn(String key, int n) {
        for (int i = 0; i < n; i++) data.add(key);
    }

    private static void show(String code) {
        enter(code);
        EngineWorker.deliver("一", "以", "已");
    }

    private static boolean injected() {
        return Keyboard.shown.length > 1 && Keyboard.shown[1].equals("字");
    }

    private static void clipboard() {
        fresh();
        resetClipboardPanel();
        String longText = "甲".repeat(255) + "🙂".repeat(9745);
        ime.clipboard.copy(longText, false);
        ime.clipboard.copy("乙", false);
        act(TOGGLE, 1);
        TextPanel source = Keyboard.panel;
        check(source.label(1).equals("甲".repeat(255) + "…") && source.text(1).equals(longText),
                "长行只预览有界前缀且不截断代理对，原文完整");
        act(COPY, 1);
        check(Keyboard.panel == source && source.expanded(1) && "已复制".equals(Keyboard.feedback)
                && ime.text.length() == 0 && longText.contentEquals(ime.clipboard.clip.getText())
                && source.size() == 2 && !source.pinned(1), "复制万字全文不提交，反馈后保持展开、顺序和原条数");
        ime.clipboard.listener.onPrimaryClipChanged();
        tap("剪贴板", "剪贴板");
        check(Keyboard.panel.size() == 2 && longText.equals(Keyboard.panel.text(1)),
                "重复回调与重开补收都识别自复制，不移动原条目");
        ime.clipboard.delayWrite = true;
        act(COPY, 1);
        ime.clipboard.copy("外部紧随", true);
        ime.clipboard.listener.onPrimaryClipChanged();
        check(Keyboard.panel.size() == 3 && Keyboard.panel.text(0).equals("外部紧随")
                && longText.equals(Keyboard.panel.text(2)), "延迟回调不吞紧随其后的外部敏感文本");
        ime.clipboard.delayWrite = false;
        act(COPY, 2);
        ime.clipboard.copy(longText, false);
        check(Keyboard.panel.size() == 3 && longText.equals(Keyboard.panel.text(0)),
                "外部同文复制也照常移到分区最前");
        Keyboard.actions.click(source, DELETE, 1);
        Keyboard.actions.click(source, EDIT, 1);
        Keyboard.actions.click(source, COPY, 1);
        check(Keyboard.panel.size() == 3 && Keyboard.local == null
                && longText.contentEquals(ime.clipboard.clip.getText()), "重排行的旧删除、编辑、复制事件均失效");
        act(TOGGLE, 0);
        act(PIN, 0);
        act(TOGGLE, 0);
        act(EDIT, 0);
        check(longText.contentEquals(Keyboard.local.text) && Keyboard.local.focus() == longText.length()
                && !Keyboard.tools, "编辑区预填全文，光标在末尾，工具入口关闭");
        Keyboard.finishEdit.accept("");
        check(Keyboard.local != null && Keyboard.feedback.contains("空"), "空文本禁止保存并提示");
        Keyboard.finishEdit.accept(longText + "字");
        check(Keyboard.local != null && Keyboard.feedback.contains("1 万"), "一万零一码点禁止保存并提示");
        Keyboard.finishEdit.accept("🙂".repeat(10000));
        check(Keyboard.panel.pinned(0) && Keyboard.panel.text(0).length() == 20000
                && !Keyboard.panel.hasExpanded() && longText.contentEquals(ime.clipboard.clip.getText()),
                "一万补充码点可保存，原位保留置顶、列表收起、不写系统剪贴板");
        act(TOGGLE, 0);
        act(EDIT, 0);
        Keyboard.finishEdit.accept("乙");
        check(Keyboard.panel.size() == 3 && Keyboard.panel.pinned(0) && Keyboard.panel.text(0).equals("乙")
                && Keyboard.panel.text(2).equals("乙"), "编辑允许相同文本多条并存");
        act(TOGGLE, 2);
        act(EDIT, 2);
        ime.clipboard.copy("新到", false);
        check(Keyboard.local != null && Keyboard.panel == null, "编辑期间外部复制不打断编辑");
        Keyboard.finishEdit.accept("丙");
        check(Keyboard.panel.size() == 4 && Keyboard.panel.text(3).equals("丙")
                && Keyboard.panel.text(0).equals("乙") && Keyboard.panel.text(1).equals("新到"),
                "外部重排后按对象保存，不误改同文项或新邻居");
        act(TOGGLE, 3);
        act(EDIT, 3);
        ime.clipboard.copy("丙", false);
        Keyboard.finishEdit.accept("丁");
        check("丁".equals(Keyboard.panel.text(1)) && !Keyboard.panel.pinned(1),
                "正在编辑的条目被外部复制调到分区最前仍保持身份");
        int deletes = ime.deletes, enters = ime.enters, left = ime.left, actions = ime.editorActions;
        ime.text.append("宿主");
        act(TOGGLE, 1);
        act(EDIT, 1);
        tap("回车", "9", "4");
        EngineWorker.deliver("一", "字");
        tap("词/字", "英文", "x", "退格", SpaceSwipe.LEFT, SpaceSwipe.RIGHT, "中文");
        check("丁\n字".contentEquals(Keyboard.local.text) && "宿主".contentEquals(ime.text)
                && ime.deletes == deletes && ime.enters == enters && ime.left == left && ime.editorActions == actions,
                "面板内换行、九键选词、英文、退格和光标移动均不触及宿主");
        Keyboard.finishEdit.accept(null);
        check(Keyboard.panel.text(1).equals("丁") && !Keyboard.panel.hasExpanded() && Keyboard.local == null,
                "取消丢弃修改，返回收起列表");
        act(TOGGLE, 1);
        act(EDIT, 1);
        tap("回车", "a");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        check("丁\na".equals(Keyboard.panel.text(1)) && "宿主".contentEquals(ime.text),
                "保存实际多行输入，宿主未变");
        act(TOGGLE, 1);
        act(DELETE, 1);
        check(Keyboard.panel.size() == 3 && !Keyboard.panel.hasExpanded()
                && Keyboard.panel.text(1).equals("新到"), "展开后直接删除原条目并收起");
        act(TOGGLE, 0);
        act(COPY, 0);
        check(Keyboard.panel.pinned(0) && Keyboard.panel.expanded(0)
                && Keyboard.panel.size() == 3 && "乙".contentEquals(ime.clipboard.clip.getText()),
                "复制置顶项不改变标记或展开状态");
        act(EDIT, 0);
        java.util.function.Consumer<String> stale = Keyboard.finishEdit;
        fresh();
        stale.accept("已切换");
        tap("剪贴板");
        check(Keyboard.local == null && Keyboard.panel.text(0).equals("乙"),
                "切框丢弃编辑并拒绝过期保存回调");
        tap("菜单", "清除剪贴板历史");
        ime.clipboard.copy(null, false);
        fresh();
    }

    static void run() {
        clipboard();
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.clear();
        settings.edit().putBoolean(WordFrequency.ENABLED, true).apply();
        learn(ZI, 2);
        show("94");
        check(!Arrays.asList(Keyboard.shown).contains("字"), "不存在的单字学两次不补入");
        learn(ZI, 1);
        show("94");
        check(injected() && "yi".equals(Keyboard.display), "学满三次按相同键位补入，保持 yi 预览");
        learn(ZI, 7);
        lookup("94");
        String first = Keyboard.shown[0];
        tap("候选切换");
        check(injected() && "yi".equals(Keyboard.display) && Keyboard.expandedWords.indexOf("字") == 1
                && Collections.frequency(Keyboard.expandedWords, "字") == 1
                && Collections.frequency(Arrays.asList(Keyboard.shown), "字") == 1,
                "真实 Rime 94 → 字十次，折叠展开均位列第二且无副本");
        tap("空格");
        check(first.contentEquals(ime.text) && data.count(ZI) == 10, "空格仍提交原首选，不增加单字次数");
        show("94");
        InputSettings.saveLimit(settings, "0");
        check(!injected(), "单字额度零立即停止注入");
        InputSettings.saveLimit(settings, "1");
        check(injected(), "额度一恢复单字注入");
        settings.edit().putBoolean(WordFrequency.ENABLED, false).apply();
        check(!injected() && data.count(ZI) == 10, "关闭学习立即停止单字注入并保留记录");
        settings.edit().putBoolean(WordFrequency.ENABLED, true).apply();
        show("9");
        check(!injected(), "单声母或未完整输入不补入");
        show("93");
        check(!injected(), "相差一键的容错不得触发注入");
        show("9'4");
        check(injected(), "单字数字串相同可跨手动分词匹配");
        show("94");
        tap("音/yi");
        EngineWorker.deliver("一", "以");
        check(injected() && Keyboard.allLocked && "yi".equals(Keyboard.display), "锁定 yi 后仍按同键补入 zi，不改锁音预览");
        show("94");
        tap("音/zi");
        EngineWorker.deliver("子", "自");
        check(injected() && Keyboard.allLocked, "锁定 zi 允许相同读音");
        show("9464");
        tap("候选切换");
        CandidatePanel.Item item = Keyboard.expandedItems.get(1);
        check("字".equals(item.word) && item.end == 2, "展开学习字携带 zi 的两键消费跨度");
        tap(item.action());
        check("字".contentEquals(ime.text) && "64".equals(Keyboard.raw) && data.count(ZI) == 10,
                "展开选字先待确认，剩余 64 继续组合");
        tap("退格");
        check("9464".equals(Keyboard.raw) && ime.text.length() == 0 && data.count(ZI) == 10,
                "退格恢复原组合并回退该次学习");
        show("94'64");
        tap("词/字");
        check("64".equals(Keyboard.raw) && data.count(ZI) == 10, "折叠点选同时消费分词符");
        EngineWorker.deliver("你");
        tap("空格");
        settle();
        check("字你".contentEquals(ime.text) && data.count("字你\tzi ni") == 1
                && data.count("你\tni") == 0 && data.count(ZI) == 11, "剩余组合完成，整词按 zi ni 记，首选段不拆学");
        data.clear();
        learn("字你\tzi ni", 4);
        show("94");
        check(!injected() && data.size() == 1, "只有整词记录时不拆出单字");
        learn(ZI, 4);
        show("9464");
        check(Keyboard.shown[1].equals("字你") && !Arrays.asList(Keyboard.shown).contains("字"),
                "单字整词同次时整词优先占唯一名额");
        learn(ZI, 1);
        show("9464");
        check(injected() && !Arrays.asList(Keyboard.shown).contains("字你"), "次数更高的单字赢得唯一名额");
        InputSettings.saveLimit(settings, "5");
        learn("一\tyi", 20);
        learn("已\tyi", 8);
        learn("意\tyi", 7);
        learn("以\tyi", 8);
        learn("子\tzi", 3);
        show("9464");
        check(Arrays.asList(Keyboard.shown).subList(0,6).equals(Arrays.asList("一","以","已","意","字","字你"))
                && !Arrays.asList(Keyboard.shown).contains("子"), "默认五名额，首选不占位，同频字按自然顺序竞争");
        InputSettings.saveLimit(settings, "1");
        show("94");
        tap("置顶/以");
        check(Keyboard.shown[0].equals("以") && "一".equals(Keyboard.shown[1]), "置顶项不占学习名额");
        tap("置顶/以");
        data.clear();
        learn(ZI, 10);
        show("94");
        tap("隐藏/字");
        learn(ZI, 10);
        show("94");
        check(!Arrays.asList(Keyboard.shown).contains("字"), "隐藏单字即使别处重新学满也不注入");
        ime.getSharedPreferences("candidate_pins", 0).edit().clear().apply();
        data.clear();
        learn("行\txing", 4);
        learn("行\thang", 3);
        show("9464");
        tap("词/行");
        settle();
        check(data.count("行\txing") == 5 && data.count("行\thang") == 3 && Keyboard.raw.isEmpty(),
                "多音字注入按当前完整读音独立计数");
        show("4264");
        tap("词/行");
        settle();
        check(data.count("行\txing") == 5 && data.count("行\thang") == 4, "另一读音的点击不混记");
        data.clear();
        settings.edit().remove(WordFrequency.ENABLED).remove(InputSettings.LIMIT).apply();
        fresh();
    }
}
