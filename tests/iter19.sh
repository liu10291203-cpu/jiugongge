#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
android="$HOME/workspace/tools/android-toolchain/android.jar"
root="$PWD/build/iter19"
mkdir -p "$root"
cat tests/iter{13,15,18}.tsv > "$root/input.tsv"
python3 -B build/beam_model.py --prior-only "$root/terms"
python3 -B tests/dialogue_test.py
for variant in terms after; do
    out="$root/$variant"
    host_beam=1 source tests/host-rime.sh
    cmp "$case_dir/pinyin_simp.dict.yaml" build/out/assets/rime/pinyin_simp.dict.yaml
    cp="$out:$PWD/build/test-output/service:$android"
    "$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -cp "$cp" -d "$out" \
        app/src/app/jiugong/ime/{Rime,Associations,Composition,SplitBeam,Corrections,InitialFallback,Abbreviations,SentencePaths,ExpandedCandidates,EnglishIndex,BeamSearch,NeuralRank}.java tests/DecodeAudit.java
    model="$root/terms/beam.bin"
    if [[ $variant == after ]]; then model="$PWD/build/out/assets/beam.bin"; fi
    LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Xms512m -Xmx512m \
        -Djava.library.path="$out" -Daudit.beam="$model" -cp "$cp" \
        app.jiugong.ime.DecodeAudit "$case_dir" "$root/input.tsv" "$out" --neural
    python3 -B tests/iter13-preview.py "$out" "$root/input.tsv" "$case_dir/pinyin_simp.dict.yaml"
done
python3 -B tests/iter19.py
