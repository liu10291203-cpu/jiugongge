#!/bin/bash
# Use the host library compiled for tests/iter15.sh, never a phone installation.
set -euo pipefail
cd "$(dirname "$0")/.."
out="$PWD/build/iter15/final"
jdk="$HOME/workspace/tools/jdk-21"
cp="$out:$PWD/build/test-output/service:$HOME/workspace/tools/android-toolchain/android.jar"
"$jdk/bin/javac" -J-XX:-UsePerfData -encoding UTF-8 -cp "$cp" -d "$out" tests/BeamBoundary.java
LD_LIBRARY_PATH="$PWD/build/host/usr/lib/x86_64-linux-gnu" "$jdk/bin/java" -XX:-UsePerfData -Djava.library.path="$out" \
  -cp "$cp" app.jiugong.ime.BeamBoundary
