import assert from 'node:assert/strict';
import { test } from 'node:test';
import { Bridge, type Message } from '../src/bridge.ts';
import { majorVersion } from '../src/java.ts';

const ECHO = `
  const lines = require('node:readline').createInterface({ input: process.stdin });
  console.log(JSON.stringify({ event: 'devices', devices: [] }));
  lines.on('line', (line) => {
    const { id, method, params } = JSON.parse(line);
    if (method === 'crash') { console.error('out of luck'); process.exit(3); }
    console.log(JSON.stringify(method === 'fail' ? { id, error: 'no' } : { id, result: params }));
  });
`;

function start() {
  const events: Message[] = [];
  let exited = (_: string) => {};
  const exit = new Promise<string>((resolve) => { exited = resolve; });
  return { bridge: new Bridge(process.execPath, ['-e', ECHO], (event) => events.push(event), exited), events, exit };
}

test('matches replies to requests', async () => {
  const { bridge, events } = start();
  assert.deepEqual(await Promise.all([bridge.request('a', { n: 1 }), bridge.request('b', { n: 2 })]), [{ n: 1 }, { n: 2 }]);
  await assert.rejects(bridge.request('fail'), /no/);
  assert.equal(events.length, 1);
  bridge.stop();
  await assert.rejects(bridge.request('a'), /not running/);
});

test('reports why the process ended', async () => {
  const { bridge, exit } = start();
  await assert.rejects(bridge.request('crash'), /out of luck/);
  assert.equal(await exit, 'out of luck');
});

test('reports a missing program', async () => {
  const reason = await new Promise((resolve) => new Bridge('/no/such/java', [], () => {}, resolve));
  assert.match(String(reason), /ENOENT/);
});

test('reads Java versions', () => {
  assert.equal(majorVersion('openjdk version "21.0.5" 2024-10-15'), 21);
  assert.equal(majorVersion('java version "1.8.0_202"'), 1);
  assert.equal(majorVersion('command not found'), 0);
});
