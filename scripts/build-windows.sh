#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
out=build/windows
binaries=tools/desktop/build/compose/binaries/main
zip=$out/peephole-$version-windows-x64.zip
rm -rf "$out" "$binaries/msi" "$binaries/app"
mkdir -p "$out"
./gradlew :tools:{engine,transport-adb,transport-hub,mcp,desktop}:test :tools:desktop:{packageMsi,createDistributable}
cp "$binaries"/msi/*.msi "$out/peephole-$version-windows-x64.msi"
"$(cygpath -u "$SYSTEMROOT")/System32/tar.exe" -a -cf "$zip" -C "$binaries/app" Peephole
sum=$(sha256sum "$zip" | cut -d ' ' -f 1)
sed -e "s|@VERSION@|$version|g" -e "s|@SHA256@|$sum|" packaging/peephole.json > "$out/peephole.json"
ls -l "$out"
