#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")/.."
exec bash tests/service.sh --logs "${1:-}"
