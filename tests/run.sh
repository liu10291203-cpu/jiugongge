#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
export LC_ALL=C.UTF-8 TMPDIR="$PWD/build/tmp"
mkdir -p "$TMPDIR"
bash tests/prepare-host.sh
{
    bash tests/engine.sh
    bash tests/log.sh
    bash tests/policy.sh
    bash tests/service.sh
    bash tests/style.sh
    bash tests/enter.sh
    bash tests/layout-editor.sh
    bash tests/review047.sh
    bash tests/backup.sh
    bash tests/lexicon.sh
    python3 tests/apk.py
    python3 -B tests/summary_test.py
} | tee build/test-results.log | python3 -B tests/summary.py
