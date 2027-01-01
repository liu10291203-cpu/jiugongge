#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out="$PWD/build/test-output/service"
if [[ ${1:-} == --context-accuracy || ${1:-} == --abbrev-accuracy || ${1:-} == --english-accuracy ]]; then bash tests/prepare-host.sh; fi
if [[ ${1:-} == --symbol-columns || ${1:-} == --calculation || ${1:-} == --build066 || ${1:-} == --abbrev || ${1:-} == --feedback || ${1:-} == --delete-swipe || ${1:-} == --auto-evolve || ${1:-} == --latency ]]; then
    mkdir -p "$out"
    if [[ ${1:-} == --auto-evolve && ! -f build/out/assets/rime/spellings.tsv ]]; then
        mkdir -p build/out/assets/rime
        python3 build/schema.py build/out/assets/rime
        python3 build/initials.py build/out/assets/rime build/out/assets/initials.tsv
        python3 build/associations.py build/out/assets
    fi
else
    source tests/host-rime.sh
fi
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
    tests/service/*.java tests/AssociationTest.java tests/LocalTextsTest.java tests/InitialsTest.java tests/SymbolLayoutTest.java \
    app/src/app/jiugong/ime/{DeleteSwipe,DeleteHistory,DeleteEdits,EnglishIndex}.java \
    app/src/app/jiugong/ime/{KeyFeedback,SelectionStrip,PinyinGrid,EditorSelection,LearnedPage,LearningSession,SymbolColumn,Calculation}.java \
    app/src/app/jiugong/ime/{Rime,Associations,LocalTexts,TextPanel,ClipboardMonitor,BackspaceRepeat,CandidateBox,CandidatePanel,GuideStatus,InputSettings,FrequencyRanking,WordFrequency,CandidatePins,PersonalWords,Composition,Corrections,InitialFallback,Abbreviations,ExpandedCandidates,EnterActionLabel,EnglishGrid,KeyboardGrid,InputPolicy,JiugongService,Punctuation,SpaceSwipe,SymbolLayout,RecentSymbols}.java
if [[ ${1:-} == --abbrev ]]; then
    "$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LocalTextsTest
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.AbbreviationChecks
fi
if [[ ${1:-} == --feedback ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.FeedbackChecks
fi
if [[ ${1:-} == --latency ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.LatencyChecks
fi
if [[ ${1:-} == --delete-swipe ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.DeleteSwipeChecks
fi
if [[ ${1:-} == --auto-evolve ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.AutoEvolveTest
fi
if [[ ${1:-} == --symbol-columns ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.SymbolColumnChecks
fi
if [[ ${1:-} == --calculation ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.CalculationServiceChecks
fi
if [[ ${1:-} == --build066 ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.Build066Checks
fi
main=ServiceTest
if [[ ${1:-} == --context-accuracy ]]; then main=ContextAccuracy; fi
if [[ ${1:-} == --abbrev-accuracy ]]; then main=AbbreviationAccuracy; fi
if [[ ${1:-} == --english-accuracy ]]; then main=EnglishChecks; fi
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out:$android" "app.jiugong.ime.$main" "$case_dir"
if [[ $main != ServiceTest ]]; then exit; fi
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.AutoEvolveTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.AssociationTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LocalTextsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.InitialsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.SymbolLayoutTest
