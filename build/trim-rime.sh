#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
bin=build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin
lib=engine/arm64-v8a
out=build/out
mkdir -p "$out/lib/arm64-v8a" build/tmp
export TMPDIR="$PWD/build/tmp"
input=${1:?"用法：build/trim-rime.sh 原始librime.a路径"}
echo "27c157d9080fabf5ab0261d3fdb40e02ba0c177c3db24196f7c5217e6be72db8  $input" | sha256sum -c -
# The pinned archive puts its three optional plugins before rime_api.cc.o.
# Lua and core both have script_translator.cc.o and table_translator.cc.o.
# Remove just the first copy and verify all remaining objects before linking.
cp "$input" "$out/core.a"
"$bin/llvm-ar" t "$out/core.a" > "$out/archive.list"
test "$(sed -n '20p' "$out/archive.list")" = "rime_api.cc.o"
mapfile -t plugins < <(head -19 "$out/archive.list")
"$bin/llvm-ar" dN 1 "$out/core.a" "${plugins[@]}"
"$bin/llvm-ar" t "$out/core.a" | diff -u <(tail -n +20 "$out/archive.list") -
echo "5d72346e0b418325ee131c0b95c45f4a699ce2e3e5dc46498af738b23d487bcd  $out/core.a" | sha256sum -c -
cp "$out/core.a" "$lib/librime-core.a"
