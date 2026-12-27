# react-native-peephole

Shows the network traffic of a React Native or Expo app in [Peephole](https://github.com/Tamrakar182/PeepHole), on your
computer: `fetch`, `expo/fetch`, `XMLHttpRequest` (so axios too) and `WebSocket`, with GraphQL recognized. JavaScript
only, so it works in Expo Go. Release builds contain none of it.

```
npm install react-native-peephole
```
Import it first in your app's entry file:
```js
import 'react-native-peephole/auto';
```
Or call `start` with options:
```js
import { start } from 'react-native-peephole';
start({ redactHeaders: ['Authorization', 'X-Api-Key'], ignoredHosts: ['analytics.example.com'] });
```
Then open Peephole on your computer. On a Mac with Apple silicon: `brew install --cask tamrakar182/tap/peephole-app`. In Android
Studio: install **Peephole** from Settings → Plugins → Marketplace.

Simulators and emulators connect by themselves. Phones on the same Wi-Fi need a setting, described in
[Real devices over Wi-Fi](https://github.com/Tamrakar182/PeepHole#real-devices-over-wi-fi). Not recorded: calls made by native code,
such as images and native SDKs.
