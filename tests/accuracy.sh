#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out="$PWD/build/test-output/accuracy"
bash tests/prepare-host.sh
source tests/host-rime.sh
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates}.java tests/AccuracyTest.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Dfile.encoding=UTF-8 \
  -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Djava.library.path="$out" -cp "$out" \
  app.jiugong.ime.AccuracyTest "$case_dir" tests/accuracy-expanded.tsv tests/accuracy-0.1.34.tsv
