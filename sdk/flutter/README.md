# peephole_flutter

Shows a Flutter app's network traffic in [Peephole](https://github.com/Tamrakar182/PeepHole), on your computer: calls made
with `package:http`, `dio`, `Image.network` and everything else built on `dart:io`, and `WebSocket` messages, with GraphQL
recognized. On Android, the app's SQLite databases too. Release builds contain none of it.

```
flutter pub add peephole_flutter
```
```dart
import 'package:peephole_flutter/peephole_flutter.dart';

void main() {
  Peephole.start(); // first, after setting HttpOverrides.global if you do that
  runApp(const MyApp());
}
```
Then open Peephole on your computer. On a Mac with Apple silicon: `brew install --cask tamrakar182/tap/peephole-app`. In Android
Studio: install **Peephole** from Settings → Plugins → Marketplace.

Emulators, simulators and Android devices with USB debugging connect by themselves. A real iPhone needs a few settings, described
in [Real devices over Wi-Fi](https://github.com/Tamrakar182/PeepHole#real-devices-over-wi-fi).

Not recorded: calls made by native code, such as `cronet_http`, `cupertino_http` and native SDKs, and calls made in other isolates.
