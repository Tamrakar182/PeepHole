'use strict';

const { connect } = require('./connection');
const { replaceExpoFetch } = require('./expo');
const { install } = require('./install');
const { bundleUrl, hubHosts, hello } = require('./platform');
const { Recorder } = require('./recorder');

const DEFAULT_PORT = 47800;

const RUNNING = Symbol.for('peephole.running');

function start(options = {}) {
  if (global[RUNNING]) return;
  const source = bundleUrl();
  const hosts = options.host ? [options.host] : source ? hubHosts(source.host) : [];
  if (hosts.length === 0) {
    console.log('Peephole is off: this JavaScript was not loaded from a development server. Pass start({ host }) to use it anyway.');
    return;
  }
  const runId = 10000 + Math.floor(Math.random() * 90000);
  const recorder = new Recorder(options, runId);
  recorder.devServer = source?.authority;
  const { WebSocket } = global;
  const installed = install(global, recorder);
  const undoExpo = replaceExpoFetch(installed.wrapFetch);
  const port = options.port ?? DEFAULT_PORT;
  let told = false;
  const disconnect = connect(hosts.map((host) => `ws://${host}:${port}/app`), WebSocket, recorder, () => hello(options, runId), () => {
    if (!told) console.log(`Peephole is waiting for its desktop app or Android Studio on ${hosts.join(' or ')}, port ${port}`);
    told = true;
  });
  global[RUNNING] = {
    wrapFetch: installed.wrapFetch,
    stop() {
      recorder.enabled = false;
      disconnect();
      undoExpo?.();
      installed.undo();
    },
  };
}

function stop() {
  global[RUNNING]?.stop();
  global[RUNNING] = undefined;
}

function inspectFetch(fetch) {
  return global[RUNNING]?.wrapFetch(fetch) ?? fetch;
}

module.exports = { start, stop, inspectFetch };
