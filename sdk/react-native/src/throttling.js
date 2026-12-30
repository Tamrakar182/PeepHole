'use strict';

const NONE = { latencyMs: 0, downloadKbps: 0, uploadKbps: 0, offline: false };

class Lane {
  constructor(kbps) {
    this.bytesPerMs = kbps / 8;
    this.freeAt = 0;
  }

  reserve(bytes) {
    if (!this.bytesPerMs || !(bytes > 0)) return 0;
    const now = Date.now();
    this.freeAt = Math.max(now, this.freeAt) + bytes / this.bytesPerMs;
    return this.freeAt - now;
  }
}

class Throttling {
  constructor() {
    this.set(NONE);
  }

  set({ latencyMs = 0, downloadKbps = 0, uploadKbps = 0, offline = false }) {
    this.latencyMs = latencyMs;
    this.offline = offline;
    this.active = offline || latencyMs > 0 || downloadKbps > 0 || uploadKbps > 0;
    this.upload = new Lane(uploadKbps);
    this.download = new Lane(downloadKbps);
  }

  reset() {
    this.set(NONE);
  }

  requestDelay(bytes) {
    return this.latencyMs + this.upload.reserve(bytes);
  }

  downloadDelay(bytes) {
    return this.download.reserve(bytes);
  }
}

function pause(ms, signal) {
  if (!(ms > 0) || signal?.aborted) return Promise.resolve();
  return new Promise((resolve) => {
    const done = () => {
      clearTimeout(timer);
      signal?.removeEventListener?.('abort', done);
      resolve();
    };
    const timer = setTimeout(done, ms);
    signal?.addEventListener?.('abort', done);
  });
}

module.exports = { Throttling, pause };
