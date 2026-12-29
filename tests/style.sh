#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out=build/test-output/style
mkdir -p "$out"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" \
  app/src/app/jiugong/ime/{ThemeColors,KeyboardGrid,EnglishGrid,PinyinGrid,CandidateBox,Punctuation,StripMetrics}.java tests/{StyleTest,KeyboardGridTest}.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.StyleTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.KeyboardGridTest
