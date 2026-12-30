#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
version=$(scripts/version.sh)
out=$PWD/build/vscode
extension=tools/vscode
targets=("$@")
[[ $# -gt 0 ]] || targets=(win32-x64 win32-arm64 darwin-arm64 darwin-x64 linux-x64 linux-arm64)
if [[ $(uname) == Darwin ]]; then JAVA_HOME=$(scripts/mac-jdk.sh); export JAVA_HOME; fi

fetch_jmods() {
  local os=${1%-*} arch=${1#*-} info url sum file jmods
  case $os in win32) os=windows ;; darwin) os=mac ;; esac
  [[ $arch != arm64 ]] || arch=aarch64
  info=$(curl -fsSL --retry 3 "https://api.adoptium.net/v3/assets/latest/21/hotspot?image_type=jdk&os=$os&architecture=$arch")
  read -r url sum < <(node -e 'const { link, checksum } = JSON.parse(process.argv[1])[0].binary.package; console.log(link, checksum)' "$info")
  file=$out/jdks/$(basename "$url")
  jmods=$out/jdks/$1-$sum
  echo "$jmods" > "$out/jdks/$1.path"
  [[ ! -d $jmods ]] || return 0
  curl -fsSL --retry 3 "$url" -o "$file"
  [[ $(node -e 'console.log(require("crypto").createHash("sha256").update(require("fs").readFileSync(process.argv[1])).digest("hex"))' "$file") == "$sum" ]] \
    || { echo "$file has the wrong checksum." >&2; exit 1; }
  rm -rf "$jmods.part"
  mkdir -p "$jmods.part"
  if [[ $file == *.zip ]]; then unzip -qj "$file" '*/jmods/java.base.jmod' -d "$jmods.part"
  else tar -xzf "$file" -C "$jmods.part" --strip-components "$(tar -tzf "$file" | awk -F/ '/\/jmods\/java.base.jmod$/ { print NF - 1 }')" "$(tar -tzf "$file" | grep '/jmods/java.base.jmod$')"
  fi
  mv "$jmods.part" "$jmods"
  rm "$file"
}

mkdir -p "$out/jdks"
downloads=()
for target in "${targets[@]}"; do
  fetch_jmods "$target" &
  downloads+=($!)
done
rm -f "$out"/*.vsix
./gradlew :tools:bridge:test :tools:bridge:installDist
rm -rf "$extension/bridge"
cp -R tools/bridge/build/install/peephole-bridge/lib "$extension/bridge"
cp tools/desktop/src/main/composeResources/files/licenses/apache-2.0.txt "$extension/bridge/LICENSE-kotlin.txt"
cp LICENSE CHANGELOG.md "$extension"
cd "$extension"
npm ci --no-audit --no-fund
npm run check
npm test
npm run build
for download in "${downloads[@]}"; do wait "$download"; done
for target in "${targets[@]}"; do
  rm -rf runtime
  "$JAVA_HOME/bin/jlink" --module-path "$(cat "$out/jdks/$target.path")" --add-modules java.base --strip-java-debug-attributes --no-header-files --no-man-pages --output runtime
  npx vsce package "$version" --no-update-package-json --no-dependencies --target "$target" --out "$out/peephole-vscode-$version-$target.vsix"
done
rm -rf runtime
ls -l "$out"/*.vsix
