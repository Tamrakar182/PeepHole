'use strict';

const { AppRegistry, NativeModules, Platform, Settings } = require('react-native');
const { version } = require('../package.json');

const KEYS = { id: 'np.com.manjultamrakar.peephole.device-id', key: 'np.com.manjultamrakar.peephole.device-key' };

const quietly = (block) => {
  try {
    return block() ?? undefined;
  } catch {
    return undefined;
  }
};

function bundleUrl() {
  const source = quietly(() => NativeModules.SourceCode);
  const url = quietly(() => source.getConstants().scriptURL) ?? quietly(() => source.scriptURL);
  const match = /^https?:\/\/((?:\[[^\]]+\]|[^/:?#]+)(?::\d+)?)[^?]*(?:\?(.*))?/.exec(url ?? '');
  if (!match) return undefined;
  return {
    authority: match[1],
    host: match[1].replace(/:\d+$/, ''),
    app: quietly(() => decodeURIComponent(/(?:^|&)app=([^&]+)/.exec(match[2])[1])),
  };
}

function hubHosts(devHost) {
  const local = ['localhost'];
  const c = Platform.constants ?? {};
  if (Platform.OS === 'android' && /generic|emulator|sdk_/i.test(`${c.Fingerprint} ${c.Model}`)) local.push('10.0.2.2');
  return [...new Set([...local, devHost])];
}

function expoConfig() {
  const sources = [() => global.expo.modules.ExpoUpdates, () => NativeModules.EXDevLauncher, () => global.expo.modules.ExponentConstants];
  for (const source of sources) {
    const manifest = quietly(() => source().manifest ?? source().manifestString);
    const parsed = typeof manifest === 'string' ? quietly(() => JSON.parse(manifest)) : manifest;
    const config = parsed?.extra?.expoClient ?? parsed;
    if (config?.slug || config?.name) return config;
  }
  return undefined;
}

function random() {
  let out = '';
  while (out.length < 32) out += Math.floor(Math.random() * 0x100000000).toString(16).padStart(8, '0');
  return out;
}

function deviceName() {
  const c = Platform.constants ?? {};
  const own = quietly(() => global.expo.modules.ExponentConstants.deviceName);
  if (Platform.OS === 'ios') {
    return `${own ?? (c.interfaceIdiom === 'pad' ? 'iPad' : 'iPhone')} · ${c.systemName ?? 'iOS'} ${c.osVersion ?? Platform.Version}`;
  }
  const model = [c.Manufacturer, c.Model].filter(Boolean).join(' ');
  return `${model || own || Platform.OS} · Android ${c.Release ?? Platform.Version}`;
}

async function deviceIds(storage) {
  const load = storage ? (name) => storage.getItem(name) : Platform.OS === 'ios' ? async (name) => Settings.get(name) : undefined;
  if (!load) {
    const c = Platform.constants ?? {};
    return { id: `rn-${c.Fingerprint || Platform.OS}`.replace(/[^\w.-]+/g, '-') };
  }
  const get = async (name) => {
    const known = await load(name);
    if (known) return known;
    const created = random();
    if (storage) await storage.setItem(name, created);
    else Settings.set({ [name]: created });
    return created;
  };
  return { id: await get(KEYS.id), key: await get(KEYS.key) };
}

async function hello(options, runId) {
  const config = expoConfig();
  const registered = quietly(() => AppRegistry.getAppKeys().find((key) => key !== 'main'));
  const packageName = config?.slug ?? bundleUrl()?.app ?? registered ?? 'react-native-app';
  const ids = await deviceIds(options.storage).catch(() => deviceIds());
  return {
    t: 'hello', seq: 0, ts: Date.now(), protocolVersion: 1, packageName, processName: packageName,
    appName: options.appName ?? config?.name ?? registered, pid: runId, libraryVersion: version, features: ['throttling'],
    device: { ...ids, name: deviceName() },
  };
}

module.exports = { bundleUrl, hubHosts, hello };
