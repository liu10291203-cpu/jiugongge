package app.jiugong.ime;

import java.io.*;
import java.nio.file.*;
import java.util.*;

public final class CachedTest {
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
        for (int i=0;i<32;i++) c.push('7');
        EngineTest.check(!c.push('7') && c.input().length()==32, "输入串长度上限");
        Rime.lookup(c.input());
        EngineTest.check(Rime.lookup("ni")[0].equals("你"), "长串查询后新输入独立");
        Rime.closeSession();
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
