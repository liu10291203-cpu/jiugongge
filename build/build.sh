#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
jdk="$HOME/workspace/tools/jdk-21"
tools="$HOME/workspace/tools/android-toolchain"
android="$tools/android.jar"
out=build/out
mkdir -p build/tmp
export TMPDIR="$PWD/build/tmp" LC_ALL=C.UTF-8
export SOURCE_DATE_EPOCH=946684800
if [[ ! -x build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin/clang ]]; then
    echo '缺少 NDK r29，见 build/README.md' >&2
    exit 1
fi
python3 - <<'PY'
from pathlib import Path
import shutil
p = Path('build/out')
if p.exists():
    shutil.rmtree(p)
PY
mkdir -p "$out"/{assets/licenses,classes,gen,dex}
find app -type f -print0 | sort -z | xargs -0 sha256sum > "$out/app.sha256"
bash build/native.sh
python3 build/schema.py "$out/assets/rime"
python3 build/beam_model.py
python3 build/initials.py "$out/assets/rime" "$out/assets/initials.tsv"
python3 build/associations.py "$out/assets"
cp engine/data/english.tsv "$out/assets/"
(cd build/iter16 && sha256sum -c --quiet source.sha256)
cp build/iter16/source/sentence-model.safetensors "$out/assets/"
for name in LICENSE NOTICE; do
    cp "build/iter16/source/$name" "$out/assets/licenses/chinese-ime-lm-$name"
done
cp engine/licenses/*.txt "$out/assets/licenses/"
cp build/android-ndk-r29/NOTICE "$out/assets/licenses/NDK-NOTICE"
cp build/android-ndk-r29/NOTICE.toolchain "$out/assets/licenses/NDK-TOOLCHAIN-NOTICE"
"$tools/aapt2" compile --dir app/res -o "$out/res.zip"
"$tools/aapt2" link -I "$android" -A "$out/assets" --manifest app/AndroidManifest.xml \
  --java "$out/gen" -o "$out/resources.apk" "$out/res.zip"
mapfile -t sources < <(find app/src "$out/gen" -name '*.java' | sort)
"$jdk/bin/javac" -J-XX:-UsePerfData -J-Djava.io.tmpdir="$TMPDIR" -g:none -encoding UTF-8 \
  --release 8 -classpath "$android" -d "$out/classes" "${sources[@]}"
mapfile -t classes < <(find "$out/classes" -name '*.class' | sort)
"$jdk/bin/java" -XX:-UsePerfData -Djava.io.tmpdir="$TMPDIR" -cp "$tools/d8.jar" com.android.tools.r8.D8 \
  --release --min-api 24 --lib "$android" --output "$out/dex" "${classes[@]}"
sha256sum -c --quiet "$out/app.sha256"
sha256sum "$out/dex/classes.dex" "$out/lib/arm64-v8a/libjiugong.so" >> "$out/app.sha256"
python3 build/package.py
sha256sum build/jiugong-ime-0.1.89-arm64-v8a-unsigned.apk
