'use strict';

function replaceExpoFetch(replace) {
  let module;
  try {
    module = require('expo/src/winter/fetch/fetch');
  } catch {
    return undefined;
  }
  try {
    const original = module.fetch;
    module.fetch = replace(original);
    return () => { module.fetch = original; };
  } catch {
    return undefined;
  }
}

module.exports = { replaceExpoFetch };
