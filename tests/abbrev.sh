#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
out="$PWD/build/test-output/abbrev"
mkdir -p "$out"
bash tests/prepare-host.sh
source tests/host-rime.sh
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates}.java tests/AbbrevAudit.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Xmx512m -Dfile.encoding=UTF-8 \
  -Dstdout.encoding=UTF-8 -Djava.library.path="$out" -cp "$out" \
  app.jiugong.ime.AbbrevAudit "$case_dir" "$1" > "$2"
