'use strict';

const { requestBody } = require('./bodies');
const { detect } = require('./graphql');
const { Throttling } = require('./throttling');

const MAX_EVENTS = 1000;
const MAX_CHARS = 16 * 1024 * 1024;
const REDACTED = '██';

function safely(block) {
  try {
    return block();
  } catch {
    return undefined;
  }
}

class Recorder {
  constructor(options, runId) {
    this.maxBody = options.maxBodySize ?? 256 * 1024;
    this.redacted = new Set((options.redactHeaders ?? ['Authorization', 'Proxy-Authorization', 'Cookie', 'Set-Cookie']).map((h) => h.toLowerCase()));
    this.ignoredHosts = new Set((options.ignoredHosts ?? []).map((h) => h.toLowerCase()));
    this.devServer = undefined;
    this.runId = runId;
    this.enabled = true;
    this.recent = [];
    this.recentChars = 0;
    this.seq = 0;
    this.ids = 0;
    this.sink = null;
    this.throttling = new Throttling();
  }

  nextId() {
    return `${this.runId.toString(36)}-${++this.ids}`;
  }

  wants(url) {
    if (!this.enabled) return false;
    const authority = /^[a-z][a-z0-9+.-]*:\/\/(?:[^@/?#]*@)?([^/?#]+)/i.exec(url)?.[1]?.toLowerCase();
    return authority !== this.devServer?.toLowerCase() && !this.ignoredHosts.has(authority?.replace(/:\d+$/, ''));
  }

  emit(type, event) {
    if (!this.enabled) return;
    const line = JSON.stringify({ t: type, seq: ++this.seq, ts: Date.now(), ...event });
    this.recent.push(line);
    this.recentChars += line.length;
    while (this.recent.length > MAX_EVENTS || (this.recentChars > MAX_CHARS && this.recent.length > 1)) {
      this.recentChars -= this.recent.shift().length;
    }
    this.sink?.(line);
  }

  headers(pairs) {
    return pairs.map(([name, value]) => [String(name), this.redacted.has(String(name).toLowerCase()) ? REDACTED : String(value)]);
  }

  request(client, method, url, headers, data) {
    const contentType = headers.find(([name]) => name.toLowerCase() === 'content-type')?.[1];
    const body = requestBody(data, contentType, this.maxBody);
    const verb = method.toUpperCase();
    const call = { id: this.nextId(), start: Date.now(), method: verb, sent: body?.size ?? 0, done: false };
    this.emit('http_request', {
      id: call.id, method: verb, url, headers: this.headers(headers), body,
      graphql: safely(() => detect(verb, url, headers, contentType, body?.text)), client,
    });
    return call;
  }

  response(call, code, message, headers, body) {
    this.emit('http_response', {
      id: call.id, code, message: message ?? '', headers: this.headers(headers), body, durationMs: Date.now() - call.start,
    });
  }

  failure(call, error) {
    this.emit('http_failure', { id: call.id, error: describeError(error), durationMs: Date.now() - call.start });
  }
}

function describeError(error) {
  if (typeof error === 'string') return error;
  if (error?.name === 'AbortError') return 'Cancelled';
  return error?.message ? String(error.message) : String(error);
}

module.exports = { Recorder, safely };
