# peephole_flutter

Shows a Flutter app's network traffic in [Peephole](https://github.com/Tamrakar182/PeepHole), on your computer: calls made
with `package:http`, `dio`, `Image.network` and everything else built on `dart:io`, and `WebSocket` messages, with GraphQL
recognized. On Android, the app's SQLite databases too. Release builds contain none of it.

```dart
import 'package:peephole_flutter/peephole_flutter.dart';

void main() {
  Peephole.start(); // first, after setting HttpOverrides.global if you do that
  runApp(const MyApp());
}
```
Then open the Peephole desktop app, or its tool window in Android Studio. Emulators, simulators and Android devices with USB
debugging connect by themselves. Not recorded: calls made by native code, such as `cronet_http`, `cupertino_http` and native
SDKs, and calls made in other isolates.
