#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out=build/test-output/backup
mkdir -p "$out"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -classpath "$android" -d "$out" \
    tests/service/{AtomicFile,SharedPreferences}.java tests/BackupTest.java \
    app/src/app/jiugong/ime/{Associations,CandidatePins,Corrections,ExpandedCandidates,InitialFallback,Abbreviations,Composition,PersonalWords,LocalTexts,CandidateBox,KeyboardGrid,WordFrequency,FrequencyRanking,SymbolColumn,SymbolLayout,InputSettings,Punctuation}.java \
    app/src/app/jiugong/ime/Backup{Data,File,Store,Reminder}.java
"$jdk/bin/java" -XX:-UsePerfData -Xmx96m -Djava.io.tmpdir="$PWD/$out" -cp "$out:$android" app.jiugong.ime.BackupTest
