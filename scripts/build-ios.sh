#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
name=PeepholeCore.xcframework
out=build/ios
url=https://github.com/Tamrakar182/PeepHole/releases/download/v$version/$name.zip
./gradlew :sdk:peephole-core:swiftPackage
rm -rf "$out"
mkdir -p "$out"
ditto "sdk/ios/Frameworks/$name" "$out/$name"
strip -S "$out/$name"/*/PeepholeCore.framework/PeepholeCore
ditto -c -k --norsrc --noextattr --keepParent "$out/$name" "$out/$name.zip"
sum=$(shasum -a 256 "$out/$name.zip" | cut -d " " -f 1)
sed -i '' -E -e "s|(url: )\".*\"|\1\"$url\"|" -e "s|(checksum: )\".*\"|\1\"$sum\"|" Package.swift
grep -q "$sum" Package.swift || { echo "Package.swift has no checksum to update." >&2; exit 1; }
ls -l "$out/$name.zip"
echo "Package.swift now expects this file. Keep it: scripts/publish-ios.sh uploads it, and another build has another checksum."
