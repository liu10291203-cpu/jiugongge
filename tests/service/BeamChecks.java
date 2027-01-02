package app.jiugong.ime;

import java.io.ByteArrayInputStream;
import java.util.Arrays;
import java.util.Collections;
import static android.text.InputType.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Real JNI paths and the service selection/learning lifecycle, using the worker fixture. */
final class BeamChecks {
    private static final String CODE = "96627426454832654253";
    private static final String SENTENCE = "我马上就到家了";

    static void run() {
        ime = new JiugongService(() -> System.currentTimeMillis() + learningOffset);
        ime.onCreate();
        ime.onCreateInputView();
        var settings = ime.getSharedPreferences("settings", 0);
        // Preserve the original third-slot contract with neural promotion disabled.
        InputSettings.NEURAL.save(settings, false);
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.clear();
        check(InputSettings.BEAM.read(settings), "长句补充候选默认开启");
        InputSettings.BEAM.save(settings, false);
        lookup(CODE);
        String[] old = Keyboard.shown.clone();
        String label = Keyboard.pronunciation;
        check(!EngineWorker.requestedBeam && !Arrays.asList(old).contains(SENTENCE), "关闭后使用原候选");
        BeamSearch.clear(true);
        Composition request = EngineWorker.request;
        ExpandedCandidates empty = ExpandedCandidates.display(null);
        BeamSearch.supplement(request, empty, () -> new ByteArrayInputStream(new byte[]{0,0,1,0,0,0,0,0}));
        check(empty.beamReadings.isEmpty(), "模型截断可退回原列表");
        InputSettings.BEAM.save(settings, true);
        finishLookup();
        check(EngineWorker.requestedBeam && old[0].equals(Keyboard.shown[0]) && old[1].equals(Keyboard.shown[1])
                && SENTENCE.equals(Keyboard.shown[2]) && old[2].equals(Keyboard.shown[3])
                && label.equals(Keyboard.pronunciation), "原前两位和预览不变，第三位补全拼且原候选后移");
        check(data.size() == 0, "展示全拼整句不学习");
        String extra = Keyboard.more.beamPanel.get(1);
        tap("候选切换");
        check(Keyboard.expandedWords.subList(0, 3).equals(Arrays.asList(Keyboard.shown).subList(0, 3))
                && extra.equals(Keyboard.expandedWords.get(3))
                && Collections.frequency(Keyboard.expandedWords, SENTENCE) == 1, "展开前三一致并有更多不重复的束候选");
        tap(Keyboard.expandedItems.get(3).action());
        check(extra.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "展开束候选点选消费全部按键");
        settle();
        data.clear();
        lookup(CODE);
        tap("置顶/" + SENTENCE);
        check(SENTENCE.equals(Keyboard.shown[0]) && "wo'ma'shang'jiu'dao'jia'le".equals(Keyboard.pronunciation),
                "补入整句置顶按实际读音预览");
        lookup(CODE);
        check(SENTENCE.equals(Keyboard.shown[0]), "重查保留已置顶的补充整句");
        tap("置顶/" + SENTENCE);
        check(SENTENCE.equals(Keyboard.shown[2]), "取消置顶恢复第三位");
        tap("词/" + SENTENCE);
        settle();
        check(SENTENCE.contentEquals(ime.text) && Keyboard.raw.isEmpty()
                && data.count(SENTENCE + "\t" + CODE) == 1, "点选补句按整句规则学习一次");
        lookup(CODE);
        check(SENTENCE.equals(Keyboard.shown[0]) && Collections.frequency(Arrays.asList(Keyboard.shown), SENTENCE) == 1,
                "学过的整句仍为首选且不重复");
        tap("空格");
        check(SENTENCE.contentEquals(ime.text), "补入项学成首选后空格上屏");
        settle();
        data.clear();
        lookup(CODE);
        tap("隐藏/" + SENTENCE);
        lookup(CODE);
        tap("候选切换");
        check(!Arrays.asList(Keyboard.shown).contains(SENTENCE) && !Keyboard.expandedWords.contains(SENTENCE),
                "隐藏补充候选后两栏都不回填");
        tap("候选切换");
        lookup("96'" + CODE.substring(2));
        check(!EngineWorker.requestedBeam, "手动分词跳过束搜索");
        lookup(CODE);
        tap("音/wo");
        check(EngineWorker.request.lockedCount() == 1 && !EngineWorker.requestedBeam, "锁音跳过束搜索");
        lookup(CODE.substring(0, 13));
        check(!EngineWorker.requestedBeam, "短串不启用全拼补位");
        enter(CODE);
        tap("空格");
        finishLookup();
        check(old[0].contentEquals(ime.text), "等待补句时按空格仍提交原首选");
        start(TYPE_CLASS_NUMBER);
        int queries = EngineWorker.queries;
        tap("2", "3");
        check(queries == EngineWorker.queries, "直输数字框不请求整句");
        BeamSearch.clear(true);
        data.clear();
        ime.onDestroy();
    }
}
