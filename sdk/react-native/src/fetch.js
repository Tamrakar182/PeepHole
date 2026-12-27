'use strict';

const { textBody, bytesBody, blobBody, omitted, isBlob } = require('./bodies');
const { bytesOf } = require('./bytes');
const { safely } = require('./recorder');

const BODY_WAIT_MS = 500;
const INSPECTED = Symbol.for('peephole.inspected');

function pairs(headers) {
  if (headers == null) return [];
  if (Array.isArray(headers)) return headers.map(([name, value]) => [name, value]);
  if (typeof headers.forEach === 'function') {
    const out = [];
    headers.forEach((value, name) => out.push([name, value]));
    return out;
  }
  return Object.entries(headers);
}

function inspectFetch(recorder, realFetch, state) {
  if (realFetch[INSPECTED]) return realFetch;
  const inspected = function fetch(input, init) {
    const call = safely(() => begin(recorder, input, init));
    const before = state.insideFetch;
    state.insideFetch = true;
    let result;
    try {
      result = realFetch.apply(this, arguments);
    } finally {
      state.insideFetch = before;
    }
    if (!call) return result;
    return result.then(
      (response) => {
        safely(() => new ResponseWatcher(recorder, call, response).watch(response));
        return response;
      },
      (error) => {
        safely(() => recorder.failure(call, error));
        throw error;
      },
    );
  };
  inspected[INSPECTED] = true;
  return inspected;
}

function begin(recorder, input, init) {
  const request = typeof input === 'object' && input !== null && typeof input.url === 'string' ? input : undefined;
  const url = request ? request.url : String(input);
  if (!recorder.wants(url)) return undefined;
  const body = init?.body ?? request?._bodyInit ?? request?.body;
  return recorder.request('FETCH', init?.method ?? request?.method ?? 'GET', url, pairs(init?.headers ?? request?.headers), body);
}

class ResponseWatcher {
  constructor(recorder, call, response) {
    this.recorder = recorder;
    this.call = call;
    this.headers = pairs(response.headers);
    this.contentType = this.headers.find(([name]) => name.toLowerCase() === 'content-type')?.[1];
    this.code = response.status;
    this.message = response.statusText;
    if (call.method === 'HEAD' || [204, 205, 304].includes(this.code)) {
      this.finish(undefined);
    } else {
      this.timer = setTimeout(() => safely(() => this.report(omitted('The app has not read the body (yet)', this.contentType))), BODY_WAIT_MS);
      this.timer?.unref?.();
    }
  }

  report(body) {
    this.recorder.response(this.call, this.code, this.message, this.headers, body);
  }

  finish(body) {
    if (this.call.done) return;
    this.call.done = true;
    clearTimeout(this.timer);
    this.report(body);
  }

  read(value) {
    if (this.call.done) return;
    const max = this.recorder.maxBody;
    if (typeof value === 'string') return this.finish(textBody(value, this.contentType, max));
    const bytes = bytesOf(value);
    if (bytes) return this.finish(bytesBody(bytes, this.contentType, max));
    if (isBlob(value)) blobBody(value, this.contentType, max).then((body) => safely(() => this.finish(body)));
    else this.finish(textBody(JSON.stringify(value), this.contentType, max));
  }

  watch(response) {
    if (this.call.done) return;
    const access = { original: false, stream: undefined, source: undefined };
    const during = (block) => {
      const before = access.original;
      access.original = true;
      try {
        return block();
      } finally {
        access.original = before;
      }
    };
    for (const name of ['text', 'arrayBuffer', 'blob', 'json', 'bytes']) {
      const method = response[name];
      if (typeof method !== 'function') continue;
      define(response, name, () => {
        const first = !this.started;
        this.started = true;
        const result = during(() => method.call(response));
        result.then(
          (value) => safely(() => this.read(value)),
          (error) => safely(() => first && this.finish(omitted(`Reading the body failed: ${error?.message ?? error}`, this.contentType))),
        );
        return result;
      });
    }
    const { clone } = response;
    if (typeof clone === 'function') {
      define(response, 'clone', () => {
        const copy = during(() => clone.call(response));
        access.stream = undefined;
        safely(() => this.watch(copy));
        return copy;
      });
    }
    this.watchStream(response, access);
  }

  watchStream(response, access) {
    const body = findProperty(response, 'body');
    if (!body?.get || typeof ReadableStream === 'undefined') return;
    Object.defineProperty(response, 'body', {
      configurable: true,
      enumerable: true,
      get: () => {
        const source = body.get.call(response);
        if (access.original || source == null || typeof source.getReader !== 'function') return source;
        if (access.source !== source) {
          access.source = source;
          access.stream = undefined;
        }
        access.stream ??= this.tap(source);
        return access.stream;
      },
    });
  }

  tap(source) {
    const max = this.recorder.maxBody;
    const chunks = [];
    let kept = 0;
    let size = 0;
    let reader;
    const done = () => safely(() => {
      const all = new Uint8Array(kept);
      let at = 0;
      for (const chunk of chunks) {
        all.set(chunk, at);
        at += chunk.length;
      }
      this.finish(bytesBody(all, this.contentType, max, size));
    });
    return new ReadableStream(
      {
        pull: async (controller) => {
          reader ??= source.getReader();
          this.started = true;
          let result;
          try {
            result = await reader.read();
          } catch (error) {
            done();
            controller.error(error);
            return;
          }
          if (result.done) {
            done();
            controller.close();
            return;
          }
          safely(() => {
            const bytes = bytesOf(result.value);
            if (!bytes) return;
            size += bytes.length;
            if (kept < max) {
              chunks.push(bytes.slice(0, max - kept));
              kept += chunks[chunks.length - 1].length;
            }
          });
          controller.enqueue(result.value);
        },
        cancel: (reason) => {
          done();
          return reader ? reader.cancel(reason) : source.cancel(reason);
        },
      },
      { highWaterMark: 0 },
    );
  }
}

const define = (target, name, value) => Object.defineProperty(target, name, { value, configurable: true, writable: true });

function findProperty(object, name) {
  for (let o = object; o; o = Object.getPrototypeOf(o)) {
    const property = Object.getOwnPropertyDescriptor(o, name);
    if (property) return property;
  }
  return undefined;
}

module.exports = { inspectFetch, pairs };
