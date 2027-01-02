package app.jiugong.ime;

import android.content.SharedPreferences;
import android.view.KeyEvent;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Map;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.TextPanel.Action.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class AbbreviationChecks {
    private static final String BLOCK = "合成甲，\n第二行！\r\n末行。";

    public static void main(String[] args) throws Exception {
        run();
        System.out.println("AbbreviationTest passed=" + count);
    }

    private static void fresh(String... keys) {
        ime.text.setLength(0);
        start(TYPE_CLASS_TEXT);
        tap(keys);
    }

    private static boolean matched() {
        return !Keyboard.abbreviations.isEmpty();
    }

    static void run() throws Exception {
        ime = new JiugongService();
        Map<String,byte[]> assets = ime.getAssets().fixtures;
        assets.put("rime/spellings.tsv", "2\ta\n33\tde\n36\ten\n94\tyi\n".getBytes(UTF_8));
        assets.put("rime/pinyin_simp.dict.yaml", "啊\ta\t5\n恩\ten\t4\n".getBytes(UTF_8));
        byte[] common = new byte[(0xa000 - 0x4e00) / 8];
        Arrays.fill(common, (byte) 0xff);
        assets.put("rime/common-han.bin", common);
        assets.put("associations.tsv", "啊\t合成\n".getBytes(UTF_8));
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, true).apply();
        SharedPreferences store = ime.getSharedPreferences(LocalTexts.PHRASES, 0);
        store.edit().putInt("count", 1).putString("text0", "旧条目").apply();
        ime.onCreate();
        ime.onCreateInputView();
        fresh("3", "9");
        EngineWorker.deliver("原", "次");
        check(!matched() && Arrays.equals(Keyboard.shown, new String[]{"原", "次"}), "无缩写时正常候选逐项不变");
        LocalTexts.Phrases editor = new LocalTexts.Phrases(store);
        editor.add(BLOCK, "dz");
        editor.add("合成乙", "dy");
        editor.add("合成丙", "dz");
        editor.add("sample", "en");
        fresh("3");
        check(!matched(), "缩写只打一半不匹配");
        tap("9");
        check(Keyboard.abbreviations.size() == 3 && Keyboard.abbreviations.get(0).text.equals(BLOCK)
                && Keyboard.abbreviations.get(1).text.equals("合成乙") && Keyboard.abbreviations.get(2).text.equals("合成丙"),
                "管理页修改后重开即时生效，39 同缩写及同按键多条按管理顺序出现");
        LocalTexts.Phrases.Entry old = Keyboard.abbreviations.get(0);
        tap("2");
        Keyboard.chooseAbbreviation.accept(old);
        check(!matched() && ime.text.length() == 0, "打过头消失，过期点选不提交");
        tap("退格");
        check(Keyboard.abbreviations.size() == 3, "退格回到精确长度重现缩写");
        EngineWorker.deliver("原", "次");
        check(Arrays.equals(Keyboard.shown, new String[]{"原", "次"}), "缩写独立于正常候选与排序");
        tap("空格");
        check("原".contentEquals(ime.text), "空格仍只提交正常首选");
        fresh("3", "9", "空格");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        EngineWorker.deliver("原");
        check("原".contentEquals(ime.text) && !matched(), "排队的空格优先提交正常首选，后到的缩写点击无效");
        fresh("3", "9", "，");
        EngineWorker.deliver("原");
        check("原，".contentEquals(ime.text), "等待查询期间标点只带正常首选");
        fresh("3", "9");
        EngineWorker.deliver("原");
        tap("候选切换", "。");
        check("原。".contentEquals(ime.text) && !matched(), "展开时标点仍只带正常首选");
        fresh("3", "9");
        String raw = Keyboard.display.replace("'", "");
        tap("回车");
        check(raw.contentEquals(ime.text) && !matched(), "查询中回车仍只确认拼音原文");
        fresh("3", "9");
        EngineWorker.deliver("原");
        String reading = Keyboard.display.replace("'", "");
        int enter = KeyEvent.KEYCODE_ENTER;
        check(ime.onKeyDown(enter, new KeyEvent(0, 0, KeyEvent.ACTION_DOWN, enter, 0, 0))
                && ime.onKeyUp(enter, new KeyEvent(0, 0, KeyEvent.ACTION_UP, enter, 0, 0))
                && reading.contentEquals(ime.text) && !matched(), "实体回车只确认拼音原文，不取缩写");
        fresh("3", "9");
        EngineWorker.deliver();
        tap("空格", "，");
        check(ime.text.length() == 0 && matched(), "没有正常候选时空格和标点不上屏缩写");
        tap("候选切换");
        check(Keyboard.box.expanded() && Keyboard.expandedWords.isEmpty() && Keyboard.abbreviations.size() == 3,
                "仅缩写也可展开，不混入普通展开候选");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(1));
        check("合成乙".contentEquals(ime.text) && !Keyboard.box.expanded(), "展开点选指定条目并收起");
        fresh("2");
        EngineWorker.deliver("啊");
        tap("词/啊", "3", "9");
        Field context = JiugongService.class.getDeclaredField("previousWord");
        context.setAccessible(true);
        check("啊".equals(context.get(ime)), "缩写出现不改写原前文");
        WordFrequency learned = WordFrequency.get(ime.getNoBackupFilesDir());
        int entries = learned.size(), writes = store.writes;
        LocalTexts.Phrases.Entry selected = Keyboard.abbreviations.get(0);
        Keyboard.chooseAbbreviation.accept(selected);
        Keyboard.chooseAbbreviation.accept(selected);
        check(("啊" + BLOCK).contentEquals(ime.text) && Keyboard.raw.isEmpty() && !matched()
                && EngineWorker.pending == null, "点选多行和标点原样上屏一次，清空组合与异步查询");
        check(context.get(ime) == null && learned.size() == entries && store.writes == writes
                && Keyboard.suggestions.length == 0, "点选不写词频或使用记录，清空前文且无联想");
        fresh("3", "6");
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        check(android.os.Handler.pending == null, "缩写上屏不创建自动进化延迟确认");
        settle();
        check("sample".contentEquals(ime.text) && learned.count("sample") == 0,
                "开启学习时，符合英文学习规则的缩写正文也不写词频");
        fresh("3", "9", "长按/9");
        check("39".equals(Keyboard.raw) && !matched(), "数字原文态即使数字相同也不匹配缩写");
        fresh("3", "9", "分词");
        check(!matched(), "分词键隐藏缩写");
        fresh("3", "分词", "9");
        check(!matched(), "中间分词不合并数字触发缩写");
        fresh("3", "6", "音/en");
        check(Keyboard.locks == 1 && !matched(), "点选左侧音节后隐藏缩写");
        fresh("3", "9", "锁字母/d");
        check(Keyboard.locks == 1 && !matched(), "锁定字母后隐藏缩写");
        fresh("2", "3", "9");
        EngineWorker.deliver("啊");
        tap("词/啊");
        check("39".equals(Keyboard.raw) && !matched(), "选首字后剩余组合即使精确也不触发");
        Composition remainder = new Composition(EngineWorker.request);
        check(remainder.abbreviationKeys().isEmpty(), "分段组合快照保留禁出状态");
        tap("2", "退格");
        check("2392".equals(Keyboard.raw) && !matched(), "退段恢复前缀且保留追加按键");
        tap("清空", "3", "9");
        check(matched(), "清空分段后新组合恢复匹配");
        ime.getSharedPreferences("settings", 0).edit().putBoolean(WordFrequency.ENABLED, false).apply();
        fresh("2", "3", "9");
        EngineWorker.deliver("啊");
        tap("英文", "中文");
        check("啊".contentEquals(ime.text) && "39".equals(Keyboard.raw) && !matched(),
                "关闭学习时切页提交首字，回中文恢复余串仍不触发");
        for (int type : new int[]{TYPE_NULL, TYPE_CLASS_PHONE, TYPE_CLASS_NUMBER, TYPE_CLASS_DATETIME,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_PASSWORD,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_URI,
                TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_EMAIL_ADDRESS, TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS}) {
            start(type);
            tap("中文", "3", "9");
            check(!matched(), "直输、电话和地址框不触发：" + type);
        }
        for (String page : new String[]{"英文", "数字", "符号"}) {
            fresh(page, "3", "9");
            check(!matched(), page + "页不触发缩写");
        }
        fresh("3", "9");
        ime.rejectCommit = true;
        Keyboard.chooseAbbreviation.accept(Keyboard.abbreviations.get(0));
        check(ime.text.length() == 0 && matched(), "宿主拒绝提交时保留缩写候选");
        ime.rejectCommit = false;
        LocalTexts.Phrases.Entry stale = Keyboard.abbreviations.get(0);
        editor.edit(1, "已改", "ab");
        Keyboard.chooseAbbreviation.accept(stale);
        check(ime.text.length() == 0 && Keyboard.abbreviations.size() == 2 && !Keyboard.abbreviations.contains(stale),
                "编辑后到达的过期点击不提交，并移除当前栏的旧缩写");
        fresh("2", "2");
        check(Keyboard.abbreviations.size() == 1 && Keyboard.abbreviations.get(0).text.equals("已改"),
                "服务未销毁时重开键盘读取新绑定");
        String longText = "合成\r\n甲\n乙\r丙" + "𠀀".repeat(300);
        String preview = CandidateBox.abbreviationPreview(longText);
        check(preview.startsWith("合成 甲 乙 丙") && preview.endsWith("…") && preview.length() < 100
                && !Character.isHighSurrogate(preview.charAt(preview.length() - 2)), "长段预览折叠换行、截断加省略号且不拆码点");
        remainder.backspace();
        remainder.backspace();
        remainder.push('3');
        remainder.push('9');
        check("39".equals(remainder.abbreviationKeys()), "组合快照删空再输入不沿用上次分段标志");
        toolbarPhrases(store);
        phraseMenu(store);
        pastePhrases(store);
        draftSelection(store);
        ime.onDestroy();
    }

    private static void draftSelection(SharedPreferences store) {
        fresh("数字", "常用语");
        ime.text.append("聊天草稿");
        ime.getCurrentInputConnection().setSelection(3, 1);
        int writes = store.writes;
        act(ADD, -1);
        tap("1", "2", "3");
        Keyboard.local.getCurrentInputConnection().setSelection(2, 0);
        Keyboard.focusEdit.accept(true);
        tap("a", "b");
        Keyboard.abbreviation.getCurrentInputConnection().setSelection(1, 0);
        Keyboard.focusEdit.accept(false);
        check(Keyboard.mode == JiugongService.Mode.NUMBERS && Keyboard.local.anchor == 2 && Keyboard.local.focus() == 0,
                "缩写切回正文恢复数字页和反向选区");
        Keyboard.focusEdit.accept(true);
        ime.onCreateInputView();
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.abbreviation.anchor == 1
                && Keyboard.abbreviation.focus() == 0, "重建输入视图保留当前缩写选区");
        tap("快捷/收起");
        ime.onWindowShown();
        check(Keyboard.mode == JiugongService.Mode.NUMBERS && Keyboard.local == null && Keyboard.abbreviation == null
                && ime.anchor == 3 && ime.focus() == 1 && "聊天草稿".contentEquals(ime.text) && store.writes == writes,
                "缩写中收起重显恢复数字页，丢弃草稿，保留宿主反向选区");
    }

    private static void editPhrase(int index) {
        act(MENU, index);
        act(EDIT, index);
    }

    private static void phraseMenu(SharedPreferences store) {
        store.edit().clear().putInt("count", 2).putString("text0", "相同").putString("abbr0", "dz")
                .putString("text1", "相同").putString("abbr1", "xx").apply();
        fresh("常用语");
        ime.text.append("聊天草稿");
        ime.getCurrentInputConnection().setSelection(3, 1);
        int writes = store.writes;
        act(EDIT, 0);
        act(DELETE, 0);
        act(CONFIRM_DELETE, 0);
        check(!Keyboard.panel.hasMenu() && Keyboard.local == null && store.writes == writes,
                "未开菜单不能直接编辑或删除");
        act(MENU, 0);
        act(MENU, 1);
        check(!Keyboard.panel.selected(0) && Keyboard.panel.selected(1)
                && Keyboard.panel.actions().length == 4,
                "只打开一条常用语菜单，朗读不混入剪贴板状态");
        act(CONFIRM_DELETE, 1);
        act(DELETE, 1);
        TextPanel pending = Keyboard.panel;
        act(CONFIRM_DELETE, 0);
        act(DELETE, 1);
        check(pending.confirmingDelete && pending == Keyboard.panel && store.writes == writes,
                "只点删除、重复点或确认其他条目均不删除");
        act(CLOSE, 1);
        Keyboard.actions.click(pending, CONFIRM_DELETE, 1);
        check(!Keyboard.panel.hasMenu() && !Keyboard.panel.confirmingDelete && store.writes == writes,
                "取消收起并拒绝迟到的确认");
        act(MENU, 0);
        act(DELETE, 0);
        pending = Keyboard.panel;
        tap("调序/菜单");
        Keyboard.actions.click(pending, CONFIRM_DELETE, 0);
        check("工具库".equals(Keyboard.activeTool) && store.writes == writes, "切换工具后确认失效");
        tap("工具返回", "常用语");
        act(MENU, 0);
        act(DELETE, 0);
        pending = Keyboard.panel;
        act(CONFIRM_DELETE, 0);
        Keyboard.actions.click(pending, CONFIRM_DELETE, 0);
        LocalTexts.Phrases data = new LocalTexts.Phrases(store);
        check(!Keyboard.panel.hasMenu() && Keyboard.panel.size() == 1 && data.size() == 1 && data.abbr(0).equals("xx")
                && data.matches("39").isEmpty() && data.matches("99").size() == 1 && store.writes == writes + 1,
                "仅删指定同文条目一次，并移除对应缩写");
        check("聊天草稿".contentEquals(ime.text) && ime.anchor == 3 && ime.focus() == 1,
                "展开、取消、删除均不改聊天框和反向选区");
        act(MENU, 0);
        act(DELETE, 0);
        data.edit(0, "外部修改");
        act(CONFIRM_DELETE, 0);
        check(Keyboard.panel.text(0).equals("外部修改") && !Keyboard.panel.hasMenu() && store.writes == writes + 2,
                "确认前外部修改，刷新并保留替换后的条目");
        act(MENU, 0);
        act(DELETE, 0);
        act(CONFIRM_DELETE, 0);
        fresh("常用语");
        check(Keyboard.panel.size() == 0 && !Keyboard.panel.hasMenu(), "删除末条后重新打开仍为空");
    }

    private static void toolbarPhrases(SharedPreferences store) {
        store.edit().clear().putInt("count", 0).apply();
        fresh("常用语");
        ime.text.append("聊天草稿");
        TextPanel empty = Keyboard.panel;
        act(ADD, -1);
        check(empty.size() == 0 && Keyboard.local.text.length() == 0 && Keyboard.abbreviation.text.length() == 0
                && Keyboard.tools && ime.launched == null, "空列表直接新增，保留工具栏，不跳转应用");
        int writes = store.writes;
        Keyboard.finishEdit.accept("　 \n");
        Keyboard.finishEdit.accept("🙂".repeat(501));
        check(Keyboard.local != null && Keyboard.feedback.contains("500") && store.writes == writes,
                "空白或超过 500 字保留编辑器、不写入");
        tap("2", "剪贴板");
        check(!Keyboard.tools && Keyboard.panel == null && "2".equals(Keyboard.raw),
                "拼音未选词时拒绝剪贴板，不吞码");
        Keyboard.finishEdit.accept("过早保存");
        Keyboard.focusEdit.accept(true);
        check(Keyboard.mode == JiugongService.Mode.PINYIN && "2".equals(Keyboard.raw) && store.writes == writes,
                "未选词时切缩写或保存都不丢拼音");
        EngineWorker.deliver("啊");
        tap("词/啊", "回车", "直输/1");
        Keyboard.focusEdit.accept(true);
        tap("d");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        check(Keyboard.mode == JiugongService.Mode.LETTERS && Keyboard.feedback.equals(LocalTexts.Phrases.INVALID)
                && "啊\n1".contentEquals(Keyboard.local.text) && store.writes == writes, "缩写自动切英文，非法缩写不丢正文");
        tap("z");
        java.util.function.Consumer<String> oldSave = Keyboard.finishEdit;
        ime.onCreateInputView();
        oldSave.accept("旧视图");
        tap("x", "退格", "回车");
        check("dz".contentEquals(Keyboard.abbreviation.text) && Keyboard.mode == JiugongService.Mode.PINYIN
                && "啊\n1".contentEquals(Keyboard.local.text) && store.writes == writes, "视图重建保留两栏，缩写退格和回车不改正文");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        LocalTexts.Phrases data = new LocalTexts.Phrases(store);
        check(data.size() == 1 && data.text(0).equals("啊\n1") && data.abbr(0).equals("dz")
                && Keyboard.revealIndex == 0 && "常用语".equals(Keyboard.activeTool)
                && "聊天草稿".contentEquals(ime.text), "新增多行正文与缩写后立即回显，宿主草稿不变");
        Keyboard.actions.click(empty, ADD, -1);
        check(Keyboard.panel != null && Keyboard.local == null, "过期面板不能再次新增");
        act(ADD, -1);
        Keyboard.finishEdit.accept("啊\n1");
        check(Keyboard.panel.size() == 2 && Keyboard.revealIndex == 1 && Keyboard.panel.phrase(1).abbr.isEmpty(),
                "可不填缩写，新增后定位到末条");
        editPhrase(1);
        Keyboard.finishEdit.accept("第二条");
        check(Keyboard.panel.text(0).equals("啊\n1") && Keyboard.panel.text(1).equals("第二条")
                && Keyboard.revealIndex == 1, "两条正文相同，点第二条编辑只修改第二条");
        editPhrase(0);
        check("啊\n1".contentEquals(Keyboard.local.text) && "dz".contentEquals(Keyboard.abbreviation.text),
                "编辑指定行预填完整正文与缩写");
        Keyboard.finishEdit.accept("第一条");
        editPhrase(1);
        tap("回车");
        Keyboard.finishEdit.accept(null);
        act(ADD, -1);
        Keyboard.finishEdit.accept(null);
        check(Keyboard.panel.size() == 2 && Keyboard.panel.text(1).equals("第二条") && "聊天草稿".contentEquals(ime.text),
                "取消编辑和新增均回原列表，不上屏");
        act(SELECT, 1);
        check("聊天草稿第二条".contentEquals(ime.text) && Keyboard.panel != null, "点正文仍直接上屏一次，列表保持打开");
        tap("常用语", "3", "9");
        check(Keyboard.abbreviations.size() == 1 && Keyboard.abbreviations.get(0).text.equals("第一条"),
                "仅改正文时保留缩写，键盘立即召回新文");
        fresh("常用语");
        editPhrase(0);
        data.reload();
        data.delete(0);
        tap("2", "退格");
        Keyboard.finishEdit.accept("旧下标");
        check(Keyboard.local != null && Keyboard.feedback.contains("变动") && new LocalTexts.Phrases(store).text(0).equals("第二条"),
                "外部删除后即使按键已刷新缓存也不能覆盖递补条目");
        Keyboard.finishEdit.accept(null);
        editPhrase(0);
        oldSave = Keyboard.finishEdit;
        start(TYPE_CLASS_TEXT | TYPE_TEXT_VARIATION_PASSWORD);
        oldSave.accept("切框后");
        check(Keyboard.local == null && new LocalTexts.Phrases(store).text(0).equals("第二条"), "切到密码框后旧保存失效");
        while (data.size() < LocalTexts.Phrases.LIMIT) if (!data.add("样例")) throw new AssertionError();
        fresh("常用语");
        act(ADD, -1);
        check(Keyboard.local == null && Keyboard.panel.size() == 100, "满 100 条不再新增");
        editPhrase(99);
        Keyboard.finishEdit.accept("末条");
        check(Keyboard.panel.size() == 100 && Keyboard.panel.text(99).equals("末条"), "满额仍可编辑末条");
    }

    private static void pastePhrases(SharedPreferences store) {
        store.edit().clear().putInt("count", 0).apply();
        fresh("常用语");
        ime.text.append("聊天草稿");
        ime.getCurrentInputConnection().setSelection(3, 1);
        ime.clipboard.copy("原文\n🙂", false);
        ime.clipboard.copy("dz", false);
        int writes = store.writes;
        act(ADD, -1);
        tap("菜单");
        check(Keyboard.tools && "菜单".equals(Keyboard.activeTool), "新增时保留菜单");
        tap("常用语");
        act(ADD, -1);
        check(!Keyboard.panel.clipboard && Keyboard.local != null, "可切换常用语面板但不能嵌套新增");
        tap("选择");
        check("选择".equals(Keyboard.activeTool), "新增时保留选择工具");
        tap("选择");
        tap("直输/1", "直输/2", "剪贴板");
        act(MENU, 1);
        TextPanel clips = Keyboard.panel;
        act(EDIT, 1);
        check(clips == Keyboard.panel && clips.clipboard && !clips.hasMenu() && "12".contentEquals(Keyboard.local.text),
                "常用语草稿只能点用剪贴板，不嵌套编辑");
        tap("剪贴板");
        check(Keyboard.panel == null && "12".contentEquals(Keyboard.local.text), "再次点剪贴板返回原草稿");
        Keyboard.local.getCurrentInputConnection().setSelection(1, 1);
        tap("剪贴板");
        act(SELECT, 1);
        check(Keyboard.panel.clipboard && "1原文\n🙂2".contentEquals(Keyboard.local.text)
                && "聊天草稿".contentEquals(ime.text) && store.writes == writes, "历史全文插入光标处，面板保持打开，不写宿主或自动保存");
        Keyboard.focusEdit.accept(true);
        tap("剪贴板");
        act(SELECT, 1);
        check("dz".contentEquals(Keyboard.abbreviation.text) && "1原文\n🙂2".contentEquals(Keyboard.local.text),
                "缩写框粘贴当前剪贴板，不改正文");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        check(Keyboard.panel.text(0).equals("1原文\n🙂2") && Keyboard.panel.phrase(0).abbr.equals("dz"),
                "点击保存后正文与缩写一起回显");
        editPhrase(0);
        Keyboard.local.getCurrentInputConnection().setSelection(1, 6);
        tap("剪贴板");
        TextPanel stale = Keyboard.panel;
        ime.clipboard.copy("新", false);
        Keyboard.actions.click(stale, SELECT, 0);
        check(Keyboard.panel != stale && "1原文\n🙂2".contentEquals(Keyboard.local.text), "剪贴板刷新后旧行点击无效");
        act(SELECT, 0);
        check("1新2".contentEquals(Keyboard.local.text), "编辑已有常用语时粘贴替换选区");
        stale = Keyboard.panel;
        Keyboard.finishEdit.accept(null);
        Keyboard.actions.click(stale, SELECT, 0);
        check(Keyboard.local == null && Keyboard.panel.text(0).equals("1原文\n🙂2") && "聊天草稿".contentEquals(ime.text),
                "粘贴面板打开时也可取消，迟到点击不写聊天框");

        writes = store.writes;
        act(ADD, -1);
        tap("常用语");
        stale = Keyboard.panel;
        act(MENU, 0);
        act(DELETE, 0);
        act(CONFIRM_DELETE, 0);
        act(EDIT, 0);
        act(SELECT, 0);
        act(SELECT, 0);
        String twice = stale.text(0).repeat(2);
        check(Keyboard.panel == stale && twice.contentEquals(Keyboard.local.text), "已有常用语可连续插入，编辑按钮事件不能覆盖草稿");
        tap("剪贴板");
        Keyboard.actions.click(stale, SELECT, 0);
        act(SELECT, 0);
        act(SELECT, 0);
        check(Keyboard.panel.clipboard && (twice + "新新").contentEquals(Keyboard.local.text) && store.writes == writes,
                "切工具拒绝旧常用语点击，剪贴板可连续插入且不自动保存");
        tap("选择", "选择/全选");
        check(Keyboard.canCopy && Keyboard.local.anchor == 0 && Keyboard.local.focus() == twice.length() + 2,
                "全选仅覆盖多行正文和表情");
        tap("选择/粘贴", "选择/剪贴板");
        act(SELECT, 0);
        check("X新".contentEquals(Keyboard.local.text), "选择面板粘贴替换正文后可直达剪贴板继续插入");
        tap("选择");
        Keyboard.local.getCurrentInputConnection().setSelection(0, 0);
        ime.onUpdateSelection(1, 1, 3, 1, -1, -1);
        tap("选择/右", "选择/选择模式", "选择/右", "选择/复制");
        check(Keyboard.extending && Keyboard.canCopy && Keyboard.local.anchor == 1 && Keyboard.local.focus() == 2
                && Keyboard.local.lastAction == android.R.id.copy, "手动移光标后从本地位置扩选复制，忽略宿主选区回调");
        tap("选择/剪切", "选择/空格", "选择/退格");
        check(!Keyboard.extending && !Keyboard.canCopy && Keyboard.local.lastAction == android.R.id.cut
                && "X".contentEquals(Keyboard.local.text), "剪切后取消扩选，空格与退格只操作正文");
        Keyboard.focusEdit.accept(true);
        tap("d", "z", "选择", "选择/全选", "选择/粘贴", "选择/退格", "选择/剪贴板");
        act(SELECT, 1);
        check("dz".contentEquals(Keyboard.abbreviation.text) && "X".contentEquals(Keyboard.local.text),
                "切到缩写后全选、粘贴、退格、历史插入均只操作缩写");
        stale = Keyboard.panel;
        Keyboard.focusEdit.accept(false);
        Keyboard.actions.click(stale, SELECT, 1);
        tap("选择", "选择/开头", "选择/粘贴");
        Keyboard.finishEdit.accept(Keyboard.local.text.toString());
        tap("选择/剪切", "选择/退格", "选择/粘贴");
        check(Keyboard.revealIndex == 1 && Keyboard.panel.text(1).equals("XX") && Keyboard.panel.phrase(1).abbr.equals("dz")
                && store.writes == writes + 1, "切回正文拒绝旧行，选择面板打开时也可保存并定位");
        editPhrase(1);
        tap("菜单", "键盘调节", "行高/返回", "设置");
        java.util.function.Consumer<String> oldSave = Keyboard.finishEdit;
        ime.onWindowHidden();
        oldSave.accept("旧保存");
        check(ime.launched != null && Keyboard.local == null && store.writes == writes + 1,
                "菜单调节保留编辑器，打开设置后隐藏键盘丢弃草稿");
        ime.onWindowShown();
        tap("常用语");
        act(ADD, -1);
        Keyboard.focusEdit.accept(true);
        tap("d", "常用语");
        stale = Keyboard.panel;
        oldSave = Keyboard.finishEdit;
        tap("收起");
        ime.onWindowShown();
        check(Keyboard.mode == JiugongService.Mode.PINYIN && Keyboard.tools, "缩写框收起再显示恢复中文键盘和工具栏");
        Keyboard.actions.click(stale, SELECT, 0);
        oldSave.accept("收起前");
        check(ime.hidden && Keyboard.local == null && store.writes == writes + 1, "收起后不恢复未保存草稿，旧点击和旧保存失效");
        check("聊天草稿".contentEquals(ime.text) && ime.anchor == 3 && ime.focus() == 1 && ime.lastAction == 0,
                "全过程保持聊天框原文、反向选区和菜单动作不变");
    }
}
