'use strict';

const assert = require('node:assert');
const http = require('node:http');
const { after, before, test } = require('node:test');
const { recorder, until } = require('./helpers');
const { connect } = require('../src/connection');
const { install } = require('../src/install');

let server;
let base;
let hits = 0;
before(async () => {
  server = http.createServer((request, response) => {
    hits++;
    request.resume();
    response.end('x'.repeat(5000));
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});
after(() => {
  server.closeAllConnections();
  server.close();
});

function setup(throttle, options) {
  const r = recorder(options);
  r.throttling.set(throttle);
  const target = { fetch: globalThis.fetch };
  install(target, r);
  return { r, fetch: target.fetch };
}

async function timed(block) {
  const start = Date.now();
  const value = await block();
  return [value, Date.now() - start];
}

test('fetch waits before the request and for the body', async () => {
  const { r, fetch } = setup({ latencyMs: 150, uploadKbps: 80, downloadKbps: 160 });
  const [response, toHeaders] = await timed(() => fetch(base, { method: 'POST', body: 'y'.repeat(1000) }));
  assert.ok(toHeaders >= 245 && toHeaders < 900, `${toHeaders}`);
  const [text, toEnd] = await timed(() => response.text());
  assert.equal(text.length, 5000);
  assert.ok(toEnd >= 240 && toEnd < 900, `${toEnd}`);
  await until(() => r.of('http_response').length > 0);
  assert.ok(r.of('http_response').at(-1).durationMs >= 485);
});

test('streams are slowed down too', async () => {
  const { fetch } = setup({ downloadKbps: 160 });
  const reader = (await fetch(base)).body.getReader();
  let size = 0;
  const [, took] = await timed(async () => {
    for (let part = await reader.read(); !part.done; part = await reader.read()) size += part.value.length;
  });
  assert.equal(size, 5000);
  assert.ok(took >= 240 && took < 900, `${took}`);
});

test('offline calls fail without reaching the server', async () => {
  const { r, fetch } = setup({ offline: true });
  const earlier = hits;
  await assert.rejects(fetch(base), { name: 'TypeError', message: 'Network request failed' });
  assert.equal(hits, earlier);
  assert.equal(r.of('http_failure').length, 1);
});

test('aborting ends the wait', async () => {
  const { fetch } = setup({ latencyMs: 5000 });
  const abort = new AbortController();
  setTimeout(() => abort.abort(), 50);
  const [, took] = await timed(() => assert.rejects(fetch(base, { signal: abort.signal }), { name: 'AbortError' }));
  assert.ok(took < 1000, `${took}`);
});

test('ignored hosts keep their speed', async () => {
  const { fetch } = setup({ offline: true }, { ignoredHosts: ['127.0.0.1'] });
  assert.equal((await fetch(base)).status, 200);
});

test('XMLHttpRequest waits, can be aborted, and goes nowhere when offline', async () => {
  const log = [];
  class FakeXhr extends EventTarget {
    responseType = '';
    status = 0;
    open(method, url) { this.url = url; }
    setRequestHeader() {}
    getAllResponseHeaders() { return ''; }
    abort() { log.push('abort'); }
    send() {
      log.push(this.url);
      this._response = this.responseText = 'x'.repeat(2000);
      setTimeout(() => this.__didCompleteResponse());
    }
    __didCompleteResponse() {
      this.status = 200;
      this.dispatchEvent(new Event('loadend'));
    }
  }
  const own = { ...Object.getOwnPropertyDescriptors(FakeXhr.prototype) };
  const target = { XMLHttpRequest: FakeXhr };
  const r = recorder();
  const { undo } = install(target, r);
  const start = (url) => {
    const xhr = new FakeXhr();
    xhr.open('GET', url);
    const done = new Promise((resolve) => xhr.addEventListener('loadend', resolve));
    xhr.send();
    return { xhr, done };
  };
  r.throttling.set({ latencyMs: 100, downloadKbps: 160 });
  const [, took] = await timed(() => start('https://x.dev/a').done);
  assert.ok(took >= 190 && took < 800, `${took}`);

  r.throttling.set({ latencyMs: 5000 });
  start('https://x.dev/b').xhr.abort();
  assert.deepEqual(log, ['https://x.dev/a', 'https://x.dev/b', 'abort']);

  r.throttling.set({ offline: true });
  await start('https://x.dev/c').done;
  assert.equal(log.at(-1), 'http://127.0.0.1:1/');
  assert.equal(r.of('http_request').at(-1).url, 'https://x.dev/c');
  undo();
  assert.deepEqual(Object.getOwnPropertyDescriptors(FakeXhr.prototype).send.value, own.send.value);
  assert.equal(FakeXhr.prototype.abort, own.abort.value);
});

test('follows the tool, and stops when it leaves', async () => {
  let socket;
  class FakeSocket {
    readyState = 1;
    constructor() { socket = this; }
    send() {}
    close() { this.onclose(); }
  }
  const r = recorder();
  const disconnect = connect(['ws://h/app'], FakeSocket, r, async () => ({}), () => {});
  socket.onmessage({ data: '{"t":"db_request"}' });
  socket.onmessage({ data: 'nonsense' });
  assert.equal(r.throttling.active, false);
  socket.onmessage({ data: '{"t":"throttle","latencyMs":300,"offline":false}' });
  assert.equal(r.throttling.requestDelay(10), 300);
  socket.close();
  assert.equal(r.throttling.active, false);
  disconnect();
});
