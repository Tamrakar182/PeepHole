'use strict';

const { inspectFetch } = require('./fetch');
const { inspectXhr } = require('./xhr');
const { inspectWebSocket } = require('./websocket');

function install(target, recorder) {
  const state = { insideFetch: false };
  const { fetch, XMLHttpRequest, WebSocket } = target;
  const wrapFetch = (other) => inspectFetch(recorder, other, state);
  const undoXhr = XMLHttpRequest ? inspectXhr(recorder, XMLHttpRequest, state) : undefined;
  if (fetch) target.fetch = wrapFetch(fetch);
  if (WebSocket) target.WebSocket = inspectWebSocket(recorder, WebSocket);
  return {
    wrapFetch,
    undo() {
      undoXhr?.();
      Object.assign(target, { fetch, WebSocket });
    },
  };
}

module.exports = { install };
