package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.stream.*;

public final class EngineTest {
    static int count;
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        System.out.println("PASS " + name);
        count++;
    }

    private static Map<String, byte[]> snapshot(Path root) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path p : paths.filter(Files::isRegularFile).collect(Collectors.toList()))
                files.put(root.relativize(p).toString(), Files.readAllBytes(p));
        }
        return files;
    }

    static void type(Composition c, String keys) {
        c.clear();
        for (char key : keys.toCharArray()) {
            if (!(key == '\'' ? c.separate() : c.push(key))) throw new AssertionError(keys);
        }
    }

    private static List<String> strip(String head) {
        return Arrays.asList(head.split(" "));
    }

    private static void stripGrades(Composition c) {
        type(c, "5");
        check(c.stripOptions().equals(strip("j k l 5 J K L")), "5 键左列只显示 j k l 5 J K L");
        for (String hidden : Arrays.asList("hm", "ng")) {
            String keys = c.digitsFor(hidden);
            type(c, keys + "426");
            check(!c.stripOptions().contains(hidden) && c.options().contains(hidden)
                    && c.expansionOptions().contains(hidden), "较长串左列隐藏 " + hidden + "，解码与补查保留");
            type(c, "24" + keys);
            check(c.lock("ai") && !c.stripOptions().contains(hidden) && c.lock(hidden)
                    && c.stripOptions().equals(Arrays.asList("ai", hidden)), "前段锁音后隐藏 " + hidden + "，全锁仍可按原位解锁");
        }
        for (String[] sample : new String[][]{
                {"46", "g h i 4 G H I"}, {"9434", "zhe xie yi xi zi zhei w x y z 9 W X Y Z"},
                {"534", "lei le ke kei j k l 5 J K L"}, {"834", "te tei t u v 8 T U V"},
                {"56", "lo j k l 5 J K L"}, {"334", "fei dei de d e f 3 D E F"},
                {"934", "wei zei ye ze w x y z 9 W X Y Z"}, {"7434", "shei qie she pie qi si ri pi p q r s 7 P Q R S"},
                {"96", "wo yo w x y z 9 W X Y Z"}, {"342", "dia di ei d e f 3 D E F"}}) {
            type(c, sample[0]);
            check(c.stripOptions().equals(strip(sample[1])), sample[0] + " 左列按指定分级，字母和数字各一次");
        }
        type(c, "2446");
        check(!c.lock("0") && !c.lock("1") && !c.lock("4") && !c.lock("22") && c.lockedCount() == 0
                && "2446".equals(c.input()), "拒绝非当前键数字和多位数字");
        check(c.lock("2") && "2'446".equals(c.input()) && c.stripOptions().equals(strip("g h i 4 G H I"))
                && !c.lock("2") && c.lock("4")
                && "2'4'46".equals(c.input()) && !c.stripOptions().contains("hm"), "本键数字锁逐位消费，剩余音节仍分级");
        check(c.backspace() && "2'446".equals(c.input()) && c.backspace() && "2446".equals(c.input()),
                "数字锁退格逐位恢复原键");
        type(c, "2'64");
        check(c.lock("2") && "2'64".equals(c.input()) && c.matchedEnd("你", null) == 4
                && c.stripOptions().equals(strip("ni mi m n o 6 M N O")), "数字锁跨分词符仅占一键，候选按原偏移消费");
        c.clear();
    }

    private static void stripChoices(Composition c) {
        type(c, "644262");
        check(c.lock("ni") && c.lock("hao") && "ni'hao'a".equals(c.display()),
                "锁完 ni、hao 后，末段一键显示 a");
        List<String> letters = strip("a b c 2 A B C");
        List<String> matched = strip("bi ai ci a b c 2 A B C");
        check(c.stripOptions().equals(letters), "ni'hao'a 剩 2，左列为小写、本键数字、大写");
        check(c.lockLetter("B") && c.fullyLocked() && "ni'hao'B".equals(c.input())
                && c.unlockFrom(2) && "ni'hao'2".equals(c.input()) && c.stripOptions().equals(letters),
                "锁定末段字母再解锁，恢复单键字母、数字");
        check(c.push('4') && c.stripOptions().equals(matched), "锁定前两段后仅按剩余 24 列出音节");
        check(c.lock("bi") && c.stripOptions().equals(Arrays.asList("ni", "hao", "bi"))
                && c.unlockFrom(2) && c.stripOptions().equals(matched), "全锁保留原顺序，解锁末段恢复 24 左列");
        type(c, "24");
        check(c.backspace() && "2".equals(c.input()) && c.stripOptions().equals(letters),
                "无锁的 24 删回 2，立即移除 ai、bi、ci");
        type(c, "2'4");
        check(c.stripOptions().equals(letters) && !c.options().contains("ai")
                && !c.lock("ai") && "2'4".equals(c.input()), "分词符后的 4 不能补全前段 2");
        type(c, "2");
        check(c.select('i', c.display()) && c.stripOptions().equals(letters)
                && !c.lock("bi") && "2'i".equals(c.input()), "后续已锁 i 不能补全前段 2");
        type(c, "42'6");
        check(!c.stripOptions().contains("hao") && !c.lock("hao"), "两位段不借分词符后的键补全");
        type(c, "64");
        List<String> choices64 = strip("ni mi m n o 6 M N O");
        check(c.stripOptions().equals(choices64), "64 左列为 ni、mi、小写、本键数字、大写");
        check(c.options().contains("ng") && c.expansionOptions().contains("ng") && c.lock("ng"),
                "隐藏 ng 不影响引擎选项、补查和锁音");
        type(c, "64426");
        check(!c.stripOptions().contains("ng") && c.stripOptions().contains("ni"), "较长输入的 64 前缀也隐藏 ng");
        type(c, "2464");
        check(c.lock("ai") && c.stripOptions().equals(choices64), "前段锁音后剩余 64 使用相同左列");
        for (String[] sample : new String[][]{
                {"744", "shi qi si ri pi p q r s 7 P Q R S"},
                {"746", "qin pin qi si ri pi p q r s 7 P Q R S"},
                {"24", "bi ai ci a b c 2 A B C"}}) {
            type(c, sample[0]);
            check(c.stripOptions().equals(strip(sample[1])),
                    sample[0] + " 左列完整顺序，不含需补键的音节");
        }
        c.clear();
    }

    private static void syllableChoices(Composition c, Path root) throws IOException {
        Set<String> allowed = new HashSet<>();
        for (String line : Files.readAllLines(root.resolve("spellings.tsv"))) {
            String[] fields = line.split("\t");
            String keys = fields[0], syllable = fields[1];
            for (int n = 1; n <= keys.length(); n++) {
                type(c, keys.substring(0, n));
                boolean visible = n == keys.length() && !"ng".equals(syllable) && !"hm".equals(syllable);
                List<String> strip = c.stripOptions();
                if (strip.stream().filter(Composition::isStripDigit).count() != 1
                        || !strip.contains(keys.substring(0, 1)) || strip.contains(syllable) != visible
                        || !c.options().contains(syllable) || !c.expansionOptions().contains(syllable) || !c.lock(syllable))
                    throw new AssertionError("左列或锁定错误 " + syllable + " " + keys.substring(0, n));
            }
            allowed.add(syllable);
        }
        check(allowed.size() == 415 && allowed.containsAll(Arrays.asList("dei","gei","kei","tei","zei","shei","zhei",
                "bei","fei","hei","lei","mei","nei","pei","wei","dia","fiao","hm","m","n","ng","lo","yo")),
                "415 音节均可补查和锁定，左列只隐藏 hm、ng 和需补键的音节");
        for (String[] sample : new String[][]{{"9434", "zhei"}, {"334", "dei"}, {"534", "kei"},
                {"834", "tei"}, {"934", "zei"}, {"7434", "shei"}, {"342", "dia"},
                {"46", "hm"}, {"64", "ng"}, {"56", "lo"}, {"96", "yo"}}) {
            type(c, sample[0]);
            List<String> choices = c.options();
            int low = choices.indexOf(sample[1]);
            check(low >= 0 && choices.subList(low, choices.size()).stream().allMatch(v ->
                    Arrays.asList("zhei", "dei", "kei", "tei", "zei", "shei", "dia", "hm", "ng", "lo", "yo").contains(v)),
                    sample[1] + " 引擎补查保留原优先级");
        }
        for (String[] sample : new String[][]{{"334","得"}, {"434","给"}, {"534","尅"}, {"834","忒"},
                {"934","贼"}, {"7434","谁"}, {"9434","这"}}) {
            String keys = sample[0], word = sample[1];
            type(c, keys);
            String[] raw = Rime.lookup(c.input());
            List<String> words = Arrays.asList(c.filterCandidates(raw));
            check(Arrays.asList(raw).contains(word) && c.options().size() > 0,
                    keys + " 左列 " + c.options() + "，原始候选含 " + word);
            if (word.equals("尅")) {
                check(Arrays.asList(raw).contains("剋") && !words.contains("剋") && !words.contains("尅")
                        && words.get(0).equals("类"), "534 原始含尅、剋，按固定字表筛选，首选类");
            } else {
                check(words.contains(word), keys + " 筛后 " + word + " 排名 " + (words.indexOf(word) + 1));
            }
            String[] states = {"等待", "首选", "指定字"};
            String[] readings = {c.display(), c.display(words.toArray(new String[0])), c.display(new String[]{word})};
            for (int index = 0; index < states.length; index++)
                check(!readings[index].contains("·"), keys + states[index] + " 顶部恢复真实读音 " + readings[index]);
            check(c.separate() && c.options().size() > 0, keys + " 等待、首选、指定字顶部与手动分词保留合音音节");
        }
        for (String[] sample : new String[][]{{"943","zhe","这"}, {"7484","shui","谁"}, {"33","de","得"},
                {"83","te","忒"}, {"53","ke","克"}, {"54'98","ji'yu","给予"}}) {
            type(c, sample[0]);
            for (String part : sample[1].split("'")) if (!c.lock(part)) throw new AssertionError(part);
            check(Arrays.asList(c.filterCandidates(Rime.lookup(c.input()))).contains(sample[2])
                    && sample[1].equals(c.display(new String[]{sample[2]})), sample[1] + " 锁定后仍可选 " + sample[2]);
        }
        type(c, "434'64");
        String[] words = c.filterCandidates(Rime.lookup(c.input()));
        check("给你".equals(words[0]) && "gei'ni".equals(c.display(words)) && "64".equals(c.consumeCandidate("给")),
                "顶部显示给的真实读音，部分上屏仍消耗实际按键和分词符");
        type(c, "64'434'64");
        check(c.lock("ni") && "ni'gei'ni".equals(c.display(new String[]{"你给你"}))
                && "64".equals(c.consumeCandidate("你给")), "已锁前缀和后续音节不受中间合音读音影响");
        c.clear();
    }

    private static void letterLocks(Composition c) {
        type(c, "746");
        List<String> engine = Arrays.asList("qin", "pin", "qi", "si", "ri", "pi", "qing", "shou", "ping", "qiong");
        c.stripOptions();
        check(engine.equals(c.expansionOptions()) && "qin".equals(c.display()),
                "左列隐藏补全后保留引擎补查次序和临时预览");
        for (char key = '2'; key <= '9'; key++) {
            type(c, String.valueOf(key));
            String letters = InitialFallback.letters(key);
            List<String> choices = c.stripOptions();
            check(choices.equals(Arrays.asList((letters + key + letters.toUpperCase(Locale.ROOT)).split(""))),
                    key + " 单键左列小写、本键数字、大写各一次");
            for (char ch : letters.toUpperCase(Locale.ROOT).toCharArray()) {
                String upper = String.valueOf(ch);
                if (!c.lockLetter(upper) || !c.fullyLocked() || !upper.equals(c.input())
                        || !c.unlockFrom(0) || !String.valueOf(key).equals(c.input()))
                    throw new AssertionError("大写字母锁定或解锁失败 " + upper);
            }
        }
        for (char ch = 'a'; ch <= 'z'; ch++) {
            c.clear();
            String letter = String.valueOf(ch);
            check(c.select(ch, "") && c.state() == Composition.State.PINYIN && c.fullyLocked()
                    && c.input().equals(letter) && c.options().equals(Collections.singletonList(letter))
                    && c.display(c.filterCandidates(Rime.lookup(c.input()))).equals(letter)
                    && c.unlockFrom(0) && c.input().equals(String.valueOf(InitialFallback.keyOf(ch))),
                    "真实 Rime 单字母锁、顶部和原键解锁 " + letter);
        }
        type(c, "64");
        c.select('l', c.display());
        Composition snapshot = new Composition(c);
        String[] words = snapshot.filterCandidates(Rime.lookup(snapshot.input()));
        check("64'l".equals(snapshot.input()) && snapshot.lockedCount() == 1
                && Arrays.asList(words).contains("你来") && "ni'l".equals(snapshot.display(new String[]{"你来"}))
                && snapshot.matchedEnd("你来", null) == 3 && snapshot.matchedEnd("你看", null) < 0,
                "保留前面模糊数字，两段实际查词和尾字母约束");
        check("l".equals(snapshot.consumeCandidate("你")) && snapshot.fullyLocked()
                && snapshot.options().equals(Collections.singletonList("l"))
                && snapshot.filterCandidates(Rime.lookup(snapshot.input())).length > 0
                && "64'l".equals(c.input()), "部分消费重定位，查询副本隔离");
        check(c.lock("ni") && c.fullyLocked() && "ni'l".equals(c.input())
                && Arrays.asList(c.filterCandidates(Rime.lookup(c.input()))).contains("你来")
                && c.consumeCandidate("你来").isEmpty(), "左列补齐前缀后合并字母锁，整词消费");
        type(c, "64'");
        c.select('l', c.display());
        c.select('n', c.display());
        c.separate();
        check("64'l'n'".equals(c.input()) && c.lockedCount() == 2 && c.lock("ni")
                && c.options().equals(Arrays.asList("ni","l","n")) && "ni'l'n'".equals(c.display()),
                "已有边界和连续字母锁不重复分词");
        type(c, "64");
        c.select('l', c.display());
        c.push('6');
        c.push('4');
        check(c.reselect(2, "ni'l'ni") && "ni'l'64".equals(c.input()) && c.lockedCount() == 2,
                "跨过单字母锁重选后段不重锁或丢失原字母");
        type(c, "64");
        c.select('l', c.display());
        c.push('6');
        check(!c.reselect(3, "ni'l'bad'ni") && "64'l'6".equals(c.input()) && c.lockedCount() == 1,
                "失效改音回滚保留未连接的字母锁");
        type(c, "5".repeat(96));
        check(!c.select('l', c.display()) && c.select('K', c.display()) && c.input().length() == 96
                && !c.push('5') && !c.select('L', c.display()) && c.select('5', c.display())
                && c.input().length() == 96 && !c.select('5', c.display()) && c.select('N', c.display())
                && c.input().matches("K{96}"), "96 位上限拒绝追加但允许等长转换，拒绝不改记忆");
        c.clear();
    }

    private static void sequentialLocks(Composition c) {
        String digits = "942692494343";
        type(c, digits);
        String[] raw = Rime.lookup(c.input());
        check(c.lockedCount() == 0 && !c.fullyLocked() && c.options().contains("xian")
                && "现在这个".equals(raw[0]) && "xian'zai'zhe'ge".equals(c.display(raw)),
                digits + " 未点选首选现在这个，默认无高亮");
        String[] syllables = {"xian", "zai", "zhe", "ge"};
        String[] inputs = {"xian'92494343", "xian'zai'94343", "xian'zai'zhe'43", "xian'zai'zhe'ge"};
        for (int i = 0; i < syllables.length; ++i) {
            check(c.lock(syllables[i]) && inputs[i].equals(c.input())
                    && c.lockedCount() == i + 1 && c.fullyLocked() == (i == 3)
                    && (i == 3 ? c.options().equals(Arrays.asList(syllables)) : c.options().contains(syllables[i + 1])),
                    "锁定 " + inputs[i] + " 左列 " + c.options());
            String[] words = c.filterCandidates(Rime.lookup(c.input()));
            check(words.length > 0 && "现在这个".equals(words[0]) && "xian'zai'zhe'ge".equals(c.display(words))
                    && c.groups(words).keySet().equals(Collections.singleton("xian"))
                    && Arrays.asList(words).containsAll(Arrays.asList("现在", "现")),
                    inputs[i] + " 首选现在这个，保留短候选，全部可核对为 xian 开头，共 " + words.length + " 项");
            if (i == 0) check(c.options().contains("wai") && !c.options().contains("cai"), "924 对应 zai、wai，cai 为 224");
            if (i == 1) {
                Composition alternate = new Composition(c);
                check(c.options().equals(Arrays.asList("zhe","xie","yi","xi","zi","zhei"))
                        && alternate.lock("zhei") && "xian'zai'zhei'3".equals(alternate.input()),
                        "第三音节标准音节优先，末项 zhei 仍能锁定");
            }
        }
        check(!c.lock("ge") && !c.unlockFrom(-1) && !c.unlockFrom(4)
                && c.options().equals(Arrays.asList(syllables)), "全锁不追加、无效下标不改状态");
        check(Arrays.equals(c.filterCandidates(new String[]{"现在这个", "小", "现有", "先走", "现在写个",
                "现在这件", "现", "现在", "?"}), new String[]{"现在这个", "现", "现在", "?"}),
                "校验整词及组句的第一至第四个锁定读音，短词和未知读音保留");
        check(c.display(new String[]{"现"}).equals(inputs[3]) && c.display(new String[]{"?"}).equals(inputs[3]),
                "短首选或读音未知时也完整显示已锁定串");
        check(c.unlockFrom(1) && c.lockedCount() == 1 && inputs[0].equals(c.input())
                && c.options().contains("zai") && !c.fullyLocked(), "点已锁定 zai 撤销第二音节及以后");
        check(c.lock("zai") && c.lock("zhe") && c.lock("ge"), "解除后可逐项重选");
        for (int i = 3; i >= 0; --i) {
            String expected = i == 0 ? digits : inputs[i - 1];
            check(c.backspace() && expected.equals(c.input()) && c.lockedCount() == i,
                    "逐级退格至 " + expected);
        }
        check(c.backspace() && "94269249434".equals(c.input()), "解锁完成才删数字");
        type(c, digits);
        check(c.lock("xian") && c.lock("zai") && "94343".equals(c.consumeCandidate("现在"))
                && c.lockedCount() == 0 && c.options().contains("zhe")
                && "zhe'ge".equals(c.display(c.filterCandidates(Rime.lookup(c.input())))),
                "锁 xian zai 选现在，剩余 94343 无锁且顶部 zhe'ge");
        type(c, digits);
        check(c.lock("xian") && c.lock("zai") && "zai'94343".equals(c.consumeCandidate("现"))
                && c.lockedCount() == 1 && c.options().contains("zhe")
                && "zai'zhe'ge".equals(c.display(c.filterCandidates(Rime.lookup(c.input())))),
                "锁 xian zai 选现，保留并前移 zai");
        type(c, digits);
        check(c.lock("xian") && "92494343".equals(c.consumeCandidate("现"))
                && c.lockedCount() == 0 && c.options().contains("zai")
                && "zai'zhe'ge".equals(c.display(Rime.lookup(c.input()))), "只锁 xian 选现，未选的 zai 不自动锁定");
        type(c, "94");
        check(c.lock("xian") && c.fullyLocked() && c.options().equals(Collections.singletonList("xian"))
                && "xian".equals(c.input()), "94 补全 xian 即全锁");
        check(c.push('9') && c.push('2') && c.push('4') && "xian'924".equals(c.input()) && !c.fullyLocked()
                && c.options().contains("zai") && c.lock("zai") && c.separate() && c.fullyLocked()
                && "xian'zai'".equals(c.input()) && c.options().equals(Arrays.asList("xian","zai")),
                "补全后继续输入保留锁定，仅剩分词符时仍全锁");
        check(c.push('9') && c.push('4') && c.lock("zhe") && "xian'zai'zhe".equals(c.input())
                && "zai'zhe".equals(c.consumeCandidate("现")) && c.fullyLocked()
                && "zhe".equals(c.consumeCandidate("在")) && c.fullyLocked()
                && c.backspace() && "94".equals(c.input()), "跨分词部分上屏，前后补全锁定各只占实际两位");
        type(c, "943'943");
        check(c.lock("xie") && c.lock("xie") && c.fullyLocked() && c.unlockFrom(1)
                && "xie'943".equals(c.input()) && c.options().contains("xie"), "重复音节按位置解除第二个");
        type(c, "9426'924");
        check(c.lock("xian") && c.lock("zai") && c.separate() && "zai'".equals(c.consumeCandidate("现"))
                && c.fullyLocked(), "显式边界和尾部分词符随未消耗锁定保留");
        for (int i = 0; i < 93; ++i) if (!c.push('4')) throw new AssertionError("early digit limit");
        check(!c.push('4') && c.unlockFrom(0) && !c.push('4') && c.backspace() && c.push('4') && !c.push('4'),
                "部分上屏后仅计剩余数字，96 位上限不会因解锁或分词符改变");
        c.clear();
        check(c.lockedCount() == 0 && c.empty() && c.options().isEmpty(), "清空移除全部数字和锁定");
    }

    private static void simplifiedCandidates(Composition c) {
        c.clear();
        for (String[] pair : new String[][]{{"給","给"}, {"溼","湿"}, {"這","这"}, {"攜","携"}, {"獻","献"}, {"憲","宪"},
                {"餡","馅"}, {"銜","衔"}, {"嫻","娴"}}) {
            check(!c.commonHan(pair[0]) && c.commonHan(pair[1])
                    && Arrays.equals(c.filterCandidates(pair), new String[]{pair[1]})
                    && Arrays.equals(c.filterCandidates(new String[]{pair[0]}), new String[]{pair[1]}),
                    "排除 " + pair[0] + " 保留 " + pair[1]);
        }
        check(!c.commonHan("〇㳇") && !c.commonHan("𠀀") && !c.commonHan("黒") && c.commonHan("🙂"),
                "固定范围外汉字过滤，非汉字符号放行");
        String[] common = {"给湿这携献宪馅衔娴","现在这个","参考这个","拼音","你好","西安","海鸥核问题","协纤",
                "嗯哦啊呢吗哇吧呀啦哈咋啥嘛哪能得的地了你们我他她它爱微信支付宝电脑手机安卓九宫格输入法简体中文选词删除键导航栏"};
        check(Arrays.equals(common, c.filterCandidates(common)), "常用简体和回归样例在表内、保序");
        check(Arrays.equals(c.filterCandidates(new String[]{"这", "未知🙂", "這🙂"}), new String[]{"这", "未知🙂"}),
                "只筛汉字，未收录的读音及非汉字符号保留");
        check(Arrays.equals(c.filterCandidates(new String[]{"现在這个","现在这个","这歌","攜带","参考这个"}),
                new String[]{"现在这个","这歌","参考这个"}), "含繁体的整条删除，其他整句相对顺序不变");
        check(Arrays.equals(c.filterCandidates(new String[]{"這","攜"}),new String[]{"这"})
                && Arrays.equals(c.filterCandidates(new String[]{"給","溼"}),new String[]{"给"})
                && Arrays.equals(c.filterCandidates(new String[]{"尅"}),new String[]{"尅"})
                && c.filterCandidates(new String[0]).length == 0, "筛空时禁用字转对应简体，其他生僻字保留原首选，空输入不造词");
        for (String[] sample : new String[][]{{"94343","zhe'ge","这","这个"}, {"9426","xian","献","宪","馅","衔","娴"},
                {"943","xie","携","协"}}) {
            type(c, sample[0]);
            for (String syllable : sample[1].split("'")) if (!c.lock(syllable)) throw new AssertionError(syllable);
            String[] raw = Rime.lookup(c.input());
            List<String> words = Arrays.asList(c.filterCandidates(raw));
            check(words.size() > 0 && words.containsAll(Arrays.asList(sample).subList(2, sample.length))
                    && words.stream().noneMatch(w -> w.matches(".*[這攜獻憲餡銜嫻].*"))
                    && (!sample[1].equals("zhe'ge") || Arrays.asList(raw).contains("這")),
                    sample[1] + " 实查 " + raw.length + " → " + words.size() + " " + words);
        }
        c.clear();
    }

    private static void multiSplit(Composition c) {
        type(c, "43464");
        String[] primary = c.filterCandidates(Rime.lookup(c.input()));
        String[] before = primary.clone();
        List<String> calls = new ArrayList<>();
        ExpandedCandidates more = ExpandedCandidates.query(c, primary, input -> {
            calls.add(input);
            return Rime.lookup(input);
        });
        check(calls.equals(Arrays.asList("gei'64", "hei'64", "he'464", "ge'464"))
                && c.input().equals("43464") && c.lockedCount() == 0, "43464 原串后逐个查左列，保留全部剩余数字 " + calls);
        List<String> flat = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
        int fallbackStart = 0;
        while (fallbackStart < flat.size() && c.commonHan(flat.get(fallbackStart))) fallbackStart++;
        List<String> groups = new ArrayList<>(c.options());
        groups.add(""); // g'ding does not belong to a fully spelled first syllable.
        check(new ArrayList<>(more.groups.keySet()).equals(groups)
                && more.groups.get("").contains("规定") && c.isInitialWord("规定")
                && more.groups.get("gei").containsAll(Arrays.asList("给你","给"))
                && more.groups.get("hei").containsAll(Arrays.asList("黑你","黑"))
                && more.groups.get("he").contains("和") && more.groups.get("ge").contains("个")
                && flat.size() > 4 * primary.length && new HashSet<>(flat).size() == flat.size()
                && fallbackStart > 0 && flat.subList(0, fallbackStart).stream().allMatch(c::commonHan)
                && flat.subList(fallbackStart, flat.size()).stream().noneMatch(c::commonHan)
                && flat.size() - fallbackStart == 20 && flat.size() <= 200
                && !flat.subList(0, fallbackStart).contains("給") && !flat.subList(0, fallbackStart).contains("溼"),
                "43464 常规候选 " + fallbackStart + " 项，兜底 20 项，组序 " + more.groups.keySet());
        check(Arrays.equals(before, primary) && "给你".equals(primary[0]) && "gei'ni".equals(c.display(primary))
                && more.extraEnds.get("和") == 2 && more.extraEnds.get("个") == 2 && more.extraEnds.get("黑你") == 5,
                "折叠原序、首选、顶部不变，补充候选按读音匹配两位或五位");
        check("464".equals(c.consumeCandidate("和", more)), "点 he 组和只消耗 43");
        type(c, "43464");
        primary = c.filterCandidates(Rime.lookup(c.input()));
        more = ExpandedCandidates.query(c, primary, input -> new String[]{
                "给你", "給", "和", "黑你", "个", "溼"
        });
        flat = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
        fallbackStart = 0;
        while (fallbackStart < flat.size() && c.commonHan(flat.get(fallbackStart))) fallbackStart++;
        check(flat.indexOf("給") >= 0 && flat.indexOf("給") > flat.indexOf("给你")
                && flat.lastIndexOf("給") == flat.indexOf("給")
                && flat.subList(fallbackStart, flat.size()).contains("給")
                && !flat.subList(0, fallbackStart).contains("溼")
                && more.extraEnds.containsKey("給"),
                "展开末尾追加被固定字表筛掉的候选，折叠前段不混入兜底");
        more = ExpandedCandidates.query(c, new String[]{"给你", "?"}, input -> new String[]{"給"});
        flat = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
        check(flat.equals(Arrays.asList("给你", "?", "給")), "兜底在未分类的常规候选之后");
        Composition probe = new Composition(c);
        for (String[] sample : new String[][]{{"54664", "囧", ""}, {"7664", "镕", ""}, {"9434", "喆", "4"}}) {
            type(probe, sample[0]);
            String[] samplePrimary = probe.filterCandidates(Rime.lookup(probe.input()));
            ExpandedCandidates sampleMore = ExpandedCandidates.query(probe, samplePrimary, Rime::lookup);
            List<String> sampleFlat = sampleMore.groups.values().stream()
                    .flatMap(List::stream).collect(Collectors.toList());
            int firstFallback = 0;
            while (firstFallback < sampleFlat.size() && probe.commonHan(sampleFlat.get(firstFallback))) firstFallback++;
            int position = sampleFlat.indexOf(sample[1]) + 1;
            check(position > firstFallback && !Arrays.asList(samplePrimary).contains(sample[1])
                    && sampleFlat.size() <= 200 && sampleFlat.size() - firstFallback <= 20
                    && sampleFlat.subList(firstFallback, sampleFlat.size()).stream().noneMatch(probe::commonHan)
                    && new HashSet<>(sampleFlat).size() == sampleFlat.size()
                    && sampleMore.extraEnds.containsKey(sample[1])
                    && probe.consumeCandidate(sample[1], sampleMore).equals(sample[2]),
                    sample[0] + " 真实展开点选 " + sample[1] + " 第 " + position + "/" + sampleFlat.size()
                    + " 项，兜底起于 " + (firstFallback + 1) + "，余码 " + sample[2]);
        }
        type(c, "434'64");
        Composition snapshot = new Composition(c);
        c.clear();
        calls.clear();
        more = ExpandedCandidates.query(snapshot, new String[]{"给你","给","给"}, input -> {
            calls.add(input);
            return new String[]{"給","溼","这个","黑你","和","个","?"};
        });
        check(calls.equals(Arrays.asList("gei'64","hei'64","he'4'64","ge'4'64"))
                && more.groups.get("gei").equals(Arrays.asList("给你","给"))
                && more.extraEnds.keySet().equals(new HashSet<>(Arrays.asList("黑你","和","个","給")))
                && "4'64".equals(snapshot.consumeCandidate("个", more)) && c.empty(),
                "查询快照独立，手动边界不重复，跨组去重，排除读音不符与生僻字，点个余 4'64");

        type(c, "942692494343");
        primary = c.filterCandidates(Rime.lookup(c.input()));
        more = ExpandedCandidates.query(c, primary, Rime::lookup);
        flat = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
        check("现在这个".equals(primary[0]) && new ArrayList<>(more.groups.keySet()).equals(c.options())
                && flat.size() == 200 && new HashSet<>(flat).size() == 200 && flat.containsAll(Arrays.asList(primary))
                && more.groups.get("zi").contains("淄博在这个"),
                "942692494343 首选现在这个，保留原候选及全部首音组 " + more.groups.keySet() + "，截断至 " + flat.size());
        for (String s : new String[]{"xian", "zai", "zhe", "ge"}) {
            if (!c.lock(s)) throw new AssertionError(s);
            String[] locked = c.filterCandidates(Rime.lookup(c.input()));
            check(ExpandedCandidates.query(c, locked, k -> { throw new AssertionError(k); }) == null
                    && "现在这个".equals(locked[0]) && c.groups(locked).keySet().equals(Collections.singleton("xian")),
                    "锁定 " + c.input() + " 无补查，保持原候选");
        }
        type(c, "7");
        calls.clear();
        more = ExpandedCandidates.query(c, c.filterCandidates(Rime.lookup("7")), input -> {
            calls.add(input);
            return Rime.lookup(input);
        });
        check(calls.equals(c.options()) && more.groups.values().stream().mapToInt(List::size).sum() == 200
                && more.groups.size() > 60, "单键补全逐项查询，截断仍覆盖 " + more.groups.size() + " 组");
        calls.clear();
        check(ExpandedCandidates.query(c, new String[]{"是"}, input -> {
            calls.add(input);
            return calls.size() == 2 ? null : Rime.lookup(input);
        }) == null && calls.size() == 2, "过期补查在下一组前停止并丢弃半成品");
        c.clear();
        check(ExpandedCandidates.query(c, new String[0], k -> { throw new AssertionError(k); }) == null,
                "空组合不补查");
    }

    private static void editAndCorrect(Composition c) {
        type(c, "942692494343");
        String[] sentence = c.filterCandidates(Rime.lookup(c.input()));
        check(c.reselect(1, c.display(sentence)) && "xian'92494343".equals(c.input())
                && c.lockedCount() == 1 && c.options().containsAll(Arrays.asList("zai", "ya")),
                "未锁定点第二音节，按首选锁 xian 并列出第二音节选项");
        check(c.lock("ya") && "xian'ya'494343".equals(c.input()) && c.unlockFrom(0)
                && "942692494343".equals(c.input()), "重选短音后尾部自动切分，原码完整");
        type(c, "94'26'924'");
        check(c.lock("xi") && c.reselect(2, c.display(new String[]{"西安在"}))
                && "xi'an'924'".equals(c.input()) && c.lock("zai")
                && c.reselect(1, c.display(new String[0])) && "xi'26'924'".equals(c.input()),
                "部分手锁和全锁状态均可点选，保留分词符与先前锁定");
        check(!c.reselect(10, c.display(sentence)) && !c.reselect(-1, c.display(sentence))
                && "xi'26'924'".equals(c.input()), "越界不改组合");
        type(c, "7");
        check(c.lock("pin") && c.push('6') && c.push('4') && c.reselect(1, c.display(new String[]{"拼你"}))
                && "pin'64".equals(c.input()), "改切分保留前面补全音节的实际长度");

        type(c, "746646");
        String[] primary = c.filterCandidates(Rime.lookup(c.input()));
        String[] before = primary.clone();
        ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
        List<String> all = more.groups.values().stream().flatMap(List::stream).collect(Collectors.toList());
        int n = more.corrections.length;
        check("贫民".equals(primary[0]) && Arrays.equals(primary, before)
                && !Arrays.asList(primary).contains("拼音") && Arrays.asList(more.corrections).contains("拼音")
                && all.subList(all.size() - n, all.size()).equals(Arrays.asList(more.corrections))
                && all.size() == new HashSet<>(all).size() && n <= 16,
                "746646 精确首选贫民不变，拼音位于展开尾组，去重限量");
        System.out.println("CORRECTION exact=" + primary[0] + " rank=" + (all.indexOf("拼音") + 1)
                + " total=" + all.size() + " extra=" + n);
        check(c.consumeCandidate("拼音", more).isEmpty() && c.empty(), "点容错词消耗整串");
        type(c, "776946");
        String pending = c.display(Associations.EMPTY, null);
        primary = c.filterCandidates(Rime.lookup(c.input()));
        more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
        check(primary.length == 0 && more.corrections.length > 0 && "拼音".equals(more.corrections[0])
                && more.correctionsFolded && "q'q'o'w'h'o'".equals(pending)
                && "q'po'xin".equals(c.display(more.corrections, more)) && "776946".equals(c.input()),
                "776946 临时无占位点，容错折叠首项拼音，保留原码和 po、xin 切分");
        type(c, "25'9");
        List<String> calls = new ArrayList<>();
        Corrections variants = c.correct(Collections.emptySet(), code -> { calls.add(code); return new String[0]; });
        check(variants.variants == 49 && variants.legal == 19 && calls.equals(Arrays.asList(
                "2'9", "25'", "52'9", "22'9", "24'9", "26'9", "28'9", "25'6", "25'8",
                "252'9", "253'9", "254'9", "256'9", "258'9", "25'29", "25'39", "25'49", "25'69", "25'89"))
                && "25'9".equals(c.input()), "25'9 四类变体剪枝后逐项核对 19 次查询的顺序、分词和原码");
        check(c.corrections(Collections.emptySet(), code -> null) == null, "过期容错查询不发布半成品");
        type(c, "746'646");
        check(Arrays.asList(c.corrections(Collections.emptySet(), Rime::lookup)).contains("拼音")
                && c.lock("pin") && c.corrections(Collections.emptySet(),
                code -> { throw new AssertionError(code); }).length == 0, "手动分词仍可纠错，已锁音零查询");
        c.clear();
    }

    private static String sha256(String text) throws Exception {
        return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    // Freeze the exact and supplemented groups, including whole-word shortcuts.
    // Include order, group names, all words and the number of extra matches.
    private static String exactDigest(Composition c, String[] primary) throws Exception {
        return candidateDigest(primary, ExpandedCandidates.exactGroups(c, primary, Rime::lookup));
    }

    private static String candidateDigest(String[] words, ExpandedCandidates more) throws Exception {
        return sha256(String.join("\n", words) + "\n" + more.groups + "\n" + more.extraEnds.size());
    }

    private static void allReadingPrefixes(Path root) throws IOException {
        // Give each spelling a unique fixture word, independent of polyphones and Rime rank.
        List<String> lines = Files.readAllLines(root.resolve("spellings.tsv"));
        StringBuilder dict = new StringBuilder();
        int id = 0x4e00;
        for (String line : lines)
            dict.append((char) id++).append(line.substring(line.indexOf('\t'))).append('\n');
        try (InputStream keys = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"))) {
            Composition c = new Composition(keys, new ByteArrayInputStream(
                    dict.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)), han);
            id = 0x4e00;
            int checked = 0;
            for (String line : lines) {
                String[] pair = line.split("\t");
                String[] candidate = {String.valueOf((char) id++)};
                for (int n = 1; n <= pair[0].length(); ++n) {
                    type(c, pair[0].substring(0, n));
                    String top = c.display(candidate);
                    Composition.Segment target = c.segment(0, top);
                    if (!pair[1].substring(0, n).equals(top) || target == null || target.start != 0
                            || target.end != n || c.locate(target, top) != 0 || !c.lock(pair[1])
                            || !pair[1].equals(c.display(candidate)) || !c.unlockFrom(0)
                            || !top.equals(c.display(candidate)))
                        throw new AssertionError(pair[1] + " prefix " + n);
                    checked++;
                }
            }
            check(lines.size() == 415 && checked == 1336,
                    "415 个音节的 1336 个按键前缀逐字截断、定位、锁定和解锁");
        }
    }

    private static void shortReadings(Composition c) throws Exception {
        // Check both sides of the correction boundary, including short readings.
        for (String[] sample : new String[][] {
            {"5", "l", "了", "3e4122b935a975f226c61e315fe6a9e828f2a877eb2631beb63395a1015abfd0",
                    "f041248b0beb30e3dfa87275b0ba69e60a1f735e6bc958df85b66a59c548324c"},
            {"53", "le", "了", "9c314008f0886028e1fd2d14ed3ea1cc9675fc8ba853726c1f150dc625c48bd4",
                    "b9e0b894b32eaa24881ccb86a4ed500be0f7c4c2376355304ff22b51d924393b"},
            {"64", "ni", "你", "e73093eb79016256abe3ff13404b2e5f76be56a7b598c31cd678f1ed618eb4f7",
                    "8db985f7d01da8da0d95fa3dc326006f25779fb2ef29fd6441c4bbadfd0a4ba7"},
            {"6442", "ni'ha", "你哈", "dc1c27f18f3b6778f31ba07ba170c3f2de7e73922366ba652fb28d007963290a",
                    "41760bb3bf837406bc766eccd841e788cdd0b33bb64753c0e4e9259dafddeed7"},
            {"64426", "ni'hao", "你好", "82fc46e4a7c688a0580d03b83e06a92be5506a73a131a9378ac7007b9c07fbcf",
                    "37f38c84c5115fb8f7f81b301fb5f01765290a14ec6dd77f4ce572fcd08f99cb"}
        }) {
            type(c, sample[0]);
            String pending = c.display(Associations.EMPTY, null, true, Collections.emptyList());
            String[] primary = c.filterCandidates(Rime.lookup(c.input()));
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
            String[] words = c.resolveCandidates(primary, more);
            check(sample[1].equals(pending) && pending.equals(c.display(primary))
                    && pending.equals(c.display(words, more)) && sample[0].equals(c.input()),
                    sample[0] + " 等待、首选和补查后均显示 " + sample[1]);
            check(sample[2].equals(words[0]) && sample[3].equals(exactDigest(c, primary))
                    && sample[4].equals(candidateDigest(more.folded(words), more)),
                    sample[0] + " 首选、精确及简拼排序与新版完整候选和展开分组");
            if (sample[0].equals("5")) {
                check("了就看来将啦".equals(String.join("", Arrays.copyOf(words, 6)))
                        && c.options().subList(0, 4).equals(Arrays.asList("le","jiu","kan","lai"))
                        && c.groups(words).get("le").contains("了"), "单键 5 保留原候选、引擎补查顺序和分组");
                check(c.lock("le") && "le".equals(c.display()) && "le".equals(c.display(words))
                        && c.unlockFrom(0) && "l".equals(c.display()) && "l".equals(c.display(words)),
                        "单键 5 锁 le 和解锁均在回包前后显示正确");
            }
        }
        // Host Rime returns 你哈 for 6442. Exercise the longer reading independently.
        type(c, "6442");
        String[] completed = {"你好"};
        check("ni'ha".equals(c.display(completed)) && c.matchedEnd(completed[0], null) == 4
                && "42".equals(c.consumeCandidate("你")) && "ha".equals(c.display(new String[]{"好"})),
                "6442 指定你好截掉 o，部分提交后余码仍按两键显示");
        type(c, "644");
        String[] real = c.filterCandidates(Rime.lookup(c.input()));
        ExpandedCandidates actual = ExpandedCandidates.supplement(c, real, Rime::lookup);
        check("你好".equals(real[0]) && "ni'h".equals(c.display(real))
                && "8d68f72e1eb38bf3dabf1a0b1729481be8257ebb834f6579c72932a8c414e335".equals(exactDigest(c, real))
                && "8788ffc7b3868daed77e7b40c6947d6ab62c0c1d8a40abe0e734ddf58602dfa2".equals(
                        candidateDigest(actual.folded(real), actual)),
                "644 真实首选你好，省去 ao，精确及全部候选顺序");
        type(c, "64'4");
        String top = c.display(completed);
        Composition.Segment last = c.segment(1, top);
        check("ni'h".equals(top) && last != null && last.start == 3 && last.end == 4
                && c.locate(last, top) == 1 && c.reselect(1, top) && c.lock("hao")
                && "ni'hao".equals(c.display(completed)), "分词后单字母尾段仍按原位置改音，锁定完整显示");
        type(c, "5");
        check(c.lock("le") && c.push('5') && "le'j".equals(c.display(new String[]{"了就"}))
                && c.select('N', c.display(new String[]{"了就"})) && "LJ".equals(c.display()),
                "缩码锁不挤占下一音节，转大写只取实际两键");
        c.clear();
    }

    private static void previewAndResults(Composition c, Path root) throws Exception {
        for (String[] sample : new String[][]{
            {"23456789", "a e h l n s t w",
             "e4abc1f5d252775d149453bcf1d67d0029cb48ac95fcc5e4bae32b3eb17154ae",
             "9e2af59faf75ea22fe93cbd4bd4e7110f36d9189889b5258f26912fddc703ec9"},
            {"64748696426", "n ni ni's ni'si mi'shu ni'shuo ni'shuo'w ni'shuo'wo ni'shuo'wo'h ni'shuo'wo'ha ni'shuo'wo'hao",
             "e131d700ced2099d2ab3141f4963b413c977ba1bb829e08cbc1e1797fabee7b5",
             "0e7805d39263ec584f8ee7a11e93faa14388b717dedefb6c848f1ec7939d283d"},
            // At key ten 0.1.30 left the last digit unread after can'kao'zhe.
            {"22652694343", "a ba ban bao'k ban'ka can'kao can'kao'w can'kao'yi can'kao'zhe can'kao'zhe'h' can'kao'zhe'ge",
             "b94aa0ca7f0fb22c363193682e02f002e46c2a95209ece336c0cf5bf2fe3d054",
             "e298bee705f76ed95970d67bb2f887cf7fed29d5249f0e36b1838ec50df235db"}
        }) {
            c.clear();
            StringBuilder digests = new StringBuilder(), exact = new StringBuilder();
            String[] tops = sample[1].split(" ");
            boolean oneKey = sample[0].equals("23456789");
            for (int i = 0; i < sample[0].length(); i++) {
                if (oneKey) c.clear();
                c.push(sample[0].charAt(i));
                String pending = c.display(Associations.EMPTY, null);
                check(!pending.isEmpty() && !pending.contains("·") && pending.equals(c.display())
                        && (!oneKey || tops[i].equals(pending)) && !c.inFallback(),
                        sample[0] + "/" + c.input() + " 返回前显示字母或音节，无占位点且不提前兜底");
                String[] primary = c.filterCandidates(Rime.lookup(c.input()));
                ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
                String[] words = c.resolveCandidates(primary, more);
                check(!c.inFallback() && words.length > 0 && tops[i].equals(c.display(words, more)),
                        sample[0] + "/" + c.input() + " 真实查询后顶部逐字核对 " + tops[i]);
                exact.append(exactDigest(c, primary));
                digests.append(candidateDigest(more.folded(words), more));
            }
            check(sample[2].equals(sha256(exact.toString())) && sample[3].equals(sha256(digests.toString())),
                    sample[0] + " 每一步的精确及简拼排序及新版全部候选和展开分组");
        }
        type(c, "64" + "5".repeat(30));
        String longTop = "ni'" + "l'".repeat(30);
        check(longTop.equals(c.display()) && longTop.equals(c.display(new String[]{"你"}))
                && c.lock("ni") && longTop.equals(c.display()) && c.separate() && longTop.equals(c.display()),
                "32 位组合临时、部分首选、锁首音和手动分词均保留首音及三十段尾码，末撇号不重复");
        type(c, "5'5'64'");
        check("l'l'ni'".equals(c.display()) && "l'l'o'h'".equals(c.display(new String[]{"无此词条"})),
                "手动分词中缺读音逐位显示，分隔符不占字母位置");
        // Change the dictionary winner for 5, and leave 7 unranked.
        try (InputStream spellings = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            byte[] dict = "看看\tkan kan\t100\n".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Composition other = new Composition(spellings, new ByteArrayInputStream(dict), han, new Associations(index));
            type(other, "555555");
            String pending = other.display();
            String[] none = Associations.EMPTY;
            String[] words = other.resolveCandidates(none, ExpandedCandidates.supplement(other, none, k -> none));
            check("k'".repeat(6).equals(pending) && other.inFallback() && pending.equals(other.display(words)),
                    "换用不同排名后预览与实际兜底同步改为 k");
            type(other, "7");
            check("p'".equals(other.display()) && "p'".equals(other.display(new String[]{"无此词条"}))
                    && !other.inFallback(), "字典缺该键排名时取键面首字母，不注入候选");
        }
        c.clear();
    }

    private static void initialFallback(Composition c) throws Exception {
        for (String[] sample : new String[][]{
            {"222222", "吧爸爸", "ba'ba'ba", "2f559095c15e5f491fa621416dbf61d082f8a1013abe20fa97a2e58c556931e4",
                    "931e7324bc8d1e00c24a965d50680a6b6a28d969e403b95729f907a87a07528b"},
            {"333333", "的得得", "de'de'de", "633b2f394a195da2260f01b92927a4442d8d7996df42dbbdd81090b0e4227731",
                    "d643fa5bc3ebb96698c843dc97de81b39fc39e25a2b8a9104a194c9013dd020c"},
            {"666666", "莫默默", "mo'mo'mo", "08097b4ca17c40bfb7fd6e43f2618841a4b8475828c7794b451cc2de28854193",
                    "1333a37e2c29283bb8b9c02b32774d1af2a58a6aa1af5d905c2e65d1f31c2d4a"},
            {"888888", "图兔兔", "tu'tu'tu", "14dee44bb2b044eb94a547aa7a53e38a1e0ac8a249ea494305a367276d375614",
                    "18462b6bb36697f4e3264123334a5be350bdecafffac5735b5941ae2dfb0e903"},
            {"647486", "你说", "ni'shuo", "66783d0e8a4a273c7c4b8eb554faeb927e1dd989a498dfefc59a273ea9d630c0",
                    "2e0bde105c82c1bda4bde27d7f7287fccb4866b6594fd2295acf74e47c524125"},
            {"64'7486", "你说", "ni'shuo", "66783d0e8a4a273c7c4b8eb554faeb927e1dd989a498dfefc59a273ea9d630c0",
                    "2e0bde105c82c1bda4bde27d7f7287fccb4866b6594fd2295acf74e47c524125"},
            {"64748696426", "你说我好", "ni'shuo'wo'hao", "57e4a3708a3760fcc042d0a4bc019a0b71a9e9ef5e18f0539bdf81f8030edf41",
                    "fdd5b99603e52ca0901e5bc12969c0e2d999dbe4051759a0fb8132441f5033e2"},
            {"64", "你", "ni", "e73093eb79016256abe3ff13404b2e5f76be56a7b598c31cd678f1ed618eb4f7",
                    "8db985f7d01da8da0d95fa3dc326006f25779fb2ef29fd6441c4bbadfd0a4ba7"},
            {"5555", "基金经理", "j'j'j'l", "fefbf9a49ef80e2dacbcc9a3c6ff2ce50901d63d25dfe5c2a029099eaf9f5a27",
                    "fefbf9a49ef80e2dacbcc9a3c6ff2ce50901d63d25dfe5c2a029099eaf9f5a27"},
            {"776946", "拼音", "q'po'xin", "ec02fb8c0e1b7b74d0034b09f886b689219c68138805a3d2b6b3bbb6bcc88637",
                    "df6ec9b5bc34daafc48be3c8030dad96e62dcb1578d868db60992d959f66ee64"}
        }) {
            type(c, sample[0]);
            String[] primary = c.filterCandidates(Rime.lookup(c.input()));
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
            String[] words = c.resolveCandidates(primary, more);
            check(!c.inFallback() && sample[1].equals(words[0]) && sample[2].equals(c.display(words, more))
                    && sample[3].equals(exactDigest(c, primary))
                    && sample[4].equals(candidateDigest(more.folded(words), more)),
                    sample[0] + " 逐字核对顶部，首选、精确及简拼排序与新版完整候选和展开分组");
        }

        for (String[] sample : new String[][]{
            {"555555", "啦啦啦啦啦啦", "l'l'l'l'l'l'", "jkl5"},
            {"444444", "哈哈哈哈哈哈", "h'h'h'h'h'h'", "ghi4"},
            {"777777", "轻轻轻轻轻轻", "q'q'q'q'q'q'", "pqrs7"},
            {"999999", "呜呜呜呜呜呜", "w'w'w'w'w'w'", "wxyz9"},
            {"55552", "啦啦啦啦啊", "l'l'l'l'a'", "jkl5"}
        }) {
            type(c, sample[0]);
            String pending = c.display(Associations.EMPTY, null);
            check(!c.inFallback() && pending.equals(c.display()) && pending.equals(sample[2]),
                    sample[0] + " 返回前已按声母排名显示完整字母段和末撇号");
            String[] primary = c.filterCandidates(Rime.lookup(c.input()));
            ExpandedCandidates more = ExpandedCandidates.supplement(c, primary, Rime::lookup);
            String[] words = c.resolveCandidates(primary, more);
            check(pending.equals(c.display(words, more)), sample[0] + " 查询前后顶部逐字一致");
            check(primary.length == 0 && more.groups.isEmpty() && c.inFallback() && words.length > 0
                    && sample[1].equals(words[0]) && sample[2].equals(c.display(words, more)) && sample[2].equals(c.display())
                    && c.options().equals(Arrays.asList(sample[3].split(""))),
                    sample[0] + " 真词库无候选，逐字核对兜底首选、含末撇号的顶部及左列顺序");
            check(words.length == new HashSet<>(Arrays.asList(words)).size()
                    && Arrays.stream(words).allMatch(w -> w.length() == sample[0].length() && c.commonHan(w)
                    && c.display(new String[]{w}).matches("([a-z]'){" + w.length() + "}"))
                    && !c.lock(c.options().get(0)) && !c.reselect(1, c.display(words)) && c.lockedCount() == 0
                    && c.consumeCandidate(words[words.length - 1]).isEmpty() && c.empty() && !c.inFallback(),
                    sample[0] + " 每项逐键一字一段、去重、不可误锁、尾项整词消费");
        }

        type(c, "555555");
        String[] none = Associations.EMPTY;
        ExpandedCandidates empty = ExpandedCandidates.supplement(c, none, k -> none);
        check(c.resolveCandidates(none, null).length == 0 && !c.inFallback(),
                "补查未完成或中止不推测无候选");
        type(c, "5555");
        check(c.resolveCandidates(none, empty).length == 0 && !c.inFallback(),
                "即使上游漏合并，简拼精确匹配也阻止兜底");
        type(c, "55'5555");
        check(c.resolveCandidates(none, empty).length == 0 && !c.inFallback(), "含手动分词不兜底");
        type(c, "645555");
        ExpandedCandidates extra = ExpandedCandidates.supplement(c, none,
                k -> k.equals("ni'5555") ? new String[]{"你"} : none);
        check(extra.extraEnds.containsKey("你") && c.resolveCandidates(none, extra).length == 0
                && !c.inFallback(), "仅展开补查有词也不混入兜底");
        check(c.lock("ni") && c.resolveCandidates(none, empty).length == 0 && !c.inFallback(),
                "锁音后纯数字原码也禁止兜底");
        c.clear();
        check(c.resolveCandidates(none, empty).length == 0 && !c.inFallback(), "空组合不兜底");

        for (String labels : new String[]{"abc2","def3","ghi4","jkl5","mno6","pqrs7","tuv8","wxyz9"}) {
            char key = labels.charAt(labels.length() - 1);
            type(c, key + "5".repeat(95));
            String[] words = c.resolveCandidates(none, ExpandedCandidates.supplement(c, none, k -> none));
            check(words.length > 0 && !c.push('5') && c.options().equals(Arrays.asList(labels.split("")))
                    && c.selectInitial(key) == null, key + " 开头 96 位空结果的左列与输入上限");
            for (char letter : labels.substring(0, labels.length() - 1).toCharArray()) {
                String[] selected = c.selectInitial(letter);
                check(selected != null && selected.length > 0 && Arrays.stream(selected).allMatch(w ->
                        w.length() == 96 && c.display(new String[]{w}).startsWith(letter + "'"))
                        && c.display(selected).equals(letter + "'" + "l'".repeat(95)) && c.lockedCount() == 0,
                        "左列字母 " + letter + " 只改首位，保留其余 95 位");
            }
        }
        c.clear();
    }

    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]).toAbsolutePath();
        Composition c;
        try (InputStream spellings = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream dictionary = Files.newInputStream(root.resolve("pinyin_simp.dict.yaml"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"));
             InputStream index = Files.newInputStream(root.resolve("initials.tsv"))) {
            c = new Composition(spellings, dictionary, han, new Associations(index));
        }
        c.push('6'); c.push('4');
        check(c.options().containsAll(Arrays.asList("ni", "mi")), "64 有 ni 和 mi");
        check(c.display().equals("ni"), "64 组合区显示 ni");
        c.lock("ni");
        check(c.input().equals("ni"), "限定 ni");
        for (char d : "426".toCharArray()) c.push(d);
        check(c.input().equals("ni'426") && !c.options().contains("mi")
                && c.options().contains("hao"), "继续输入切到下一音节选项");
        check(c.display().equals("ni'hao"), "锁定音节和未锁定音节显示拼音");
        check(!c.lock("mi") && !c.lock("ni hao") && c.input().equals("ni'426"),
                "拒绝锁定不匹配的拼音或整段");
        c.backspace();
        check(c.input().equals("ni'42") && c.lockedCount() == 1, "退格删锁区后追加的末位，保留前锁");
        c.clear();
        for (String[] sample : new String[][]{
                {"64426", "ni'hao", "你好"},
                {"94664486", "zhong'guo", "中国"},
                {"746854", "shou'ji", "手机"}
        }) {
            c.clear();
            for (char d : sample[0].toCharArray()) c.push(d);
            check(sample[1].equals(c.display()), sample[0] + " 音节切分 " + sample[1]);
            c.backspace();
            check(!c.display().contains(sample[1].split("'")[sample[1].split("'").length-1]),
                    sample[0] + " 退格后音节同步回退");
        }
        c.clear();
        check(c.display().isEmpty(), "重输后音节清空");
        for (char d : "64426".toCharArray()) c.push(d);
        check(c.display().equals("ni'hao"), "音节在合并候选框中用撇号分隔");
        c.clear();
        c.push('6'); c.push('4'); c.lock("mi");
        check(c.display().equals("mi") && !c.display().matches(".*[0-9].*"), "选定 mi 后组合区显示选中拼音");
        c.clear();
        check(c.input().isEmpty() && c.options().isEmpty() && !c.backspace(), "清空和空串退格");
        check(Rime.open(root.toString(), true), "首次部署并打开方案");
        check(Arrays.asList(Rime.lookup("a'mao'a'gou")).contains("阿猫阿狗"), "成语补表可通过完整拼音查到阿猫阿狗");
        // 「谢谢」恢复原权重后回到 99 简拼前 16；943943 另验证其全拼查询和整词上屏。
        for (String[] sample : new String[][]{{"64","你好"}, {"94","中国"}, {"75","手机"}, {"99","谢谢"},
                {"746946","拼音"}, {"22652694343","参考这个"}, {"43464","给你"}}) {
            type(c, sample[0]);
            String[] raw = Rime.lookup(c.input());
            List<String> merged = Arrays.asList(new Composition(c).filterCandidates(raw));
            boolean shortcut = sample[0].length() == 2;
            check((shortcut ? merged.contains(sample[1]) : sample[1].equals(merged.get(0)))
                    && merged.size() <= raw.length + 16 && new HashSet<>(merged).size() == merged.size()
                    && c.consumeCandidate(sample[1]).isEmpty() && c.empty(),
                    sample[0] + (shortcut ? " 简拼命中且整词上屏 " : " 全拼首选保持 ") + sample[1]);
        }
        type(c, "64");
        check(c.lock("ni") && c.filterCandidates(new String[0]).length == 0, "锁音禁止简拼");
        type(c, "6'4");
        check(c.filterCandidates(new String[0]).length == 0, "手动分词禁止简拼");
        type(c, "64");
        String[] full = {"你","嗯","米","迷","拟","你好","泥"};
        List<String> mix = Arrays.asList(c.filterCandidates(full));
        check(mix.subList(0,5).equals(Arrays.asList("你", "嗯", "米", "那个", "美国"))
                && Collections.frequency(mix,"你好")==1 && mix.size()==22 && "那个".equals(mix.get(3))
                && "泥".equals(mix.get(mix.size()-1)), "完整单音节优先，简拼按词频进入前五、跨来源去重");
        c.clear();
        check(Rime.lookup("").length == 0, "空输入无候选");
        for (String[] sample : new String[][]{
                {"6455", "你看看", "ni'k'k"}, {"655", "你看看", "n'k'k"},
                {"65526", "你看看", "n'k'kan"}, {"645265", "你看看", "ni'kan'k"},
                {"9655", "我看看", "wo'k'k"}, {"6499", "你想想", "ni'x'x"},
                {"52455", "来看看", "lai'k'k"}}) {
            type(c, sample[0]);
            String[] words = new Composition(c).filterCandidates(Rime.lookup(c.input()));
            check(sample[1].equals(words[0]) && sample[2].equals(c.display(words))
                    && Collections.frequency(Arrays.asList(words), sample[1]) == 1
                    && c.frequencyKey(words[0], null) == null && !c.fullWord(words[0])
                    && c.consumeCandidate(words[0]).isEmpty() && c.empty(),
                    sample[0] + " 口语整词简混拼、实际读音、去重、全码消费且不当成全拼学习");
        }
        type(c, "6455");
        check(c.lock("mi") && !Arrays.asList(c.filterCandidates(Rime.lookup(c.decoderInput()))).contains("你看看"),
                "锁音不串入同键口语混拼");
        type(c, "64'55");
        check(c.filterCandidates(Associations.EMPTY).length == 0, "混拼不越过手动分词");
        check(Abbreviations.score("一点点", 799) == Abbreviations.score("一点儿", 799)
                && Math.abs(Abbreviations.score("一点点", 800) / Abbreviations.score("一点儿", 800) - 1.08) < 1e-6
                && Abbreviations.score("哈哈哈", 1000) == Abbreviations.score("哈哈镜", 1000),
                "末尾叠词达到频次门槛才加八个百分点，连续同字不额外奖励");
        c.clear();
        stripGrades(c);
        stripChoices(c);
        syllableChoices(c, root);
        sequentialLocks(c);
        letterLocks(c);
        simplifiedCandidates(c);
        multiSplit(c);
        editAndCorrect(c);
        CorrectionChecks.run(c);
        allReadingPrefixes(root);
        shortReadings(c);
        previewAndResults(c, root);
        initialFallback(c);
        for (char d : "22652694343".toCharArray()) c.push(d);
        String[] sentence = Rime.lookup(c.input());
        check(Arrays.asList(sentence).contains("参考这个") && c.lockedCount() == 0
                && c.options().containsAll(Arrays.asList("ban", "bao", "can", "cao")),
                "组句自动混排且首音列未选中");
        check("can'kao'zhe'ge".equals(c.display(new String[]{"参考这个"})), "反查组句读音");
        check("参考这个".equals(sentence[0]) && "can'kao'zhe'ge".equals(c.display(sentence)),
                "22652694343 首选参考这个，顶部切分跟随组句首选");
        check(c.groups(sentence).get("can").containsAll(Arrays.asList("参考这个", "参考")),
                "组句和短词按首音归类");
        System.out.println("22652694343 前五 " + String.join(" ", Arrays.copyOf(sentence, 5))
                + " 顶部 " + c.display(sentence) + " 参考这个排名 " + (Arrays.asList(sentence).indexOf("参考这个") + 1));
        check(c.lock("can") && "can'52694343".equals(c.input())
                && Arrays.asList(c.filterCandidates(Rime.lookup(c.input()))).contains("参考这个"),
                "选 can 后不丢失组句");
        c.clear();
        for (String group : new String[]{"424", "68", "43", "936", "84"}) {
            for (char d : group.toCharArray()) c.push(d);
            if (!group.equals("84")) c.separate();
        }
        String[] longWords = Rime.lookup(c.input());
        check(Arrays.asList(longWords).contains("海鸥核问题"),
                "hai'ou'he'wen'ti 查询含海鸥核问题");
        check("424'68'43'936'84".equals(c.input()) && c.lock("hai"),
                "海鸥核问题长串可锁定首音");
        check("68'43'936'84".equals(c.consumeCandidate("海")) && c.lockedCount() == 0
                && !c.input().startsWith("'"), "候选部分消耗后解除首音并保留无边界剩余串");
        check("ou'he'wen'ti".equals(c.display(c.filterCandidates(Rime.lookup(c.input())))),
                "选海后剩余组合实查顶部为 ou'he'wen'ti");
        c.clear();
        for (String group : new String[]{"424", "68", "43", "936", "84"}) {
            for (char d : group.toCharArray()) c.push(d);
            if (!group.equals("84")) c.separate();
        }
        check("43'936'84".equals(c.consumeCandidate("海鸥")), "海鸥候选保留核问题剩余拼音");
        c.clear();
        for (String group : new String[]{"424", "68", "43", "936", "84"}) {
            for (char d : group.toCharArray()) c.push(d);
            if (!group.equals("84")) c.separate();
        }
        check(c.consumeCandidate("海鸥核问题").isEmpty() && c.empty(), "整句候选消耗全部按键");
        c.clear();
        c.push('6'); c.push('4');
        check(c.consumeCandidate("你好").isEmpty() && c.empty(), "补全型候选消耗全部按键");
        c.clear();
        c.push('6'); c.push('4');
        check(c.consumeCandidate("无此词条").isEmpty() && c.empty(), "无法反查的候选按整串处理");
        c.clear();
        for (char d : "634968".toCharArray()) c.push(d);
        check(c.options().equals(Arrays.asList("mei", "nei", "ne", "me", "n", "o", "m")),
                "634968 首音顺序 " + c.options());
        for (String[] sample : new String[][]{
                {"64", "ni", "你"}, {"64426", "ni'hao", "你好"},
                {"94664486", "zhong'guo", "中国"}, {"746854", "shou'ji", "手机"},
                {"746946", "pin'yin", "拼音"}
        }) {
            c.clear();
            for (char d : sample[0].toCharArray()) c.push(d);
            String[] words = Rime.lookup(c.input());
            check(words.length > 0 && sample[2].equals(words[0]) && sample[1].equals(c.display(words))
                    && c.options().contains(sample[1].split("'")[0]) && c.lockedCount() == 0,
                    sample[0] + " 首选 " + sample[2] + " 顶部 " + sample[1]);
            if (sample[0].equals("746946")) {
                check(words.length == 40 && c.options().containsAll(Arrays.asList("pin", "qin"))
                        && c.options().stream().noneMatch(v -> v.contains(" ")), "40 项候选仅列首音且默认无锁");
                Map<String, List<String>> groups = c.groups(words);
                check(groups.values().stream().mapToInt(List::size).sum() == words.length
                        && "pin".equals(groups.keySet().iterator().next())
                        && groups.get("qin").subList(0, 4).equals(Arrays.asList("亲信", "亲自", "侵袭", "亲子")),
                        "首选组在前，组内保序，40 项完整");
                // Conservative lower bound at mdpi: allow the full 360dp even before the
                // sidebar and give every real candidate just its minimum touch width.
                CandidateBox.Flow flow = new CandidateBox.Flow(360);
                for (List<String> group : groups.values()) {
                    for (int i = 0; i < group.size(); ++i)
                        flow.place(CandidateBox.MIN_WORD_DP, CandidateBox.Kind.FLOW);
                }
                int viewport = CandidateBox.expandedBodyHeight(62, 7, CandidateBox.COLLAPSED_HEIGHT_DP,
                        CandidateBox.EXPANDED_HEADER_DP) - 4 - 62;
                int minHeight = (flow.row + 1) * CandidateBox.EXPANDED_ROW_DP;
                check(minHeight > viewport, "40 项即使占满 360dp 宽也需纵滚，内容至少 "
                        + minHeight + "dp，滚动区 " + viewport + "dp");
                Map<String, List<String>> unknown = c.groups(new String[]{"?", "亲信", "拼音", "!", "亲信"});
                check(new ArrayList<>(unknown.keySet()).equals(Arrays.asList("qin", "pin", ""))
                        && unknown.get("").equals(Arrays.asList("?", "!"))
                        && unknown.get("qin").size() == 2, "未知读音独立末组且保留重复项");
                check(c.lock("qin") && c.lockedCount() == 1 && "qin'946".equals(c.input())
                        && c.options().contains("yin"), "锁定首音后尾段仍是原始数字");
                String[] filtered = c.filterCandidates(Rime.lookup(c.input()));
                check("qin'xin".equals(c.display(filtered)) && "亲信".equals(filtered[0])
                        && Arrays.asList(filtered).containsAll(Arrays.asList("亲子", "亲自", "侵袭"))
                        && !Arrays.asList(filtered).contains("拼音"), "选 qin 首选 " + filtered[0]
                        + " 顶部 " + c.display(filtered) + "，保留多种尾音并过滤其他首音");
                check(c.backspace() && c.lockedCount() == 0 && "746946".equals(c.input())
                        && Arrays.equals(words, Rime.lookup(c.input())) && "pin'yin".equals(c.display(words)),
                        "解锁 qin 恢复 " + words.length + " 项原排序和顶部 pin'yin");
                check(c.lock("pin") && c.backspace() && c.backspace() && c.lock("qin")
                        && c.input().equals("qin'94"), "解锁后删一位可重新选 qin");
                check(c.backspace() && c.backspace() && c.lock("qin")
                        && c.input().equals("qin'9"), "再解锁删一位保留尾段 9");
                String[] incomplete = Rime.lookup(c.input());
                check("亲自".equals(incomplete[0]) && "qin'z".equals(c.display(incomplete)),
                        "首音锁定 qin，尾段只按了一键则只显示 z");
            }
        }
        c.clear();
        for (char d : "7469".toCharArray()) c.push(d);
        String[] partial = Rime.lookup(c.input());
        check("品种".equals(partial[0]) && "pin'z".equals(c.display(partial)),
                "7469 首选品种不显示补全的 hong");
        check("q'h'o'w'".equals(c.display(new String[]{"无此词条", "亲"})),
                "7469 首选读音未知时逐位显示声母，不借用后排读音");
        c.clear();
        c.push('7');
        check(c.options().contains("shi") && c.lock("shi") && c.push('5') && c.push('4')
                && "shi'54".equals(c.input()) && c.options().contains("ji"), "首音补全按实际输入位数锁定");
        String[] continued = Rime.lookup(c.input());
        check("实际".equals(continued[0]) && "shi'ji".equals(c.display(continued)), "补全的首音不占用后续数字");
        check(c.backspace() && "754".equals(c.input()) && c.backspace() && "75".equals(c.input())
                && c.backspace() && c.backspace() && c.empty() && c.lockedCount() == 0, "补全锁定也先解锁再删数字");
        check(!c.separate() && c.empty(), "空组合分词无动作");
        c.push('9'); c.push('4');
        check(c.separate() && !c.separate() && "94'".equals(c.input())
                && c.display(Rime.lookup(c.input())).endsWith("'"), "分词只插入一个可见边界");
        c.push('2'); c.push('6');
        String[] split = Rime.lookup(c.input());
        check("94'26".equals(c.input()) && "xi'an".equals(c.display(split))
                && "西安".equals(split[0]) && !c.options().contains("xian"),
                "94 分词 26 首选 " + split[0] + " 顶部 " + c.display(split) + "，首音不过界");
        check(c.lock("xi") && "xi'26".equals(c.input()) && c.backspace()
                && "94'26".equals(c.input()), "首音切换保留显式分词");
        check(c.backspace() && "94'2".equals(c.input()) && c.backspace() && "94'".equals(c.input())
                && c.backspace() && "94".equals(c.input()) && c.backspace() && "9".equals(c.input()),
                "逐次退格删除尾段、分词符、前段");
        c.clear();
        for (char d : "94664".toCharArray()) c.push(d);
        c.separate();
        for (char d : "486".toCharArray()) c.push(d);
        check("zhong'guo".equals(c.display(Rime.lookup(c.input()))) && c.separate() && c.push('2')
                && "94664'486'2".equals(c.input()), "支持多个显式边界");
        c.clear();
        check(!c.backspace() && c.lockedCount() == 0 && c.input().isEmpty(), "清空分词、首音和数字");
        Map<String, byte[]> before = snapshot(root);
        for (String[] pair : new String[][]{
            {"64","你"}, {"ni","你"}, {"mi","米"}, {"64426","你好"}, {"ni'426","你好"},
            {"ni'hao","你好"}, {"94664486","中国"}, {"96636","我们"}, {"943943","谢谢"},
            {"746854","手机"}, {"92674264426","早上好"}
        }) {
            String[] words = Rime.lookup(pair[0]);
            check(Arrays.asList(words).contains(pair[1]), pair[0] + " → " + pair[1]
                    + " (前五 " + String.join(" ", Arrays.copyOf(words, Math.min(words.length,5))) + ")");
        }
        check(!Arrays.asList(Rime.lookup("mi")).contains("你"), "选 mi 排除你");
        check("你好".equals(Rime.lookup("64426")[0]), "空格首选为你好");
        for (String[] sample : new String[][]{{"7436474","生日"}, {"943943","谢谢"}}) {
            type(c, sample[0]);
            int index = Arrays.asList(c.filterCandidates(Rime.lookup(c.input()))).indexOf(sample[1]);
            check(index >= 0 && c.consumeCandidate(sample[1]).isEmpty() && c.empty(),
                    sample[0] + " 折叠第 " + (index + 1) + " 项可整词上屏" + sample[1]);
        }
        Rime.closeSession();
        Map<String, byte[]> after = snapshot(root);
        check(before.keySet().equals(after.keySet()) && before.keySet().stream()
                .allMatch(k -> Arrays.equals(before.get(k), after.get(k))), "查询与关闭会话不写输入或学习数据");
        check(Rime.open(root.toString(), false) && Rime.lookup("64").length>0, "重新打开会话");
        System.out.println("EngineTest passed=" + count);
    }
}
