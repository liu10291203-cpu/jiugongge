#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
host="$PWD/build/host/usr"
lib="$host/lib/x86_64-linux-gnu"
out="$PWD/build/test-output/accuracy"
mkdir -p "$out"
bash tests/prepare-host.sh
case_dir=$(mktemp -d "$out/case.XXXXXX")
mkdir -p "$case_dir/state/build"
python3 build/schema.py "$case_dir"
python3 build/initials.py "$case_dir" "$case_dir/initials.tsv"
bin=build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin
export TMPDIR="$PWD/build/tmp"
mkdir -p "$TMPDIR"
"$bin/clang" --target=x86_64-linux-gnu -fuse-ld=lld -nostdinc -nostdlib -fPIC \
  -isystem "$($bin/clang -print-resource-dir)/include" \
  -isystem "$host/include/x86_64-linux-gnu" -isystem "$host/include" \
  -I"$jdk/include" -I"$jdk/include/linux" -Iengine -shared \
  app/jni/bridge.c "$lib/librime.so.1" -o "$out/libjiugong.so"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -d "$out" \
  app/src/app/jiugong/ime/{Rime,Associations,Composition,InitialFallback,ExpandedCandidates}.java tests/AccuracyTest.java
LD_LIBRARY_PATH="$lib" "$jdk/bin/java" -XX:-UsePerfData -Dfile.encoding=UTF-8 \
  -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -Djava.library.path="$out" -cp "$out" \
  app.jiugong.ime.AccuracyTest "$case_dir" tests/accuracy-data.tsv
