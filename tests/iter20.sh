#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
root="$PWD/build/iter20"
out="$root/after"
if [[ $# != 0 ]]; then echo "usage: bash tests/iter20.sh" >&2; exit 1; fi
host_beam=1 source tests/host-rime.sh
cmp "$case_dir/pinyin_simp.dict.yaml" build/out/assets/rime/pinyin_simp.dict.yaml
cp="$out:$PWD/build/test-output/service:$android"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -cp "$cp" -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,EnglishIndex,BeamSearch,NeuralRank,FrequencyRanking}.java \
  tests/{DecodeAudit,LearnedReplay,BeamBoundary}.java
export LD_LIBRARY_PATH="$lib"
run_audit() {
    "$jdk/bin/java" -XX:-UsePerfData -Xms512m -Xmx512m -Djava.library.path="$out" -cp "$cp" "app.jiugong.ime.$1" "$case_dir" "$2" "$out" "$3"
}
"$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" -cp "$cp" app.jiugong.ime.BeamBoundary
run_audit LearnedReplay tests/iter20.tsv phone
for ((i=0;i<11;i++)); do cat tests/iter20.tsv; done > "$root/time-input.tsv"
run_audit LearnedReplay "$root/time-input.tsv" latency
cat tests/iter{13,15}.tsv > "$root/input.tsv"
awk -F'\t' '/^全/' "$root/input.tsv" > "$root/learned.tsv"
run_audit LearnedReplay "$root/learned.tsv" learned
run_audit DecodeAudit "$root/input.tsv" --neural
python3 -B tests/iter13-preview.py "$out" "$root/input.tsv" "$case_dir/pinyin_simp.dict.yaml"
python3 -B tests/iter20.py --dynamic
