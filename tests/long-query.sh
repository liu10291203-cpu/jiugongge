#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out="$PWD/build/test-output/long-query"
bash tests/prepare-host.sh
source tests/host-rime.sh
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" \
    app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates}.java \
    tests/LongQueryBench.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Xmx512m -Djava.library.path="$out" \
    -cp "$out" app.jiugong.ime.LongQueryBench "$case_dir" 8 16 24 32 48 64 96
