'use strict';

const { Recorder } = require('../src/recorder');

function recorder(options = {}) {
  const r = new Recorder(options, 1);
  r.events = () => r.recent.map((line) => JSON.parse(line));
  r.of = (type) => r.events().filter((e) => e.t === type);
  return r;
}

async function until(condition) {
  const end = Date.now() + 5000;
  while (!condition()) {
    if (Date.now() > end) throw new Error('Timed out');
    await new Promise((resolve) => setTimeout(resolve, 5));
  }
}

module.exports = { recorder, until };
