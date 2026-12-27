# react-native-peephole

Shows the network traffic of a React Native or Expo app in [Peephole](https://github.com/Tamrakar182/PeepHole), on your
computer: `fetch`, `expo/fetch`, `XMLHttpRequest` (so axios too) and `WebSocket`, with GraphQL recognized. JavaScript
only, so it works in Expo Go. Release builds contain none of it.

Import it first in your app's entry file, then open the Peephole desktop app or its tool window in Android Studio:
```js
import 'react-native-peephole/auto';
```
Or, with options (see `index.d.ts`): `import { start } from 'react-native-peephole'; start({ ignoredHosts: ['analytics.example.com'] });`
