'use strict';

const { textBody, bytesBody, blobBody, omitted, isBlob } = require('./bodies');
const { bytesOf, utf8Length } = require('./bytes');
const { safely } = require('./recorder');

const REQUEST = Symbol('peephole.request');
const UNREACHABLE = 'http://127.0.0.1:1/';

function inspectXhr(recorder, XMLHttpRequest, state) {
  const prototype = XMLHttpRequest.prototype;
  const { throttling } = recorder;
  const { open, send, setRequestHeader, abort, __didCompleteResponse: complete } = prototype;

  prototype.open = function (method, url) {
    this[REQUEST] = { method: String(method), url: String(url), headers: [], ignored: state.insideFetch || !recorder.wants(String(url)) };
    const [, , ...rest] = arguments;
    return open.call(this, method, throttling.offline && !this[REQUEST].ignored ? UNREACHABLE : url, ...rest);
  };
  prototype.setRequestHeader = function (name, value) {
    this[REQUEST]?.headers.push([name, value]);
    return setRequestHeader.apply(this, arguments);
  };
  prototype.send = function (data) {
    const request = this[REQUEST];
    if (!request || request.ignored) return send.apply(this, arguments);
    const call = safely(() => watch(recorder, this, request, data));
    if (!throttling.active) return send.apply(this, arguments);
    const sendNow = () => {
      clearTimeout(timer);
      request.sendNow = undefined;
      send.apply(this, arguments);
    };
    const timer = setTimeout(sendNow, throttling.requestDelay(call?.sent));
    request.sendNow = sendNow;
  };
  if (abort) {
    prototype.abort = function () {
      this[REQUEST]?.sendNow?.();
      return abort.apply(this, arguments);
    };
  }
  if (complete) {
    prototype.__didCompleteResponse = function (...args) {
      const slow = throttling.active && this[REQUEST]?.ignored === false;
      const wait = slow ? throttling.downloadDelay(safely(() => receivedBytes(this))) : 0;
      if (wait > 0) setTimeout(() => complete.apply(this, args), wait);
      else complete.apply(this, args);
    };
  }
  return () => {
    Object.assign(prototype, { open, send, setRequestHeader });
    if (abort) prototype.abort = abort;
    if (complete) prototype.__didCompleteResponse = complete;
  };
}

function receivedBytes(xhr) {
  const received = xhr._response;
  if (typeof received !== 'string') return received?.size;
  return xhr.responseType === 'arraybuffer' ? received.length * 0.75 : utf8Length(received);
}

function watch(recorder, xhr, request, data) {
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
  return call;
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
