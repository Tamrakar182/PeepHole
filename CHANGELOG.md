# Changelog

The release workflow uses the section named after the version as the release notes.

## 0.6.0

Update the tools and the libraries in your app: throttling needs both. Copying WebSocket messages needs only new tools.

- The tools can slow down the app's HTTP calls to Fast 4G, Slow 4G, 3G or 2G, or make them fail as if the device was offline.
- Several WebSocket messages can be selected by dragging over them, and copied. *Copy all* copies the whole conversation.
- Turning on devices on the network no longer reports for a moment that the port is taken.

## 0.5.0

The desktop app and the MCP server are updated, and there is a new VS Code extension. The Swift package stays at 0.4.0, the libraries for Android, React Native and Flutter at 0.3.0, and the IDE plugin on JetBrains Marketplace at 0.3.2.

- A VS Code extension shows calls and databases in the editor's panel. It brings its own Java.
- An installer for the desktop app on Windows. The title bar follows the theme.

## 0.4.0

Update the Swift package, the Mac app and the MCP server. The libraries for Android, React Native and Flutter stay at 0.3.0. The IDE plugin on JetBrains Marketplace stays at 0.3.2, which shows the databases of iOS apps too.

- The Swift package for iOS can be added in Xcode with the address of this repository. It downloads a built framework, so Gradle and a JDK are no longer needed.
- The databases of iOS apps can be inspected: SwiftData, Core Data and other SQLite files. You can edit cells and delete rows. In SwiftData and Core Data stores that is saved through Core Data, so the app sees it; adding rows, relationships and changes with SQL aren't supported there.
- `Peephole.addDatabase(at:)` adds a SQLite file from another folder, such as an app group, and `Peephole.Options.inspectDatabases` turns databases off.
- In the Mac app, double-clicking anywhere in the title bar zooms the window, dragging it works with window tiling, and it no longer jumps while dragged.
- The framework for iOS has a privacy manifest and is smaller.

## 0.3.2

Only the IDE plugin, on JetBrains Marketplace: an internal API of older IDE versions was replaced with a public one.

## 0.3.1

Update the IDE plugin and the Mac app. The libraries for Android, iOS, React Native and Flutter didn't change and stay at 0.3.0.

- The IDE plugin works again: version 0.3.0 could fail with a missing Kotlin class in every supported IDE.
- The Mac app has a new design with a side bar, light and dark themes, and Settings and Connect as full pages.
- The Mac app keeps the filter and the selected call when you switch screens, copies calls from a context menu and has keyboard shortcuts.
- The Mac app lists the licenses of the open source projects it uses.

## 0.3.0

- iOS, React Native, Expo and Flutter apps can be inspected too. React Native has the npm package `react-native-peephole`, Flutter the pub.dev package `peephole_flutter`. The Swift package has to be built from source for now.
- A desktop app for Mac shows the same traffic and databases without Android Studio.
- An MCP server lets coding agents read calls, WebSocket messages and databases.
- All of them can run beside the Android Studio plugin. Apps with version 0.2.0 of the libraries keep working.
- The libraries are built with Kotlin 2.5, and the Ktor one needs Ktor 3.6.3 or newer.

## 0.2.0

- Database inspector: browse, search, sort and edit Room and SQLite databases while the app runs, with a console for custom SQL.
- `peephole-room`, which refreshes the app's queries after an edit.

## 0.1.1

- The plugin is listed for Android Studio and for IntelliJ IDEA with Android support.

## 0.1.0

First version: REST, GraphQL and WebSocket traffic of OkHttp and Ktor apps in Android Studio.
