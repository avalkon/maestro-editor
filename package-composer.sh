#!/usr/bin/env bash
# Linux or macOS: full desktop JDK 21+, Maven, Python 3.
set -euo pipefail
cd -- "$(dirname -- "$0")"
exec python3 tools/package_composer.py "$@"
