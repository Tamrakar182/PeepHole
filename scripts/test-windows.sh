#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
check() {
  local app=$1 request reply pid
  [[ -x $app ]] || { echo "There is no $app." >&2; exit 1; }
  request='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}'
  reply=$(echo "$request" | timeout 60 "$app" mcp)
  grep -q serverInfo <<< "$reply" || { echo "The MCP server of $app didn't answer: $reply" >&2; exit 1; }
  "$app" &
  pid=$!
  sleep 15
  kill -0 "$pid" || { echo "$app closed by itself." >&2; exit 1; }
  kill "$pid"
  echo "$app starts and its MCP server answers."
}

portable=$(mktemp -d)
"$(cygpath -u "$SYSTEMROOT")/System32/tar.exe" -xf build/windows/*.zip -C "$portable"
check "$portable/Peephole/Peephole.exe"

msi=$(cygpath -w build/windows/*.msi)
MSYS2_ARG_CONV_EXCL='*' msiexec /i "$msi" /qn /norestart
check "$(cygpath -u "$LOCALAPPDATA")/Peephole/Peephole.exe"
