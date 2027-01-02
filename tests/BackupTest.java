package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.*;
import java.nio.file.Files;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.concurrent.*;
import java.util.*;

public final class BackupTest {
    private static int passed;
    private static File root, archive;
    private static PersonalWords.Readings table;
    private static final long NOW = 1800000000000L;
    private static final char[] SECRET = "合成口令".toCharArray();

    private static void check(boolean result, String name) {
        if (!result) throw new AssertionError(name);
        System.out.println("PASS 备份：" + name);
        passed++;
    }

    interface Work { void run() throws Exception; }

    private static void rejects(Work work, String reason, String name) throws Exception {
        try { work.run(); } catch (IOException error) {
            check(error.getMessage().contains(reason), name + " / " + error.getMessage());
            return;
        }
        throw new AssertionError(name);
    }

    private static List<Map.Entry<String, String>> phrases(String... texts) {
        List<Map.Entry<String, String>> rows = new ArrayList<>();
        for (String text : texts) rows.add(BackupData.phrase(text, ""));
        return rows;
    }

    private static BackupData sample() {
        BackupData data = new BackupData();
        data.learned.put("甲\tjia", 12);
        data.learned.put("demo", 3);
        data.words.add("甲\tjia");
        data.hidden.add("乙\t94");
        data.pins.put(CandidatePins.index("542"), Arrays.asList("甲", "丙"));
        data.settings.put("auto_upper", false);
        data.settings.put("keyboard_row_height", 67);
        data.settings.put("chinese_symbols", Punctuation.items()[0]);
        data.phrases = phrases("合成短语", "一\n二");
        data.addClip("置顶样本", true);
        data.addClip("测试\n😀", false);
        return data;
    }

    private static void save(BackupData data, char[] password) throws Exception {
        try (FileOutputStream output = new FileOutputStream(archive)) {
            BackupFile.write(output, data, password, NOW, "0.1.56");
        }
    }

    private static BackupData load(char[] password) throws Exception {
        return BackupFile.read(archive, password, table);
    }

    private static void codec() throws Exception {
        byte[] published = BackupFile.derive("passwd".toCharArray(), "salt".getBytes("UTF-8"), 1);
        check(HexFormat.of().formatHex(published).equals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc"),
                "RFC 7914 第 11 节首例前 32 字节");
        byte[] key = BackupFile.derive("password".toCharArray(), "salt".getBytes("UTF-8"), 2);
        check(HexFormat.of().formatHex(key).equals("ae4d0c95af6b46d32d0adff928f06dd02a303f8ef3c251dfd6e2d85a95474c43"),
                "PBKDF2-HMAC-SHA256 公开向量 c=2 dkLen=32");
        BackupData data = sample();
        save(data, null);
        check(load(null).same(data), "明文全类别往返");
        BackupData old = sample();
        old.clips.set(1, new AbstractMap.SimpleImmutableEntry<>("测试\n😀", true));
        old.clips.add(new AbstractMap.SimpleImmutableEntry<>("置顶样本", true));
        old.learned.put("海鸥核问题\t424684393684", 2);
        save(old, null);
        BackupData restored = load(null);
        check(restored.clips.size() == 3 && restored.clips.get(0).getKey().equals("置顶样本")
                && restored.clips.get(1).getKey().equals("测试\n😀")
                && restored.clips.stream().noneMatch(Map.Entry::getValue), "旧剪贴板真标记解码后只清标，保留同文条目");
        BackupData imported = BackupData.merge(new BackupData(), restored).target;
        check(imported.clips.equals(restored.clips) && BackupData.merge(imported, restored).target.clips.equals(imported.clips),
                "旧标记与同文条目导入不丢失，重复导入不增加副本");
        check(imported.learned.get("海鸥核问题\t424684393684") == 2, "同码整句由现有学习分区往返和合并");
        save(data, SECRET);
        BackupFile.Header header = BackupFile.inspect(archive);
        check(header.locked && header.time == NOW && header.app.equals("0.1.56"), "加锁预览仅头部元信息");
        check(load(SECRET).same(data), "中文口令解锁往返");
        rejects(() -> load("wrong".toCharArray()), "口令错误", "错误口令拒绝");
        byte[] bytes = Files.readAllBytes(archive.toPath());
        byte[] altered = bytes.clone();
        ByteBuffer.wrap(altered).putInt(header.encoded.length - 32, Integer.MAX_VALUE);
        rewrite(altered);
        rejects(() -> BackupFile.inspect(archive), "损坏", "拒绝过高派生次数");
        ByteBuffer.wrap(altered).putInt(header.encoded.length - 32, 1);
        rewrite(altered);
        rejects(() -> BackupFile.inspect(archive), "损坏", "拒绝过低派生次数");
        altered = bytes.clone();
        ByteBuffer.wrap(altered).putLong(9, NOW + 1);
        rewrite(altered);
        rejects(() -> load(SECRET), "口令错误", "重算摘要后仍由 GCM 认证完整头");
        bytes[bytes.length / 2] ^= 1;
        Files.write(archive.toPath(), bytes);
        rejects(() -> load(SECRET), "损坏", "损坏优先于口令提示");
        Files.write(archive.toPath(), Arrays.copyOf(bytes, 16));
        rejects(() -> load(SECRET), "损坏", "截断拒绝");
        rejects(() -> BackupFile.copy(new ByteArrayInputStream(new byte[BackupFile.MAX_FILE + 1]), archive), "上限", "流式限额");
        data.settings.put("restore_pinyin", false);
        data.settings.put("auto_calculate", false);
        data.settings.put("learn_frequency", true);
        data.settings.put("candidate_size", 16);
        data.settings.put("learning_threshold", 10);
        data.settings.put("learning_limit", 0);
        data.settings.put("number_symbols", KeyboardGrid.numberSide(false)[0]);
        save(data, null);
        check(load(null).settings.size() == 10 && load(null).same(data), "十项设置含两列符号和区间边界完整往返");
        data.settings.put("candidate_height", 80);
        save(data, null);
        check(load(null).same(data), "候选栏高度与行高、字号独立备份并恢复");
        data.settings.put("key_vibration", 0);
        data.settings.put("key_sound", true);
        save(data, null);
        check(load(null).same(data), "震动关与声音开可独立备份并恢复");
        data.settings.put("delete_swipe", false);
        save(data, null);
        check(load(null).same(data), "删除键上下滑可关闭并与震动声音设置一起往返");
        data.settings.put("strong_amplitude", 127);
        save(data, null);
        check(load(null).same(data), "强档振幅独立备份和恢复");
        data.clips = null;
        save(data, null);
        check(load(null).clips == null, "不勾选时文件内无剪贴板分区");
        data.addClip("\ud800", false);
        rejects(() -> save(data, null), "字符", "不导出本机含孤立代理项、无法再次读入的剪贴板");
        data.clips = null;
        data.phrases = phrases("合成\udc00");
        rejects(() -> save(data, SECRET), "字符", "加锁导出同样拒绝不完整字符");
        save(sample(), null);
    }

    private static void delivery() throws Exception {
        SharedPreferences meta = new SharedPreferences();
        BackupReminder reminder = new BackupReminder(meta);
        reminder.exported(NOW);
        rejects(() -> reminder.deliver(archive, new OutputStream() {
            public void write(int value) throws IOException { throw new IOException("write"); }
        }), "write", "目标写入失败");
        rejects(() -> reminder.deliver(archive, new ByteArrayOutputStream() {
            public void close() throws IOException { throw new IOException("close"); }
        }), "close", "目标关闭失败");
        check(meta.getLong("last", 0) == NOW, "写入或关闭失败均不更新时间");
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        check(reminder.deliver(archive, bytes) && meta.getLong("last", 0) != NOW
                && Arrays.equals(Files.readAllBytes(archive.toPath()), bytes.toByteArray()), "成功关闭后更新日期，与后续分享无关");
    }

    private static void merge() throws Exception {
        BackupData local = sample(), incoming = sample();
        incoming.learned.put("demo", 19);
        incoming.words.add("甲\tyi");
        incoming.hidden.add("甲\t542");
        incoming.pins.put(CandidatePins.index("jia").toUpperCase(Locale.ROOT), Arrays.asList("甲"));
        incoming.settings.put("auto_upper", true);
        incoming.settings.put("number_symbols", KeyboardGrid.numberSide(false)[0]);
        incoming.phrases = phrases("一\n二", "新条目");
        incoming.addClip("测试\n😀", true);
        incoming.addClip("追加", false);
        BackupData.Plan plan = BackupData.merge(local, incoming);
        BackupData result = plan.target;
        check(result.learned.get("demo") == 19 && !result.learned.containsKey("甲\tjia"), "次数取高且隐藏剔除对应词频");
        check(result.pins.get(CandidatePins.index("542")).equals(Arrays.asList("丙"))
                && result.pins.get(CandidatePins.index("jia")).contains("甲"), "隐藏仅移除同哈希同词且统一小写");
        check(result.words.size() == 2 && result.hidden.size() == 2, "我的词语和隐藏按二元组去重");
        check(result.phrases.equals(phrases("合成短语", "一\n二", "新条目")), "常用语本机在前去重追加");
        check(!((Boolean) result.settings.get("auto_upper")) && plan.restored == 1 && plan.kept == 3, "保留已设键且恢复缺失侧栏");
        check(result.clips.size() == 4 && result.clips.get(1).getKey().equals(result.clips.get(2).getKey())
                && result.clips.stream().noneMatch(Map.Entry::getValue), "剪贴板跨来源逐条匹配同文副本并去旧标记");
        check(BackupData.merge(new BackupData(), incoming).target.phrases.equals(incoming.phrases), "未初始化不插入默认语");
        BackupData hidden = new BackupData();
        hidden.hidden.add("demo\t" + WordFrequency.englishDigits("demo"));
        hidden.hidden.add("甲\t542'94");
        local.learned.put("甲\tyi", 3);
        BackupData filtered = BackupData.merge(local, hidden).target;
        check(!filtered.learned.containsKey("demo") && !filtered.learned.containsKey("甲\tjia")
                && filtered.learned.containsKey("甲\tyi"), "英文精确码和单字前缀隐藏不误删另一码读音");
        check(filtered.clips.equals(local.clips), "未带剪贴板时保留本机历史原序");
        local.settings.put("auto_upper", true);
        check(Boolean.TRUE.equals(BackupData.merge(local, sample()).target.settings.get("auto_upper")), "显式写入默认值也算已改");
        local = new BackupData();
        incoming = new BackupData();
        local.phrases = new ArrayList<>();
        for (int index = 0; index < 100; index++) {
            local.phrases.add(BackupData.phrase("短语" + index, ""));
            local.addClip("样本" + index, false);
        }
        incoming.phrases = phrases("超额");
        incoming.addClip("新置顶", true);
        for (int index = 0; index < 5000; index++) local.learned.put("zz" + letters(index), 1);
        incoming.learned.put("aaa", 1);
        incoming.learned.put("bbb", 9);
        plan = BackupData.merge(local, incoming);
        check(plan.lostWords == 2 && plan.target.learned.size() == 5000 && plan.target.learned.containsKey("bbb")
                && !plan.target.learned.containsKey("aaa") && !plan.target.learned.containsKey("zz" + letters(4999)), "五千条同次数本机优先再字典序");
        check(plan.lostPhrases == 1 && plan.target.phrases.equals(local.phrases), "百条常用语截断计数");
        check(plan.lostClips == 1 && plan.target.clips.get(0).getKey().equals("样本0")
                && plan.target.clips.get(99).getKey().equals("样本99"), "剪贴板合并按稳定顺序截断");
    }

    private static String letters(int index) {
        return "" + (char) ('a' + index / 676) + (char) ('a' + index / 26 % 26) + (char) ('a' + index % 26);
    }

    private static void reminder() {
        long days = 30L * 86400000;
        check(!BackupReminder.text(NOW, 0, 0).contains("建议"), "无非默认数据不催");
        check(BackupReminder.text(NOW, 0, NOW - days).contains("建议"), "未导出满三十天提醒");
        check(!BackupReminder.text(NOW, NOW - days, 0).contains("建议"), "已导出整三十天不催");
        check(BackupReminder.text(NOW, NOW - days - 1, 0).contains("建议"), "已导出超过三十天提醒");
        check(BackupReminder.text(NOW, NOW + 1, 0).contains("异常"), "时间回拨提示");
        SharedPreferences meta = new SharedPreferences();
        BackupReminder tracker = new BackupReminder(meta);
        tracker.observe(true, NOW);
        tracker.observe(true, NOW + 1);
        check(meta.getLong("since", 0) == NOW, "首次出现非默认数据只记一次");
        tracker.observe(false, NOW + 2);
        check(meta.getLong("since", 0) == 0, "无数据时停止计龄");
        tracker.exported(NOW);
        meta.failNextCommit = true;
        check(!tracker.exported(NOW + 1) && meta.getLong("last", 0) == NOW, "元数据提交失败保留原时间");
    }

    private static void rewrite(byte[] bytes) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(bytes, 0, bytes.length - 32);
        System.arraycopy(digest.digest(), 0, bytes, bytes.length - 32, 32);
        Files.write(archive.toPath(), bytes);
    }

    private static void versions() throws Exception {
        BackupData data = sample();
        data.settings.put("future", 42);
        save(data, null);
        byte[] bytes = Files.readAllBytes(archive.toPath());
        ByteBuffer header = ByteBuffer.wrap(bytes);
        header.putShort(4, (short) 1);
        rewrite(bytes);
        check(load(null).same(sample()), "旧版本可读并忽略未知设置");
        header.putShort(4, (short) (BackupFile.VERSION + 1));
        rewrite(bytes);
        check(BackupFile.inspect(archive).formatVersion > BackupFile.VERSION && load(null).same(sample()), "高版本可降级读取并识别警告");
        ByteArrayOutputStream extension = new ByteArrayOutputStream();
        extension.write(bytes, 0, bytes.length - 34);
        DataOutputStream more = new DataOutputStream(extension);
        more.writeUTF("future-section"); more.writeInt(1); more.writeUTF("new"); more.writeByte(2); more.writeInt(3);
        more.writeUTF(""); more.write(new byte[32]);
        rewrite(extension.toByteArray());
        check(load(null).same(sample()), "忽略未知分区与未知字段");
        header.putShort(6, (short) (BackupFile.VERSION + 1));
        rewrite(bytes);
        rejects(() -> load(null), "升级", "最低读取版本过高拒绝");
        header.putShort(6, (short) 1);
        header.putInt(0, 0);
        rewrite(bytes);
        rejects(() -> load(null), "损坏", "非法魔数");
        data = sample();
        data.clips = null;
        save(data, null);
        bytes = Files.readAllBytes(archive.toPath());
        int start = BackupFile.inspect(archive).encoded.length;
        bytes[start] = 2;
        rewrite(bytes);
        rejects(() -> load(null), "布尔", "严格布尔类型");
        bytes[start] = 0;
        ByteBuffer.wrap(bytes).putInt(start + 1 + 2 + "learned".length(), Integer.MAX_VALUE);
        rewrite(bytes);
        rejects(() -> load(null), "上限", "声明巨量条数不分配");
        bytes = Arrays.copyOf(bytes, BackupFile.WITHOUT_CLIPS + 1);
        rewrite(bytes);
        rejects(() -> load(null), "上限", "无剪贴板独立限额");
    }

    private static void invalid(BackupData data, String message, String label) throws Exception {
        save(data, null);
        rejects(() -> load(null), message, label);
    }

    private static void validation() throws Exception {
        BackupData data = sample();
        data.learned.put("甲\tjia", 0);
        invalid(data, "次数", "零次数");
        data = sample(); data.learned.put("a!", 1);
        invalid(data, "已学词", "非法学习键");
        data = sample(); data.learned.put("啊".repeat(65) + "\t" + "2".repeat(65), 1);
        invalid(data, "已学词", "旧式次数表拒绝六十五字记录");
        data.evolution = new WordFrequency.Snapshot(20000, new WordFrequency.Config(true, 5, 1));
        data.evolution.addLegacy(data.learned);
        invalid(data, "学习数据", "学习分区拒绝六十五字记录");
        data = sample(); data.words.add("甲\txyz");
        invalid(data, "拼音", "未知音节");
        data = sample(); data.words.add("甲乙\tjia");
        invalid(data, "我的词语", "纯汉字音节数不符");
        data = sample(); data.hidden.add("甲\t5/4");
        invalid(data, "隐藏", "非法隐藏编码");
        data = sample(); data.pins.put("bad", Arrays.asList("甲"));
        invalid(data, "置顶", "非法哈希");
        data = sample(); data.phrases = phrases("\u3000 ");
        invalid(data, "常用语", "空白常用语");
        data = sample(); data.phrases = phrases("甲".repeat(501));
        invalid(data, "长度", "常用语长度");
        data = sample(); data.addClip("乙".repeat(10001), false);
        invalid(data, "长度", "剪贴板长度");
        data = sample(); data.settings.put("auto_upper", 1);
        invalid(data, "设置", "禁止整数冒充开关");
        data = sample(); data.settings.put("learning_threshold", 11);
        invalid(data, "范围", "拒绝设置越界");
        data = sample(); data.settings.put("number_symbols", "合成非法符号");
        invalid(data, "符号", "拒绝非白名单侧栏");
        data = sample(); data.settings.put("chinese_symbols", String.join("\n", Collections.nCopies(26, "。")));
        invalid(data, "符号", "拒绝重复侧栏符号");
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String category : SymbolLayout.categories()) unique.addAll(SymbolLayout.grid(category));
        unique.remove("删除");
        unique.remove("");
        List<String> symbols = new ArrayList<>(unique);
        data.settings.put("chinese_symbols", String.join("\n", symbols.subList(0, 40)));
        save(data, null);
        check(load(null).same(data), "备份完整读写 40 个不同侧栏符号");
        data.settings.put("number_symbols", String.join("\n", symbols.subList(1, 41)));
        save(data, SECRET);
        check(load(SECRET).same(data), "加锁备份同时保留中数两列各 40 个符号及顺序");
        data.settings.put("number_symbols", String.join("\n", symbols.subList(0, 41)));
        invalid(data, "符号", "拒绝数字侧栏第 41 项");
        data.settings.remove("number_symbols");
        data.settings.put("chinese_symbols", String.join("\n", symbols.subList(0, 41)));
        invalid(data, "符号", "拒绝过长侧栏");
        data = sample(); data.phrases.add(BackupData.phrase("越界", "invalid99"));
        invalid(data, "缩写", "拒绝非法常用语缩写");
    }

    private static void prepare(BackupStore store, BackupData before, BackupData target) throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> { store.prepare(before, target, table); return null; });
        new Thread(task).start();
        try { task.get(); }
        catch (ExecutionException error) {
            if (error.getCause() instanceof IOException) throw (IOException) error.getCause();
            throw error;
        }
    }

    private static void recover(BackupStore store) throws Exception {
        FutureTask<Void> recovery = new FutureTask<>(() -> { store.recover(table); return null; });
        new Thread(recovery).start();
        recovery.get();
    }

    private static void sizeBoundary(BackupStore store) throws Exception {
        BackupData local = new BackupData(), incoming = new BackupData();
        String hash = CandidatePins.index("542");
        String prefix = "甲".repeat(124);
        for (BackupData part : Arrays.asList(local, incoming)) {
            List<String> group = new ArrayList<>();
            part.pins.put(hash, group);
            for (int index = 0; index < 5000; index++) group.add(prefix + (part == local ? "甲" : "乙") + letters(index));
            save(part, null);
            check(load(null).same(part), "大份置顶独立读写 " + (part == local ? "本机" : "备份"));
        }
        BackupData target = BackupData.merge(local, incoming).target;
        check(target.pinCount() == BackupData.MAX_ROWS, "合并后条数恰好合法");
        rejects(() -> prepare(store, local, target), "上限", "合并体积超限在落盘前拒绝，避免无法撤销");
        check(!store.needsRecovery() && !store.hasUndo() && store.snapshot(true).same(new BackupData()), "超限不启动事务");
    }

    private static void fullSentencePool() throws Exception {
        BackupData full = new BackupData();
        String suffix = "甲".repeat(63) + "\t" + "2".repeat(96);
        for (int i = 0; i < WordFrequency.LIMIT; i++)
            full.learned.put((char) (0x4e00 + i) + suffix, i + 1);
        full.evolution = new WordFrequency.Snapshot(20000, new WordFrequency.Config(true, 5, 1));
        full.evolution.addLegacy(full.learned);
        save(full, null);
        check(load(null).same(full), "五千条六十四字九十六键的整句满池备份完整往返");
    }

    private static void evolution() throws Exception {
        File directory = Files.createTempDirectory(root.toPath(), "evolve-").toFile();
        long day = 86_400_000L;
        long[] now = {20000 * day};
        WordFrequency data = WordFrequency.get(directory, () -> now[0]);
        SharedPreferences settings = new SharedPreferences();
        BackupStore store = new BackupStore(directory, new SharedPreferences(), settings,
                new SharedPreferences(), new SharedPreferences(), "0.1.56");
        try {
            settings.edit().putInt(InputSettings.THRESHOLD.key, 3).putInt(InputSettings.LIMIT, 4).putBoolean(WordFrequency.ENABLED, true).commit();
            data.add("冷\tleng");
            now[0] += 125 * day;
            String auto = "长按\tchang an";
            for (int index = 0; index < 3; index++) {
                data.learn(null, auto, 2, true, "你好", "市", 3);
                now[0] += 601_000;
            }
            data.add("时\tshi");
            String sentence = "啊我".repeat(32) + "\t" + "296".repeat(32);
            String oldExact = "你郝\t64426";
            data.add(oldExact);
            data.add(oldExact);
            data.add(sentence);
            data.correct("744", "是", true);
            data.learn(null, "草稿\tcao gao", 2, true, "不", "带", 3);
            BackupData original = store.snapshot(false);
            original.validate(table);
            save(original, SECRET);
            BackupData incoming = load(SECRET);
            try (DataInputStream rows = new DataInputStream(new ByteArrayInputStream(incoming.evolution.encode()))) {
                check(BackupFile.inspect(archive).formatVersion == 4 && "schema_version".equals(rows.readUTF())
                        && rows.readInt() == 2, "长句备份仍为容器四和学习二");
            }
            check(incoming.evolution.records.size() == 7 && incoming.learned.size() == 5
                    && incoming.learned.containsKey("冷\tleng") && incoming.evolution.config.limit == 4,
                    "加锁导出正式造词、词频、搭配和降权，保留过期次数但不泄漏草稿");
            data.clear();
            settings.edit().clear().putInt(InputSettings.THRESHOLD.key, 3).commit();
            now[0] += day * 100;
            data.learn(null, "本地\tben di", 2, true, "已有", "草稿", 3);
            BackupData before = store.snapshot(true);
            BackupData target = BackupData.merge(before, incoming).target;
            prepare(store, before, target);
            store.commit(before, target, false);
            check(InputSettings.limit(settings) == 4 && data.count(auto) == 3 && data.count("时\tshi") == 1
                    && data.tier("744", "是") == 1 && data.associations("你好").containsKey("市"),
                    "跨百天导入恢复配置、词频、降权和搭配，未按在途时间衰减");
            WordFrequency disk = new WordFrequency(directory, () -> now[0]);
            check(disk.count(sentence) == 1 && disk.count(oldExact) == 2 && disk.count("时\tshi") == 1,
                    "加锁备份恢复并重启后，六十四字九十六键、旧数字键和拼音键计数均保留");
            Composition query = new Composition(new ByteArrayInputStream("24264\tchang\n26\tan\n744\tshi\n".getBytes("UTF-8")),
                    null, new ByteArrayInputStream(new byte[(0xa000 - 0x4e00) / 8]));
            for (char digit : "2426426".toCharArray()) query.push(digit);
            check(disk.matches(query, 3).stream().anyMatch(entry -> entry.key.equals(auto) && entry.day == disk.day()
                    && entry.kind == WordFrequency.Kind.AUTO && entry.weight == 1.5), "重启后自动造词按原权重和已平移活跃日召回");
            Composition shi = new Composition(new ByteArrayInputStream("744\tshi\n".getBytes("UTF-8")),
                    new ByteArrayInputStream("是\tshi\n时\tshi\n事\tshi\n市\tshi\n".getBytes("UTF-8")),
                    new ByteArrayInputStream(new byte[(0xa000 - 0x4e00) / 8]));
            for (char digit : "744".toCharArray()) shi.push(digit);
            FrequencyRanking rank = new FrequencyRanking(disk, shi, null, List.of(), new String[]{"是", "时", "事", "市"},
                    Set.of(), 4, 3, "你好");
            check(Arrays.equals(rank.folded(), new String[]{"市", "是", "时", "事"}),
                    "重载后三次搭配第一，降权一档的原首选第二，一次的时未达三次门槛");
            BackupData installed = store.snapshot(true);
            check(BackupData.merge(installed, incoming).target.same(installed), "重复导入不翻倍且不丢本机两类草稿");
            BackupData undo = store.previous(table);
            prepare(store, installed, undo);
            store.commit(installed, undo, true);
            check(store.snapshot(true).same(before) && data.size() == 2 && data.entries().stream().allMatch(WordFrequency.Entry::draft),
                    "撤销自动进化导入完整恢复原两类草稿");
            save(sample(), null);
            BackupData legacy = load(null);
            check(legacy.evolution == null && legacy.learned.size() == 2, "旧备份缺少自动进化字段，按空扩展兼容原词频");
            prepare(store, before, legacy);
            store.commit(before, legacy, false);
            check(data.count("demo") == 3 && data.entries().stream().allMatch(entry -> entry.kind == WordFrequency.Kind.TERM)
                    && data.associations("你好").isEmpty() && data.penalties("744").isEmpty(), "导入旧词频不虚构搭配、造词或降权");
        } finally {
            for (File file : directory.listFiles()) file.delete();
            directory.delete();
        }
    }

    private static void hiddenLearning() throws Exception {
        File directory = Files.createTempDirectory(root.toPath(), "hidden-").toFile();
        WordFrequency data = WordFrequency.get(directory, () -> NOW);
        BackupStore store = new BackupStore(directory, new SharedPreferences(), new SharedPreferences(),
                new SharedPreferences(), new SharedPreferences(), "0.1.56");
        try {
            BackupData incoming = store.snapshot(false);
            incoming.hidden.add("行\t4264");
            incoming.hidden.add("朝阳\t24269264");
            save(incoming, null);

            data.correct("4264", "行", true);
            data.correct("9464", "行", true);
            String chao = "朝阳\tchao yang", zhao = "朝阳\tzhao yang";
            data.learn(null, chao, 2, true, null, null, 3);
            data.learn(null, zhao, 2, true, null, null, 3);
            check(data.tier("4264", "行") == 1 && data.tier("9464", "行") == 1
                    && data.count(chao) == 1 && data.count(zhao) == 1, "合并前两种读音各有降权或造词草稿");
            BackupData before = store.snapshot(true);
            BackupData target = BackupData.merge(before, load(null)).target;
            prepare(store, before, target);
            store.commit(before, target, false);
            WordFrequency disk = new WordFrequency(directory, () -> NOW);
            check(disk.tier("4264", "行") == 0 && disk.count(chao) == 0, "合并隐藏词清除同码降权和造词草稿");
            check(disk.tier("9464", "行") == 1 && disk.count(zhao) == 1, "合并隐藏词保留异码降权和造词草稿");
        } finally {
            for (File file : directory.listFiles()) file.delete();
            directory.delete();
        }
    }

    private static void transaction() throws Exception {
        SharedPreferences candidates = new SharedPreferences(), settings = new SharedPreferences();
        SharedPreferences phrases = new SharedPreferences(), clips = new SharedPreferences();
        BackupStore store = new BackupStore(root, candidates, settings, phrases, clips, "0.1.56");
        sizeBoundary(store);
        check(!LocalTexts.Phrases.modified(phrases) && phrases.getAll().isEmpty(), "备份提醒不初始化常用语");
        new LocalTexts.Phrases(phrases);
        phrases.edit().putString("abbr0", "　 ").putString("abbr1", "x!").commit();
        check(!LocalTexts.Phrases.modified(phrases), "默认常用语的空白和非法缩写不触发备份提醒");
        phrases.edit().putInt("abbr2", 123).commit();
        check(!LocalTexts.Phrases.modified(phrases), "非字符串缩写按无绑定处理，不触发备份提醒");
        phrases.edit().putString("abbr1", " HD ").commit();
        check(LocalTexts.Phrases.modified(phrases) && store.snapshot(false).phrases.get(1).getValue().equals("hd"),
                "只修改默认常用语的缩写也触发提醒，与快照规范化一致");
        phrases.edit().clear().commit();
        phrases.edit().putInt("count", LocalTexts.Phrases.LIMIT + 1).commit();
        rejects(() -> store.snapshot(true), "上限", "本机常用语异常条数可报告，不在主线程崩溃");
        phrases.edit().clear().commit();
        clips.edit().putInt("count", -2).commit();
        rejects(() -> store.snapshot(true), "上限", "本机剪贴板负条数不能当成未初始化");
        clips.edit().putString("count", "坏值").commit();
        rejects(() -> store.snapshot(true), "类型", "本机键类型异常时停止快照");
        clips.edit().clear().commit();
        clips.edit().putLong("time0", 123L).commit();
        settings.edit().putString("unrelated", "keep").commit();
        String toolbar = "收起,-剪贴板,选择,菜单";
        settings.edit().putString(InputSettings.TOOLBAR, toolbar).commit();
        LocalTexts.History live = LocalTexts.History.shared(clips);
        int[] refresh = {0};
        store.frequency.onManage(() -> refresh[0]++);
        settings.edit().putBoolean("log_detailed", true).putLong("log_detailed_until", 123456L).apply();
        File logs = new File(root, "logs");
        logs.mkdirs();
        File logFile = new File(logs, "log-2027-01-01-000.txt");
        java.nio.file.Files.write(logFile.toPath(), "D|日志内容".getBytes("UTF-8"));
        BackupData empty = store.snapshot(true), data = sample();
        check(!empty.settings.containsKey("log_detailed") && !empty.settings.containsKey("log_detailed_until"),
                "日志开关和到期时间均不进入手动备份快照");
        check(!empty.settings.containsKey(InputSettings.TOOLBAR), "本机工具栏顺序和隐藏项不进入备份快照");
        phrases.edit().putString("abbr1", "old").commit();
        data.phrases.add(BackupData.phrase("常用甲", "cy"));
        data.phrases.add(BackupData.phrase("常用乙", "cy"));
        data.phrases.add(BackupData.phrase("常用甲", "cj"));
        save(data, SECRET);
        check(load(SECRET).same(data), "加锁备份保留同缩写异文及同文异缩写");
        BackupData union = BackupData.merge(sample(), data).target;
        check(union.phrases.equals(data.phrases), "常用语按完整条目合并，不按缩写折叠或错位");
        prepare(store, empty, data);
        store.commit(empty, data, false);
        check(!phrases.getAll().containsKey("abbr1") && store.snapshot(true).phrases.equals(data.phrases),
                "导入无绑定条目不继承原条数范围外的残留缩写");
        check(logFile.isFile() && settings.getBoolean("log_detailed", false)
                && settings.getLong("log_detailed_until", 0) == 123456L, "导入不覆盖本机日志及诊断状态");
        check(store.snapshot(true).same(data) && refresh[0] == 1, "同步写全类并通知运行中输入法");
        check(store.snapshot(false).clips == null && store.snapshot(true).clips.size() == 2, "默认排除剪贴板仅勾选包含");
        check(live.size() == 2 && !clips.getAll().containsKey("pin0"), "剪贴板活动缓存已刷新");
        save(store.snapshot(true), null);
        String exported = new String(Files.readAllBytes(archive.toPath()), java.nio.charset.StandardCharsets.ISO_8859_1);
        check(Arrays.asList("schema_version", "exported_day", "config", "terms", "bigrams").stream().allMatch(exported::contains),
                "备份文件包含自动进化协议五字段");
        BackupData previous = store.previous(table);
        prepare(store, data, previous);
        store.commit(data, previous, true);
        check(!phrases.getAll().containsKey("abbr2") && !phrases.getAll().containsKey("abbr4"), "撤销导入不遗留缩写键");
        check(!store.hasUndo() && store.snapshot(true).same(empty) && live.size() == 0, "撤销还原缺失键及未初始化状态");
        check(clips.getLong("time0", 0) == 123L && settings.getString("unrelated", "").equals("keep"), "不改动未参与合并的旧键");
        check(toolbar.equals(settings.getString(InputSettings.TOOLBAR, "")), "导入和撤销保留本机工具栏配置");
        BackupData restored = BackupData.merge(empty, load(null)).target;
        prepare(store, empty, restored);
        store.commit(empty, restored, false);
        check(store.snapshot(true).same(data), "导出、清空、从文件合并、逐类一致");
        LocalTexts.Phrases imported = new LocalTexts.Phrases(phrases);
        check(imported.abbr(2).equals("cy") && imported.abbr(3).equals("cy") && imported.abbr(4).equals("cj")
                && imported.matches("29").size() == 2 && imported.matches("25").get(0).text.equals("常用甲"),
                "导入后重建缩写索引，同键同序且一条可单独命中");
        store.frequency.add("demo");
        live.add("新增合成内容");
        BackupData before = store.snapshot(true);
        check(before.learned.get("demo") == 4 && before.clips.size() == 3, "导入后继续学习与复制不覆盖导入内容");
        int position = 0;
        for (SharedPreferences fail : Arrays.asList(candidates, settings, phrases, clips)) {
            position++;
            prepare(store, before, empty);
            fail.failNextCommit = true;
            rejects(() -> store.commit(before, empty, false), "已回退", "逐存储注入提交失败 " + position);
            check(store.snapshot(true).same(before) && !store.needsRecovery() && store.previous(table).same(empty)
                    && new WordFrequency(root).count("demo") == 4, "回滚含词频文件且不破坏上份撤销 " + position);
        }
        prepare(store, before, empty);
        Files.move(new File(root, "import.stage").toPath(), new File(root, "import.pending").toPath());
        store.frequency.replaceSync(empty.learned);
        candidates.edit().clear().commit();
        recover(store);
        check(!store.needsRecovery() && store.snapshot(true).same(before), "模拟中途杀进程，下次启动回滚");
        prepare(store, before, empty);
        store.frequency.add("demo");
        rejects(() -> store.commit(before, empty, false), "重新预览", "预览后本机变化拒绝旧计划");
        store.frequency.replaceSync(before.learned);
        validation();
        check(store.snapshot(true).same(before), "畸形文件整包拒绝本机不变");
        live.edit(live.entry(1), live.text(0));
        BackupData duplicate = store.snapshot(true);
        check(duplicate.clips.size() == 3 && !duplicate.clips.get(0).getValue() && !duplicate.clips.get(1).getValue(),
                "编辑产生同文条目，快照保留原顺序且无置顶");
        prepare(store, duplicate, empty);
        store.commit(duplicate, empty, false);
        check(store.previous(table).same(duplicate), "撤销快照不提前去重");
        File reverting = new File(root, "import.reverting");
        prepare(store, empty, duplicate);
        Files.move(new File(root, "import.stage").toPath(), reverting.toPath());
        store.frequency.replaceSync(duplicate.learned);
        check(store.needsRecovery(), "启动检查能识别待恢复的撤销日志");
        recover(store);
        check(store.snapshot(true).same(empty) && new WordFrequency(root).size() == 0
                        && !reverting.exists() && store.previous(table).same(duplicate),
                "撤销提交前进程中断，恢复撤销前状态并保留撤销资格");
        prepare(store, empty, duplicate);
        clips.failNextCommit = true;
        rejects(() -> store.commit(empty, duplicate, true), "已回退", "撤销最后一处偏好提交失败可回退");
        check(!store.needsRecovery() && store.previous(table).same(duplicate) && store.snapshot(true).same(empty),
                "撤销失败不消耗上次快照");
        prepare(store, empty, duplicate);
        store.commit(empty, duplicate, true);
        save(empty, null);
        Files.copy(archive.toPath(), reverting.toPath());
        recover(store);
        check(store.snapshot(true).same(duplicate) && !reverting.exists() && !store.hasUndo(),
                "撤销提交后清理前中断，不重复撤销也不回滚已完成的撤销");
        save(sample(), null);
        byte[] old = Files.readAllBytes(archive.toPath());
        ByteBuffer.wrap(old).putShort(4, (short) 2);
        rewrite(old);
        BackupData legacy = load(null);
        prepare(store, duplicate, legacy);
        store.commit(duplicate, legacy, false);
        check(store.snapshot(true).same(legacy) && phrases.getAll().keySet().stream().noneMatch(key -> key.startsWith("abbr")),
                "旧备份无缩写按空导入，不从原有条目串入");
        prepare(store, legacy, duplicate);
        store.commit(legacy, duplicate, true);
        check(store.snapshot(true).same(duplicate), "撤销旧备份恢复完整常用语绑定和顺序");
    }

    private static BackupStore emptyStore() throws IOException {
        return new BackupStore(Files.createTempDirectory(root.toPath(), "device-").toFile(), new SharedPreferences(),
                new SharedPreferences(), new SharedPreferences(), new SharedPreferences(), "0.1.81");
    }

    private static void apply(BackupStore store, BackupData incoming) throws Exception {
        BackupData local = store.snapshot(true);
        BackupData target = BackupData.merge(local, incoming).target;
        prepare(store, local, target);
        store.commit(local, target, false);
    }

    private static KeyLayout localOnly(SharedPreferences settings, int slot) {
        InputSettings.Tools tools = new InputSettings.Tools(settings);
        tools.add(slot == 1 ? "设置" : "标记问题");
        tools.show("剪贴板", false);
        KeyLayout layout = new KeyLayout();
        for (String page : LayoutGrid.IDS) layout.swap(page, slot, slot + 1);
        check(LayoutStore.save(settings, layout) && layout.same(LayoutStore.read(settings.snapshot()))
                && LayoutGrid.IDS.stream().allMatch(id -> layout.custom(id) != null)
                && new InputSettings.Tools(settings.snapshot()).visible().equals(tools.visible()),
                "四页布局与工具栏保存重读 " + slot);
        return layout;
    }

    private static void settingsAudit() throws Exception {
        BackupStore source = emptyStore(), dest = emptyStore();
        SharedPreferences prefs = source.settings;
        List<InputSettings.Setting> items = Arrays.asList(InputSettings.UPPER, InputSettings.ENGLISH, InputSettings.BEAM, InputSettings.NEURAL,
                InputSettings.RESTORE_PINYIN, InputSettings.DELETE_SWIPE, InputSettings.AUTO_CALCULATE,
                InputSettings.QUICK_SYMBOLS, InputSettings.SOUND, InputSettings.LEARNING, InputSettings.VIBRATION,
                InputSettings.STRONG_AMPLITUDE, InputSettings.ROW_HEIGHT, InputSettings.CANDIDATE_HEIGHT,
                InputSettings.CANDIDATE_SIZE, InputSettings.PROMOTIONS, InputSettings.THRESHOLD,
                InputSettings.CHINESE_SYMBOLS, InputSettings.NUMBER_SYMBOLS);
        for (InputSettings.Setting item : items) {
            if (item instanceof InputSettings.Flag) {
                InputSettings.Flag flag = (InputSettings.Flag) item;
                flag.save(prefs, !flag.read(prefs));
            } else if (item instanceof InputSettings.Size) {
                InputSettings.Size size = (InputSettings.Size) item;
                size.save(prefs, size.fallback == size.min ? size.max : size.min);
            } else ((SymbolColumn) item).edit(prefs).move(0, 1);
        }
        localOnly(prefs, 1);
        KeyLayout layout = localOnly(dest.settings, 2);
        Map<String, ?> untouched = dest.settings.getAll();
        prefs.edit().putBoolean("log_detailed", true).putLong("log_detailed_until", NOW)
                .putString("unrelated", "keep").apply();
        BackupData sample = sample();
        source.candidates.edit().putString(PersonalWords.WORDS, sample.words.get(0))
                .putString(PersonalWords.HIDDEN, sample.hidden.get(0))
                .putString(CandidatePins.index("542"), "甲\n丙").apply();
        source.phrases.edit().putInt("count", 0).apply();
        LocalTexts.Phrases phrases = new LocalTexts.Phrases(source.phrases);
        phrases.add("常用\n语😀", "CY");
        phrases.add("第二行", "cy");
        LocalTexts.History history = LocalTexts.History.shared(source.clips);
        history.add("第一条");
        history.add("第二条😀");
        for (String key : Arrays.asList("甲\tjia", "demo", "今天去图书馆\t546842648887484268",
                "Hello世界\t43556744543", "HelloWorld\t4355696753")) {
            source.frequency.add(key);
            source.frequency.add(key);
        }
        BackupData original = source.snapshot(true);
        original.validate(table);
        check(original.learned.size() == 5 && original.settings.size() == items.size(), "五种学习键与全部十九项可移植设置入快照");
        save(source.snapshot(false), null);
        BackupStore keep = emptyStore();
        LocalTexts.History.shared(keep.clips).add("本机记录");
        apply(keep, load(null));
        check(keep.snapshot(true).clips.equals(List.of(Map.entry("本机记录", false))), "未勾剪贴板导入保留本机历史");
        save(original, SECRET);
        ByteArrayOutputStream delivered = new ByteArrayOutputStream();
        check(new BackupReminder(new SharedPreferences()).deliver(archive, delivered), "加锁文件输出到用户流");
        BackupFile.copy(new ByteArrayInputStream(delivered.toByteArray()), archive);
        BackupData incoming = load(SECRET);
        check(original.same(incoming), "勾选剪贴板的加锁文件复制与解锁全字段一致");
        apply(dest, incoming);
        BackupData actual = dest.snapshot(true);
        for (String key : original.learned.keySet())
            check(actual.learned.get(key) == 2 && actual.evolution.records.get(key).same(original.evolution.records.get(key)),
                    "合并后次数、权重、日期 " + key.replace('\t', '/'));
        check(actual.words.equals(original.words) && actual.hidden.equals(original.hidden)
                && actual.pins.equals(original.pins) && actual.phrases.equals(original.phrases)
                && actual.clips.equals(original.clips), "自定义词、隐藏、置顶顺序、带缩写常用语及历史逐行一致");
        check(untouched.entrySet().stream().allMatch(e -> e.getValue().equals(dest.settings.getAll().get(e.getKey())))
                && LayoutStore.read(dest.settings).same(layout) && dest.settings.getAll().size() == untouched.size() + items.size(),
                "导入既不携带源端布局及工具栏也不覆盖目的端，诊断及无关键未写入");
        for (InputSettings.Setting item : items) {
            SharedPreferences copy = dest.settings.snapshot();
            Map<String, ?> others = copy.getAll();
            Object value = others.remove(item.key);
            boolean saved = item.modified(copy) && value.equals(prefs.getAll().get(item.key));
            item.reset(copy);
            check(saved && !item.modified(copy.snapshot()) && copy.getAll().equals(others), item.key + " 导入重读、单项恢复只删本键");
        }
        apply(dest, incoming);
        check(dest.snapshot(true).same(actual), "再次导入权重、计数及各区均不变");
        Map<String, ?> all = prefs.getAll();
        check(!InputSettings.resetAll(prefs, false) && prefs.getAll().equals(all), "取消恢复全部默认零改动");
        InputSettings.resetAll(prefs, true);
        BackupData reset = source.snapshot(true);
        check(prefs.snapshot().getAll().equals(Map.of("unrelated","keep")) && reset.settings.isEmpty()
                && items.stream().noneMatch(item -> item.modified(prefs)) && LayoutStore.read(prefs) == null
                && reset.learned.equals(original.learned) && reset.pins.equals(original.pins)
                && reset.words.equals(original.words) && reset.hidden.equals(original.hidden)
                && reset.phrases.equals(original.phrases) && reset.clips.equals(original.clips),
                "全局恢复关诊断、复原工具栏布局与十七项设置，保留六类数据和无关键");
        byte[] valid = delivered.toByteArray();
        for (int n : new int[]{0, 7, valid.length / 2, valid.length - 1, valid.length, BackupFile.MAX_FILE + 1}) {
            byte[] input = Arrays.copyOf(valid, n);
            if (n == valid.length) input[n / 2] ^= 1;
            boolean rejected = false;
            try {
                BackupFile.copy(new ByteArrayInputStream(input), archive);
                apply(dest, load(SECRET));
            } catch (IOException expected) { rejected = true; }
            check(rejected && dest.snapshot(true).same(actual) && dest.previous(table).same(actual) && !dest.needsRecovery(),
                    "拒绝坏流，保留本机和既有撤销 " + n);
        }
        // Fail during install and again on rollback. The pending journal must survive until recovery.
        BackupData target = new BackupData();
        prepare(dest, actual, target);
        dest.settings.failNextCommit = dest.phrases.failNextCommit = true;
        rejects(() -> dest.commit(actual, target, false), "恢复未完成", "提交和回滚连续失败");
        check(dest.needsRecovery(), "双失败保留提交日志");
        recover(dest);
        check(!dest.needsRecovery() && dest.snapshot(true).same(actual) && dest.previous(table).same(actual),
                "启动恢复全量数据并保留前次撤销");
    }

    private static void legacyFiles() throws Exception {
        for (int version = 1; version <= 3; version++) {
            ByteArrayOutputStream raw = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(raw);
            out.writeInt(0x4a47424b); out.writeShort(version); out.writeShort(version);
            out.writeBoolean(false); out.writeLong(NOW); out.writeUTF("0.1.56"); out.write(new byte[33]);
            out.writeBoolean(true);
            out.writeUTF("learned"); out.writeInt(1); out.writeUTF("甲\tjia"); out.writeByte(2); out.writeInt(7);
            out.writeUTF("settings"); out.writeInt(2);
            out.writeUTF("auto_upper"); out.writeByte(3); out.writeBoolean(false);
            out.writeUTF("obsolete"); out.writeByte(2); out.writeInt(1);
            out.writeUTF("words"); out.writeInt(0);
            out.writeUTF("hidden"); out.writeInt(0);
            out.writeUTF("pins"); out.writeInt(1); out.writeUTF(CandidatePins.index("542")); out.writeByte(1); out.writeUTF("甲");
            out.writeUTF("clips"); out.writeInt(1); out.writeUTF("旧剪贴"); out.writeByte(3); out.writeBoolean(true);
            if (version >= 2) {
                out.writeUTF("phrases"); out.writeInt(1); out.writeUTF(version == 3 ? "cy" : "");
                out.writeByte(1); out.writeUTF("旧常用语");
            }
            out.writeUTF(""); out.write(new byte[32]);
            rewrite(raw.toByteArray());
            BackupStore store = emptyStore();
            apply(store, load(null));
            BackupData data = store.snapshot(true);
            check(data.learned.equals(Map.of("甲\tjia", 7)) && data.settings.equals(Map.of("auto_upper", false))
                    && data.pins.get(CandidatePins.index("542")).equals(List.of("甲"))
                    && data.clips.equals(List.of(Map.entry("旧剪贴", false))) && (version == 1 ? data.phrases == null
                    : data.phrases.equals(List.of(BackupData.phrase("旧常用语", version == 3 ? "cy" : "")))),
                    "独立构造格式 " + version + " 无进化分区旧档，落库后重读");
        }
    }

    private static void repeatedPhrases() throws Exception {
        BackupStore from = emptyStore(), to = emptyStore();
        from.phrases.edit().putInt("count", 0).apply();
        LocalTexts.Phrases list = new LocalTexts.Phrases(from.phrases);
        list.add("重复", "cf");
        list.add("中间");
        list.add("重复", "cf");
        BackupData original = from.snapshot(false);
        save(original, null);
        apply(to, load(null));
        check(to.snapshot(false).phrases.equals(original.phrases) && original.phrases.size() == 3,
                "同文同缩写的两条独立常用语往返保序");
        apply(to, load(null));
        apply(to, new BackupData());
        check(to.snapshot(false).phrases.equals(original.phrases), "重导或导入无常用语的旧档不增删本机重复行");
    }

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("backup-synthetic-").toFile();
        archive = new File(root, "sample");
        table = new PersonalWords.Readings(new ByteArrayInputStream("542\tjia\n94\tyi\n".getBytes("UTF-8")), new ByteArrayInputStream(new byte[0]));
        try {
            codec();
            fullSentencePool();
            delivery();
            versions();
            merge();
            reminder();
            transaction();
            evolution();
            hiddenLearning();
            settingsAudit();
            legacyFiles();
            repeatedPhrases();
            System.out.println("BackupTest passed=" + passed + " failed=0 skipped=0");
        } finally {
            for (File file : root.listFiles()) file.delete();
            root.delete();
        }
    }
}
