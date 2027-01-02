#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out="$PWD/build/test-output"
source tests/host-rime.sh
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" app/src/app/jiugong/ime/{Rime,RimeDeployment,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,CandidateBox}.java tests/EngineTest.java tests/CorrectionChecks.java tests/CachedTest.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out" app.jiugong.ime.EngineTest "$case_dir"
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$out" app.jiugong.ime.CachedTest "$case_dir"
