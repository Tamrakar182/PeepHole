# Flutter sample

Makes calls with `http`, `dio`, `Image.network` and a WebSocket, writes to a database with `sqflite`, and shows it all in
Peephole through [`peephole_flutter`](../sdk/flutter). Build the libraries first, in the folder above:
```
./gradlew publishToMavenLocal -Dmaven.repo.local="$PWD/build/maven"   # for Android
./gradlew :sdk:peephole-core:flutterPackage                           # for iOS
```
Then `flutter run` here, and open the Peephole desktop app or the Peephole tool window of Android Studio. Tap a call to repeat it.
