#!/usr/bin/env bash
# Rebuilds app/src/main/assets/web/page-controller.js: Alibaba's page-agent PageController (MIT) as one
# plain script, followed by GENESIS's bridge.js. Needs npm and node. Usage: build-page-controller.sh [version]
set -euo pipefail
VERSION="${1:-1.12.4}"
HERE="$(cd "$(dirname "$0")" && pwd)"
OUT="$HERE/../../app/src/main/assets/web/page-controller.js"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
(cd "$TMP" && npm pack --silent "@page-agent/page-controller@$VERSION" >/dev/null && tar xzf ./*.tgz)
SRC="$TMP/package/dist/lib/page-controller.js"
{
  echo "/* @page-agent/page-controller $VERSION, MIT License, Copyright (c) 2026 SimonLuvRamen, Copyright (c) 2026 Alibaba Group Holding Limited."
  echo " * Its DOM reader is a port from browser-use, MIT License, Copyright (c) 2024 Gregor Zunic."
  echo " * Changed for GENESIS: wrapped as a plain script, exports removed, bridge.js appended. Licenses: licenses/page-agent/. */"
  echo "(function () {"
  echo "if (window.__genesisPage) return;"
  grep -v -e '^export {' -e '^//# sourceMappingURL' "$SRC" | sed 's#await import("./SimulatorMask[^"]*")#{}#'
  cat "$HERE/bridge.js"
  echo "})();"
} > "$OUT"
node --check "$OUT"
wc -c "$OUT"
