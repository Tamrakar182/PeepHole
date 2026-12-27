if (__DEV__) {
  module.exports = require('./src/peephole');
} else {
  module.exports = { start() {}, stop() {}, inspectFetch: (fetch) => fetch };
}
