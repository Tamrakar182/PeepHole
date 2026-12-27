'use strict';

const assert = require('node:assert');
const http = require('node:http');
const { after, before, test } = require('node:test');
const { recorder, until } = require('./helpers');
const { install } = require('../src/install');
const { textBody, bytesBody, requestBody } = require('../src/bodies');
const { fromBase64, toBase64, utf8Length, utf8OrNull } = require('../src/bytes');

let server;
let base;
before(async () => {
  server = http.createServer((request, response) => {
    if (request.url === '/slow') {
      response.writeHead(200, { 'Content-Type': 'text/event-stream' });
      response.write('data: 1\n\n');
      setTimeout(() => response.end('data: 2\n\n'), 700);
      return;
    }
    if (request.url === '/endless') {
      response.writeHead(200, { 'Content-Type': 'text/event-stream' });
      response.write('data: 1\n\n');
      return;
    }
    response.writeHead(request.url === '/empty' ? 204 : 200, { 'Content-Type': 'application/json', 'Set-Cookie': 'secret=1' });
    response.end(request.url === '/empty' ? undefined : '{"a":"é"}');
  });
  await new Promise((resolve) => server.listen(0, '127.0.0.1', resolve));
  base = `http://127.0.0.1:${server.address().port}`;
});
after(() => {
  server.closeAllConnections();
  server.close();
});

function setup(options) {
  const r = recorder(options);
  const target = { fetch: globalThis.fetch };
  install(target, r);
  return { r, fetch: target.fetch };
}

for (const how of ['json', 'text', 'arrayBuffer', 'blob', 'bytes']) {
  test(`records a body that is read with ${how}()`, async (t) => {
    const { r, fetch } = setup();
    const response = await fetch(`${base}/a`);
    if (!response[how]) return t.skip('not in this version of Node');
    await response[how]();
    await assert.rejects(response.text(), 'a body can be read only once');
    await until(() => r.of('http_response').some((e) => e.body.text));
    const [event] = r.of('http_response');
    assert.equal(event.body.text, '{"a":"é"}');
    assert.equal(event.body.size, 10);
    assert.deepEqual(event.headers.find(([name]) => name === 'set-cookie'), ['set-cookie', '██']);
  });
}

test('hides secrets and reads the parts of a Request', async () => {
  const { r, fetch } = setup();
  const request = new Request(`${base}/a`, { method: 'PUT', headers: { authorization: 'Bearer x', 'x-a': 'b' } });
  await (await fetch(request)).text();
  const [event] = r.of('http_request');
  assert.equal(event.method, 'PUT');
  assert.deepEqual(event.headers, [['authorization', '██'], ['x-a', 'b']]);
});

test('records a clone, and both copies stay readable', async () => {
  const { r, fetch } = setup();
  const response = await fetch(`${base}/a`);
  const copy = response.clone();
  assert.deepEqual([await copy.text(), await response.text()], ['{"a":"é"}', '{"a":"é"}']);
  assert.equal(r.of('http_response').length, 1);
});

test('streams arrive as they come, and are recorded at the end', async () => {
  const { r, fetch } = setup();
  const response = await fetch(`${base}/slow`);
  const reader = response.body.getReader();
  const start = Date.now();
  assert.equal(new TextDecoder().decode((await reader.read()).value), 'data: 1\n\n');
  assert.ok(Date.now() - start < 500);
  while (!(await reader.read()).done);
  const events = r.of('http_response');
  assert.match(events[0].body.omitted, /not read/);
  assert.equal(events.at(-1).body.text, 'data: 1\n\ndata: 2\n\n');
});

test('cancelling a stream reaches the original', async () => {
  const { r, fetch } = setup();
  const reader = (await fetch(`${base}/endless`)).body.getReader();
  await reader.read();
  await reader.cancel();
  assert.equal(r.of('http_response').at(-1).body.text, 'data: 1\n\n');
});

test('looking at body does not use it up', async () => {
  const { fetch } = setup();
  const response = await fetch(`${base}/a`);
  assert.ok(response.body);
  assert.equal(await response.text(), '{"a":"é"}');
});

test('reports responses that nobody reads, and empty ones', async () => {
  const { r, fetch } = setup();
  await fetch(`${base}/empty`);
  assert.equal(r.of('http_response')[0].body, undefined);
  await fetch(`${base}/a`);
  await until(() => r.of('http_response').length === 2);
  assert.match(r.of('http_response')[1].body.omitted, /not read/);
});

test('failures and cancellation reach the app unchanged', async () => {
  const { r, fetch } = setup();
  const error = await fetch('http://127.0.0.1:1/').catch((e) => e);
  assert.equal(error.message, 'fetch failed');
  const abort = new AbortController();
  const pending = fetch(`${base}/slow`, { signal: abort.signal });
  abort.abort();
  await assert.rejects(pending, { name: 'AbortError' });
  assert.deepEqual(r.of('http_failure').map((e) => e.error), ['fetch failed', 'Cancelled']);
});

test('leaves the development server and ignored hosts alone', async () => {
  const { r, fetch } = setup({ ignoredHosts: ['Localhost'] });
  r.devServer = base.replace('http://', '');
  await (await fetch(`${base}/a`)).text();
  await (await fetch(`${base.replace('127.0.0.1', 'localhost')}/a`).catch(() => ({ text() {} }))).text();
  assert.equal(r.events().length, 0);
});

test('XMLHttpRequest is recorded, but not when fetch uses it', async () => {
  class FakeXhr extends EventTarget {
    responseType = '';
    status = 0;
    open() {}
    setRequestHeader() {}
    getAllResponseHeaders() { return 'content-type: application/json\r\nx-a: b:c\r\n'; }
    send() {
      setTimeout(() => {
        Object.assign(this, this.offline ? { status: 0 } : { status: 201, responseText: '{}' });
        this.dispatchEvent(new Event('loadend'));
      });
    }
  }
  const call = (url, offline) => new Promise((resolve) => {
    const xhr = new target.XMLHttpRequest();
    xhr.offline = offline;
    xhr.open('post', url);
    xhr.setRequestHeader('Content-Type', 'application/json');
    xhr.addEventListener('loadend', () => resolve(new Response('ok')));
    xhr.send('{"b":1}');
  });
  const target = { XMLHttpRequest: FakeXhr, fetch: (url) => call(url) };
  const r = recorder();
  const { undo } = install(target, r);
  await call('https://x.dev/a');
  await call('https://x.dev/b', true);
  assert.deepEqual(r.events().map((e) => [e.t, e.client]), [['http_request', 'XHR'], ['http_response', undefined], ['http_request', 'XHR'], ['http_failure', undefined]]);
  assert.deepEqual(r.of('http_response')[0].headers[1], ['x-a', 'b:c']);
  await (await target.fetch('https://x.dev/c')).text();
  assert.deepEqual(r.of('http_request').map((e) => e.client), ['XHR', 'XHR', 'FETCH']);
  undo();
  await call('https://x.dev/d');
  assert.equal(r.of('http_request').length, 3);
});

test('WebSocket keeps its type and constants', () => {
  class Fake extends EventTarget { static OPEN = 1; send() {} close() {} }
  const target = { WebSocket: Fake };
  install(target, recorder());
  assert.ok(new target.WebSocket('ws://x') instanceof target.WebSocket);
  assert.ok(new target.WebSocket('ws://x') instanceof Fake);
  assert.equal(target.WebSocket.OPEN, 1);
});

test('keeps a bounded number of events', () => {
  const r = recorder();
  for (let i = 0; i < 1200; i++) r.emit('http_failure', { id: String(i), error: '' });
  assert.equal(r.recent.length, 1000);
  assert.equal(r.events()[0].seq, 201);
});

test('bodies', () => {
  assert.deepEqual(textBody('a😀b', 't', 2), { text: 'a', contentType: 't', size: 6, truncated: true });
  assert.equal(bytesBody(new TextEncoder().encode('aé'), undefined, 2).text, 'a');
  assert.equal(bytesBody(new Uint8Array([1, 2]), undefined, 9).base64, 'AQI=');
  assert.equal(bytesBody(new Uint8Array([0xff, 0xfe]), 'text/plain', 9).base64, '//4=');
  assert.equal(requestBody(undefined), undefined);
  assert.equal(requestBody(new URLSearchParams({ a: 'b c' }), undefined, 99).text, 'a=b+c');
  const form = new FormData();
  form.append('a', '1');
  form.append('f', new Blob(['x'], { type: 'image/png' }), 'x.png');
  assert.equal(requestBody(form, undefined, 99).text, 'a: 1\nf: (file) x.png, image/png');
});

test('bytes match those of Node', () => {
  for (const text of ['', 'a', 'ab', 'abc', 'é€😀 x']) {
    const bytes = new Uint8Array(Buffer.from(text));
    assert.equal(toBase64(bytes), Buffer.from(text).toString('base64'));
    assert.deepEqual(fromBase64(toBase64(bytes)), bytes);
    assert.equal(utf8OrNull(bytes), text);
    assert.equal(utf8Length(text), bytes.length);
  }
});
