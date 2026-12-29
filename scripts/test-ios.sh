#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
./gradlew :protocol:iosSimulatorArm64Test :sdk:peephole-{core,ktor}:iosSimulatorArm64Test :sdk:peephole-core:swiftPackage --continue
(cd sdk/ios && xcodebuild test -quiet -scheme Peephole -destination 'platform=iOS Simulator,name=iPhone 17' -derivedDataPath ../../build/test-ios)
sample() {
  xcodebuild build -quiet -project sample-ios/PeepholeSample.xcodeproj -scheme PeepholeSample -derivedDataPath build/sample-ios \
    CODE_SIGNING_ALLOWED=NO "$@"
}
sample -configuration Debug -destination 'generic/platform=iOS Simulator' ARCHS=arm64
sample -configuration Debug -destination 'generic/platform=iOS'
sample -configuration Release -destination 'generic/platform=iOS'
products=build/sample-ios/Build/Products
grep -rqa 'kfun:' "$products/Debug-iphoneos/PeepholeSample.app" || { echo "The debug build of the sample doesn't contain the library." >&2; exit 1; }
! grep -rqa 'kfun:' "$products/Release-iphoneos/PeepholeSample.app" || { echo "The release build of the sample contains the library." >&2; exit 1; }
