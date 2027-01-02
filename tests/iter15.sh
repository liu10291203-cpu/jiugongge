#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
out="$PWD/build/iter15"
mkdir -p "$out"
cat tests/iter{13,15}.tsv > "$out/input.tsv"
bash tests/iter13.sh ../iter15/final "$out/input.tsv"
python3 tests/iter15.py
bash tests/beam-boundary.sh
