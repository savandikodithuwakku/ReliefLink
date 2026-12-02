import assert from 'node:assert/strict';
import { afterEach, test } from 'node:test';
import { api } from './api.js';

const originalFetch = globalThis.fetch;

afterEach(() => {
  globalThis.fetch = originalFetch;
});

test('api sends the bearer token and parses JSON responses', async () => {
  globalThis.fetch = async (url, options) => {
    assert.equal(url, '/api/state');
    assert.equal(options.headers.get('Authorization'), 'Bearer demo-token');
    return new Response(JSON.stringify({ incidents: [] }), { status: 200 });
  };

  assert.deepEqual(await api('/state', { token: 'demo-token' }), { incidents: [] });
});

test('api preserves the HTTP status on failed requests', async () => {
  globalThis.fetch = async () => new Response(JSON.stringify({ error: 'Sign in required' }), { status: 401 });

  await assert.rejects(api('/state'), (error) => {
    assert.equal(error.message, 'Sign in required');
    assert.equal(error.status, 401);
    return true;
  });
});
