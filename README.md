# Peephole

[![Latest release](https://img.shields.io/github/v/release/Tamrakar182/PeepHole?label=Release)](https://github.com/Tamrakar182/PeepHole/releases/latest)
[![CI](https://github.com/Tamrakar182/PeepHole/actions/workflows/ci.yml/badge.svg)](https://github.com/Tamrakar182/PeepHole/actions/workflows/ci.yml)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

See the network traffic and databases of your mobile app while it runs: REST, GraphQL and WebSocket
calls, and Room, SwiftData, Core Data and SQLite databases.

**View it in:** [macOS app](#macos) · [Windows app](#windows) · [Android Studio and IntelliJ IDEA](#android-studio-and-intellij-idea) ·
[VS Code](#vs-code) · [coding agents](#coding-agents)

**Works with apps made with:** [Android](#android) · [iOS](#ios) · [Kotlin Multiplatform](#kotlin-multiplatform) ·
[React Native and Expo](#react-native-and-expo) · [Flutter](#flutter)

All of the tools can run at the same time. Traffic goes straight from your device to your computer, never through
logcat.

![Calls list with a formatted, foldable JSON response](docs/screenshots/1-response.png)

| GraphQL                                                                                   | WebSocket                                                                             |
|-------------------------------------------------------------------------------------------|---------------------------------------------------------------------------------------|
| ![GraphQL tab with the formatted query and its variables](docs/screenshots/2-graphql.png) | ![WebSocket messages with sent and received frames](docs/screenshots/3-websocket.png) |

| Overview                                                                                        | Copy anything                                                                                          |
|-------------------------------------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------|
| ![Overview of a call: URL, status, protocol, timing and sizes](docs/screenshots/4-overview.png) | ![Context menu: Copy as cURL, URL, Request, Response, Response Body](docs/screenshots/5-copy-menu.png) |

| Database                                                                             | Custom SQL                                                      |
|--------------------------------------------------------------------------------------|-----------------------------------------------------------------|
| ![Rows of a table with a JSON cell shown formatted](docs/screenshots/6-database.png) | ![SQL console with a joined result](docs/screenshots/7-sql.png) |

## Install

You need two things: [a tool](#1-install-a-tool-on-your-computer) on your computer, and
[the library](#2-add-the-library-to-your-app) in your app.

### 1. Install a tool on your computer

Choose one or more.

#### macOS

[![Install with Homebrew](https://img.shields.io/badge/Homebrew-peephole--app-FBB040?style=for-the-badge&logo=homebrew&logoColor=white)](https://github.com/Tamrakar182/homebrew-tap)
[![Download the .dmg for Apple silicon](https://img.shields.io/badge/Download-.dmg-000000?style=for-the-badge&logo=apple&logoColor=white)](https://github.com/Tamrakar182/PeepHole/releases/latest)

For Macs with Apple silicon.

```sh
brew install --cask tamrakar182/tap/peephole-app
```

Or download the `.dmg` from the [latest release](https://github.com/Tamrakar182/PeepHole/releases/latest). Apple hasn't checked the app, so macOS
blocks it the first time: allow it in System Settings → Privacy & Security → Open Anyway.

#### Windows

[![Download the .msi for Windows x64](https://img.shields.io/badge/Download-.msi-0078D4?style=for-the-badge)](https://github.com/Tamrakar182/PeepHole/releases/latest)
[![Download the portable .zip for Windows x64](https://img.shields.io/badge/Portable-.zip-0078D4?style=for-the-badge)](https://github.com/Tamrakar182/PeepHole/releases/latest)
[![Install with Scoop](https://img.shields.io/badge/Scoop-peephole-5E81AC?style=for-the-badge)](#windows)

For Windows x64. Download `peephole-<version>-windows-x64.msi` from the
[latest release](https://github.com/Tamrakar182/PeepHole/releases/latest) and open it. The installer isn't signed: if
SmartScreen stops it, choose More info → Run anyway.

Or install it with [Scoop](https://scoop.sh):

```powershell
scoop install https://github.com/Tamrakar182/PeepHole/releases/latest/download/peephole.json
```

To use it without installing, download `peephole-<version>-windows-x64.zip` from the same release, unpack it and open
`Peephole.exe`.

#### Android Studio and IntelliJ IDEA

[![Get it on JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/36219?style=for-the-badge&label=JetBrains%20Marketplace&logo=jetbrains&color=087CFA)](https://plugins.jetbrains.com/plugin/36219-peephole)

For version 2025.3 or newer. IntelliJ IDEA also needs its Android plugin.

Open Settings → Plugins → Marketplace, search for **Peephole** and install it.

#### VS Code

[![Get it on Visual Studio Marketplace](https://img.shields.io/badge/Visual%20Studio%20Marketplace-Install-007ACC?style=for-the-badge)](https://marketplace.visualstudio.com/items?itemName=manjul-tamrakar.peephole)

For VS Code 1.100 or newer, on macOS, Windows and Linux. Search for **Peephole** in the Extensions view, or run:

```sh
code --install-extension manjul-tamrakar.peephole
```

#### Coding agents

The MCP server is part of the macOS and Windows apps. To install it alone with Homebrew:

```sh
brew install tamrakar182/tap/peephole-mcp
```

Without Homebrew, unpack `peephole-mcp-<version>.zip` from the
[latest release](https://github.com/Tamrakar182/PeepHole/releases/latest); it needs Java 21. Then
[connect it to your agent](#mcp-server-for-coding-agents).

#### Linux

Use the [VS Code extension](#vs-code) or the [Android Studio plugin](#android-studio-and-intellij-idea). There is no
ready-made desktop app, but you can [build it from source](#build-from-source).

### 2. Add the library to your app

| App | Get it from | Install | Records | Databases |
|---|---|---|---|---|
| [Android](#android) | [![Maven Central](https://img.shields.io/maven-central/v/np.com.manjultamrakar/peephole-okhttp?label=Maven%20Central&logo=apachemaven)](https://central.sonatype.com/namespace/np.com.manjultamrakar) | [Gradle setup](#android) | OkHttp (Retrofit, Apollo) and Ktor | Room and SQLite |
| [Kotlin Multiplatform](#kotlin-multiplatform) | [![Maven Central](https://img.shields.io/maven-central/v/np.com.manjultamrakar/peephole-ktor?label=Maven%20Central&logo=apachemaven)](https://central.sonatype.com/artifact/np.com.manjultamrakar/peephole-ktor) | [Gradle setup](#kotlin-multiplatform) | Ktor, on Android and iOS | Room and SQLite, on Android |
| [iOS](#ios) | [![Swift Package Manager](https://img.shields.io/badge/Swift%20Package-Peephole-F05138?logo=swift&logoColor=white)](#ios) | [Xcode setup](#ios) | `URLSession` (Alamofire) | SwiftData, Core Data, SQLite |
| [React Native and Expo](#react-native-and-expo) | [![npm](https://img.shields.io/npm/v/react-native-peephole?logo=npm)](https://www.npmjs.com/package/react-native-peephole) | `npm install react-native-peephole` | `fetch`, `XMLHttpRequest` (axios), `WebSocket` | Not yet |
| [Flutter](#flutter) | [![pub.dev](https://img.shields.io/pub/v/peephole_flutter?logo=dart&label=pub.dev)](https://pub.dev/packages/peephole_flutter) | `flutter pub add peephole_flutter` | `dart:io` (`http`, `dio`), `WebSocket` | SQLite, on Android |

### 3. Run your app

Run a debug build, open a tool, and choose the device and the app at the top.
Emulators, simulators and Android
devices with USB debugging connect by themselves. For others,
see [Real devices over Wi-Fi](#real-devices-over-wi-fi).

## Android

Needs Android 5.0 (API 21) or newer, OkHttp 4.12 or newer, and Ktor 3.6.3 or newer. Add only what
your app uses:

```kotlin
dependencies {
    debugImplementation("np.com.manjultamrakar:peephole-okhttp:0.6.0")
    releaseImplementation("np.com.manjultamrakar:peephole-okhttp-noop:0.6.0")
    // Ktor:
    debugImplementation("np.com.manjultamrakar:peephole-ktor:0.6.0")
    releaseImplementation("np.com.manjultamrakar:peephole-ktor-noop:0.6.0")
    // Room:
    debugImplementation("np.com.manjultamrakar:peephole-room:0.6.0")
    releaseImplementation("np.com.manjultamrakar:peephole-room-noop:0.6.0")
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

Any Peephole artifact finds the app's database files without setup. Registering sends the tools'
reads and writes
through Room itself, so edits refresh your `Flow` / `LiveData` queries. It is required for in-memory
and encrypted
databases, and for editing when the app uses `BundledSQLiteDriver`. Room 2.7 or newer is tested.

**Options**: the library starts itself. To change options, call `init` with a config:

```kotlin
Peephole.init(
    context, PeepholeConfig(
        logToLogcat = false,          // default: logcat stays clean
        maxBodyBytes = 256 * 1024,
        redactHeaders = setOf("Authorization", "Cookie"),
        inspectDatabases = true,      // false turns the Database tab off for this app
    )
)
```

If you use the Ktor OkHttp engine, add only the Ktor plugin. Adding `PeepholeInterceptor` to that
engine as well records every call twice.

## iOS

For iOS 15 or newer. In Xcode, choose File → Add Package Dependencies, enter
`https://github.com/Tamrakar182/PeepHole`, and add the `Peephole` library to your app. In a
`Package.swift`, use the product `Peephole` of the package `PeepHole`, from version 0.4.0. Older
versions can't be added this way. For changes of your own,
[build the package from source](#build-from-source).

```swift
import Peephole

@main struct MyApp: App {
    init() { Peephole.start() } // before the first URLSession; does nothing in release builds
}
```

It records `URLSession` calls, so Alamofire too, and `URLSessionWebSocketTask` messages.

**Databases**: SwiftData, Core Data and SQLite files (GRDB, SQLite.swift) in the app's Documents and
Library folders are found by themselves. SwiftData and Core Data stores opened after
`Peephole.start()` are found in app groups too; add other files there with
`Peephole.addDatabase(at: url)`.

SwiftData and Core Data stores show what the app has saved. You can edit cells and delete rows; that
is saved through Core Data, with the model's validation and delete rules. A `@Query` refreshes by
itself, a `@FetchRequest` if `automaticallyMergesChangesFromParent` is on. If the app has unsaved
changes to the same object, they can overwrite yours. The store has to be opened after
`Peephole.start()`. Adding rows, relationships, `Codable` and transformable values, and changes with
SQL aren't supported.

A model `Trip` is the table `ZTRIP`. Dates are seconds since 2001, and can be entered as
`2026-01-31 18:30:00` in UTC:

```sql
SELECT ZNAME, datetime(ZSTART + 978307200, 'unixepoch') FROM ZTRIP
```

Not shown: in-memory stores and the contents of encrypted databases. If the app bundles its own
SQLite, its other SQLite files are read-only.

**Options**: pass them to `start`:

```swift
var options = Peephole.Options()
options.redactedHeaders = ["Authorization", "Cookie"]
options.ignoredHosts = ["pinned.example.com"]
options.inspectDatabases = false      // turns the Database tab off for this app
Peephole.start(options)
```

Nothing has to be removed for the App Store: Xcode leaves the code out of release builds, and only
an empty `PeepholeCore.framework` of
about 30 KB with a privacy manifest remains. If you have your own build configurations, Peephole
works only in those with
"Debug" in their name, such as `Debug Staging`. Simulators on Intel Macs aren't supported; there
`start()` does nothing.

Not recorded: background sessions. Calls are made by Peephole's own session, so certificate pinning
and client certificates
in your session delegate don't apply; list such hosts in `Peephole.Options.ignoredHosts`.

## Kotlin Multiplatform

For Ktor in shared code, on Android, iOS devices and simulators on Apple silicon:

```kotlin
kotlin {
    sourceSets {
        commonMain.dependencies {
            implementation("np.com.manjultamrakar:peephole-ktor:0.6.0")
        }
    }
}
```

Install `PeepholePlugin` in your `HttpClient` as shown for [Ktor](#android), in debug builds only. On Android the library
starts itself. On iOS, call `Peephole.start()` in debug builds before the first request.

There is no no-op version for shared code, so the library is in release builds too. Keep it from starting there
with this in `src/release/AndroidManifest.xml` of your Android app, inside `<application>`:

```xml
<meta-data android:name="np.com.manjultamrakar.peephole.AUTO_INIT" android:value="false" />
```

On iOS, use either this library or the [Swift package](#ios), not both: calls of Ktor's Darwin engine would show up twice.

## React Native and Expo

```
npm install react-native-peephole
```

Import it first in the file that `main` in your `package.json` names:

```js
import 'react-native-peephole/auto'; // before anything that makes requests; does nothing in release builds
```

With Expo Router, make that file yourself (`index.js`): the line above, then
`import 'expo-router/entry'`.
It records `fetch`, `expo/fetch`, `XMLHttpRequest` (so axios too) and `WebSocket`. It is JavaScript
only, so it works in Expo Go,
development builds and bare apps. For options, call `start` instead:

```js
import { start } from 'react-native-peephole';
start({ redactHeaders: ['Authorization', 'X-Api-Key'], ignoredHosts: ['analytics.example.com'] });
```

Not recorded: calls made by native code, such as images and native SDKs. Form data is shown as a
list of fields.

## Flutter

```
flutter pub add peephole_flutter
```

```dart
import 'package:peephole_flutter/peephole_flutter.dart';

void main() {
  Peephole
      .start(); // first, after setting HttpOverrides.global if you do that; does nothing in release builds
  runApp(const MyApp());
}
```

It records everything built on `dart:io`: `http`, `dio`, `Image.network` and `WebSocket`. On Android
the Database tab shows the
app's SQLite files too; those of packages that bring their own SQLite, such as `drift`, are
read-only.

Not recorded: calls made by native code (also `cronet_http` and `cupertino_http`) or in other
isolates.

## Real devices over Wi-Fi

Turn on *Allow real devices on this network* in the settings of the desktop app, or in Settings →
Tools → Peephole in Android
Studio. In VS Code, run *Peephole: Allow or Block Real Devices on This Network*. If the Windows
Firewall asks, allow private networks. Allow the device when the tool asks. The device and the computer have to be on the same
network.

- **Android** (native and Flutter): not needed, they connect over USB debugging.
- **iPhone** (native and Flutter): in the Info.plist of debug builds, set `PeepholeHost` to your
  computer's address (e.g.
  `my-mac.local`), add `NSLocalNetworkUsageDescription`, and set `NSAllowsLocalNetworking` under
  `NSAppTransportSecurity`. In Flutter
  you can use `Peephole.start(host: 'my-mac.local')` instead of `PeepholeHost`.
- **React Native and Expo**: the computer is found by the address the app was loaded from. With
  `expo start --tunnel`, pass
  `start({ host: '192.168.1.5' })`. Android phones on USB connect by themselves when the app is
  loaded over USB too. An Android phone has
  to be allowed again after the tools restart, unless you pass `storage: AsyncStorage`.

## Using the tools

Choose a **Device** and an **App** at the top. Every connected device and every running app with the
library is listed.

**Network**: filters (REST / GraphQL / WebSocket, status, text), pause, clear,
Copy as cURL, Copy Request / Copy Response (start line, headers and body), and Export HAR.

- *Throttling*: choose Fast 4G, Slow 4G, 3G, 2G or Offline beside the filters to slow down the app's HTTP
  calls. It ends when you choose another app or close the tool. Only recorded calls are slowed down, WebSockets
  are not, and the delays don't trigger the connect and read timeouts of OkHttp.
- *WebSocket messages*: drag over messages to select several, or use Shift and ⌘ / Ctrl. Copy them with ⌘C / Ctrl+C or
  the copy buttons.

**Databases**

- *Data*: pick a table to page, search and sort (click a header). Double-click a cell to edit it;
  right-click to set
  NULL or delete rows. *Auto-Refresh* follows changes made by the app. For SwiftData and Core Data,
  see [what can be edited](#ios).
- *JSON*: cells holding JSON are marked `{}` and shown formatted beside the table. Right-click to
  copy the JSON
  formatted or compact, or whole rows as JSON, CSV or `INSERT` statements.
- *SQL*: run any SQL with ⌘↩ / Ctrl+Enter (the selection, or everything). Statements separated by
  `;` run in one
  transaction and are rolled back together on an error. Results show up to 1,000 rows. SwiftData and
  Core Data stores can only be read with SQL.

## MCP server for coding agents

Lets agents list, read and wait for network calls, read WebSocket messages, and query databases. For
Claude Code, with the desktop app:

```
claude mcp add peephole -- /Applications/Peephole.app/Contents/MacOS/Peephole mcp
```

on Windows, in Command Prompt (the Connect page of the app shows the full path):

```
claude mcp add peephole -- "%LOCALAPPDATA%\Peephole\Peephole.exe" mcp
```

or, if you installed it with Scoop:

```
claude mcp add peephole -- "%USERPROFILE%\scoop\apps\peephole\current\Peephole.exe" mcp
```

or with the `peephole-mcp` formula:

```
claude mcp add peephole -- peephole-mcp
```

Other MCP clients start the same command over standard input and output.

- Databases are read-only. `--allow-writes` adds a tool that can change them with SQL, except
  SwiftData and Core Data stores.
- Agents see what the app sends and receives. `Authorization` and cookie headers are redacted by
  default, bodies are not.
- Agents can't allow new devices; do that in the desktop app or Android Studio.

## Build from source

```
./gradlew :tools:desktop:run                               # the desktop app
./gradlew :tools:desktop:packageDistributionForCurrentOS   # dmg, msi or deb, for the system it runs on
./gradlew :tools:mcp:installDist                           # tools/mcp/build/install/peephole-mcp/bin/peephole-mcp, needs Java 21
scripts/build-windows.sh                                   # the Windows installer, in Git Bash on Windows
scripts/build-vscode.sh darwin-arm64                       # the VS Code extension for one system, or for all without a name
./gradlew :tools:plugin:runIde                             # the plugin, in a sandbox Android Studio
./gradlew :tools:plugin:buildPlugin                        # tools/plugin/build/distributions/peephole-<version>.zip
./gradlew :sdk:peephole-core:swiftPackage                  # the Swift package, needs a Mac with Xcode
```

Add the Swift package's folder, `sdk/ios`, in Xcode with File → Add Package Dependencies → Add
Local.

Install the plugin's zip with Settings → Plugins → ⚙ → **Install Plugin from Disk…**. Building it
needs Android Studio, at the
`studioPath` in `gradle.properties`.

Package the desktop app with a JDK from a vendor such as Temurin, not Homebrew's: that one links to
libraries in `/opt/homebrew`, so the app
wouldn't start on other Macs. To only try it on your own Mac, add
`-Pcompose.desktop.packaging.checkJdkVendor=false`.
macOS refuses versions below 1, so version 0.4.0 is packaged as 1.4.0 there.

## Publish the Android Studio plugin manually

Peephole is already on JetBrains Marketplace, so a new version is uploaded as an update to
[its page](https://plugins.jetbrains.com/plugin/36219-peephole). You need Android Studio, at the
`studioPath` in `gradle.properties`,
and a JetBrains account that can manage the plugin. A release that doesn't change what the plugin
does can skip this.

1. Set `versionName` in `gradle.properties`. Every upload needs a new version number.
2. In `tools/plugin/build.gradle.kts`, add the version on top of `changeNotes`. In
   `tools/plugin/src/main/resources/META-INF/plugin.xml`, update the description and the library
   versions it shows.
3. Test and build it:
   ```
   ./gradlew :tools:plugin:test :tools:plugin:buildPlugin
   ```
   The file to upload is `tools/plugin/build/distributions/peephole-<version>.zip`. Don't unpack it.
4. Try that zip in Android Studio: Settings → Plugins → ⚙ → **Install Plugin from Disk…**, then
   restart.
5. Log in at [plugins.jetbrains.com](https://plugins.jetbrains.com), open the plugin's page and
   click **Upload Update**.
6. Choose the zip, keep the **Stable** channel, leave **Hidden** off, and submit.
7. Wait for JetBrains to review it. If you hear nothing within 2 business days, write to
   marketplace@jetbrains.com. Once approved, the
   version shows up in Settings → Plugins.

After the upload only the range of supported IDE versions can be changed. To fix anything else,
upload a higher version.

To upload from the terminal instead of steps 5 and 6, create a token in your Marketplace profile and
run
`JETBRAINS_MARKETPLACE_TOKEN=… ./gradlew :tools:plugin:publishPlugin`.

The libraries, the desktop app and the other packages are released separately:
see [docs/RELEASING.md](docs/RELEASING.md).

## Project layout

- `protocol/`: messages between apps and tools (Kotlin Multiplatform: JVM and iOS)
- `sdk/`: the libraries you add to an app. `peephole-core` has common, Android and iOS code; `ios/`
  is the Swift part of the package (test it with `scripts/test-ios.sh`),
  `react-native/` the npm package (test it with `npm test`), `flutter/` the Flutter plugin
  (`flutter test`). `protocol/samples` holds messages that all languages are tested with.
- `tools/engine`: sessions, connections and export, shared by every tool. No UI and no IntelliJ
  code.
- `tools/transport-adb`: finds and reaches Android apps. Other ways to connect implement the same
  `Transport` interface.
- `tools/transport-hub`: port 47800 on your computer, where iOS and Expo apps connect. The first
  open tool runs it.
- `tools/mcp`: the MCP server. Also part of the desktop app.
- `tools/desktop`: the desktop app (Compose).
- `tools/plugin`: the Android Studio plugin.
- `tools/vscode`: the VS Code extension (TypeScript). It starts `tools/bridge`, which offers the engine as
  JSON lines over standard input and output.
- `sample/`, `sample-ios/`, `sample-expo/`, `sample-flutter/`: sample apps.

## Samples

| Folder                              | App                         | Run it                                                                   |
|-------------------------------------|-----------------------------|--------------------------------------------------------------------------|
| `sample/`                           | Android, with every feature | `./gradlew :sample:installDebug`                                         |
| `sample-ios/`                       | iOS 17, with SwiftData      | Open it in Xcode, after [building the Swift package](#build-from-source) |
| [`sample-expo/`](sample-expo)       | Expo                        | See its README                                                           |
| [`sample-flutter/`](sample-flutter) | Flutter                     | See its README                                                           |

To run all demos of the Android sample by themselves:
`adb shell am start -n np.com.manjultamrakar.peephole.sample/.MainActivity --ez autorun true`

## Changes and releases

[CHANGELOG.md](CHANGELOG.md) lists what changed, [docs/ROADMAP.md](docs/ROADMAP.md) what is missing,
and
[docs/RELEASING.md](docs/RELEASING.md) how a version is released.

## License

MIT. See [LICENSE](LICENSE).
