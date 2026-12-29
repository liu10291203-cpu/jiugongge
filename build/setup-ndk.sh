#!/bin/bash
# Rehydrate the parts of Google's NDK needed by this project on Linux x86_64.
set -euo pipefail
cd "$(dirname "$0")"
if [[ ! -f ndk.zip ]]; then
    curl -q -fL --connect-timeout 12 --speed-limit 180000 --speed-time 25 -C - \
      https://dl.google.com/android/repository/android-ndk-r29-linux.zip -o ndk.zip.part
    mv ndk.zip.part ndk.zip
fi
echo '87e2bb7e9be5d6a1c6cdf5ec40dd4e0c6d07c30b  ndk.zip' | sha1sum -c -
echo '4abbbcdc842f3d4879206e9695d52709603e52dd68d3c1fff04b3b5e7a308ecf  ndk.zip' | sha256sum -c -
r=android-ndk-r29
p=$r/toolchains/llvm/prebuilt/linux-x86_64
unzip -oq ndk.zip "$r"/{NOTICE,NOTICE.toolchain,source.properties} \
    "$p"/bin/{clang,clang++,clang-21,lld,ld.lld,llvm-ar,llvm-readobj,llvm-readelf} \
    "$p/lib/clang/21/include/*" "$p/lib/clang/21/lib/linux/libclang_rt.builtins-aarch64-android.a" \
    "$p/lib/clang/21/lib/linux/aarch64/*" "$p/sysroot/usr/include/*" \
    "$p/sysroot/usr/lib/aarch64-linux-android/*"
