#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out=build/test-output/service
mkdir -p "$out"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
    tests/service/*.java tests/AssociationTest.java tests/LocalTextsTest.java tests/InitialsTest.java tests/SymbolLayoutTest.java \
    app/src/app/jiugong/ime/{SelectionStrip,PinyinGrid}.java \
    app/src/app/jiugong/ime/{Associations,LocalTexts,TextPanel,ClipboardMonitor,BackspaceRepeat,CandidateBox,CandidatePins,Composition,InitialFallback,ExpandedCandidates,EnterActionLabel,EnglishGrid,KeyboardGrid,InputPolicy,JiugongService,Punctuation,SpaceSwipe,SymbolLayout,RecentSymbols}.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.ServiceTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.AssociationTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LocalTextsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.InitialsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.SymbolLayoutTest
