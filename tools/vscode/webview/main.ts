import { DatabaseView } from './database.ts';
import { button, empty, h, select, tabs } from './dom.ts';
import { NetworkView } from './network.ts';
import { ask, listen, run, type Message } from './rpc.ts';

type Device = { serial: string; name: string; apps: string[]; needsApproval: boolean };

const HELP = 'https://github.com/Tamrakar182/PeepHole#get-started';
const STATE_TONES: Record<string, string> = { CONNECTED: 'success', INCOMPATIBLE: 'error' };

const network = new NetworkView();
const database = new DatabaseView();
const picker = h('div', { class: 'picker' });
const screens = h('div');
const requests = h('div');
const failure = h('div', { class: 'placeholder' });
const ignored = new Set<string>();
let screen = 'Network';
let snapshot: { devices: Device[]; error: string | null; available: boolean } = { devices: [], error: null, available: false };
let status: Message = { serial: null, process: null, state: 'CLOSED', message: null, database: false, throttling: false, speed: 'FULL', speeds: [] };

document.body.append(
  h('header', { class: 'bar' }, picker, screens, h('span', { class: 'grow' }), button('Refresh', () => run(ask('refresh')), 'Look for devices and reconnect')),
  requests, failure, network.element, database.element,
);

function drawScreens(): void {
  screens.replaceChildren(tabs(['Network', 'Database'], screen, (name) => {
    screen = name;
    drawScreens();
  }));
  network.element.hidden = screen !== 'Network';
  database.element.hidden = screen !== 'Database';
  database.show(screen === 'Database');
}

function drawPicker(): void {
  const apps = snapshot.devices.flatMap((device) => device.apps.map((process) => ({ serial: device.serial, process, text: `${process} · ${device.name}` })));
  const current = status.process as string | null;
  if (current && !apps.some((app) => app.serial === status.serial && app.process === current)) {
    const device = snapshot.devices.find(({ serial }) => serial === status.serial);
    apps.unshift({ serial: status.serial, process: current, text: `${current} · ${device?.name ?? 'not running'}` });
  }
  const valueOf = (serial: string, process: string) => JSON.stringify([serial, process]);
  const label = status.state === 'CONNECTED' ? '' : current ? status.message ?? 'Connecting…' : 'Apps show up here when they run';
  picker.replaceChildren(
    h('span', { class: 'dot', data: { tone: current ? STATE_TONES[status.state] : undefined } }),
    apps.length ? select(apps.map((app) => ({ value: valueOf(app.serial, app.process), text: app.text })), current ? valueOf(status.serial, current) : '', (value) => {
      const [serial, process] = JSON.parse(value);
      run(ask('select', { serial, process }));
    }, 'App') : h('strong', {}, 'No app connected'),
    h('span', { class: 'hint' }, label),
  );
}

function drawRequests(): void {
  requests.replaceChildren(...snapshot.devices.filter((device) => device.needsApproval && !ignored.has(device.serial)).map((device) =>
    h(
      'div', { class: 'bar request' }, h('span', { class: 'grow' }, `${device.name} wants to send its network traffic to Peephole.`),
      button('Not Now', () => { ignored.add(device.serial); drawRequests(); }), button('Allow', () => run(ask('approve', { serial: device.serial }))),
    )));
}

function drawWaiting(): void {
  const help = h('a', { href: HELP }, 'Set up an app');
  network.setWaiting(
    status.process ? empty('Waiting for network traffic…', 'Use the app and its calls show up here.')
      : snapshot.error ? empty("Can't look for devices", snapshot.error, button('Open Settings', () => run(ask('settings'))))
        : !snapshot.available ? empty('Looking for devices…')
          : empty('No app to inspect yet', 'Run a debug build that uses Peephole on a device, emulator or simulator.', help),
  );
}

function fail(reason: string | null): void {
  document.body.classList.toggle('failed', reason !== null);
  failure.replaceChildren(...(reason === null ? [] : [empty("Peephole couldn't run", reason, button('Try Again', () => run(ask('start'))), button('Open Settings', () => run(ask('settings'))))]));
}

listen((message) => {
  switch (message.event) {
    case 'starting': return fail(null);
    case 'started': return network.restarted();
    case 'failed': return fail(message.reason);
    case 'devices':
      snapshot = message as unknown as typeof snapshot;
      drawPicker();
      drawRequests();
      return drawWaiting();
    case 'status':
      status = message;
      drawPicker();
      drawWaiting();
      network.setStatus(message);
      return database.setStatus(message);
    case 'entries': return network.apply(message);
  }
});

drawScreens();
drawPicker();
drawWaiting();
database.setStatus(status);
run(ask('start'));
