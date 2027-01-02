package app.jiugong.ime;

import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Real worker replies, one physical key at a time, including the unfinished syllables. */
final class SentenceOrderChecks {
    private static final String READING =
            "dou'bao'shu'ru'fa'de'shou'zi'pai'xu'shi'gen'ju'pin'yin'bian'duo'bian'hua'de";
    private static final String SENTENCE = "豆包输入法的首字排序是根据拼音变多变化的";
    private static int failures;

    private static void expect(boolean ok, String label) {
        if (ok) check(true, label);
        else {
            failures++;
            System.out.println("FAIL " + label + " 得到 " + (Keyboard.shown.length == 0 ? ime.text : Keyboard.shown[0]) + " / " + Keyboard.display);
        }
    }

    private static void follow(String reading, String target, int from, int... checkpoints) {
        fresh();
        String previous = "";
        StringBuilder code = new StringBuilder();
        int syllables = 0;
        for (String part : reading.split("'")) {
            syllables++;
            for (int i = 0; i < part.length(); i++) {
                char key = InitialFallback.keyOf(part.charAt(i));
                code.append(key);
                tap(String.valueOf(key));
                finishLookup();
                String first = Keyboard.shown[0];
                String display = Keyboard.display;
                if (code.length() >= from) {
                    tap("候选切换");
                    CandidatePanel.Item item = Keyboard.expandedItems.get(0);
                    boolean follows = first.length() >= 2 && EngineWorker.request.matchedEnd(first, null) == code.length()
                            && first.equals(item.word) && item.end == code.length() && !previous.equals(display)
                            && ime.text.length() == 0 && code.toString().equals(Keyboard.raw);
                    for (int n : checkpoints) if (syllables == n && i + 1 == part.length())
                        follows &= first.equals(target.substring(0, n));
                    expect(follows, "逐键两栏首选与读音覆盖全码 " + target + " 第" + code.length() + "键");
                    tap("候选切换");
                }
                previous = display;
            }
        }
        tap("空格");
        expect(target.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "逐键整句空格上屏 " + target);
        tap("退格");
        expect(code.toString().equals(Keyboard.raw) && ime.text.length() == 0, "逐键整句撤销恢复原码 " + target);
        ime.onFinishInput();
    }

    static void run() {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        failures = 0;
        // Keep the historical assembled order as a switch-off test. With
        // reranking the homophones 变多 and 超多 compete at key 47.
        var prefs = ime.getSharedPreferences("settings", 0);
        InputSettings.NEURAL.save(prefs, false);
        follow(READING, SENTENCE, 6, 2, 3, 4, 5, 6, 10, 13, 15, 17, 20);
        InputSettings.NEURAL.reset(prefs);
        StringBuilder keys = new StringBuilder();
        for (char letter : READING.replace("'", "").toCharArray())
            keys.append(InitialFallback.keyOf(letter));
        lookup(keys.substring(0, 47));
        String homophone = SENTENCE.substring(0, 15) + "超多";
        tap("候选切换");
        expect(homophone.equals(Keyboard.shown[0]) && homophone.equals(Keyboard.expandedWords.get(0))
                && Keyboard.expandedItems.get(0).end == 47 && Keyboard.pronunciation.endsWith("chao'duo")
                && Arrays.asList(Keyboard.shown).contains(SENTENCE.substring(0, 17)),
                "开启智能排序后同码拼装项可互换，保留原句和上屏范围");
        // The extended full-spelling range now includes the same competition
        // at the end. Feed the suffix incrementally, as on the device.
        tap("候选切换");
        for (int i = 47; i < keys.length(); i++) {
            tap(String.valueOf(keys.charAt(i)));
            finishLookup();
        }
        String winner = homophone + SENTENCE.substring(17);
        tap("候选切换");
        expect(winner.equals(Keyboard.shown[0]) && winner.equals(Keyboard.expandedWords.get(0))
                && Keyboard.expandedItems.get(0).end == keys.length()
                && READING.replace("bian'duo", "chao'duo").equals(Keyboard.pronunciation)
                && Arrays.asList(Keyboard.shown).contains(SENTENCE),
                "长句上限整句继续竞争，保留原句和胜者完整预览");
        tap("候选切换", "空格");
        expect(winner.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "开启智能排序后完整长句仍可空格上屏");
        ime.onFinishInput();
        follow("wo'men'jin'tian'qu'shang'hai", "我们今天去上海", 5, 2, 4, 5, 7);
        for (String row : new String[]{"636446 能够", "466446 公共", "4664466 公共", "9664466 总共",
                "74446 时候", "28744587426 不识庐山", "287445874269436 不识庐山真"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            boolean folded = p[1].equals(Keyboard.shown[0]);
            tap("候选切换");
            expect(folded && p[1].equals(Keyboard.expandedWords.get(0))
                    && Keyboard.expandedItems.get(0).end == p[0].length(), "长词或末音补全两栏首选 " + row);
        }
        for (String code : new String[]{"7426442", "536346", "426346"}) {
            lookup(code);
            String first = Keyboard.shown[0];
            expect(first.length() > 1 && EngineWorker.request.matchedEnd(first, null) == code.length(),
                    "英文补全不盖住已解出的整句 " + code);
        }
        InputSettings.ENGLISH.save(ime.getSharedPreferences("settings", 0), false);
        lookup("368226748");
        expect("豆包输".equals(Keyboard.shown[0]) && "dou'bao'shu".equals(Keyboard.display),
                "关闭英文也保留长词前缀和正确音节");
        tap("置顶/豆瓣");
        expect("豆瓣".equals(Keyboard.shown[0]), "长词前缀不覆盖原置顶");
        WordFrequency data = WordFrequency.get(ime.getNoBackupFilesDir());
        data.add("都\tdou");
        lookup("3682267487832");
        tap("候选切换");
        expect("都".equals(Keyboard.shown[0]) && "豆包输入法".equals(Keyboard.shown[1])
                && "展开词/3/都".equals(Keyboard.expandedItems.get(0).action())
                && "展开词/13/豆包输入法".equals(Keyboard.expandedItems.get(1).action()),
                "长串保留已学单字前缀优先，整词紧随且消费范围各自独立");
        tap("候选切换", "置顶/豆瓣");
        expect(Arrays.asList(Keyboard.shown).subList(0, 3).equals(List.of("豆瓣", "都", "豆包输入法")),
                "长串置顶、已学、默认整词按原规则排列");
        ime.onDestroy();
        if (failures > 0) throw new AssertionError("长码首选失败 " + failures);
    }
}
