#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
repo=Tamrakar182/PeepHole
tag=v$(scripts/version.sh)
zip=build/ios/PeepholeCore.xcframework.zip
fail() { echo "$1" >&2; exit 1; }

[[ -z $(git status --porcelain) ]] || fail "There are uncommitted changes."
[[ -f $zip ]] || fail "There is no $zip. Run scripts/build-ios.sh and commit Package.swift."
grep -q "/download/$tag/" Package.swift || fail "Package.swift isn't for $tag. Run scripts/build-ios.sh and commit it."
grep -q "$(shasum -a 256 "$zip" | cut -d ' ' -f 1)" Package.swift || fail "$zip isn't the file Package.swift expects. Run scripts/build-ios.sh and commit it."
[[ -z $(git ls-remote "https://github.com/$repo.git" "refs/tags/$tag") ]] || fail "$tag is already on GitHub. Upload the framework before the tag."

if draft=$(gh release view "$tag" --repo "$repo" --json isDraft --jq .isDraft 2>/dev/null); then
  [[ $draft == true ]] || fail "Release $tag is already published."
  gh release upload "$tag" "$zip" --repo "$repo" --clobber
else
  gh release create "$tag" "$zip" --repo "$repo" --draft --title "Peephole ${tag#v}" --notes ""
fi
echo "The draft of $tag has the framework. Now push the tag; the Release workflow publishes it."
