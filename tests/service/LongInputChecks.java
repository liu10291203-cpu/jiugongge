package app.jiugong.ime;

import java.util.Arrays;
import static app.jiugong.ime.ServiceTest.*;
import static app.jiugong.ime.CorrectionServiceChecks.*;

/** Real Rime on the host, driving the service one key at a time. */
final class LongInputChecks {
    private static final String READING = "wo'wen'ni'jin'tian'chi'le'mei'you'ni'zai'hui'da'wo'shen'me'yi'si'"
            + "wo'jiu'shi'xiang'zhi'dao'ni'dao'di'chi'mei'chi";
    private static final String FIRST = "我问你今天吃了没有你在回答我什么意思我就是想知道你到底吃没吃";

    private static void deliverExact() {
        EngineWorker.deliver(Rime.lookup(EngineWorker.input));
    }

    static void run() {
        lookup("9693664");
        check("wo'wen'ni".equals(Keyboard.display), "9693664 真实首选顶部紧贴三段");
        tap("改音/1");
        check(Keyboard.locks == 1 && Keyboard.raw.equals("wo'93664") && Keyboard.syllables.contains("ze"),
                "点中间音节保留首音并可改切分");
        tap("音/ze");
        deliverExact();
        check(Keyboard.locks == 2 && Keyboard.raw.equals("wo'ze'664") && Keyboard.display.startsWith("wo'ze'"),
                "改选较短音节，顶部完整显示两段锁音和剩余码");

        Composition table = EngineWorker.request;
        StringBuilder keys = new StringBuilder();
        for (String part : READING.split("'")) keys.append(table.digitsFor(part));
        String code = keys.toString();
        check(code.length() == 82 && FIRST.length() == 30, "验收句三十字全拼共 82 键");
        fresh();
        for (int i = 0; i < code.length(); i++) {
            tap(code.substring(i, i + 1));
            if (!Keyboard.raw.equals(code.substring(0, i + 1)) || ime.text.length() != 0)
                throw new AssertionError("按键中断 " + (i + 1));
        }
        check(code.equals(EngineWorker.input) && EngineWorker.pending != null, "连续 82 键原码完整到达引擎");
        deliverExact();
        check(FIRST.equals(Keyboard.shown[0]) && READING.equals(Keyboard.display)
                && EngineWorker.request.matchedEnd(FIRST, null) == 82, "原始精确整句匹配 82 键，三十音节到末尾");
        EngineWorker.deliverMore(k -> { throw new AssertionError("长句不应补查"); });
        check(FIRST.equals(Keyboard.shown[0]) && READING.equals(Keyboard.display), "长句补查阶段保留精确首选与顶部");
        tap("空格");
        check(FIRST.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "验收句空格整句上屏无残码");
        tap("退格");
        check(ime.text.length() == 0 && code.equals(Keyboard.raw), "整句退格恢复全部 82 位");
        deliverExact();
        tap("改音/28");
        check(Keyboard.locks == 28 && Keyboard.raw.endsWith("'634244")
                && Keyboard.syllables.contains("mei"), "长句点倒数第二音节，前 28 段锁定且尾段可选");
        tap("音/mei");
        deliverExact();
        check(Keyboard.locks == 29 && READING.equals(Keyboard.display)
                && FIRST.equals(Keyboard.shown[0]), "尾段改切分后锁定音完整且精确查询仍覆盖整句");

        enter(code);
        tap("音/wo", "音/wen");
        String locked = "wo'wen'" + code.substring(5);
        deliverExact();
        check(Keyboard.locks == 2 && locked.equals(Keyboard.raw) && READING.equals(Keyboard.display)
                && FIRST.equals(Keyboard.shown[0]) && Arrays.asList(Keyboard.shown).contains("我"),
                "82 位锁前两段仍有整句首选和可部分上屏的单字");
        tap("词/我");
        check(ime.text.length() == 0 && "我".equals(Keyboard.staged) && Keyboard.locks == 1
                && ("wen'" + code.substring(5)).equals(Keyboard.raw), "暂存首段只消费前两键，保留第二锁音和余码");
        deliverExact();
        tap("退格");
        check(ime.text.length() == 0 && locked.equals(Keyboard.raw) && Keyboard.locks == 2,
                "部分上屏后退格恢复整串和两段锁音");
        deliverExact();
        tap("空格");
        check(FIRST.contentEquals(ime.text) && Keyboard.raw.isEmpty(), "长句恢复两段锁音后空格可整句上屏");

        String full = code + code.substring(0, 14);
        String fullWord = FIRST + "我问你今天";
        lookup(full);
        check(full.length() == 96 && full.equals(Keyboard.raw) && fullWord.equals(Keyboard.shown[0])
                && Keyboard.display.equals(READING + "'wo'wen'ni'jin'tian"), "满 96 键整句和顶部最后音节完整");
        int queries = EngineWorker.queries;
        tap("9", "长按/m");
        check(full.equals(Keyboard.raw) && fullWord.equals(Keyboard.shown[0]) && EngineWorker.queries == queries,
                "超限不追加、不清空，保持原候选且不重查");
        tap("退格");
        check(full.substring(0, 95).equals(Keyboard.raw), "满位退格恰好回到 95 位");
        tap("9");
        check((full.substring(0, 95) + "9").equals(Keyboard.raw), "退一位可换键再输入至 96 位");
        for (int i = 95; i >= 0; i--) {
            tap("退格");
            if (!full.substring(0, i).equals(Keyboard.raw)) throw new AssertionError("退格位置 " + i);
        }
        check(Keyboard.raw.isEmpty() && ime.text.length() == 0, "逐位退格到空不误删编辑框");
        enter(full);
        tap("重输");
        check(Keyboard.raw.isEmpty() && Keyboard.shown.length == 0 && EngineWorker.pending == null,
                "96 位查询未返回时重输清空并作废请求");

        enter("64426");
        tap("空格");
        for (char key : full.toCharArray()) tap(String.valueOf(key));
        tap("空格");
        deliverExact();
        check("你好".contentEquals(ime.text) && full.equals(Keyboard.raw),
                "前一空格等待期间完整排队下一串 96 键");
        deliverExact();
        check(("你好" + fullWord).contentEquals(ime.text) && Keyboard.raw.isEmpty(),
                "排队空格按顺序提交 96 位整句");
    }
}
