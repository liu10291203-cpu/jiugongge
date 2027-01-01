package app.jiugong.ime;

import android.content.SharedPreferences;
import java.io.ByteArrayInputStream;
import static app.jiugong.ime.ServiceTest.check;

/** Regression fixture for reusing the per-query personal-word match container. */
final class LatencyChecks {
    public static void main(String[] args) throws Exception {
        byte[] han = new byte[(0xa000 - 0x4e00) / 8];
        Composition composition = new Composition(new ByteArrayInputStream(new byte[0]), null,
                new ByteArrayInputStream(han));
        PersonalWords words = new PersonalWords(new SharedPreferences());
        PersonalWords.Matches reusable = new PersonalWords.Matches();
        reusable.exact.add("旧词");
        reusable.abbreviated.add("旧缩写");
        reusable.readings.put("旧词", "jiu");
        PersonalWords.Matches first = words.match(composition, false, reusable);
        check(first == reusable && first.exact.isEmpty() && first.abbreviated.isEmpty()
                        && first.readings.isEmpty() && first.excluded.isEmpty(),
                "空查询复用 Matches 前清空旧候选");
        check(words.match(composition, false, reusable) == reusable,
                "连续空查询不分配新的 Matches");
        System.out.println("LatencyTest passed=" + ServiceTest.count);
    }
}
