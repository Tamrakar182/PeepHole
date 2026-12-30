# Peephole for VS Code

See the network traffic and databases of your mobile app while it runs, without leaving the editor.
Works with Android, iOS, React Native, Expo and Flutter apps.

- **Calls**: REST, GraphQL and WebSocket, with formatted bodies, filters, *Copy as cURL* and HAR export.
- **Databases**: browse, search and edit Room, SwiftData, Core Data and SQLite databases, and run SQL.

## Get started

1. Add the Peephole library to your app:
   [Android](https://github.com/Tamrakar182/PeepHole#android), [iOS](https://github.com/Tamrakar182/PeepHole#ios),
   [React Native and Expo](https://github.com/Tamrakar182/PeepHole#react-native-and-expo) or
   [Flutter](https://github.com/Tamrakar182/PeepHole#flutter).
2. Run a debug build of the app.
3. Run **Peephole: Open** from the Command Palette, and choose the app at the top.

Emulators, simulators and Android devices with USB debugging connect by themselves. For other devices on your Wi-Fi, run
**Peephole: Allow or Block Real Devices on This Network** and
[set up the app](https://github.com/Tamrakar182/PeepHole#real-devices-over-wi-fi).

Traffic goes straight from your device to your computer. With Remote SSH, WSL or containers, the extension runs on the computer
in front of you, where the devices are.

## Settings

| Setting             | Use it for                                                          |
|---------------------|---------------------------------------------------------------------|
| `peephole.adbPath`  | adb or the Android SDK folder, if it isn't found automatically      |
| `peephole.javaHome` | Using your own Java 21 or newer instead of the one that is included |
