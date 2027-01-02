#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
out="$PWD/build/iter17/replay"
host_beam=1 source tests/host-rime.sh
cp="$out:$PWD/build/test-output/service:$android"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -cp "$cp" -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,EnglishIndex,BeamSearch,NeuralRank}.java tests/DecodeAudit.java
for mode in off on; do
  mkdir -p "$out/$mode"
  args=(--baseline)
  if [[ $mode == on ]]; then args=(--neural); fi
  LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Xms512m -Xmx512m -Djava.library.path="$out" \
    -cp "$cp" app.jiugong.ime.DecodeAudit "$case_dir" build/iter16/input.tsv "$out/$mode" "${args[@]}"
  if [[ $mode == off ]]; then
    cmp "$out/off/results.tsv" build/iter16/baseline/results.tsv
    cmp "$out/off/keys.tsv" build/iter16/baseline/keys.tsv
    echo 'RecoveryTest passed=2 failed=0 skipped=0'
  fi
done
python3 -B tests/iter13-preview.py "$out/on" build/iter16/input.tsv "$case_dir/pinyin_simp.dict.yaml"
python3 -B tests/iter17.py
