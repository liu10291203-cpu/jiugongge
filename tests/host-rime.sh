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
"$bin/clang" --target=x86_64-linux-gnu -fuse-ld=lld -nostdinc -nostdlib -fPIC \
  -isystem "$("$bin/clang" -print-resource-dir)/include" \
  -isystem "$host/include/x86_64-linux-gnu" -isystem "$host/include" \
  -I"$jdk/include" -I"$jdk/include/linux" -Iengine -shared \
  app/jni/bridge.c "$lib/librime.so.1" -o "$out/libjiugong.so"
