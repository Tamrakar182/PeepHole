# Releasing

1. Set `versionName` in `gradle.properties`, add a section to `CHANGELOG.md` and one on top of `changeNotes` in
   `tools/plugin/build.gradle.kts`. If the libraries changed, set the same version in `sdk/react-native/package.json`, in
   `pubspec.yaml`, `android/build.gradle.kts` and `ios/peephole_flutter.podspec` in `sdk/flutter`, and in the setup instructions in
   `README.md` and `plugin.xml`. If they didn't, leave those versions alone and skip Maven Central, npm and pub.dev below.
   If the desktop app's dependencies changed, run `scripts/licenses.py` to update the licenses it shows in Settings.
   If the iOS library changed (`protocol`, `sdk/peephole-core` or `sdk/ios`), run `scripts/test-ios.sh` and then `scripts/build-ios.sh` on a
   Mac, after setting the version.
   It builds `build/ios/PeepholeCore.xcframework.zip` and writes its address and checksum to `Package.swift`. Commit that with the rest and
   keep the zip: another build has another checksum. If nothing changed, leave `Package.swift` alone; it keeps using the framework of
   the older release.
2. If you built the framework, run `scripts/publish-ios.sh` as soon as the commit is on `main`: the package can't be added from `main`
   until the release is published. It uploads the zip to a draft release and needs a clean working tree. This
   has to happen before the tag, because the Release workflow stops when the framework is missing or isn't the one in `Package.swift`.
   Never replace the zip of a published release.
3. When CI is green on `main`, tag that commit `v<version>` and push the tag. The Release workflow tests it and publishes the
   release with the MCP server, then adds the Windows installer, the portable `.zip` with its Scoop manifest
   `peephole.json`, and the VS Code extension for every system. It also tries the Scoop install. The Swift package can be added from then on. Try that in a new Xcode project: the sample uses the
   local package.
4. On a Mac, with the tag checked out (`git switch --detach v<version>`):
   - `scripts/publish-mac.sh` adds the Mac app and the IDE plugin to the release and updates
     [the Homebrew tap](https://github.com/Tamrakar182/homebrew-tap).
   - `./gradlew publishToMavenCentral` uploads the libraries. Then press **Publish** on the deployment at central.sonatype.com.
     Needs `mavenCentralUsername`, `mavenCentralPassword`, `signingInMemoryKey` and `signingInMemoryKeyPassword` in
     `~/.gradle/gradle.properties`.
   - `JETBRAINS_MARKETPLACE_TOKEN=… ./gradlew :tools:plugin:publishPlugin` publishes the IDE plugin. Skip it if nothing changed in what
     the plugin does, and say in `CHANGELOG.md` which version stays on the Marketplace.
5. React Native: `npm login`, then `npm publish` in `sdk/react-native`.
6. VS Code: run the *Publish VS Code extension* workflow on `main` with the tag, or `gh workflow run publish-vscode.yml -f tag=v<version>`.
   It uploads the `.vsix` files of the release and skips those already published. It signs in through the Trusted Publishing policy of
   the publisher `manjul-tamrakar` on the Visual Studio Marketplace, which names this workflow file.
7. Flutter, once the libraries are on Maven Central, because the plugin downloads them from there:
   `./gradlew :sdk:peephole-core:flutterPackage`, then `flutter pub publish` in `sdk/flutter`.

CI doesn't build the IDE plugin, which needs Android Studio; `scripts/build-mac.sh` builds and tests it. It doesn't test
iOS either, because macOS runners are hard to get: run `scripts/test-ios.sh` on a Mac, which runs the iOS tests and builds the sample.
