#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
tasks=(
  :protocol:jvmTest
  :sdk:peephole-{core,ktor}:testAndroidHostTest
  :sdk:peephole-{okhttp,room}:testDebugUnitTest
  :tools:{engine,transport-adb,transport-hub,mcp,bridge,desktop}:test
  {:protocol,:sdk:peephole-core,:sdk:peephole-ktor}:compileCommonMainKotlinMetadata
  :sample:assembleDebug :sample:assembleRelease
)
./gradlew "${tasks[@]}" --continue
