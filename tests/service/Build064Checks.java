package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

final class Build064Checks {
    private static final String PREFIX = "92624364";
    private static final String WHOLE = "完成了没\twan cheng le mei";
    private static final String TAIL = "了没\tle mei";
    private static WordFrequency data;

    static void run() throws Exception {
        SharedPreferences settings = ime.getSharedPreferences("settings", 0);
        data = WordFrequency.get(ime.getNoBackupFilesDir());
        settings.edit().putBoolean(WordFrequency.ENABLED, true).apply();
        InputSettings.THRESHOLD.save(settings, "3");
        sameDigits();
        changedDigit();
        correctionFixture();
        digitKeys();
        upgrade();
        settings.edit().putBoolean(WordFrequency.ENABLED, false).apply();
        lookup("65426");
        choose("你好");
        check(data.size() == 0 && "你好".contentEquals(ime.text), "关闭学习仍能选纠正词且无记录");
        fresh();
    }

    private static void expand() {
        if (!Keyboard.box.expanded()) tap("候选切换");
    }

    private static void choose(String word) {
        expand();
        int index = Keyboard.expandedWords.indexOf(word);
        if (index < 0) throw new AssertionError("展开未找到：" + word);
        tap(Keyboard.expandedItems.get(index).action());
    }

    private static void prefix(String suffix) {
        lookup(PREFIX + suffix);
        choose("完成");
        if (!suffix.equals(Keyboard.raw)) throw new AssertionError("首段未保留余码：" + suffix);
        finishLookup();
        expand();
    }

    private static void sameDigits() {
        for (int count = 1; count <= 3; count++) {
            prefix("53634");
            check("ke'mei".equals(Keyboard.display) && Keyboard.more.hits().stream()
                    .anyMatch(hit -> hit.word.equals("了没") && hit.first.equals("le") && hit.end == 5),
                    "真实同码展开补查 ke'mei → le mei #" + count);
            choose("了没");
            settle();
            check("完成了没".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.count(WHOLE) == count
                    && data.count(TAIL) == 0 && data.count("完成了没\t" + PREFIX + "53634") == count && data.count("完成了没\twan cheng ke mei") == 0
                    && data.count("了没\tke mei") == 0, "录屏分段按原码记整句，自动造词保留 le mei，不拆记末段 #" + count);
            lookup(PREFIX + "53634");
            check("完成可没".equals(Keyboard.shown[count == 3 ? 1 : 0])
                    && Arrays.asList(Keyboard.shown).indexOf("完成了没") == (count == 3 ? 0 : -1),
                    "录屏整词满三次即第一 #" + count);
        }
        LearnedPage page = new LearnedPage(data.entries(), "完成了没", 0);
        check(page.rows.stream().filter(e -> e.key.equals(WHOLE) && e.count == 3).count() == 1,
                "已学词列表按正确拼音展示唯一一条「完成了没」");
        enter("92624'36453'634");
        EngineWorker.deliver("完成可没", "完成");
        check("完成了没".equals(Keyboard.shown[0]), "录屏整词按同一数字串跨切分靠前");
        choose("完成了没");
        settle();
        check("完成了没".contentEquals(ime.text) && Keyboard.raw.isEmpty() && data.count(WHOLE) == 3
                && data.count("完成了没\t" + PREFIX + "53634") == 4,
                "跨切分首选消费整串，整句累计，正确读音造词不计非首位命中");
        lookup("92624'36453634");
        check(Arrays.asList(Keyboard.shown).indexOf("完成了没") == 0,
                "真实 Rime 异切分重打同一数字串时录屏整词排在原首选前");
        data.clear();
    }

    private static void changedDigit() {
        for (int count = 1; count <= 3; count++) {
            prefix("65426");
            check(Arrays.asList(Keyboard.more.corrections).contains("你好") && !"你好".equals(Keyboard.shown[0]),
                    "真实整串一处错键，展开末段为非首选纠正词 #" + count);
            choose("你好");
            settle();
            check("完成你好".contentEquals(ime.text) && data.count("完成你好\twan cheng ni hao") == count
                    && data.count("你好\tni hao") == 0 && data.count("完成你好\t" + PREFIX + "65426") == count && data.size() == 2,
                    "真实错键分段按纠正后的完整读音计数 #" + count);
        }
        lookup(PREFIX + "64426");
        check(Arrays.asList(Keyboard.shown).indexOf("完成你好") == 0, "打对全拼时真实纠正整词靠前");
        check(data.entries().stream().anyMatch(entry -> entry.word.equals("完成你好")
                && entry.digits.equals(PREFIX + "64426") && entry.reading.equals("wan cheng ni hao")),
                "真实纠正整词的数字键来自正确拼音，不是原错码");
        enter(PREFIX + "644'26");
        EngineWorker.deliver("造车名号", "完成");
        check("完成你好".equals(Keyboard.shown[0]), "真实错键分段学成的整词按正确数字串异切分命中");
        lookup(PREFIX + "65426");
        check(Arrays.asList(Keyboard.shown).contains("完成你好"), "同样的原始错码可召回整句");
        data.clear();
    }

    private static void correctionFixture() {
        enter(PREFIX + "52634");
        EngineWorker.deliver("完成");
        tap("词/完成");
        EngineWorker.deliver("老弟");
        EngineWorker.deliverMore(code -> code.equals("53634") ? new String[]{"了没"} : Associations.EMPTY);
        expand();
        check(Arrays.asList(Keyboard.more.corrections).contains("了没"), "受控试码 52634 → 53634 命中纠正组「了没」");
        choose("了没");
        check("完成了没".contentEquals(ime.text) && Keyboard.staged.isEmpty() && data.size() == 0 && android.os.Handler.pending != null,
                "纠正整句自动上屏后启动延迟学习");
        tap("退格");
        check(data.size() == 0 && (PREFIX + "52634").equals(Keyboard.raw) && ime.text.length() == 0,
                "退格恢复整句原码并撤销纠正末段和整词");
        enter("6446");
        EngineWorker.deliver("你");
        EngineWorker.deliverMore(code -> code.equals("644") ? new String[]{"你好"} : Associations.EMPTY);
        choose("你好");
        check(data.size() == 0 && "你好".contentEquals(ime.text), "只匹配到纠正补全时不猜未输入的末音节");
    }

    private static void digitKeys() {
        String first = "长按\tchang an", second = "长安\tchang an";
        for (int count = 0; count < 3; count++) { data.add(first); data.add(second); }
        data.add(second);
        enter("2426'426'");
        EngineWorker.deliver("常", "厂");
        check(Arrays.asList(Keyboard.shown).equals(Arrays.asList("长安", "长按", "常", "厂")),
                "同串两词分别按次数靠前，不覆盖、领先原首选");
        choose("长按");
        check(data.count(first) == 3 && data.count(second) == 4 && Keyboard.raw.isEmpty()
                && android.os.Handler.pending != null, "跨切分选词先待确认");
        tap("退格");
        check("2426'426'".equals(Keyboard.raw) && data.count(first) == 3 && data.count(second) == 4,
                "跨切分撤销还原物理按键及分词，只回退所选词");
        enter("24264264");
        EngineWorker.deliver("常", "厂");
        check(Keyboard.shown.length == 2, "整词不按更长数字串的前缀补入");
        enter("2426'426");
        EngineWorker.deliver("常", "厂");
        tap("置顶/长按");
        check(Arrays.asList(Keyboard.shown).equals(Arrays.asList("长按", "长安", "常", "厂")),
                "同码低频词显式置顶后，其他学习词仍在原首选之前");
        tap("隐藏/长按");
        check(!Arrays.asList(Keyboard.shown).contains("长按") && data.count(first) == 0
                && data.count(second) == 4 && Arrays.asList(Keyboard.shown).contains("长安"),
                "隐藏同码置顶词只移除目标词及其计数");
        ime.getSharedPreferences("candidate_pins", 0).edit().clear().apply();
        data.clear();
        for (int count = 0; count < 3; count++) data.add("字\tzi");
        enter("9'4'64");
        EngineWorker.deliver("一", "以");
        choose("字");
        settle();
        check("字".equals(Keyboard.staged) && ime.text.length() == 0 && "64".equals(Keyboard.raw) && data.count("字\tzi") == 3,
                "单字数字前缀越过内部和紧随的分词符，不多吃余码");
        enter("9464");
        EngineWorker.deliver("行", "型");
        tap("音/xing");
        EngineWorker.deliver("行", "型");
        check(Keyboard.allLocked && !Arrays.asList(Keyboard.shown).contains("字"),
                "只匹配前两键的单字不能截断已锁定的四键音节");
        data.clear();
    }

    private static void upgrade() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build/test-output/service"), "legacy-064-");
        Path file = directory.resolve("frequency.bin");
        String other = "完成可没\twan cheng ke mei";
        try (DataOutputStream stream = new DataOutputStream(Files.newOutputStream(file))) {
            stream.writeUTF(WHOLE); stream.writeInt(9);
            stream.writeUTF(other); stream.writeInt(4);
            stream.writeUTF("token"); stream.writeInt(7);
        }
        WordFrequency legacy = new WordFrequency(directory.toFile());
        enter("92624'36453634");
        String[] base = {"完成", "万"};
        FrequencyRanking ranking = new FrequencyRanking(legacy, EngineWorker.request, null,
                Collections.emptyList(), base, Collections.emptySet(), 2);
        check(Arrays.equals(ranking.folded(), new String[]{"完成了没", "完成可没", "完成", "万"}),
                "旧拼音文件未重写就能按异切分数字串命中两个同码词");
        legacy.add(WHOLE);
        FrequencyChecks.drain();
        WordFrequency reopened = new WordFrequency(directory.toFile());
        check(reopened.size() == 3 && reopened.count(WHOLE) == 10 && reopened.count(other) == 4
                && reopened.count("token") == 7 && reopened.entries().stream().filter(entry -> entry.digits.equals("9262436453634")).count() == 2,
                "新版按词音恢复九键码，保留旧计数和英文词");
        FrequencyRanking restored = new FrequencyRanking(reopened, EngineWorker.request, null,
                Collections.emptyList(), base, Collections.emptySet(), 1);
        check(Arrays.equals(restored.folded(), new String[]{"完成了没", "完成可没", "完成", "万"}),
                "迁移写回重启后两个同码词仍按次数居前");
        LearnedPage page = new LearnedPage(reopened.entries(), "wan cheng le mei", 0);
        check(page.rows.size() == 1 && page.rows.get(0).key.equals(WHOLE) && page.rows.get(0).count == 10
                && page.rows.get(0).reading.equals("wan cheng le mei"), "迁移后学习页仍按拼音查找和显示，不混入数字串");
        reopened.delete(page.rows.get(0).key);
        FrequencyChecks.drain();
        WordFrequency deleted = new WordFrequency(directory.toFile());
        check(deleted.size() == 2 && deleted.count(WHOLE) == 0 && deleted.count(other) == 4 && deleted.count("token") == 7,
                "迁移后单删重启不复活，同码其他词和英文次数不丢");
    }
}
