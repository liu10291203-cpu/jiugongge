package app.jiugong.ime;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.security.*;
import java.util.*;
import javax.crypto.*;
import javax.crypto.spec.*;

import static app.jiugong.ime.BackupData.*;

final class BackupFile {
    static final int VERSION = 4, MAX_FILE = 10 * 1024 * 1024, WITHOUT_CLIPS = 4 * 1024 * 1024;
    // 5,000 maximum-length TERM rows use 1,585,000 bytes, before pairs and journal drafts.
    private static final int MAX_LEARNING = 2 * 1024 * 1024;
    private static final int MAGIC = 0x4a47424b, ROUNDS = 210000, SHA_SIZE = 32;
    private static final int STRING = 1, INTEGER = 2, BOOLEAN = 3;
    private static final String BROKEN = "文件已损坏或不完整";

    static final class Header {
        final int formatVersion, minReaderVersion, rounds;
        final boolean locked;
        final long time;
        final String app;
        final byte[] salt = new byte[16], iv = new byte[12];
        final byte[] encoded;

        Header(RandomAccessFile file) throws IOException {
            if (file.readInt() != MAGIC) throw new IOException(BROKEN);
            formatVersion = file.readUnsignedShort();
            minReaderVersion = file.readUnsignedShort();
            int flag = file.readUnsignedByte();
            locked = flag == 1;
            time = file.readLong();
            app = file.readUTF();
            int algorithm = file.readUnsignedByte();
            rounds = file.readInt();
            file.readFully(salt);
            file.readFully(iv);
            if (flag > 1 || formatVersion < 1 || minReaderVersion < 1 || time <= 0 || !app.matches("[0-9][0-9.]{0,31}")
                    || algorithm != flag || (locked ? rounds < 200000 || rounds > 310000 : rounds != 0))
                throw new IOException(BROKEN);
            encoded = new byte[(int) file.getFilePointer()];
            file.seek(0);
            file.readFully(encoded);
        }

        Header(boolean lock, long timestamp, String version, boolean abbreviations, boolean evolution) throws IOException {
            formatVersion = VERSION;
            minReaderVersion = evolution ? 4 : abbreviations ? 3 : 1;
            time = timestamp;
            locked = lock;
            app = version;
            rounds = lock ? ROUNDS : 0;
            if (lock) {
                SecureRandom random = new SecureRandom();
                random.nextBytes(salt);
                random.nextBytes(iv);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream output = new DataOutputStream(bytes);
            output.writeInt(MAGIC);
            output.writeShort(formatVersion);
            output.writeShort(minReaderVersion);
            output.writeBoolean(locked);
            output.writeLong(time);
            output.writeUTF(app);
            output.writeByte(locked ? 1 : 0);
            output.writeInt(rounds);
            output.write(salt);
            output.write(iv);
            encoded = bytes.toByteArray();
        }

        Cipher cipher(int mode, char[] password) throws GeneralSecurityException, IOException {
            if (password == null || password.length == 0) throw new IOException("请输入口令");
            byte[] key = derive(password, salt, rounds);
            try {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
                cipher.updateAAD(encoded);
                return cipher;
            } finally { Arrays.fill(key, (byte) 0); }
        }
    }

    static byte[] derive(char[] password, byte[] salt, int rounds) throws GeneralSecurityException {
        ByteBuffer bytes = StandardCharsets.UTF_8.encode(CharBuffer.wrap(password));
        Mac mac = Mac.getInstance("HmacSHA256");
        try { mac.init(new SecretKeySpec(bytes.array(), 0, bytes.remaining(), "HmacSHA256")); }
        finally { Arrays.fill(bytes.array(), (byte) 0); }
        mac.update(salt);
        byte[] block = mac.doFinal(new byte[]{0, 0, 0, 1});
        byte[] result = block.clone();
        for (int round = 1; round < rounds; round++) {
            mac.update(block);
            mac.doFinal(block, 0);
            for (int index = 0; index < block.length; index++) result[index] ^= block[index];
        }
        Arrays.fill(block, (byte) 0);
        return result;
    }

    private static MessageDigest sha() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    static void copy(InputStream input, File destination) throws IOException {
        if (input == null) throw new IOException("无法打开文件");
        try (OutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[16384];
            int total = 0, count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                bound(total, MAX_FILE);
                output.write(buffer, 0, count);
            }
        }
    }

    static Header inspect(File source) throws IOException {
        if (source.length() > MAX_FILE) throw new IOException("文件超出大小上限");
        try (RandomAccessFile file = new RandomAccessFile(source, "r")) {
            Header header = new Header(file);
            long remaining = file.length() - SHA_SIZE;
            if (remaining <= header.encoded.length + (header.locked ? 16 : 0)) throw new IOException(BROKEN);
            file.seek(0);
            MessageDigest digest = sha();
            byte[] buffer = new byte[16384];
            while (remaining > 0) {
                int size = (int) Math.min(remaining, buffer.length);
                file.readFully(buffer, 0, size);
                digest.update(buffer, 0, size);
                remaining -= size;
            }
            byte[] expected = new byte[SHA_SIZE];
            file.readFully(expected);
            if (!MessageDigest.isEqual(expected, digest.digest())) throw new IOException(BROKEN);
            if (header.minReaderVersion > VERSION) throw new IOException("备份需要更高版本，请升级后导入");
            if (header.minReaderVersion > header.formatVersion) throw new IOException(BROKEN);
            return header;
        } catch (EOFException | UTFDataFormatException error) { throw new IOException(BROKEN); }
    }

    static void checkSnapshotSize(BackupData data, String version) throws IOException {
        write(new OutputStream() {
            @Override public void write(int value) { }
            @Override public void write(byte[] bytes, int start, int length) { }
        }, data, null, 1L, version, true);
    }

    static void write(OutputStream destination, BackupData data, char[] password, long time, String version) throws IOException {
        write(destination, data, password, time, version, false);
    }

    static void writeJournal(OutputStream destination, BackupData data, String version) throws IOException {
        write(destination, data, null, System.currentTimeMillis(), version, true);
    }

    private static void write(OutputStream destination, BackupData data, char[] password, long time, String version, boolean journal) throws IOException {
        boolean abbreviations = data.phrases != null && data.phrases.stream().anyMatch(item -> !item.getValue().isEmpty());
        WordFrequency.Snapshot learning = data.evolution;
        if (learning != null && !journal) learning = learning.portable();
        Header header = new Header(password != null && password.length > 0, time, version, abbreviations, learning != null);
        MessageDigest digest = sha();
        DigestOutputStream checked = new DigestOutputStream(destination, digest);
        checked.write(header.encoded);
        try {
            Cipher cipher = header.locked ? header.cipher(Cipher.ENCRYPT_MODE, password) : null;
            OutputStream sink = new OutputStream() {
                int size = header.encoded.length + SHA_SIZE + (header.locked ? 16 : 0);
                @Override public void write(int value) throws IOException { write(new byte[]{(byte) value}, 0, 1); }
                @Override public void write(byte[] bytes, int start, int length) throws IOException {
                    size += length;
                    bound(size, data.clips == null ? WITHOUT_CLIPS : MAX_FILE);
                    if (cipher == null) checked.write(bytes, start, length);
                    else {
                        byte[] block = cipher.update(bytes, start, length);
                        if (block != null) checked.write(block);
                    }
                }
            };
            DataOutputStream body = new DataOutputStream(new BufferedOutputStream(sink));
            body.writeBoolean(data.clips != null);
            section(body, "learned", learning == null ? data.learned : learning.counts());
            if (learning != null) {
                byte[] bytes = learning.encode();
                bound(bytes.length, MAX_LEARNING);
                body.writeUTF("evolution");
                body.writeInt(bytes.length);
                body.write(bytes);
                // Version-4 readers skip unknown typed sections. Keep chunks below
                // writeUTF's 65535-byte bound even when every byte takes two chars.
                byte[] extra = data.evolution.extension(journal);
                bound(extra.length, MAX_LEARNING);
                body.writeUTF("personal_v1");
                body.writeInt((extra.length + 31999) / 32000);
                for (int i = 0; i < extra.length; i += 32000)
                    row(body, "", new String(extra, i, Math.min(32000, extra.length-i),
                            java.nio.charset.StandardCharsets.ISO_8859_1));
                if (!data.evolution.memory.promoted.isEmpty())
                    section(body, "vocabulary_v1", data.evolution.memory.promoted);
                if (data.evolution.memory.edits.size() > 0) {
                    ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                    data.evolution.memory.edits.write(new DataOutputStream(encoded));
                    byte[] pairs = encoded.toByteArray();
                    body.writeUTF("edits_v1");
                    body.writeInt((pairs.length+31999)/32000);
                    for (int i=0; i<pairs.length; i+=32000)
                        row(body, "", new String(pairs,i,Math.min(32000,pairs.length-i),
                                java.nio.charset.StandardCharsets.ISO_8859_1));
                }
            }
            section(body, "settings", data.settings);
            rows(body, "words", data.words);
            rows(body, "hidden", data.hidden);
            body.writeUTF("pins");
            body.writeInt(data.pinCount());
            for (Map.Entry<String, List<String>> group : data.pins.entrySet())
                for (String word : group.getValue()) row(body, group.getKey(), word);
            if (data.phrases != null) {
                body.writeUTF("phrases");
                body.writeInt(data.phrases.size());
                for (Map.Entry<String, String> phrase : data.phrases) row(body, phrase.getValue(), phrase.getKey());
            }
            if (data.clips != null) {
                body.writeUTF("clips");
                body.writeInt(data.clips.size());
                for (Map.Entry<String, Boolean> clip : data.clips) row(body, clip.getKey(), clip.getValue());
            }
            body.writeUTF("");
            body.flush();
            if (cipher != null) checked.write(cipher.doFinal());
            destination.write(digest.digest());
            destination.flush();
        } catch (GeneralSecurityException error) { throw new IOException("无法加锁", error); }
    }

    private static void rows(DataOutputStream body, String name, List<String> rows) throws IOException {
        body.writeUTF(name);
        body.writeInt(rows.size());
        for (String text : rows) row(body, "", text);
    }

    private static void section(DataOutputStream body, String name, Map<String, ?> values) throws IOException {
        body.writeUTF(name);
        body.writeInt(values.size());
        for (Map.Entry<String, ?> item : values.entrySet()) row(body, item.getKey(), item.getValue());
    }

    private static void row(DataOutputStream body, String key, Object value) throws IOException {
        body.writeUTF(checkedText(key));
        if (value instanceof Integer) { body.writeByte(INTEGER); body.writeInt((Integer) value); }
        else if (value instanceof Boolean) { body.writeByte(BOOLEAN); body.writeBoolean((Boolean) value); }
        else { body.writeByte(STRING); body.writeUTF(checkedText((String) value)); }
    }

    static BackupData read(File source, char[] password, PersonalWords.Readings table) throws IOException {
        return read(source, password, table, false);
    }

    static BackupData readJournal(File source, PersonalWords.Readings table) throws IOException {
        return read(source, null, table, true);
    }

    private static BackupData read(File source, char[] password, PersonalWords.Readings table, boolean journal) throws IOException {
        Header header = inspect(source);
        long length = source.length() - header.encoded.length - SHA_SIZE;
        File plain = null;
        try (FileInputStream stream = new FileInputStream(source)) {
            stream.getChannel().position(header.encoded.length);
            if (!header.locked) return parse(stream, length, source.length(), table, journal);
            Cipher cipher = header.cipher(Cipher.DECRYPT_MODE, password);
            plain = File.createTempFile("unlock-", ".tmp", source.getParentFile());
            try (FileOutputStream output = new FileOutputStream(plain); FileInputStream input = new FileInputStream(plain)) {
                if (!plain.delete()) throw new IOException("无法保护解锁临时文件");
                byte[] buffer = new byte[16384];
                while (length > 0) {
                    int size = stream.read(buffer, 0, (int) Math.min(buffer.length, length));
                    if (size < 0) throw new EOFException();
                    byte[] block = cipher.update(buffer, 0, size);
                    if (block != null) output.write(block);
                    length -= size;
                }
                output.write(cipher.doFinal());
                return parse(input, output.getChannel().size(), source.length(), table, journal);
            }
        } catch (BadPaddingException wrong) { throw new IOException("口令错误请重试"); }
        catch (GeneralSecurityException error) { throw new IOException("无法解锁", error); }
        catch (EOFException | UTFDataFormatException error) { throw new IOException(BROKEN); }
        finally { if (plain != null) plain.delete(); }
    }

    private static boolean flag(DataInputStream input) throws IOException {
        int value = input.readUnsignedByte();
        require(value <= 1, "布尔值");
        return value != 0;
    }

    private static String string(DataInputStream input) throws IOException {
        return checkedText(input.readUTF());
    }

    private static String checkedText(String value) throws IOException {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (Character.isHighSurrogate(current)) {
                require(++index < value.length() && Character.isLowSurrogate(value.charAt(index)), "字符");
            } else require(!Character.isLowSurrogate(current), "字符");
        }
        return value;
    }

    private static BackupData parse(InputStream stream, long length, long fileSize, PersonalWords.Readings table, boolean journal) throws IOException {
        DataInputStream input = new DataInputStream(new BufferedInputStream(stream));
        long trailing = input.available() - length;
        boolean withClips = flag(input);
        if (!withClips && fileSize > WITHOUT_CLIPS) throw new IOException("不含剪贴板的文件超出大小上限");
        BackupData data = new BackupData();
        Set<String> seen = new HashSet<>();
        Map<String,String> vocabulary = new LinkedHashMap<>();
        ByteArrayOutputStream personal = new ByteArrayOutputStream(), edits = new ByteArrayOutputStream();
        for (;;) {
            String section = string(input);
            if (section.isEmpty()) break;
            bound(section.length(), 64);
            require(seen.add(section), "重复分区");
            bound(seen.size(), 64);
            int count = input.readInt();
            if (section.equals("evolution")) {
                bound(count, MAX_LEARNING);
                byte[] bytes = new byte[count];
                input.readFully(bytes);
                try { data.evolution = WordFrequency.Snapshot.decode(bytes, journal); }
                catch (IOException invalid) { throw new IOException("学习数据无效", invalid); }
                continue;
            }
            bound(count, MAX_ROWS);
            switch (section) {
                case "learned": bound(count, WordFrequency.LIMIT); break;
                case "settings": bound(count, 128); break;
                case "phrases": bound(count, LocalTexts.Phrases.LIMIT); data.phrases = new ArrayList<>(); break;
                case "clips": bound(count, LocalTexts.History.LIMIT); data.clips = new ArrayList<>(); break;
            }
            for (int index = 0; index < count; index++) {
                String key = string(input);
                Object value;
                switch (input.readUnsignedByte()) {
                    case STRING: value = string(input); break;
                    case INTEGER: value = input.readInt(); break;
                    case BOOLEAN: value = flag(input); break;
                    default: throw new IOException("数据类型无效");
                }
                switch (section) {
                    case "vocabulary_v1":
                        require(count <= PersonalMemory.TERMS && value instanceof String
                                && PersonalMemory.wordEntry(key,(String)value)
                                && vocabulary.put(key,(String)value) == null, "晋升词表");
                        break;
                    case "edits_v1":
                    case "personal_v1":
                        ByteArrayOutputStream buffer = section.equals("edits_v1") ? edits : personal;
                        require(key.isEmpty() && value instanceof String, "组合数据类型");
                        String chunk = (String) value;
                        bound(buffer.size() + chunk.length(), MAX_LEARNING);
                        for (int j = 0; j < chunk.length(); j++) {
                            require(chunk.charAt(j) < 256, "组合数据");
                            buffer.write(chunk.charAt(j));
                        }
                        break;
                    case "learned":
                        require(value instanceof Integer && data.learned.put(key, (Integer) value) == null, "已学词类型或重复键"); break;
                    case "settings":
                        if (InputSettings.find(key) != null) require(data.settings.put(key, value) == null, "重复设置");
                        break;
                    case "pins":
                        require(value instanceof String && HASH.matcher(key).matches(), "置顶编码或类型");
                        data.pins.computeIfAbsent(key, ignored -> new ArrayList<>()).add((String) value);
                        break;
                    case "phrases":
                        require(value instanceof String, "常用语类型");
                        data.phrases.add(phrase((String) value, key));
                        break;
                    case "words": case "hidden":
                        require(key.isEmpty() && value instanceof String, "文本类型");
                        (section.equals("words") ? data.words : data.hidden).add((String) value);
                        break;
                    case "clips":
                        require(value instanceof Boolean, "剪贴板类型");
                        data.addClip(key, (Boolean) value);
                        break;
                }
            }
        }
        require(input.available() == trailing && (data.clips != null) == withClips && seen.contains("learned")
                && seen.contains("words") && seen.contains("hidden") && seen.contains("pins") && seen.contains("settings"), "备份结构");
        if (seen.contains("personal_v1")) {
            require(data.evolution != null && data.learned.equals(data.evolution.counts()), "学习分区");
            data.evolution.extend(personal.toByteArray());
            data.learned.putAll(data.evolution.counts());
        }
        if (seen.contains("vocabulary_v1")) {
            require(data.evolution != null, "晋升词表分区");
            vocabulary.forEach(data.evolution.memory::addWord);
        }
        if (seen.contains("edits_v1")) {
            require(data.evolution != null, "纠错分区");
            DataInputStream pairs = new DataInputStream(new ByteArrayInputStream(edits.toByteArray()));
            data.evolution.memory.edits.read(pairs);
            require(pairs.read() == -1, "纠错分区尾部");
        }
        if (data.evolution != null) {
            WordFrequency.Config config = data.evolution.config;
            if (!config.enabled) data.settings.putIfAbsent(WordFrequency.ENABLED, false);
            if (config.limit != InputSettings.PROMOTIONS.fallback) data.settings.putIfAbsent(InputSettings.LIMIT, config.limit);
            if (config.minimum != InputSettings.THRESHOLD.fallback) data.settings.putIfAbsent(InputSettings.THRESHOLD.key, config.minimum);
        }
        data.validate(table);
        return data;
    }
}
