#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
if [[ ${1:-after} == before ]]; then echo "preserve the original baseline" >&2; exit 1; fi
out="$PWD/build/iter13/${1:-after}"
mkdir -p "$out"
host_beam=1 source tests/host-rime.sh
# Reuse the Android stubs built by tests/service.sh.
cp="$out:$PWD/build/test-output/service:$android"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -cp "$cp" -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,EnglishIndex,BeamSearch}.java tests/DecodeAudit.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Xmx512m -Djava.library.path="$out" \
  -cp "$cp" app.jiugong.ime.DecodeAudit "$case_dir" "${2:-tests/iter13.tsv}" "$out"
python3 tests/iter13-preview.py "$out" "${2:-tests/iter13.tsv}" "$case_dir/pinyin_simp.dict.yaml"
