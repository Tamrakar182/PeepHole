# Changelog

The release workflow uses the section named after the version as the release notes.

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
