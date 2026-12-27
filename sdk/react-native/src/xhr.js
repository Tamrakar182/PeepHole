'use strict';

const { textBody, bytesBody, blobBody, omitted, isBlob } = require('./bodies');
const { bytesOf } = require('./bytes');
const { safely } = require('./recorder');

const REQUEST = Symbol('peephole.request');

function inspectXhr(recorder, XMLHttpRequest, state) {
  const prototype = XMLHttpRequest.prototype;
  const { open, send, setRequestHeader } = prototype;

  prototype.open = function (method, url) {
    this[REQUEST] = { method: String(method), url: String(url), headers: [], ignored: state.insideFetch };
    return open.apply(this, arguments);
  };
  prototype.setRequestHeader = function (name, value) {
    this[REQUEST]?.headers.push([name, value]);
    return setRequestHeader.apply(this, arguments);
  };
  prototype.send = function (data) {
    const request = this[REQUEST];
    if (request && !request.ignored) safely(() => watch(recorder, this, request, data));
    return send.apply(this, arguments);
  };
  return () => Object.assign(prototype, { open, send, setRequestHeader });
}

function watch(recorder, xhr, request, data) {
  if (!recorder.wants(request.url)) return;
  const call = recorder.request('XHR', request.method, request.url, request.headers, data);
  let error = 'Network request failed';
  const listeners = {
    abort: () => { error = 'Cancelled'; },
    timeout: () => { error = 'Timed out'; },
    loadend: () => {
      for (const [type, listener] of Object.entries(listeners)) xhr.removeEventListener(type, listener);
      safely(() => finish(recorder, xhr, call, error));
    },
  };
  for (const [type, listener] of Object.entries(listeners)) xhr.addEventListener(type, listener);
}

function finish(recorder, xhr, call, error) {
  if (!xhr.status) return recorder.failure(call, error);
  const headers = (xhr.getAllResponseHeaders() ?? '').split(/\r?\n/).filter(Boolean).map((line) => {
    const at = line.indexOf(':');
    return [line.slice(0, at), line.slice(at + 1).trim()];
  });
  const contentType = headers.find(([name]) => name.toLowerCase() === 'content-type')?.[1];
  const report = (body) => recorder.response(call, xhr.status, xhr.statusText, headers, body);
  const max = recorder.maxBody;
  if (xhr.responseType === '' || xhr.responseType === 'text') return report(xhr.responseText ? textBody(xhr.responseText, contentType, max) : undefined);
  const value = xhr.response;
  if (value == null) return report(undefined);
  if (xhr.responseType === 'json') return report(textBody(JSON.stringify(value), contentType, max));
  const bytes = bytesOf(value);
  if (bytes) return report(bytesBody(bytes, contentType, max));
  const { status, statusText } = xhr;
  if (isBlob(value)) return blobBody(value, contentType, max).then((body) => safely(() => recorder.response(call, status, statusText, headers, body)));
  return report(omitted('Unknown kind of body', contentType));
}

module.exports = { inspectXhr };
