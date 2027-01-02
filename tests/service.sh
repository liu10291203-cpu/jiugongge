#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out="$PWD/build/test-output/service"
if [[ ${1:-} == --context-accuracy || ${1:-} == --abbrev-accuracy || ${1:-} == --english-accuracy ]]; then bash tests/prepare-host.sh; fi
if [[ ${1:-} == --build074b || ${1:-} == --build074a || ${1:-} == --logs || ${1:-} == --symbol-columns || ${1:-} == --calculation || ${1:-} == --build066 || ${1:-} == --abbrev || ${1:-} == --toolbar || ${1:-} == --feedback || ${1:-} == --delete-swipe || ${1:-} == --auto-evolve || ${1:-} == --latency ]]; then
    mkdir -p "$out"
    if [[ ${1:-} == --build074b || ${1:-} == --auto-evolve || ${1:-} == --toolbar ]]; then
        assets=build/out/assets
        if [[ ! -f $assets/rime/spellings.tsv || ! -f $assets/rime/pinyin_simp.dict.yaml || ! -f $assets/rime/common-han.bin ]]; then
            mkdir -p "$assets/rime"
            python3 build/schema.py "$assets/rime"
        fi
        [[ -f $assets/initials.tsv ]] || python3 build/initials.py "$assets/rime" "$assets/initials.tsv"
        [[ -f $assets/associations.tsv ]] || python3 build/associations.py "$assets"
    fi
else
    host_beam=1 source tests/host-rime.sh
fi
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
    tests/service/*.java tests/LogStoreTest.java tests/AssociationTest.java tests/LocalTextsTest.java tests/InitialsTest.java tests/SymbolLayoutTest.java \
    app/src/app/jiugong/ime/Backup{Data,File,Store,Options}.java \
    app/src/app/jiugong/ime/{DeleteSwipe,DeleteHistory,DeleteEdits,EnglishIndex}.java \
    app/src/app/jiugong/ime/{KeyFeedback,SelectionStrip,PinyinGrid,EditorSelection,LearnedPage,CursorContext,LearningSession,SymbolColumn,Calculation}.java \
    app/src/app/jiugong/ime/{Rime,Associations,LocalTexts,ClipExtractor,TextPanel,ClipboardMonitor,BackspaceRepeat,CandidateBox,CandidatePanel,GuideStatus,InputSettings,FrequencyRanking,RankingStats,Calibration,PersonalMemory,EditFeedback,WordFrequency,CandidatePins,PersonalWords,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,EnterActionLabel,EnglishGrid,KeyboardGrid,InputPolicy,BeamSearch,NeuralRank,JiugongService,Punctuation,SpaceSwipe,SymbolLayout,RecentSymbols}.java \
    app/src/app/jiugong/ime/{LogSink,LogBridge,LogPolicy,LogStore,DiagnosticLog,InputTrace}.java
if [[ ${1:-} == --build074b ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.Build074bTest
fi
if [[ ${1:-} == --build074a ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.Build074aTest
fi
if [[ ${1:-} == --logs ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -Djava.io.tmpdir="$out" -cp "$out:$android" app.jiugong.ime.LogStoreTest "${2:-}"
fi
if [[ ${1:-} == --input-trace ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -Djava.io.tmpdir="$out" -cp "$out:$android" app.jiugong.ime.InputTraceTest
fi
if [[ ${1:-} == --toolbar ]]; then
    exec "$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.ToolbarChecks
fi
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
if [[ ${1:-} == --iter22 ]]; then main=Iteration22Test; fi
if [[ ${1:-} == --iter21 ]]; then main=PersonalMemoryTest; fi
if [[ ${1:-} == --context-accuracy ]]; then main=ContextAccuracy; fi
if [[ ${1:-} == --abbrev-accuracy ]]; then main=AbbreviationAccuracy; fi
if [[ ${1:-} == --english-accuracy ]]; then main=EnglishChecks; fi
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out:$android" "app.jiugong.ime.$main" "$case_dir"
if [[ $main != ServiceTest ]]; then exit; fi
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out:$android" app.jiugong.ime.Iteration22Test "$case_dir"
"$jdk/bin/java" -XX:-UsePerfData -Djava.io.tmpdir="$out" -cp "$out:$android" app.jiugong.ime.InputTraceTest
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out:$android" app.jiugong.ime.PersonalMemoryTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.ToolbarChecks
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.AutoEvolveTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.Build074aTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out:$android" app.jiugong.ime.Build074bTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.AssociationTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.LocalTextsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.InitialsTest
"$jdk/bin/java" -XX:-UsePerfData -cp "$out" app.jiugong.ime.SymbolLayoutTest
