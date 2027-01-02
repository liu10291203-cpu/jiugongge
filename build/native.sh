#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
bin=build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin
lib=engine/arm64-v8a
out=build/out
mkdir -p "$out/lib/arm64-v8a" build/tmp
export TMPDIR="$PWD/build/tmp"
(cd engine && sha256sum -c --quiet SHA256SUMS)
target=--target=aarch64-linux-android24
"$bin/clang" "$target" -std=c11 -fPIC -Oz -fvisibility=hidden -Iengine -c app/jni/bridge.c -o "$out/bridge.o"
"$bin/clang++" "$target" -std=c++17 -O3 -fPIC -fvisibility=hidden -c app/jni/beam.cpp -o "$out/beam.o"
python3 -B build/lm_layout.py "$out/lm_layout.inc"
"$bin/clang++" "$target" -std=c++17 -O3 -fPIC -fvisibility=hidden -I"$out" -c app/jni/neural.cpp -o "$out/neural.o"
"$bin/clang++" "$target" -shared -static-libstdc++ -Wl,-soname,libjiugong.so \
  -Wl,--exclude-libs,ALL,--gc-sections,-z,defs,-z,max-page-size=16384,--build-id=sha1 \
  "$out/bridge.o" "$out/beam.o" "$out/neural.o" -Wl,--whole-archive "$lib/librime-core.a" -Wl,--no-whole-archive \
  "$lib"/lib{glog,leveldb,opencc,marisa,yaml-cpp}.a -llog -Wl,-Map,"$out/native.map" \
  -Wl,-s -o "$out/lib/arm64-v8a/libjiugong.so"
