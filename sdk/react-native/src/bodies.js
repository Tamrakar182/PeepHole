'use strict';

const { toBase64, fromBase64, utf8OrNull, utf8Length, bytesOf } = require('./bytes');

const TEXT = /^text\/|json|xml|graphql|javascript|x-www-form-urlencoded|html|yaml|csv|event-stream/i;
const BINARY = /^(image|audio|video|font)\/|octet-stream|protobuf|grpc|^application\/(zip|pdf)/i;

const omitted = (reason, contentType, size = -1) => ({ contentType, size, omitted: reason });

function textBody(text, contentType, max) {
  const size = utf8Length(text);
  if (text.length <= max) return { text, contentType, size };
  const cut = text.charCodeAt(max - 1);
  return { text: text.slice(0, cut >= 0xd800 && cut <= 0xdbff ? max - 1 : max), contentType, size, truncated: true };
}

function bytesBody(bytes, contentType, max, size = bytes.length) {
  const kept = bytes.length > max ? bytes.subarray(0, max) : bytes;
  const truncated = kept.length < size || undefined;
  if (TEXT.test(contentType ?? '') || !BINARY.test(contentType ?? '')) {
    const text = utf8OrNull(kept);
    if (text != null && (TEXT.test(contentType ?? '') || !/[\0-\x08\x0b\x0c\x0e-\x1f]/.test(text))) return { text, contentType, size, truncated };
  }
  return { base64: toBase64(kept), contentType, size, truncated };
}

const isBlob = (value) => typeof Blob !== 'undefined' && value instanceof Blob;

function blobBody(blob, contentType, max) {
  const type = contentType ?? (blob.type || undefined);
  const start = blob.size > max ? blob.slice(0, max) : blob;
  if (typeof FileReader === 'undefined') {
    return start.arrayBuffer().then(
      (buffer) => bytesBody(new Uint8Array(buffer), type, max, blob.size),
      () => omitted('Blob could not be read', type, blob.size),
    );
  }
  return new Promise((resolve) => {
    const reader = new FileReader();
    reader.onload = () => {
      const data = String(reader.result);
      resolve(bytesBody(fromBase64(data.slice(data.indexOf(',') + 1)), type, max, blob.size));
    };
    reader.onerror = () => resolve(omitted('Blob could not be read', type, blob.size));
    reader.readAsDataURL(start);
  });
}

function formText(form) {
  const parts = form._parts ?? (typeof form.entries === 'function' ? Array.from(form.entries()) : []);
  return parts
    .map(([name, value]) => {
      if (value === null || typeof value !== 'object') return `${name}: ${value}`;
      return `${name}: (file) ${[value.name ?? value.uri, value.type].filter(Boolean).join(', ')}`;
    })
    .join('\n');
}

function requestBody(data, contentType, max) {
  if (data == null || data === '') return undefined;
  if (typeof data === 'string') return textBody(data, contentType ?? 'text/plain;charset=UTF-8', max);
  if (typeof URLSearchParams !== 'undefined' && data instanceof URLSearchParams) {
    return textBody(String(data), contentType ?? 'application/x-www-form-urlencoded', max);
  }
  if (typeof FormData !== 'undefined' && data instanceof FormData) {
    return { ...textBody(formText(data), contentType ?? 'multipart/form-data', max), size: -1 };
  }
  const bytes = bytesOf(data);
  if (bytes) return bytesBody(bytes, contentType, max);
  if (isBlob(data)) return omitted('Blob not captured', contentType ?? (data.type || undefined), data.size);
  if (typeof data.getReader === 'function') return omitted('Streaming body not captured', contentType);
  if (typeof data.uri === 'string') return omitted(`File ${data.uri}`, contentType);
  return omitted('Unknown kind of body', contentType);
}

module.exports = { textBody, bytesBody, blobBody, requestBody, omitted, isBlob };
