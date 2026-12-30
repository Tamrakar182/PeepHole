#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
out=build/windows
rm -rf "$out" tools/desktop/build/compose/binaries/main/msi
mkdir -p "$out"
./gradlew :tools:{engine,transport-adb,transport-hub,mcp,desktop}:test :tools:desktop:packageMsi
cp tools/desktop/build/compose/binaries/main/msi/*.msi "$out/peephole-$version-windows-x64.msi"
ls -l "$out"
