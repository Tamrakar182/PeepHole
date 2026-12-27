#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
sums=$(gh release view "v$version" --repo Tamrakar182/PeepHole --json assets --jq '.assets[] | .name + " " + (.digest | ltrimstr("sha256:"))')
fill() {
  local sum
  sum=$(awk -v f="$2" '$1 == f { print $2 }' <<< "$sums")
  [[ $sum =~ ^[0-9a-f]{64}$ ]] || { echo "Release v$version has no $2." >&2; exit 1; }
  mkdir -p "build/homebrew/$3"
  sed -e "s|@VERSION@|$version|g" -e "s|@SHA256@|$sum|" "packaging/$1" > "build/homebrew/$3/$1"
  ruby -c "build/homebrew/$3/$1" > /dev/null
}
rm -rf build/homebrew
fill peephole-mcp.rb "peephole-mcp-$version.zip" Formula
fill peephole-app.rb "peephole-$version-mac-arm64.dmg" Casks
echo "Wrote build/homebrew. scripts/update-tap.sh publishes it."
