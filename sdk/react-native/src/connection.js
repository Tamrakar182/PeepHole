'use strict';

const { safely } = require('./recorder');

const MIN_BACKOFF_MS = 500;
const MAX_BACKOFF_MS = 4000;

const DIAL_TIMEOUT_MS = 5000;

function connect(urls, WebSocket, recorder, identify, onWaiting) {
  let backoff = MIN_BACKOFF_MS;
  let stopped = false;
  let socket;
  let timer;
  let next = 0;

  const dial = () => {
    socket = new WebSocket(urls[next]);
    const current = socket;
    timer = setTimeout(() => current.close(), DIAL_TIMEOUT_MS);
    let opened = false;
    current.onopen = async () => {
      opened = true;
      clearTimeout(timer);
      const hello = await identify();
      if (stopped || socket !== current || current.readyState !== 1) return;
      backoff = MIN_BACKOFF_MS;
      current.send(JSON.stringify(hello));
      recorder.recent.forEach((line) => current.send(line));
      recorder.sink = (line) => current.send(line);
    };
    current.onmessage = ({ data }) => safely(() => {
      const message = JSON.parse(data);
      if (message.t === 'throttle') recorder.throttling.set(message);
    });
    current.onerror = () => {};
    current.onclose = () => {
      if (socket !== current) return;
      clearTimeout(timer);
      recorder.sink = null;
      recorder.throttling.reset();
      if (stopped) return;
      if (!opened) next = (next + 1) % urls.length;
      if (!opened && next !== 0) return dial();
      onWaiting();
      timer = setTimeout(dial, backoff);
      backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
    };
  };
  dial();
  return () => {
    stopped = true;
    recorder.sink = null;
    recorder.throttling.reset();
    clearTimeout(timer);
    socket.close();
  };
}

module.exports = { connect };
