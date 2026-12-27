'use strict';

const OPERATION = /(?:^|[}\s])(query|mutation|subscription)\b\s*([_A-Za-z][_0-9A-Za-z]*)?/;

const header = (headers, name) => headers.find(([key]) => key.toLowerCase() === name)?.[1];

function parse(text) {
  try {
    return JSON.parse(text);
  } catch {
    return undefined;
  }
}

const isObject = (value) => typeof value === 'object' && value !== null && !Array.isArray(value);
const string = (value) => (typeof value === 'string' ? value : undefined);

function withoutComments(document) {
  return document
    .split('\n')
    .map((line) => {
      const at = line.indexOf('#');
      return at >= 0 && !line.slice(0, at).includes('"') ? line.slice(0, at) : line;
    })
    .join('\n');
}

function operationType(document, name) {
  const text = withoutComments(document);
  const named = name && /^\w+$/.test(name) ? new RegExp(`\\b(query|mutation|subscription)\\s+${name}\\b`).exec(text) : null;
  const found = named ?? OPERATION.exec(text);
  return found ? found[1].toUpperCase() : text.trimStart().startsWith('{') ? 'QUERY' : 'UNKNOWN';
}

function describe(query, name, variables) {
  const operationName = name ?? (query && OPERATION.exec(withoutComments(query))?.[2]);
  return {
    operationName: operationName || undefined,
    operationType: query ? operationType(query, operationName) : 'UNKNOWN',
    query,
    variables: variables === 'null' ? undefined : variables,
    persisted: query === undefined || undefined,
  };
}

function fromJson(request, headerName, looksLikeEndpoint) {
  const query = string(request.query);
  const name = string(request.operationName) ?? headerName;
  const persisted = isObject(request.extensions) && 'persistedQuery' in request.extensions;
  if (query === undefined && !(persisted && (name !== undefined || looksLikeEndpoint))) return undefined;
  if (query !== undefined && !looksLikeEndpoint && !('variables' in request) && !OPERATION.test(query)) return undefined;
  const variables = request.variables;
  return describe(query, name, variables == null ? undefined : string(variables) ?? JSON.stringify(variables));
}

function queryParameters(url) {
  const out = {};
  const query = /\?([^#]*)/.exec(url)?.[1];
  for (const part of query ? query.split('&') : []) {
    const at = part.indexOf('=');
    try {
      const decode = (text) => decodeURIComponent(text.replace(/\+/g, ' '));
      out[decode(at < 0 ? part : part.slice(0, at))] = at < 0 ? '' : decode(part.slice(at + 1));
    } catch {
    }
  }
  return out;
}

function detect(method, url, headers, contentType, body) {
  const headerName = header(headers, 'x-apollo-operation-name');
  const type = (contentType ?? header(headers, 'content-type') ?? '').toLowerCase();
  const path = url.replace(/[?#].*$/s, '').replace(/\/+$/, '').toLowerCase();
  const looksLikeEndpoint = path.endsWith('/graphql') || path.endsWith('/gql') || headerName !== undefined;

  if (type.startsWith('application/graphql') && !type.includes('json') && body != null) return describe(body, headerName);
  if (method.toUpperCase() === 'GET') {
    const { query, extensions, operationName, variables } = queryParameters(url);
    if (query === undefined && !(looksLikeEndpoint && (extensions !== undefined || operationName !== undefined))) return undefined;
    return describe(query, operationName ?? headerName, variables);
  }
  const text = body?.trim();
  if (!text) return undefined;
  if (text.startsWith('{') || text.startsWith('[')) {
    const parsed = parse(text);
    const request = Array.isArray(parsed) ? parsed[0] : parsed;
    return isObject(request) ? fromJson(request, headerName, looksLikeEndpoint) : undefined;
  }
  return looksLikeEndpoint && OPERATION.test(text) ? describe(text, headerName) : undefined;
}

function describeMessage(text) {
  const message = text.trimStart().startsWith('{') ? parse(text) : undefined;
  if (typeof message?.type !== 'string') return {};
  const starts = message.type === 'subscribe' || message.type === 'start';
  const graphql = starts && isObject(message.payload) ? fromJson(message.payload, undefined, true) : undefined;
  const label = message.type + (graphql?.operationName ? ` · ${graphql.operationName}` : '') + (message.id != null ? ` #${message.id}` : '');
  return { label, graphql };
}

module.exports = { detect, describeMessage };
