# Shared offline JNI fixture for real engine, service and measurement tests.
# The caller sets jdk and out and has already prepared the locked host packages.
host="$PWD/build/host/usr"
lib="$host/lib/x86_64-linux-gnu"
mkdir -p "$out"
case_dir=$(mktemp -d "$out/case.XXXXXX")
mkdir -p "$case_dir/state/build"
python3 build/schema.py "$case_dir"
python3 build/initials.py "$case_dir" "$case_dir/initials.tsv"
bin=build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin
export TMPDIR="$PWD/build/tmp"
mkdir -p "$TMPDIR"
extra=()
if [[ ${host_beam:-0} == 1 ]]; then
    g++ -std=c++17 -O3 -Wall -Wextra -fPIC -fvisibility=hidden -I"$jdk/include" -I"$jdk/include/linux" \
        -c app/jni/beam.cpp -o "$out/beam.o"
    python3 -B build/lm_layout.py "$out/lm_layout.inc"
    g++ -std=c++17 -O3 -Wall -Wextra -fPIC -fvisibility=hidden -I"$jdk/include" -I"$jdk/include/linux" \
        -I"$out" -c app/jni/neural.cpp -o "$out/neural.o"
    extra=("$out/beam.o" "$out/neural.o" "$lib/libstdc++.so.6")
fi
"$bin/clang" --target=x86_64-linux-gnu -fuse-ld=lld -nostdinc -nostdlib -fPIC \
  -isystem "$("$bin/clang" -print-resource-dir)/include" \
  -isystem "$host/include/x86_64-linux-gnu" -isystem "$host/include" \
  -I"$jdk/include" -I"$jdk/include/linux" -Iengine -shared \
  app/jni/bridge.c "${extra[@]}" "$lib/librime.so.1" -o "$out/libjiugong.so"
