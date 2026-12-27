'use strict';

const assert = require('node:assert');
const { readFileSync, writeFileSync } = require('node:fs');
const { join } = require('node:path');
const { test } = require('node:test');
const { recorder } = require('./helpers');
const { detect, describeMessage } = require('../src/graphql');
const { bytesBody, omitted } = require('../src/bodies');
const { inspectWebSocket } = require('../src/websocket');

const samples = join(__dirname, '../../../protocol/samples');
const plain = (value) => (value === undefined ? null : JSON.parse(JSON.stringify(value)));

for (const s of JSON.parse(readFileSync(join(samples, 'graphql.json'), 'utf8'))) {
  test(`GraphQL: ${s.about}`, () => {
    assert.deepStrictEqual(plain(detect(s.method, s.url, s.headers ?? [], s.contentType ?? undefined, s.body ?? undefined)), s.graphql);
  });
}

test('describes GraphQL messages on WebSockets', () => {
  const subscribe = describeMessage('{"id":"1","type":"subscribe","payload":{"query":"subscription OnMsg { m }"}}');
  assert.equal(subscribe.label, 'subscribe · OnMsg #1');
  assert.equal(subscribe.graphql.operationType, 'SUBSCRIPTION');
  assert.deepEqual(describeMessage('{"id":"1","type":"next","payload":{}}'), { label: 'next #1', graphql: undefined });
  assert.deepEqual(describeMessage('hello'), {});
});

test('writes the messages the tools expect', () => {
  const r = recorder();
  r.recent.push(JSON.stringify({
    t: 'hello', seq: 0, ts: 0, protocolVersion: 1, packageName: 'shop', processName: 'shop', appName: 'Shop', pid: 12345, libraryVersion: '0.2.0',
    device: { id: 'a', key: 'b', name: 'iPhone · iOS 27.0' },
  }));
  const json = [['Content-Type', 'application/json'], ['Authorization', 'Bearer x']];
  const call = r.request('FETCH', 'post', 'https://x.dev/graphql', json, '{"query":"query Me { me { id } }","variables":{"a":1}}');
  r.response(call, 200, 'OK', [['content-type', 'image/png']], bytesBody(new Uint8Array([0, 1, 2, 3]), 'image/png', 3));
  const second = r.request('XHR', 'GET', 'https://x.dev/a', [], undefined);
  r.response(second, 200, '', [], omitted('The app has not read the body (yet)', 'text/plain'));
  r.failure(second, new Error('Network request failed'));

  const listeners = {};
  class Fake {
    readyState = 1;
    protocol = 'graphql-transport-ws';
    addEventListener(type, listener) { listeners[type] = listener; }
    send() {}
    close() {}
  }
  const Inspected = inspectWebSocket(r, Fake);
  const socket = new Inspected('wss://x.dev/graphql', 'graphql-transport-ws');
  listeners.open();
  socket.send('{"id":"1","type":"subscribe","payload":{"query":"subscription OnMsg { m }"}}');
  listeners.message({ data: new Uint8Array([0, 255]).buffer });
  socket.close(1000, 'bye');
  listeners.close({ code: 1000, reason: 'bye' });
  new Inspected('wss://x.dev/other');
  listeners.error();
  listeners.close({ code: 1006, reason: 'refused' });

  const written = r.recent.map((line) => JSON.stringify({ ...JSON.parse(line), ts: 0, ...(line.includes('"durationMs"') && { durationMs: 5 }) })).join('\n') + '\n';
  const file = join(samples, 'react-native.ndjson');
  if (process.env.UPDATE_SAMPLES) writeFileSync(file, written);
  assert.equal(written, readFileSync(file, 'utf8'));
  assert.ok(!written.includes('Bearer x'));
});
