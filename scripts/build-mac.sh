#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
JAVA_HOME=$(scripts/mac-jdk.sh); export JAVA_HOME
out=build/release
rm -rf "$out" tools/desktop/build/compose/binaries/main/dmg
mkdir -p "$out"
./gradlew :tools:desktop:test :tools:desktop:packageDmg :tools:plugin:test :tools:plugin:buildPlugin
cp tools/desktop/build/compose/binaries/main/dmg/*.dmg "$out/peephole-$version-mac-arm64.dmg"
cp "tools/plugin/build/distributions/peephole-$version.zip" "$out/peephole-plugin-$version.zip"
ls -l "$out"
