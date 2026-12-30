#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out=build/test-output
mkdir -p "$out"
"$jdk/bin/javac" -J-XX:-UsePerfData -d "$out" -classpath "$HOME/workspace/tools/android-toolchain/android.jar" \
  app/src/app/jiugong/ime/InputPolicy.java app/src/app/jiugong/ime/NavigationPadding.java \
  app/src/app/jiugong/ime/{CandidateBox,KeyboardGrid,StripMetrics}.java \
  app/src/app/jiugong/ime/{Punctuation,Calculation}.java tests/{PolicyTest,CalculationChecks}.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.PolicyTest
