#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
msi=$(cygpath -w build/windows/*.msi)
MSYS2_ARG_CONV_EXCL='*' msiexec /i "$msi" /qn /norestart
app=$(cygpath -u "$LOCALAPPDATA")/Peephole/Peephole.exe
[[ -x $app ]] || { echo "The installer didn't create $app." >&2; exit 1; }
request='{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}'
reply=$(echo "$request" | timeout 60 "$app" mcp)
grep -q serverInfo <<< "$reply" || { echo "The MCP server didn't answer: $reply" >&2; exit 1; }
"$app" &
pid=$!
sleep 15
kill -0 "$pid" || { echo "The app closed by itself." >&2; exit 1; }
kill "$pid"
echo "The installed app starts and its MCP server answers."
