#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out=build/test-output/layout-editor
mkdir -p "$out" build/tmp
export TMPDIR="$PWD/build/tmp" LC_ALL=C.UTF-8
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" -sourcepath app/src \
    -classpath "$HOME/workspace/tools/android-toolchain/android.jar" tests/service/SharedPreferences.java tests/layout/*.java \
    app/src/app/jiugong/ime/{KeyboardGrid,EnglishGrid,PinyinGrid,SymbolLayout,Punctuation,LayoutGrid,LayoutGeometry,KeyLayout,LayoutStore}.java \
    tests/LayoutEditorTest.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LayoutEditorTest
