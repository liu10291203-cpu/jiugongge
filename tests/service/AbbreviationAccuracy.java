package app.jiugong.ime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import static app.jiugong.ime.ServiceTest.*;

final class AbbreviationAccuracy {
    public static void main(String[] args) throws Exception {
        ime = new JiugongService();
        ime.getSharedPreferences(LocalTexts.PHRASES, 0).edit()
                .putInt("count", 1).putString("text0", "合成旧条目").apply();
        ime.onCreate();
        ime.onCreateInputView();
        if (!Rime.open(args[0], true)) throw new AssertionError("真实服务测试引擎启动失败");
        int samples = 0, hits = 0;
        try {
            for (String line : Files.readAllLines(Path.of("tests/accuracy-expanded.tsv"))) {
                if (line.isBlank() || line.startsWith("#")) continue;
                String[] fields = line.split("\t");
                CorrectionServiceChecks.enter(fields[0]);
                Composition request = EngineWorker.request;
                if (!fields[0].equals(request.input()) || !Keyboard.abbreviations.isEmpty())
                    throw new AssertionError("无绑定时查询输入或预览异常 #" + (samples + 1));
                Composition reference = new Composition(request);
                String[] raw = Rime.lookup(reference.input());
                String[] primary = reference.filterCandidates(raw);
                ExpandedCandidates more = ExpandedCandidates.supplement(reference, primary, Rime::lookup);
                String[] expected = more.folded(reference.resolveCandidates(primary, more)).clone();
                if (CandidatePins.needsSupplement(request, primary, EngineWorker.requestedPins)) {
                    EngineWorker.pending.show(primary, more);
                } else {
                    EngineWorker.deliver(raw);
                    EngineWorker.supplement.accept(more);
                }
                if (!Keyboard.abbreviations.isEmpty() || !Arrays.equals(expected, Keyboard.shown))
                    throw new AssertionError("服务折叠候选与纯引擎文字或顺序不同 #" + (samples + 1));
                if (fields[1].equals(Keyboard.shown[0])) hits++;
                samples++;
            }
        } finally {
            Rime.closeSession();
            ime.onDestroy();
        }
        System.out.println("samples=" + samples + " top1_hits=" + hits + " identical=" + samples);
        if (samples != 1454 || hits < 1328) throw new AssertionError("样本数或首选命中数未达标");
    }
}
