package app.jiugong.ime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static app.jiugong.ime.ServiceTest.*;

/** Focused checks for candidate forgetting, re-learning and staged sentence commits. */
final class Build074aTest {
    private static int passed;

    private static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + name);
    }

    private static void wordRows() throws Exception {
        Path directory = Files.createTempDirectory(Path.of("build/test-output/service"), "forget-word-");
        WordFrequency data = new WordFrequency(directory.toFile());
        data.add("长乐\tzhang yue");
        data.add("长乐\t2426453");
        data.add("长乐路\t242645358");
        data.learn(null, "长乐\tchang le", 2, true, "长乐", "机场", 3);
        data.learn(null, null, 2, true, "去", "长乐", 3);
        data.correct("2426453", "长乐", true);
        check(data.hasLearning("长乐") && data.hasLearning("机场") && data.hasLearning("去"),
                "只有搭配记录时也能从前后两端找到学习记录");
        check(data.forgetWord("长乐").size() == 6 && !data.hasLearning("长乐")
                && !data.hasLearning("机场") && !data.hasLearning("去"),
                "忘记同词异读、整句、造词草稿、双向搭配和误选降权");
        check(data.size() == 1 && data.hasLearning("长乐路"), "忘记短词不误删包含它的另一条整句");
        byte[] bytes = data.serialize(true, 5, 3);
        data.clear();
        data.deserialize(bytes);
        check(data.count("长乐路\t242645358") == 1 && !data.hasLearning("长乐"),
                "删除后再导出和恢复学习分区不复活旧记录");
        data.learn(null, "长乐\tchang le", 2, true, "长乐", "机场", 1);
        check(data.count("长乐\tchang le") == 1 && data.hasLearning("机场"),
                "忘记后十分钟内仍能重学造词和搭配");
        check(!data.hasLearning("没有记录") && data.forgetWord("没有记录").isEmpty(),
                "无记录的词不提供忘记操作");
    }

    private static void serviceReranks() throws Exception {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.getAssets().withoutEnglishDictionary = true;
        ime.onCreate();
        ime.onCreateInputView();
        InputSettings.LEARNING.save(ime.getSharedPreferences("settings", 0), true);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.clear();
        data.add("时\tshi");
        fresh();
        tap("7", "4", "4", "音/shi");
        EngineWorker.deliver("是", "事", "市", "时");
        check(Keyboard.dispatch.canForget("时") && !Keyboard.dispatch.canForget("市")
                && Arrays.asList(Keyboard.shown).indexOf("时") == 1, "学习词从第四升至第二，仅有记录的词可忘记");
        tap("忘记/时");
        check(!Keyboard.dispatch.canForget("时") && Arrays.asList(Keyboard.shown).indexOf("时") == 3,
                "折叠候选忘记后原地回到第四位");
        tap("词/时");
        settle();
        check(data.count("时\tshi") == 1, "忘记后同码再选可重新学习");
        fresh();
        tap("7", "4", "4", "音/shi");
        EngineWorker.deliver("是", "事", "市", "时");
        tap("候选切换");
        check(Keyboard.box.expanded() && Keyboard.expandedWords.indexOf("时") == 1,
                "重新学习后展开面板同步提权");
        tap("忘记/时");
        check(Keyboard.box.expanded() && Keyboard.expandedWords.indexOf("时") == 3
                && !data.hasLearning("时"), "展开面板忘记后保持展开并立即重排");
        data.add("时\tshi");
        tap("置顶/时", "忘记/时");
        check("时".equals(Keyboard.shown[0]) && !data.hasLearning("时"), "忘记学习保留手动置顶");
        ime.onDestroy();
    }

    private static void stagedSentence() {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.getAssets().withoutEnglishDictionary = true;
        ime.onCreate();
        ime.onCreateInputView();
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.clear();
        fresh();
        int commits = ime.commitAttempts;
        tap("6", "4", "分词", "4", "2", "6", "分词", "6", "4");
        EngineWorker.deliver("你");
        tap("词/你");
        EngineWorker.deliver("好");
        tap("词/好");
        settle();
        check("你好".equals(Keyboard.staged) && "64".equals(Keyboard.raw)
                && ime.commitAttempts == commits && data.size() == 0,
                "三段选两段仍有余码，不请求上屏也不学习");
        tap("退格");
        check("你".equals(Keyboard.staged) && "426'64".equals(Keyboard.raw)
                && ime.commitAttempts == commits, "余码未耗尽时退格只撤销最近一段并恢复分词");
        EngineWorker.deliver("好", "郝");
        tap("词/郝");
        EngineWorker.deliver("你");
        tap("词/你");
        check("你郝你".contentEquals(ime.text) && ime.commitAttempts == commits + 1
                && Keyboard.raw.isEmpty() && Keyboard.staged.isEmpty(), "重选后末段一经点选，整句立即一次上屏");
        settle();
        check(data.size() == 1 && data.count("你郝你\t6442664") == 1,
                "退段重选后只按最终整句与全部按键学一次");
        ime.onDestroy();
    }

    public static void main(String[] args) throws Exception {
        wordRows();
        serviceReranks();
        stagedSentence();
        System.out.println("Build074aTest passed=" + passed);
    }
}
