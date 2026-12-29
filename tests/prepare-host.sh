#!/bin/bash
# Only unpack the checksummed Debian files locally. No installation or network.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p build/host build/cache
while read -r sum path; do
    out="build/cache/${path##*/}"
    if [[ ! -f "$out" && "${1:-}" == --fetch ]]; then
        curl -q -fsSL --connect-timeout 10 --max-time 60 "https://deb.debian.org/debian/$path" -o "$out"
    fi
    echo "$sum  $out" | sha256sum -c --status || { echo "校验失败或缺少 $out" >&2; exit 1; }
    dpkg-deb -x "$out" build/host
done < tests/debian.lock
