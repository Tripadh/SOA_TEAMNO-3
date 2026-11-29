import test from 'node:test';
import assert from 'node:assert/strict';
import { resolveApiUrl, DEFAULT_API_URL } from './config.js';

test('runtime config wins over the build-time value', () => {
  assert.equal(
    resolveApiUrl({ apiUrl: '/api' }, 'http://localhost:8080/api'),
    '/api',
  );
});

test('build-time value is used when there is no runtime config', () => {
  assert.equal(
    resolveApiUrl(undefined, 'http://localhost:8080/api'),
    'http://localhost:8080/api',
  );
});

test('falls back to the same-origin default when nothing is set', () => {
  assert.equal(resolveApiUrl(undefined, undefined), DEFAULT_API_URL);
  assert.equal(DEFAULT_API_URL, '/api');
});

test('blank and non-string runtime values are ignored', () => {
  assert.equal(resolveApiUrl({ apiUrl: '   ' }, undefined), DEFAULT_API_URL);
  assert.equal(resolveApiUrl({ apiUrl: 42 }, undefined), DEFAULT_API_URL);
  assert.equal(resolveApiUrl({ apiUrl: null }, undefined), DEFAULT_API_URL);
});

test('a missing runtime config object is tolerated', () => {
  assert.equal(resolveApiUrl(null, undefined), DEFAULT_API_URL);
});
