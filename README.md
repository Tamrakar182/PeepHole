# Peephole

[![Maven Central](https://img.shields.io/maven-central/v/np.com.manjultamrakar/peephole-okhttp?label=Maven%20Central&logo=apachemaven)](https://central.sonatype.com/namespace/np.com.manjultamrakar)
[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/36219?label=JetBrains%20Marketplace&logo=jetbrains)](https://plugins.jetbrains.com/plugin/36219-peephole)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/36219?label=Downloads&logo=androidstudio)](https://plugins.jetbrains.com/plugin/36219-peephole)
[![Android Studio](https://img.shields.io/badge/Android%20Studio-2025.3%2B-3DDC84?logo=androidstudio&logoColor=white)](https://plugins.jetbrains.com/plugin/36219-peephole)
[![Min SDK](https://img.shields.io/badge/minSdk-21-3DDC84?logo=android&logoColor=white)](#add-the-library-to-your-app)
[![OkHttp](https://img.shields.io/badge/OkHttp-4.12%20%7C%205.x-blue)](#add-the-library-to-your-app)
[![Ktor](https://img.shields.io/badge/Ktor-3.x-087CFA?logo=ktor&logoColor=white)](#add-the-library-to-your-app)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

Network and database inspector for Android Studio: OkHttp and Ktor (REST, GraphQL, WebSocket), Room and SQLite.

Inspect REST, GraphQL and WebSocket traffic from OkHttp (Retrofit, Apollo) and Ktor apps in a
**Peephole** tool window. Traffic goes over an adb-forwarded socket, never through logcat.

![Calls list with a formatted, foldable JSON response](docs/screenshots/1-response.png)

| GraphQL | WebSocket |
|---|---|
| ![GraphQL tab with the formatted query and its variables](docs/screenshots/2-graphql.png) | ![WebSocket messages with sent and received frames](docs/screenshots/3-websocket.png) |

| Overview | Copy anything |
|---|---|
| ![Overview of a call: URL, status, protocol, timing and sizes](docs/screenshots/4-overview.png) | ![Context menu: Copy as cURL, URL, Request, Response, Response Body](docs/screenshots/5-copy-menu.png) |

| Database | Custom SQL |
|---|---|
| ![Rows of a table with a JSON cell shown formatted](docs/screenshots/6-database.png) | ![SQL console with a joined result](docs/screenshots/7-sql.png) |

## Install the IDE plugin
Install **Peephole** from Settings → Plugins → Marketplace, or build it yourself:
```
./gradlew :tools:plugin:buildPlugin
```
and go to Settings → Plugins → ⚙ → **Install Plugin from Disk…** and pick `tools/plugin/build/distributions/peephole-0.3.0.zip`.
Supports Android Studio 2025.3+. To try it in a sandbox IDE instead, run `./gradlew :tools:plugin:runIde`.

## Add the library to your app
The libraries are on Maven Central:
```kotlin
dependencies {
    debugImplementation("np.com.manjultamrakar:peephole-okhttp:0.3.0")
    releaseImplementation("np.com.manjultamrakar:peephole-okhttp-noop:0.3.0")
    // Ktor:
    debugImplementation("np.com.manjultamrakar:peephole-ktor:0.3.0")
    releaseImplementation("np.com.manjultamrakar:peephole-ktor-noop:0.3.0")
    // Room:
    debugImplementation("np.com.manjultamrakar:peephole-room:0.3.0")
    releaseImplementation("np.com.manjultamrakar:peephole-room-noop:0.3.0")
}
```

**OkHttp / Retrofit / Apollo**
```kotlin
val client = OkHttpClient.Builder().addInterceptor(PeepholeInterceptor()).build()
// WebSockets:
PeepholeWebSocketFactory(client).newWebSocket(request, listener)
// Apollo Kotlin:
ApolloClient.Builder().okHttpClient(client)
    .webSocketEngine(DefaultWebSocketEngine(PeepholeWebSocketFactory(client)))
```

**Ktor**
```kotlin
val client = HttpClient(CIO) { install(WebSockets); install(PeepholePlugin) }
client.inspectedWebSocket("wss://…") { send("hi") }   // or: client.webSocketSession(url).inspected()
```

**Room**
```kotlin
val db = Room.databaseBuilder(context, AppDatabase::class.java, "app.db").build()
    .also { PeepholeRoom.register(it) }
```
Any Peephole artifact finds the app's database files without setup. Registering sends the IDE's reads and writes
through Room itself, so edits refresh your `Flow` / `LiveData` queries. It is required for in-memory and encrypted
databases, and for editing when the app uses `BundledSQLiteDriver`. Room 2.7 or newer is tested.

**iOS (Swift)**, not released yet: build it with `./gradlew :sdk:peephole-core:swiftPackage`, then add this folder in Xcode with
File → Add Package Dependencies → Add Local.
```swift
import Peephole

@main struct MyApp: App {
    init() { Peephole.start() } // before the first URLSession; does nothing in release builds
}
```
It records `URLSession` calls (so Alamofire too) and `URLSessionWebSocketTask` messages. Kotlin Multiplatform apps can use
`PeepholePlugin` for Ktor and call `Peephole.start()` in debug builds. Use one of the two, or calls of Ktor's Darwin engine
show up twice. Simulators connect by themselves. For a real iPhone:
1. Turn on *Allow real devices on this network* in Settings → Tools → Peephole, and allow the phone when asked.
2. In the Info.plist of debug builds, set `PeepholeHost` to your computer's address (e.g. `my-mac.local`), add
   `NSLocalNetworkUsageDescription`, and set `NSAllowsLocalNetworking` under `NSAppTransportSecurity`.

Not recorded: background sessions. Calls are made by Peephole's own session, so certificate pinning and client certificates
in your session delegate don't apply; list such hosts in `Peephole.Options.ignoredHosts`. The Database tab doesn't find
databases of iOS apps yet.

**React Native and Expo**, not on npm yet: run `npm pack` in `sdk/react-native`, then `npm install <the .tgz file>` in your app.
Import it first in the file that `main` in your `package.json` names:
```js
import 'react-native-peephole/auto'; // before anything that makes requests; does nothing in release builds
```
With Expo Router, make that file yourself (`index.js`): the line above, then `import 'expo-router/entry'`.
It records `fetch`, `expo/fetch`, `XMLHttpRequest` (so axios too) and `WebSocket`. It is JavaScript only, so it works in Expo Go,
development builds and bare apps. For options, call `start` instead:
```js
import { start } from 'react-native-peephole';
start({ redactHeaders: ['Authorization', 'X-Api-Key'], ignoredHosts: ['analytics.example.com'] });
```
- Simulators, emulators and Android phones on USB (when the app is loaded over USB too) connect by themselves.
- Phones on the same Wi-Fi: turn on *Allow real devices on this network*, as for iOS, and allow the phone when asked. The
  computer is found by the address the app was loaded from. With `expo start --tunnel`, pass `start({ host: '192.168.1.5' })`.
- An Android phone has to be allowed again after the tools restart, unless you pass `storage: AsyncStorage`.
- Not recorded: calls made by native code, such as images and native SDKs. There is no Database tab yet, and form data is
  shown as a list of fields.

**Flutter** (Android and iOS), not on pub.dev yet: build the libraries as described in [`sample-flutter`](sample-flutter), then add
`peephole_flutter` with `path: <this folder>/sdk/flutter`, and the local Maven repository as in `sample-flutter/android/build.gradle.kts`.
```dart
void main() {
  Peephole.start(); // first, after setting HttpOverrides.global if you do that; does nothing in release builds
  runApp(const MyApp());
}
```
It records everything built on `dart:io`: `http`, `dio`, `Image.network` and `WebSocket`. On Android the Database tab shows the
app's SQLite files too; those of packages that bring their own SQLite, such as `drift`, are read-only. Connecting works as in
native apps: over adb on Android, by itself on iOS simulators, and with `PeepholeHost` or `Peephole.start(host: …)` on a real iPhone.
Not recorded: calls made by native code (also `cronet_http` and `cupertino_http`) or in other isolates.

**Android options**: the library starts itself. To change options, call `init` with a config:
```kotlin
Peephole.init(context, PeepholeConfig(
    logToLogcat = false,          // default: logcat stays clean
    maxBodyBytes = 256 * 1024,
    redactHeaders = setOf("Authorization", "Cookie"),
    inspectDatabases = true,      // false turns the Database tab off for this app
))
```
If you use the Ktor OkHttp engine, add only the Ktor plugin. Adding `PeepholeInterceptor` to that engine as well records every call twice.

## Using the tool window
Choose a **Device** and an **App** at the top. Every connected device and every running process with
the library is listed. Available: filters (REST / GraphQL / WebSocket, status, text), pause, clear,
Copy as cURL, Copy Request / Copy Response (start line, headers and body), and Export HAR.

**Database tab**
- *Data*: pick a table to page, search and sort (click a header). Double-click a cell to edit it; right-click to set
  NULL or delete rows. *Auto-Refresh* follows changes made by the app.
- *JSON*: cells holding JSON are marked `{}` and shown formatted beside the table. Right-click to copy the JSON
  formatted or compact, or whole rows as JSON, CSV or `INSERT` statements.
- *SQL*: run any SQL with ⌘↩ / Ctrl+Enter (the selection, or everything). Statements separated by `;` run in one
  transaction and are rolled back together on an error. Results show up to 1,000 rows.

## Desktop app
Shows the same traffic and databases without Android Studio. On a Mac with Apple silicon:
```
brew install --cask tamrakar182/tap/peephole-app
```
or take the `.dmg` from [Releases](https://github.com/Tamrakar182/PeepHole/releases). Apple hasn't checked the app, so macOS blocks it
the first time: allow it in System Settings → Privacy & Security → Open Anyway. For Windows and Linux, or to run it from source:
```
./gradlew :tools:desktop:run
./gradlew :tools:desktop:packageDistributionForCurrentOS   # dmg, msi or deb, for the system it runs on
```
Package with a JDK from a vendor such as Temurin, not Homebrew's: that one links to libraries in `/opt/homebrew`, so the app
wouldn't start on other Macs. To only try it on your own Mac, add `-Pcompose.desktop.packaging.checkJdkVendor=false`.
macOS refuses versions below 1, so version 0.3.0 is packaged as 1.3.0 there.

The desktop app, Android Studio and the MCP server can run at the same time.

## MCP server for coding agents
Lets agents list, read and wait for network calls, read WebSocket messages, and query databases:
```
claude mcp add peephole -- /Applications/Peephole.app/Contents/MacOS/Peephole mcp
```
Without the desktop app: `brew install tamrakar182/tap/peephole-mcp`, then `claude mcp add peephole -- peephole-mcp`. Or build it with
`./gradlew :tools:mcp:installDist` and use `tools/mcp/build/install/peephole-mcp/bin/peephole-mcp` (needs Java 21). Other MCP clients start the same command over standard input and output.
- Databases are read-only. `--allow-writes` adds a tool that can change them.
- Agents see what the app sends and receives. `Authorization` and cookie headers are redacted by default, bodies are not.
- Agents can't allow new devices; do that in the desktop app or Android Studio.

## Project layout
- `protocol/`: messages between apps and tools (Kotlin Multiplatform: JVM and iOS)
- `sdk/`: the libraries you add to an app. `peephole-core` has common, Android and iOS code; `ios/` is the Swift part of the package,
  `react-native/` the npm package (test it with `npm test`), `flutter/` the Flutter plugin (`flutter test`). `protocol/samples` holds messages that all languages are tested with.
- `tools/engine`: sessions, connections and export, shared by every tool. No UI and no IntelliJ code.
- `tools/transport-adb`: finds and reaches Android apps. Other ways to connect implement the same `Transport` interface.
- `tools/transport-hub`: port 47800 on your computer, where iOS and Expo apps connect. The first open tool runs it.
- `tools/mcp`: the MCP server. Also part of the desktop app.
- `tools/desktop`: the desktop app (Compose).
- `tools/plugin`: the Android Studio plugin.
- `sample/`, `sample-ios/`, `sample-expo/`, `sample-flutter/`: sample apps.

## Sample
`sample/` exercises every feature. To run all demos automatically:
`adb shell am start -n np.com.manjultamrakar.peephole.sample/.MainActivity --ez autorun true`

## Releasing
1. Set `versionName` in `gradle.properties`, add a section to `CHANGELOG.md` and one on top of `changeNotes` in
   `tools/plugin/build.gradle.kts`. Set the same version in `sdk/react-native/package.json`, and in `pubspec.yaml`,
   `android/build.gradle.kts` and `ios/peephole_flutter.podspec` in `sdk/flutter`.
2. When CI is green on `main`, tag that commit `v<version>` and push the tag. The Release workflow tests it and publishes a
   release with the MCP server.
3. On a Mac, with the tag checked out (`git switch --detach v<version>`):
   - `scripts/publish-mac.sh` adds the Mac app and the IDE plugin to the release and updates
     [the Homebrew tap](https://github.com/Tamrakar182/homebrew-tap).
   - `./gradlew publishToMavenCentral` uploads the libraries. Then press **Publish** on the deployment at central.sonatype.com.
     Needs `mavenCentralUsername`, `mavenCentralPassword`, `signingInMemoryKey` and `signingInMemoryKeyPassword` in
     `~/.gradle/gradle.properties`.
   - `JETBRAINS_MARKETPLACE_TOKEN=… ./gradlew :tools:plugin:publishPlugin` publishes the IDE plugin.
4. Optional, React Native: `npm publish` in `sdk/react-native`.
5. Optional, Flutter, once the libraries are on Maven Central: `./gradlew :sdk:peephole-core:flutterPackage`, then `flutter pub publish`
   in `sdk/flutter`.

CI runs on Linux, so it doesn't build the IDE plugin, which needs Android Studio, or anything for iOS. `scripts/build-mac.sh` builds
and tests the plugin; `./gradlew allTests` runs the iOS tests.

## License
MIT. See [LICENSE](LICENSE).
