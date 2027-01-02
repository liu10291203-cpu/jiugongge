#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out=build/test-output/review047
rm -rf "$out"
mkdir -p "$out/gen/app/jiugong/ime" "$out/compile" "$out/run"

cat > "$out/gen/app/jiugong/ime/R.java" <<'EOF'
package app.jiugong.ime;
public final class R {
    public static final class drawable {
        public static final int candidate_arrow = 1;
        public static final int clip_copy = 2;
        public static final int clip_delete = 3;
        public static final int clip_edit = 4;
        public static final int clip_pin = 5;
        public static final int direction = 6;
        public static final int erase = 7;
        public static final int mark = 16;
        public static final int shift_locked = 8;
        public static final int shift_lower = 9;
        public static final int shift_upper = 10;
        public static final int tool_clip = 11;
        public static final int tool_hide = 12;
        public static final int tool_menu = 13;
        public static final int tool_phrases = 14;
        public static final int tool_select = 15;
        public static final int tool_overview = 18;
        public static final int tool_clear_clip = 19;
        public static final int tool_clear_symbols = 20;
        public static final int tool_adjust = 21;
        public static final int tool_settings = 22;
        public static final int tool_mark = 30;
    }
    public static final class string {
        public static final int app_name = 17;
    }
}
EOF

# 1. Compile-check all Android frontend + app Java sources against android.jar.
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out/compile" "$out/gen/app/jiugong/ime/R.java" app/src/app/jiugong/ime/*.java

# 2. Compile and run Review047Test against SharedPreferences stub and real app classes.
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$out/compile:$android" -d "$out/run" tests/service/SharedPreferences.java app/src/app/jiugong/ime/{Associations,CandidatePins,Corrections,ExpandedCandidates,InitialFallback,Abbreviations,SentencePaths,Composition,SplitBeam,PersonalWords,LocalTexts,KeyboardGrid}.java tests/Review047Test.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out/run:$out/compile:$android" app.jiugong.ime.Review047Test
