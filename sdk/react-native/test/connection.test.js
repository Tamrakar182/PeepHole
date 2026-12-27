'use strict';

const assert = require('node:assert');
const Module = require('node:module');
const { test } = require('node:test');
const { recorder, until } = require('./helpers');
const { connect } = require('../src/connection');

class FakeSocket {
  static all = [];
  readyState = 0;
  sent = [];
  constructor(url) { this.url = url; FakeSocket.all.push(this); }
  send(line) { this.sent.push(JSON.parse(line)); }
  open() { this.readyState = 1; return this.onopen(); }
  close() { this.readyState = 3; this.onclose(); }
}

test('sends hello and what happened before, then live events, and again after reconnecting', async () => {
  const r = recorder();
  r.emit('http_failure', { id: 'a', error: '' });
  let waiting = 0;
  const disconnect = connect(['ws://h/app'], FakeSocket, r, async () => ({ t: 'hello' }), () => waiting++);
  const [first] = FakeSocket.all;
  await first.open();
  r.emit('http_failure', { id: 'b', error: '' });
  assert.deepEqual(first.sent.map((e) => e.id ?? e.t), ['hello', 'a', 'b']);
  first.close();
  r.emit('http_failure', { id: 'c', error: '' });
  await until(() => FakeSocket.all.length === 2);
  await FakeSocket.all[1].open();
  assert.deepEqual(FakeSocket.all[1].sent.map((e) => e.id ?? e.t), ['hello', 'a', 'b', 'c']);
  disconnect();
  assert.equal(waiting, 1);
  await new Promise((resolve) => setTimeout(resolve, 700));
  assert.equal(FakeSocket.all.length, 2);
});

test('tries the other addresses, and stays with the one that worked', async () => {
  FakeSocket.all = [];
  let waiting = 0;
  const disconnect = connect(['a', 'b'], FakeSocket, recorder(), async () => ({}), () => waiting++);
  FakeSocket.all[0].close();
  assert.equal(waiting, 0);
  await FakeSocket.all[1].open();
  FakeSocket.all[1].close();
  await until(() => FakeSocket.all.length === 3);
  FakeSocket.all[2].close();
  await until(() => FakeSocket.all.length === 4);
  disconnect();
  assert.deepEqual(FakeSocket.all.map((s) => s.url), ['a', 'b', 'b', 'a']);
});

function load(reactNative, dev = true) {
  const original = Module._load;
  Module._load = function (name, ...rest) {
    if (name === 'react-native') return reactNative;
    if (name.startsWith('expo/')) throw new Error('not installed');
    return original.call(this, name, ...rest);
  };
  global.__DEV__ = dev;
  for (const file of Object.keys(require.cache)) if (file.includes('react-native/src') || file.endsWith('react-native/index.js')) delete require.cache[file];
  try {
    const peephole = require('../index');
    if (dev) require('../src/platform');
    return peephole;
  } finally {
    Module._load = original;
  }
}

const phone = (scriptURL, settings = {}) => ({
  NativeModules: { SourceCode: { getConstants: () => ({ scriptURL }) } },
  AppRegistry: { getAppKeys: () => ['Shop'] },
  Platform: { OS: 'ios', Version: '27.0', constants: { systemName: 'iOS', osVersion: '27.0', interfaceIdiom: 'phone' } },
  Settings: { get: (key) => settings[key], set: (values) => Object.assign(settings, values) },
});

test('finds the computer the app was loaded from', async () => {
  const { fetch, WebSocket } = global;
  FakeSocket.all = [];
  global.WebSocket = FakeSocket;
  const settings = {};
  const peephole = load(phone('http://192.168.1.5:8081/index.bundle?platform=ios&dev=true&app=com.example.shop', settings));
  try {
    peephole.start();
    peephole.start();
    assert.equal(FakeSocket.all.length, 1);
    assert.equal(FakeSocket.all[0].url, 'ws://localhost:47800/app');
    FakeSocket.all.shift().close();
    assert.equal(FakeSocket.all[0].url, 'ws://192.168.1.5:47800/app');
    assert.notEqual(global.fetch, fetch);
    await FakeSocket.all[0].open();
    const [hello] = FakeSocket.all[0].sent;
    assert.equal(hello.packageName, 'com.example.shop');
    assert.equal(hello.appName, 'Shop');
    assert.equal(hello.device.name, 'iPhone · iOS 27.0');
    assert.match(hello.device.key, /^[0-9a-f]{32}$/);
    assert.ok(Object.values(settings).includes(hello.device.key), 'the key must be kept');
    peephole.stop();
    assert.equal(global.fetch, fetch);
    assert.equal(global.WebSocket, FakeSocket);
  } finally {
    global.WebSocket = WebSocket;
  }
});

test('names an Android app in Expo Go after the app, not after Expo Go', async () => {
  global.expo = { modules: {
    ExpoUpdates: { manifestString: JSON.stringify({ metadata: {}, extra: { expoClient: { name: 'My shop', slug: 'my-shop' } } }) },
    ExponentConstants: { manifest: '{"slug":"@expohome"}' },
  } };
  const android = phone('http://127.0.0.1:8081/index.bundle');
  android.Platform = { OS: 'android', Version: 36, constants: { Manufacturer: 'Google', Model: 'Pixel 9', Release: '16', Fingerprint: 'google/x:16/A.1/2:user' } };
  try {
    load(android);
    const { hello, hubHosts } = require('../src/platform');
    const { packageName, appName, device } = await hello({}, 1);
    assert.deepEqual([packageName, appName], ['my-shop', 'My shop']);
    assert.deepEqual(device, { id: 'rn-google-x-16-A.1-2-user', name: 'Google Pixel 9 · Android 16' });
    assert.deepEqual(hubHosts('192.168.1.5'), ['localhost', '192.168.1.5']);
  } finally {
    delete global.expo;
  }
});

test('does nothing in release builds, or without a development server', () => {
  const { fetch } = global;
  load(phone('http://10.0.2.2:8081/index.bundle'), false).start();
  assert.equal(global.fetch, fetch);
  load(phone('file:///main.jsbundle')).start();
  assert.equal(global.fetch, fetch);
});
