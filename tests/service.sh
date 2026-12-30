#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out="$PWD/build/test-output/service"
if [[ ${1:-} == --context-accuracy ]]; then bash tests/prepare-host.sh; fi
source tests/host-rime.sh
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
    tests/service/*.java tests/AssociationTest.java tests/LocalTextsTest.java tests/InitialsTest.java tests/SymbolLayoutTest.java \
    app/src/app/jiugong/ime/{SelectionStrip,PinyinGrid,EditorSelection,LearnedPage}.java \
    app/src/app/jiugong/ime/{Rime,Associations,LocalTexts,TextPanel,ClipboardMonitor,BackspaceRepeat,CandidateBox,CandidatePanel,GuideStatus,InputSettings,FrequencyRanking,WordFrequency,CandidatePins,PersonalWords,Composition,Corrections,InitialFallback,ExpandedCandidates,EnterActionLabel,EnglishGrid,KeyboardGrid,InputPolicy,JiugongService,Punctuation,SpaceSwipe,SymbolLayout,RecentSymbols}.java
main=ServiceTest
if [[ ${1:-} == --context-accuracy ]]; then main=ContextAccuracy; fi
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out:$android" "app.jiugong.ime.$main" "$case_dir"
if [[ $main == ContextAccuracy ]]; then exit; fi
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.AssociationTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LocalTextsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.InitialsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.SymbolLayoutTest
