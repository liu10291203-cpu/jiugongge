#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export LC_ALL=C.UTF-8 TMPDIR="$PWD/build/tmp"
jdk="$HOME/workspace/tools/jdk-21"
out="$PWD/build/test-output/lexicon"
mkdir -p "$TMPDIR" "$out/classes" "$out/rime"
python3 -B build/schema.py "$out/rime"
cmp <(cut -f1 engine/data/idiom-extra.tsv) "$out/rime/idioms.txt"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 --release 8 -d "$out/classes" \
    tests/service/{SharedPreferences,AtomicFile}.java tests/LexiconTest.java \
    app/src/app/jiugong/ime/{Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,CandidatePins,PersonalWords,PersonalMemory,EditFeedback,WordFrequency,Lexicon,LexiconJobs}.java
"$jdk/bin/java" -XX:-UsePerfData -cp "$out/classes" app.jiugong.ime.LexiconTest "$out"
