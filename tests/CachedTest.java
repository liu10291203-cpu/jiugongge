package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class CachedTest {
    private static void deploymentChecks(Path root) throws Exception {
        EngineTest.check(!Rime.open("x".repeat(4096), false)
                && !Rime.open("x".repeat(4080), true) && Rime.lookup("64").length > 0,
                "根目录或方案路径过长安全失败，原会话仍可用");
        Path other = Files.createTempDirectory(root, "switch-");
        RimeDeployment data = new RimeDeployment(other.toFile());
        data.begin();
        for (String file : List.of("default.yaml", "jiugong.schema.yaml"))
            Files.copy(root.resolve(file), other.resolve(file));
        Path dictionary = other.resolve("pinyin_simp.dict.yaml");
        Files.copy(Path.of("engine/data/pinyin_simp.dict.yaml"), dictionary);
        EngineTest.check(Rime.open(other.toString(), true) && data.complete() && Rime.lookup("64").length > 0,
                "重复打开切换根目录，在新目录生成全部编译产物并查询");
        EngineTest.check(!Arrays.asList(Rime.lookup("a'mao'a'gou")).contains("阿猫阿狗"),
                "升级前原始词库编译缓存不含补表样本");
        EngineTest.check(Rime.open(root.toString(), false) && Rime.lookup("64").length > 0,
                "切回缓存目录可正常查询");
        Rime.closeSession();

        Path marker = other.resolve("ready");
        EngineTest.check(data.needsDeploy(), "编译完整但没有标记需重部署");
        Files.createFile(marker);
        EngineTest.check(data.needsDeploy(), "旧版空标记需重部署");
        Files.writeString(marker, "rime-assets-1");
        EngineTest.check(data.complete() && data.needsDeploy(), "真实旧词库完整缓存和版本 1 标记触发重部署");
        Files.writeString(marker, "rime-assets-2");
        EngineTest.check(data.complete() && data.needsDeploy(), "版本 2 标记即使缓存完整仍触发重部署");
        Files.writeString(marker, "rime-assets-4");
        EngineTest.check(data.complete() && data.needsDeploy(), "版本 4 即使编译产物齐全也需更新词条和数字别名");
        Files.writeString(marker, "rime-assets-5");
        EngineTest.check(data.complete() && data.needsDeploy(), "版本 5 编译缓存完整仍须部署网络与 AI 词条");
        data.begin();
        EngineTest.check(!Files.exists(marker) && !data.complete() && data.needsDeploy(),
                "重部署先使旧标记和编译缓存失效，中断可重试");
        Files.copy(root.resolve("pinyin_simp.dict.yaml"), dictionary, StandardCopyOption.REPLACE_EXISTING);
        EngineTest.check(Rime.open(other.toString(), true) && data.complete() && Rime.lookup("64").length > 0,
                "旧版升级重新编译成功");
        EngineTest.check(Arrays.asList(Rime.lookup("a'mao'a'gou")).contains("阿猫阿狗"), "同目录升级后完整拼音可查成语");
        Rime.closeSession();
        data.markReady();
        EngineTest.check(!data.needsDeploy() && Rime.open(other.toString(), false)
                && Arrays.asList(Rime.lookup("a'mao'a'gou")).contains("阿猫阿狗"), "复用版本 6 现有缓存仍可查成语");
        EngineTest.check(Rime.lookup("368226")[0].equals("豆包") && Rime.lookup("636446")[0].equals("能够")
                && Rime.lookup("78265426746")[0].equals("全简拼") && Rime.lookup("hm")[0].equals("噷"), "复用编译缓存含新增词条，自动补全不锁死，显式 hm 仍可查");
        for (String line : Files.readAllLines(Path.of("engine/data/phrase-extra.tsv")).subList(40, 146)) {
            String[] parts = line.split("\t");
            EngineTest.check(Arrays.asList(Rime.lookup(parts[1].replace(" ", "'"))).contains(parts[0]),
                    "版本 6 复用缓存完整拼音查到 " + parts[0]);
        }
        Rime.closeSession();
        String version = Files.readString(marker);
        EngineTest.check("rime-assets-6".equals(version) && RimeDeployment.needsDeploy("rime-assets-5", true),
                "词库部署标记升至 6，旧版即使缓存完整仍重部署");
        EngineTest.check(!version.isEmpty() && !data.needsDeploy()
                && !RimeDeployment.needsDeploy(version, true) && RimeDeployment.needsDeploy(version, false),
                "版本写入后完整缓存可复用，缺产物仍需重部署");
        String old = "!" + version.substring(1);
        Files.writeString(marker, old);
        EngineTest.check(RimeDeployment.needsDeploy(old, true) && data.needsDeploy(),
                "同长度不同版本需重部署");
        Files.writeString(marker, version + "\n");
        EngineTest.check(data.needsDeploy(), "版本后附多余字节需重部署");
        data.markReady();
        Path output = other.resolve("state/build/default.yaml");
        Files.write(output, new byte[0]);
        EngineTest.check(data.needsDeploy(), "版本匹配但编译产物为空需重部署");
        Files.delete(output);
        EngineTest.check(data.needsDeploy(), "版本匹配但编译产物缺失需重部署");
    }

    public static void main(String[] args) throws Exception {
        Path root = Paths.get(args[0]).toAbsolutePath();
        EngineTest.check(Rime.open(root.toString(), false), "新进程使用已有部署");
        Composition c;
        try (InputStream in = Files.newInputStream(root.resolve("spellings.tsv"));
             InputStream han = Files.newInputStream(root.resolve("common-han.bin"))) {
            c = new Composition(in, null, han);
        }
        for (char d : "64426".toCharArray()) {
            c.push(d);
            Rime.lookup(c.input());
        }
        EngineTest.check(Rime.lookup(c.input())[0].equals("你好"), "逐键连续输入");
        c.lock("ni");
        EngineTest.check(c.backspace() && c.input().equals("64426"), "解锁恢复数字");
        while (c.backspace()) Rime.lookup(c.input());
        EngineTest.check(c.empty() && Rime.lookup(c.input()).length==0, "连续退格至空");
        EngineTest.check(!c.push('0') && !c.push('1') && !c.push('a'), "仅 2 到 9 进入拼音串");
        for (int i=0;i<96;i++) c.push('7');
        EngineTest.check(!c.push('7') && c.input().length()==96, "输入串长度上限");
        Rime.lookup(c.input());
        EngineTest.check(Rime.lookup("ni")[0].equals("你"), "长串查询后新输入独立");
        deploymentChecks(root);
        try (java.util.stream.Stream<Path> files = Files.walk(root.resolve("state"))) {
            EngineTest.check(files.noneMatch(f -> f.toString().contains("userdb") ||
                    f.getFileName().toString().endsWith(".log")), "无用户词库或日志");
        }
        try (java.util.stream.Stream<Path> files = Files.walk(root.resolve("state"))) {
            long bytes=files.filter(Files::isRegularFile).mapToLong(p->p.toFile().length()).sum();
            System.out.println("deployed state bytes=" + bytes);
        }
        System.out.println("CachedTest passed=" + EngineTest.count);
    }
}
