package app.jiugong.ime;

import java.util.*;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.lookup;

/** Empty history, real dictionary, same callbacks as a keyboard lookup. */
final class DefaultOrderChecks {
    private static int failures;
    private static void expect(boolean ok, String label) {
        if (ok) check(true, label);
        else {
            System.out.println("FAIL " + label);
            failures++;
        }
    }

    private static boolean before(List<String> words, String a, String b) {
        return words.contains(a) && words.indexOf(a) < words.indexOf(b);
    }

    static void run() {
        ime = new JiugongService();
        ime.onCreate();
        ime.onCreateInputView();
        failures = 0;
        for (String row : new String[]{"64 ni mi", "426 hao gao gan han", "94 yi xi zi",
                "24 bi ai ci", "746 qin pin qi si ri pi", "744 shi qi si ri pi", "26 an bo ao"}) {
            String[] parts = row.split(" ");
            lookup(parts[0]);
            List<String> sounds = Arrays.asList(parts).subList(1, parts.length);
            expect(Keyboard.syllables.subList(0, sounds.size()).equals(sounds), "同长音按音节总频 " + row);
        }
        for (String row : new String[]{"64 米 呢", "34 地 的", "68 偶 区", "43 喝 咯", "62 拿 么",
                "73 热 resources", "76 破 position", "84 提 the", "683 虐 over", "686 诺 number",
                "26 不能 common", "96 我们 world", "348 地图 铥", "843 the 贴", "8378 test 特区"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            boolean tooLong = WordFrequency.isEnglish(p[2]) && p[2].length() > p[0].length() + (p[0].length() == 2 ? 1 : 2);
            List<String> folded = Arrays.asList(Keyboard.shown);
            tap("候选切换");
            if (tooLong) {
                expect(folded.contains(p[1]) && Keyboard.expandedWords.contains(p[1])
                        && !folded.contains(p[2]) && !Keyboard.expandedWords.contains(p[2]), "两栏保留中文并去掉长补全 " + row);
            } else {
                expect(before(folded,p[1],p[2]) && before(Keyboard.expandedWords,p[1],p[2]), "默认两栏先后 " + row);
            }
        }
        for (String row : new String[]{"76 破", "536 肯", "784 岁", "643 咩", "826 谈", "683 虐",
                "782 去啊", "232 阿达", "262 阿妈"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            expect(p[1].equals(Keyboard.shown[0]), "完整读音首选不被简拼或英文补全挤走 " + row);
        }
        lookup("64");
        expect("你".equals(Keyboard.shown[0]) && "ni".equals(Keyboard.display), "默认 64 保留首选与读音");
        lookup("644");
        expect("你好".equals(Keyboard.shown[0]), "无完整音时保留混拼你好");
        for (String row : new String[]{"376 打破", "672 哪怕", "678 纳入"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            expect(p[1].equals(Keyboard.shown[0]), "三键临时组句不压常用简拼 " + row);
        }
        lookup("64426");
        expect("你好".equals(Keyboard.shown[0]) && before(Arrays.asList(Keyboard.shown),"米高","米"),
                "全拼整词早于只吃前段的单字");
        InputSettings.ENGLISH.save(ime.getSharedPreferences("settings",0), false);
        for (String row : new String[]{"426 高 广播", "744 事 似乎", "348 地图 铥"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            expect(before(Arrays.asList(Keyboard.shown),p[1],p[2]), "纯中文单字与简拼 " + row);
        }
        for (String row : new String[]{"64 米 拟", "426 高 浩", "94 系 亿", "43 个 河", "68 女 呕"}) {
            String[] p = row.split(" ");
            lookup(p[0]);
            tap("候选切换");
            expect(before(Keyboard.expandedWords, p[1], p[2]), "展开跨音同码 " + row);
        }
        if (failures > 0) throw new AssertionError("默认候选失败 " + failures);
    }
}
