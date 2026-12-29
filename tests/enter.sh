#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out=build/test-output/enter
mkdir -p "$out"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
  app/src/app/jiugong/ime/EnterActionLabel.java tests/EnterActionLabelTest.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.EnterActionLabelTest
