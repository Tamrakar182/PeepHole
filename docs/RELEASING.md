# Releasing

1. Set `versionName` in `gradle.properties`, add a section to `CHANGELOG.md` and one on top of `changeNotes` in
   `tools/plugin/build.gradle.kts`. If the libraries changed, set the same version in `sdk/react-native/package.json`, in
   `pubspec.yaml`, `android/build.gradle.kts` and `ios/peephole_flutter.podspec` in `sdk/flutter`, and in the setup instructions in
   `README.md` and `plugin.xml`. If they didn't, leave those versions alone and skip Maven Central, npm and pub.dev below.
   If the desktop app's dependencies changed, run `scripts/licenses.py` to update the licenses it shows in Settings.
2. When CI is green on `main`, tag that commit `v<version>` and push the tag. The Release workflow tests it and publishes a
   release with the MCP server.
3. On a Mac, with the tag checked out (`git switch --detach v<version>`):
   - `scripts/publish-mac.sh` adds the Mac app and the IDE plugin to the release and updates
     [the Homebrew tap](https://github.com/Tamrakar182/homebrew-tap).
   - `./gradlew publishToMavenCentral` uploads the libraries. Then press **Publish** on the deployment at central.sonatype.com.
     Needs `mavenCentralUsername`, `mavenCentralPassword`, `signingInMemoryKey` and `signingInMemoryKeyPassword` in
     `~/.gradle/gradle.properties`.
   - `JETBRAINS_MARKETPLACE_TOKEN=… ./gradlew :tools:plugin:publishPlugin` publishes the IDE plugin.
4. React Native: `npm login`, then `npm publish` in `sdk/react-native`.
5. Flutter, once the libraries are on Maven Central, because the plugin downloads them from there:
   `./gradlew :sdk:peephole-core:flutterPackage`, then `flutter pub publish` in `sdk/flutter`.

CI runs on Linux, so it doesn't build the IDE plugin, which needs Android Studio, or anything for iOS. `scripts/build-mac.sh` builds
and tests the plugin; `./gradlew allTests` runs the iOS tests.
