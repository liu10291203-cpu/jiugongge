package app.jiugong.ime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/** Host JNI checks for edited inputs, boundaries, opt-out and model failure. */
public final class BeamBoundary {
    private static final String CODE = "96627426454832654253";
    private static final Path ROOT = Path.of("build/out/assets");
    private static int passed;

    static void check(boolean valid, String name) {
        if (!valid) throw new AssertionError(name);
        passed++;
        System.out.println("PASS " + name);
    }

    static Map<String,String> search(Composition c) {
        ExpandedCandidates more = ExpandedCandidates.display(null);
        BeamSearch.supplement(c, more, () -> Files.newInputStream(ROOT.resolve("beam.bin")));
        return more.beamReadings;
    }

    static void push(Composition c, String code) {
        for (char key : code.toCharArray()) if (!c.push(key)) throw new AssertionError(code);
    }

    public static void main(String[] args) throws Exception {
        Composition c;
        try (var table = Files.newInputStream(ROOT.resolve("rime/spellings.tsv"));
             var dict = Files.newInputStream(ROOT.resolve("rime/pinyin_simp.dict.yaml"));
             var han = Files.newInputStream(ROOT.resolve("rime/common-han.bin"));
             var index = Files.newInputStream(ROOT.resolve("initials.tsv"))) {
            c = new Composition(table, dict, han, new Associations(index));
        }
        push(c,CODE.substring(0,13));
        check(!c.beamEligible() && search(c).isEmpty(), "13 键跳过");
        c.push(CODE.charAt(13));
        check(c.beamEligible(), "14 键进入");
        push(c,CODE.substring(14));
        var direct = search(c);
        check(direct.containsKey("我马上就到家了"), "直接输入整串有完整读音路径");
        c.backspace();
        search(c);
        c.push('5');
        search(c);
        c.backspace();
        c.push('3');
        check(new ArrayList<>(direct.entrySet()).equals(new ArrayList<>(search(c).entrySet())), "退格换键再恢复与首次解码一致");
        Composition staged = new Composition(c);
        staged.stage("我",2,false);
        check(staged.rawLength() == CODE.length()-2 && !staged.beamEligible()
                && !new Composition(staged).beamEligible(), "已分段并且余码仍很长时，工作线程快照也不补位");
        Composition locked = new Composition(c);
        check(locked.lock("wo") && !locked.beamEligible() && search(locked).isEmpty(), "首音锁定无结果");
        check(locked.unlockFrom(0) && locked.beamEligible() && search(locked).equals(direct), "解锁恢复");
        push(c,"2".repeat(48-CODE.length()));
        check(c.beamEligible(), "48 键仍允许");
        c.push('2');
        check(c.beamEligible(), "49 键允许");
        push(c,"2".repeat(7));
        check(c.beamEligible() && c.rawLength() == 56, "56 键允许");
        c.push('2');
        check(!c.beamEligible() && search(c).isEmpty(), "57 键跳过");
        BeamSearch.clear(true);
        c.clear();
        push(c,CODE);
        var asset = Files.readAllBytes(ROOT.resolve("beam.bin"));
        asset[asset.length-1] ^= 1;
        ExpandedCandidates more=ExpandedCandidates.display(null);
        BeamSearch.supplement(c,more,()->new java.io.ByteArrayInputStream(asset));
        check(more.beamReadings.isEmpty(), "损坏模型不上屏");
        check(search(c).equals(direct), "清理模型后用正确资源重新加载");
        ExpandedCandidates fake=ExpandedCandidates.display(null);
        fake.beamOrder.add("我马上就到家了");
        String[] english={"hello","我","我们"};
        check(english == BeamSearch.merge(english,fake,Collections.emptyList(),null), "英文首选保持");
        String[] corrected={"我们","我","你"};
        fake.corrections=new String[]{"我们"};
        check(corrected == BeamSearch.merge(corrected,fake,Collections.emptyList(),null), "纠错首选保持");
        fake.corrections=Associations.EMPTY;
        check(corrected == BeamSearch.merge(corrected,fake,List.of("我们"),null), "置顶优先项保持");
        BeamSearch.clear(true);
        System.out.println("BeamBoundaryTest passed=" + passed + " failed=0 skipped=0");
    }
}
