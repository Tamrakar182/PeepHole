'use strict';

const { textBody, bytesBody, blobBody, omitted, isBlob } = require('./bodies');
const { bytesOf } = require('./bytes');
const { describeMessage } = require('./graphql');
const { pairs } = require('./fetch');
const { safely } = require('./recorder');

function inspectWebSocket(recorder, WebSocket) {
  return new Proxy(WebSocket, {
    construct(target, args, newTarget) {
      const socket = Reflect.construct(target, args, newTarget);
      safely(() => watch(recorder, socket, args));
      return socket;
    },
  });
}

function watch(recorder, socket, [address, protocols, options]) {
  const url = String(address);
  if (!recorder.wants(url)) return;
  const id = recorder.nextId();
  const headers = pairs(options?.headers);
  const names = typeof protocols === 'string' ? [protocols] : Array.isArray(protocols) ? protocols : [];
  if (names.length > 0) headers.push(['Sec-WebSocket-Protocol', names.join(', ')]);
  recorder.emit('ws_connect', { id, url, headers: recorder.headers(headers), client: 'WEBSOCKET' });

  const max = recorder.maxBody;
  const frame = (direction, data) => {
    const text = typeof data === 'string';
    const report = (payload) => recorder.emit('ws_frame', {
      id, direction, frameType: text ? 'TEXT' : 'BINARY', payload, ...(text ? describeMessage(data) : undefined),
    });
    if (text) return report(textBody(data, 'text/plain;charset=UTF-8', max));
    const bytes = bytesOf(data);
    if (bytes) return report(bytesBody(bytes, 'application/octet-stream', max));
    if (isBlob(data)) return blobBody(data, 'application/octet-stream', max).then((body) => safely(() => report(body)));
    return report(omitted('Unknown kind of message'));
  };

  let failed = false;
  socket.addEventListener('open', () => safely(() => recorder.emit('ws_open', {
    id, code: 101, headers: socket.protocol ? [['Sec-WebSocket-Protocol', socket.protocol]] : [],
  })));
  socket.addEventListener('message', (event) => safely(() => frame('RECEIVED', event.data)));
  socket.addEventListener('error', () => { failed = true; });
  socket.addEventListener('close', (event) => safely(() => {
    if (failed) recorder.emit('ws_failure', { id, error: event.reason || 'Connection failed' });
    else recorder.emit('ws_closed', { id, code: event.code || 1005, reason: event.reason ?? '' });
  }));

  const { send, close } = socket;
  socket.send = function (data) {
    const result = send.apply(this, arguments);
    safely(() => frame('SENT', data));
    return result;
  };
  socket.close = function (code, reason) {
    if (socket.readyState < 2) safely(() => recorder.emit('ws_closing', { id, code: code ?? 1000, reason: reason ?? '', initiatedBy: 'SENT' }));
    return close.apply(this, arguments);
  };
}

module.exports = { inspectWebSocket };
