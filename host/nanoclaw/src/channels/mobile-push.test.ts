/**
 * Tests for the UnifiedPush wake-and-speak host side: endpoint validation, the authed
 * POST/DELETE /webhook/mobile/push route, file persistence, and the publisher preference
 * (stored endpoint first, plain-topic ntfy ping as fallback). Payload stays opaque.
 */
import fs from 'fs';
import os from 'os';
import path from 'path';
import { afterAll, describe, expect, it, vi } from 'vitest';

import type { Session } from '../types.js';
import { stopWebhookServer } from '../webhook-server.js';
import type { ChannelSetup } from './adapter.js';
import {
  allowedPushHost,
  createAdapter,
  createCompletionPublisher,
  publishUnifiedPush,
  readPushRegistration,
  validatePushEndpoint,
  writePushRegistration,
  type MobileStore,
  type PushRegistration,
} from './mobile.js';

const PORT = 41000 + Math.floor(Math.random() * 20000);
const TOKEN = 'test-mobile-token';
const HOST = 'ntfy.example.test';
const ENDPOINT = `https://${HOST}/upAbCdEfGhIjKl?up=1`;
const SESSION = { id: 'sess-1', agent_group_id: 'ag-1' } as Session;

function fakeStore(): MobileStore {
  return {
    resolveSession: () => SESSION,
    sessions: () => [{ id: SESSION.id, createdAt: '2026-12-27T09:00:00Z', lastActive: null, active: true }],
    sessionFor: (_platformId, id) => (id === SESSION.id ? SESSION : undefined),
    newSession: () => SESSION,
    findInboundByKey: () => undefined,
    readEvents: () => ({ events: [], nextCursor: 0 }),
    currentMaxSeq: () => 10,
    maxReplySeq: () => 0,
    isIdle: () => true,
    readAttachment: () => null,
    sessionState: () => ({
      agent: null,
      provider: null,
      model: null,
      contextTokens: null,
      contextMax: null,
      container: 'idle',
      lastActive: null,
    }),
  };
}

function memoryRegistration(): { read: () => PushRegistration | null; write: (r: PushRegistration | null) => void } {
  let current: PushRegistration | null = null;
  return {
    read: () => current,
    write: (r) => {
      current = r;
    },
  };
}

async function request(
  pathName: string,
  init: { method?: string; token?: string; body?: unknown } = {},
): Promise<Response> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (init.token !== undefined) headers.Authorization = `Bearer ${init.token}`;
  return fetch(`http://127.0.0.1:${PORT}${pathName}`, {
    method: init.method ?? 'GET',
    headers,
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
  });
}

afterAll(async () => {
  await stopWebhookServer();
  delete process.env.WEBHOOK_PORT;
});

describe('validatePushEndpoint', () => {
  it('accepts an https UnifiedPush endpoint on the allowed host', () => {
    expect(validatePushEndpoint(ENDPOINT, HOST)).toBeNull();
  });

  it('rejects http, other hosts, credentials, non-UP paths, ports and junk', () => {
    expect(validatePushEndpoint(`http://${HOST}/upAbCdEfGhIjKl?up=1`, HOST)).toBe('endpoint must use https');
    expect(validatePushEndpoint('https://evil.test/upAbCdEfGhIjKl?up=1', HOST)).toBe('endpoint host is not allowed');
    expect(validatePushEndpoint(`https://${HOST}/upAbCdEfGhIjKl?up=1`, undefined)).toBe(
      'push host allow-list is not configured',
    );
    expect(validatePushEndpoint(`https://user:pass@${HOST}/upAbCdEfGhIjKl`, HOST)).toBe(
      'endpoint must not carry credentials',
    );
    expect(validatePushEndpoint(`https://${HOST}/not-a-topic`, HOST)).toBe('endpoint is not a UnifiedPush topic');
    expect(validatePushEndpoint(`https://${HOST}:8443/upAbCdEfGhIjKl`, HOST)).toBe('endpoint port is not allowed');
    expect(validatePushEndpoint(42, HOST)).toBe('missing or invalid "endpoint"');
    expect(validatePushEndpoint('not a url', HOST)).toBe('endpoint is not a URL');
    expect(validatePushEndpoint(`https://${HOST}/${'u'.repeat(3000)}`, HOST)).toBe('endpoint too long');
  });

  it('derives the allow-list from MOBILE_NTFY_URL unless overridden', () => {
    expect(allowedPushHost({ MOBILE_NTFY_URL: `https://${HOST}` })).toBe(HOST);
    expect(allowedPushHost({ MOBILE_NTFY_URL: `https://${HOST}`, MOBILE_PUSH_ALLOWED_HOST: 'Push.Other.Test' })).toBe(
      'push.other.test',
    );
    expect(allowedPushHost({})).toBeUndefined();
  });
});

describe('push registration file store', () => {
  it('writes 0600, reads back and clears the registration', () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'mobile-push-'));
    const file = path.join(dir, 'mobile-push.json');
    expect(readPushRegistration(file)).toBeNull();

    writePushRegistration({ transport: 'unifiedpush', endpoint: ENDPOINT, updated_at: 'now' }, file);
    expect(fs.statSync(file).mode & 0o777).toBe(0o600);
    expect(readPushRegistration(file)).toEqual({ transport: 'unifiedpush', endpoint: ENDPOINT, updated_at: 'now' });

    writePushRegistration(null, file);
    expect(fs.existsSync(file)).toBe(false);
    fs.rmSync(dir, { recursive: true, force: true });
  });
});

describe('POST/DELETE /webhook/mobile/push', () => {
  process.env.WEBHOOK_PORT = String(PORT);

  it('requires the bearer token', async () => {
    const reg = memoryRegistration();
    const adapter = createAdapter(TOKEN, 'niels-app', {
      store: fakeStore(),
      push: { allowedHost: HOST, ...reg },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/push', {
      method: 'POST',
      body: { transport: 'unifiedpush', endpoint: ENDPOINT },
    });
    expect(res.status).toBe(401);
    expect(reg.read()).toBeNull();
  });

  it('stores a valid endpoint and clears it on DELETE', async () => {
    const reg = memoryRegistration();
    const adapter = createAdapter(TOKEN, 'niels-app', {
      store: fakeStore(),
      push: { allowedHost: HOST, ...reg },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const stored = await request('/webhook/mobile/push', {
      method: 'POST',
      token: TOKEN,
      body: { transport: 'unifiedpush', endpoint: ENDPOINT },
    });
    expect(stored.status).toBe(200);
    expect(await stored.json()).toEqual({ ok: true, transport: 'unifiedpush' });
    expect(reg.read()?.endpoint).toBe(ENDPOINT);
    expect(reg.read()?.transport).toBe('unifiedpush');

    const cleared = await request('/webhook/mobile/push', { method: 'DELETE', token: TOKEN });
    expect(cleared.status).toBe(200);
    expect(reg.read()).toBeNull();
  });

  it('rejects a bad transport or a disallowed endpoint without storing it', async () => {
    const reg = memoryRegistration();
    const adapter = createAdapter(TOKEN, 'niels-app', {
      store: fakeStore(),
      push: { allowedHost: HOST, ...reg },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const badTransport = await request('/webhook/mobile/push', {
      method: 'POST',
      token: TOKEN,
      body: { transport: 'fcm', endpoint: ENDPOINT },
    });
    expect(badTransport.status).toBe(400);

    const badHost = await request('/webhook/mobile/push', {
      method: 'POST',
      token: TOKEN,
      body: { transport: 'unifiedpush', endpoint: 'https://evil.test/upAbCdEfGhIjKl?up=1' },
    });
    expect(badHost.status).toBe(400);
    expect(reg.read()).toBeNull();
  });

  it('is unavailable when no push config is wired', async () => {
    const adapter = createAdapter(TOKEN, 'niels-app', { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/push', {
      method: 'POST',
      token: TOKEN,
      body: { transport: 'unifiedpush', endpoint: ENDPOINT },
    });
    expect(res.status).toBe(404);
  });
});

describe('GET /webhook/mobile/notifications', () => {
  process.env.WEBHOOK_PORT = String(PORT);

  it('requires the bearer token and returns the configured ntfy fields', async () => {
    const adapter = createAdapter(TOKEN, 'niels-app', {
      store: fakeStore(),
      notifierConfig: {
        server: 'https://ntfy.example.test',
        topic: 'nanoclaw-test-topic',
        token: 'tk_write_token',
        username: 'ntfy-user',
      },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const unauth = await request('/webhook/mobile/notifications');
    expect(unauth.status).toBe(401);

    const res = await request('/webhook/mobile/notifications', { token: TOKEN });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      ntfy: {
        server: 'https://ntfy.example.test',
        topic: 'nanoclaw-test-topic',
        token: 'tk_write_token',
        username: 'ntfy-user',
      },
    });
  });

  it('omits unset fields', async () => {
    const adapter = createAdapter(TOKEN, 'niels-app', {
      store: fakeStore(),
      notifierConfig: { server: 'https://ntfy.example.test', topic: 't' },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/notifications', { token: TOKEN });
    expect(await res.json()).toEqual({ ntfy: { server: 'https://ntfy.example.test', topic: 't' } });
  });
});

describe('completion publisher', () => {
  const env = {
    MOBILE_NTFY_URL: `https://${HOST}`,
    MOBILE_NTFY_TOPIC: 'nanoclaw-test-topic',
    MOBILE_NTFY_TOKEN: 'tk_test',
    ASSISTANT_NAME: 'Marvin',
  };

  function okResponse(status = 200): Response {
    return { ok: status >= 200 && status < 300, status } as Response;
  }

  it('prefers the stored UnifiedPush endpoint with an opaque body and the ntfy token', async () => {
    const fetchImpl = vi.fn(async () => okResponse());
    const publisher = createCompletionPublisher(env, {
      fetchImpl: fetchImpl as unknown as typeof fetch,
      readRegistration: () => ({ transport: 'unifiedpush', endpoint: ENDPOINT, updated_at: 'now' }),
    });
    expect(publisher).toBeDefined();
    await publisher?.();

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    const [url, init] = fetchImpl.mock.calls[0] as unknown as [string, RequestInit];
    expect(url).toBe(ENDPOINT);
    expect(init.method).toBe('POST');
    expect(init.body).toBe('reply');
    expect((init.headers as Record<string, string>).Authorization).toBe('Bearer tk_test');
    expect(String(init.body)).not.toContain('answer');
  });

  it('falls back to the plain-topic ntfy ping when the endpoint publish fails', async () => {
    const fetchImpl = vi.fn(async (url: string) => (url === ENDPOINT ? okResponse(503) : okResponse(200)));
    const publisher = createCompletionPublisher(env, {
      fetchImpl: fetchImpl as unknown as typeof fetch,
      readRegistration: () => ({ transport: 'unifiedpush', endpoint: ENDPOINT, updated_at: 'now' }),
    });
    await publisher?.();

    expect(fetchImpl).toHaveBeenCalledTimes(2);
    const [secondUrl] = fetchImpl.mock.calls[1] as unknown as [string];
    expect(secondUrl).toBe(env.MOBILE_NTFY_URL);
  });

  it('publishes the plain-topic ping when no endpoint is stored', async () => {
    const fetchImpl = vi.fn(async () => okResponse());
    const publisher = createCompletionPublisher(env, {
      fetchImpl: fetchImpl as unknown as typeof fetch,
      readRegistration: () => null,
    });
    await publisher?.();

    expect(fetchImpl).toHaveBeenCalledTimes(1);
    const [url] = fetchImpl.mock.calls[0] as unknown as [string];
    expect(url).toBe(env.MOBILE_NTFY_URL);
  });

  it('is undefined only when neither a stored endpoint nor ntfy topic env exists', () => {
    expect(createCompletionPublisher({}, { readRegistration: () => null })).toBeUndefined();
    expect(
      createCompletionPublisher(
        {},
        {
          fetchImpl: vi.fn() as unknown as typeof fetch,
          readRegistration: () => ({ transport: 'unifiedpush', endpoint: ENDPOINT, updated_at: 'now' }),
        },
      ),
    ).toBeDefined();
  });

  it('publishUnifiedPush throws on a non-2xx response', async () => {
    const fetchImpl = vi.fn(async () => okResponse(403));
    await expect(publishUnifiedPush(fetchImpl as unknown as typeof fetch, ENDPOINT, 'tk_test')).rejects.toThrow(
      'HTTP 403',
    );
  });
});
