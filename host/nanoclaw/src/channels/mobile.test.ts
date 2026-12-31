/**
 * Behaviour tests for the mobile (NanoClaw Talk) channel adapter: auth, 202
 * accept + idempotency, validation, event replay, and the one-ping-per-turn
 * notifier. Drives the real shared webhook server on an ephemeral WEBHOOK_PORT
 * (same approach as tasker.test.ts); storage is a fake MobileStore.
 */
import fs from 'fs';
import os from 'os';
import path from 'path';
import Database from 'better-sqlite3';
import { afterAll, describe, expect, it, vi } from 'vitest';

import type { Session } from '../types.js';
import { stopWebhookServer } from '../webhook-server.js';
import type { ChannelSetup, InboundMessage } from './adapter.js';
import {
  CompletionNotifier,
  createAdapter,
  isApprovalId,
  mapEvents,
  publishPingFromEnv,
  resolveInboundAttachment,
  type InboundRow,
  type MobileEvent,
  type MobileStore,
  type OutboundRow,
} from './mobile.js';

const PORT = 41000 + Math.floor(Math.random() * 20000);
const TOKEN = 'test-mobile-token';
const RAW_PLATFORM_ID = 'niels-app';
const NAMESPACED_PLATFORM_ID = `mobile:${RAW_PLATFORM_ID}`;
const SESSION = { id: 'sess-1', agent_group_id: 'ag-1', status: 'active' } as Session;
// 1x1 transparent PNG.
const TINY_PNG_BASE64 =
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==';

// A closed session of the same platform: readable history, no new turns (D33).
const CLOSED_SESSION = {
  id: 'sess-0',
  agent_group_id: 'ag-1',
  messaging_group_id: 'mg-1',
  status: 'closed',
} as Session;

function fakeStore(overrides: Partial<MobileStore> = {}): MobileStore {
  return {
    resolveSession: () => SESSION,
    sessions: () => [{ id: SESSION.id, createdAt: '2026-12-27T09:00:00Z', lastActive: null, active: true }],
    sessionFor: (_platformId, id) =>
      id === SESSION.id ? SESSION : id === CLOSED_SESSION.id ? CLOSED_SESSION : undefined,
    newSession: () => ({ ...SESSION, id: 'sess-2' }) as Session,
    findInboundByKey: () => undefined,
    readEvents: () => ({ events: [], nextCursor: 0 }),
    currentMaxSeq: () => 10,
    maxReplySeq: () => 0,
    isIdle: () => true,
    sessionState: () => ({
      agent: 'Marvin',
      provider: 'anthropic',
      model: 'claude-sonnet-4-5',
      contextTokens: 24000,
      contextMax: 200000,
      container: 'idle',
      lastActive: '2026-12-31T09:58:00.000Z',
    }),
    readAttachment: () => null,
    ...overrides,
  };
}

async function request(
  path: string,
  init: { method?: string; token?: string; body?: unknown } = {},
): Promise<Response> {
  const headers: Record<string, string> = { 'Content-Type': 'application/json' };
  if (init.token !== undefined) headers.Authorization = `Bearer ${init.token}`;
  return fetch(`http://127.0.0.1:${PORT}${path}`, {
    method: init.method ?? 'GET',
    headers,
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
  });
}

afterAll(async () => {
  await stopWebhookServer();
  delete process.env.WEBHOOK_PORT;
});

describe('mobile channel adapter', () => {
  process.env.WEBHOOK_PORT = String(PORT);

  it('rejects requests with a missing or wrong bearer token on both routes', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    expect((await request('/webhook/mobile/messages', { method: 'POST', body: { text: 'hi' } })).status).toBe(401);
    expect(
      (await request('/webhook/mobile/messages', { method: 'POST', token: 'nope', body: { text: 'hi' } })).status,
    ).toBe(401);
    expect((await request('/webhook/mobile/events', { token: 'nope' })).status).toBe(401);
    expect((await request('/webhook/mobile/events')).status).toBe(401);
  });

  it('accepts a message with 202 and hands it to onInbound with the client key', async () => {
    let captured: { platformId: string; threadId: string | null; message: InboundMessage } | null = null;
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({
      onInbound: async (platformId: string, threadId: string | null, message: InboundMessage) => {
        captured = { platformId, threadId, message };
      },
    } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: { idempotency_key: 'key-1', text: 'hello Marvin', client_timestamp: '2026-12-27T09:00:00Z' },
    });
    expect(res.status).toBe(202);
    const body = (await res.json()) as { job_id: string; cursor: number };
    expect(body.cursor).toBe(10);
    expect(body.job_id).toMatch(/^mobile-/);
    expect(captured).not.toBeNull();
    expect(captured!.platformId).toBe(NAMESPACED_PLATFORM_ID);
    expect(captured!.threadId).toBeNull();
    const content = captured!.message.content as Record<string, unknown>;
    expect(content.text).toBe('hello Marvin');
    expect(content.idempotency_key).toBe('key-1');
    expect(captured!.message.kind).toBe('chat');
  });

  it('does not create a second turn when the same idempotency key is re-sent', async () => {
    const onInbound = vi.fn(async () => {});
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound } as unknown as ChannelSetup);

    const first = (await (
      await request('/webhook/mobile/messages', {
        method: 'POST',
        token: TOKEN,
        body: { idempotency_key: 'same-key', text: 'once' },
      })
    ).json()) as { job_id: string; cursor: number };
    const second = (await (
      await request('/webhook/mobile/messages', {
        method: 'POST',
        token: TOKEN,
        body: { idempotency_key: 'same-key', text: 'once' },
      })
    ).json()) as { job_id: string; cursor: number };

    expect(onInbound).toHaveBeenCalledTimes(1);
    expect(second).toEqual(first);
  });

  it('dedupes against an already-stored inbound row (after a restart)', async () => {
    const onInbound = vi.fn(async () => {});
    const store = fakeStore({ findInboundByKey: () => ({ id: 'mobile-old:ag-1', seq: 4 }) });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store });
    await adapter.setup({ onInbound } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: { idempotency_key: 'stored-key', text: 'retry' },
    });
    expect(res.status).toBe(202);
    expect(await res.json()).toEqual({ job_id: 'mobile-old:ag-1', cursor: 4 });
    expect(onInbound).not.toHaveBeenCalled();
  });

  it('accepts an image without text, validates it, and hands it to onInbound', async () => {
    const captured: InboundMessage[] = [];
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({
      onInbound: async (_platformId: string, _threadId: string | null, message: InboundMessage) => {
        captured.push(message);
      },
    } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: {
        idempotency_key: 'img-1',
        text: '',
        attachments: [{ name: 'photo-1.png', mimeType: 'image/png', data: TINY_PNG_BASE64 }],
      },
    });
    expect(res.status).toBe(202);
    const content = captured[0]!.content as Record<string, unknown>;
    expect(content.text).toBe('');
    const attachments = content.attachments as Array<Record<string, unknown>>;
    expect(attachments).toHaveLength(1);
    expect(attachments[0]!.type).toBe('image');
    expect(attachments[0]!.name).toBe('photo-1.png');
    expect(attachments[0]!.mimeType).toBe('image/png');
    const bytes = Buffer.from(attachments[0]!.data as string, 'base64');
    expect(bytes.equals(Buffer.from(TINY_PNG_BASE64, 'base64'))).toBe(true);
  });

  it('rejects malformed attachments with 400 and never enqueues them', async () => {
    const onInbound = vi.fn(async () => {});
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound } as unknown as ChannelSetup);
    const post = (body: unknown) => request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });

    expect((await post({ idempotency_key: 'a1', text: 'x', attachments: 'nope' })).status).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a2',
          text: 'x',
          attachments: [{ name: 'a.jpg', mimeType: 'image/gif', data: TINY_PNG_BASE64 }],
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a3',
          text: 'x',
          attachments: [{ name: '../a.jpg', mimeType: 'image/jpeg', data: TINY_PNG_BASE64 }],
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a4',
          text: 'x',
          attachments: [{ name: 'a.jpg', mimeType: 'image/jpeg', data: 'not base64!!' }],
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a5',
          text: 'x',
          attachments: [
            { name: 'a.jpg', mimeType: 'image/jpeg', data: Buffer.from('not an image').toString('base64') },
          ],
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a6',
          text: 'x',
          attachments: [
            { name: 'a.jpg', mimeType: 'image/jpeg', data: TINY_PNG_BASE64 },
            { name: 'b.jpg', mimeType: 'image/jpeg', data: TINY_PNG_BASE64 },
          ],
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await post({
          idempotency_key: 'a7',
          text: 'x',
          attachments: [
            {
              name: 'big.jpg',
              mimeType: 'image/jpeg',
              data: Buffer.alloc(2 * 1024 * 1024 + 10, 255).toString('base64'),
            },
          ],
        })
      ).status,
    ).toBe(400);
    expect((await post({ idempotency_key: 'a8', text: '   ' })).status).toBe(400);
    expect(onInbound).not.toHaveBeenCalled();
  });

  it('rejects a body over 4 MiB with 413', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: {
        idempotency_key: 'huge',
        text: '',
        attachments: [
          { name: 'huge.jpg', mimeType: 'image/jpeg', data: Buffer.alloc(3.2 * 1024 * 1024, 1).toString('base64') },
        ],
      },
    });
    expect(res.status).toBe(413);
  });

  it('serves stored attachments with auth, validating seq and name', async () => {
    const png = Buffer.from(TINY_PNG_BASE64, 'base64');
    const store = fakeStore({
      readAttachment: (_session, seq, name) =>
        seq === 4 && name === 'photo-1.jpg' ? { mimeType: 'image/jpeg', data: png } : null,
    });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const ok = await request('/webhook/mobile/attachments?seq=4&name=photo-1.jpg', { token: TOKEN });
    expect(ok.status).toBe(200);
    expect(ok.headers.get('content-type')).toBe('image/jpeg');
    expect(Buffer.from(await ok.arrayBuffer())).toEqual(png);

    expect((await request('/webhook/mobile/attachments?seq=4&name=photo-1.jpg')).status).toBe(401);
    expect((await request('/webhook/mobile/attachments?seq=0&name=photo-1.jpg', { token: TOKEN })).status).toBe(400);
    expect((await request('/webhook/mobile/attachments?seq=4&name=..%2Fsecret', { token: TOKEN })).status).toBe(400);
    expect((await request('/webhook/mobile/attachments?seq=4&name=other.jpg', { token: TOKEN })).status).toBe(404);
  });

  it('rejects an oversized body with 413', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: { idempotency_key: 'big', text: 'x'.repeat(70_000) },
    });
    expect(res.status).toBe(413);
  });

  it('releases the idempotency reservation when onInbound rejects, so a retry is accepted', async () => {
    let calls = 0;
    const onInbound = vi.fn(async () => {
      calls += 1;
      if (calls === 1) throw new Error('routing failed');
    });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound } as unknown as ChannelSetup);

    const body = { idempotency_key: 'retry-after-fail', text: 'hello' };
    const first = await request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });
    expect(first.status).toBe(202);
    await new Promise((resolve) => setTimeout(resolve, 20));

    const second = await request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });
    expect(second.status).toBe(202);
    expect(onInbound).toHaveBeenCalledTimes(2);
  });

  it('stores an optional reaction on the inbound content and accepts null as absent', async () => {
    const captured: InboundMessage[] = [];
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({
      onInbound: async (_platformId: string, _threadId: string | null, message: InboundMessage) => {
        captured.push(message);
      },
    } as unknown as ChannelSetup);

    const react = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: {
        idempotency_key: 'react-1',
        text: 'Reacted \u{1F44D} (good bot) to your message #3: "hi back"',
        reaction: { emoji: '\u{1F44D}', target_seq: 3 },
      },
    });
    expect(react.status).toBe(202);
    const content = captured[0]!.content as Record<string, unknown>;
    expect(content.text).toBe('Reacted \u{1F44D} (good bot) to your message #3: "hi back"');
    expect(content.reaction).toEqual({ emoji: '\u{1F44D}', target_seq: 3 });

    const plain = await request('/webhook/mobile/messages', {
      method: 'POST',
      token: TOKEN,
      body: { idempotency_key: 'plain-1', text: 'no reaction', reaction: null },
    });
    expect(plain.status).toBe(202);
    const plainContent = captured[1]!.content as Record<string, unknown>;
    expect('reaction' in plainContent).toBe(false);
  });

  it('rejects a malformed reaction with 400 and never enqueues it', async () => {
    const onInbound = vi.fn(async () => {});
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound } as unknown as ChannelSetup);
    const post = (body: unknown) => request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });

    expect(
      (await post({ idempotency_key: 'r1', text: 'Reacted', reaction: { emoji: '\u{1F525}', target_seq: 3 } })).status,
    ).toBe(400);
    expect(
      (await post({ idempotency_key: 'r2', text: 'Reacted', reaction: { emoji: '\u{1F44D}', target_seq: 0 } })).status,
    ).toBe(400);
    expect(
      (await post({ idempotency_key: 'r3', text: 'Reacted', reaction: { emoji: '\u{1F44D}', target_seq: 1.5 } }))
        .status,
    ).toBe(400);
    expect(
      (await post({ idempotency_key: 'r4', text: 'Reacted', reaction: { emoji: '\u{1F44D}', target_seq: '3' } }))
        .status,
    ).toBe(400);
    expect((await post({ idempotency_key: 'r5', text: 'Reacted', reaction: '\u{1F44D}' })).status).toBe(400);
    expect((await post({ idempotency_key: 'r6', text: 'Reacted', reaction: ['\u{1F44D}'] })).status).toBe(400);
    expect((await post({ idempotency_key: 'r7', text: 'Reacted', reaction: { emoji: '\u{1F44D}' } })).status).toBe(400);
    expect(onInbound).not.toHaveBeenCalled();
  });

  it('rejects malformed bodies with 400', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const post = (body: unknown) => request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });

    expect((await post({ idempotency_key: 'k', text: '   ' })).status).toBe(400);
    expect((await post({ text: 'no key' })).status).toBe(400);
    expect((await post({ idempotency_key: 'k' })).status).toBe(400);
    expect((await post(['not', 'an', 'object'])).status).toBe(400);
  });

  it('returns event pages from the store and an empty page before the session exists', async () => {
    const events: MobileEvent[] = [
      { seq: 7, type: 'reply', text: 'done', timestamp: '2026-12-27T09:01:00Z', reply_to: 'mobile-1:ag-1' },
    ];
    const store = fakeStore({ readEvents: () => ({ events, nextCursor: 7 }) });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/events?after=5&limit=10', { token: TOKEN });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({ events, next_cursor: 7 });

    const emptyAdapter = createAdapter(TOKEN, RAW_PLATFORM_ID, {
      store: fakeStore({ resolveSession: () => undefined }),
    });
    await emptyAdapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);
    const empty = await request('/webhook/mobile/events?after=3', { token: TOKEN });
    expect(await empty.json()).toEqual({ events: [], next_cursor: 3 });
  });

  it('rejects an invalid cursor and unknown routes', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    expect((await request('/webhook/mobile/events?after=-1', { token: TOKEN })).status).toBe(400);
    expect((await request('/webhook/mobile/events?after=abc', { token: TOKEN })).status).toBe(400);
    expect((await request('/webhook/mobile/nope', { token: TOKEN })).status).toBe(404);
    expect((await request('/webhook/mobile/messages', { token: TOKEN })).status).toBe(404);
  });

  it('pings once on a delivered chat reply for its own platform only', async () => {
    const publishPing = vi.fn(async () => {});
    const store = fakeStore({ maxReplySeq: () => 7, isIdle: () => true });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store, publishPing, notifyIntervalMs: 5 });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    await adapter.deliver('mobile:someone-else', null, { kind: 'chat', content: { text: 'other' } });
    await adapter.deliver(NAMESPACED_PLATFORM_ID, null, { kind: 'chat', content: { text: 'hello' } });
    await adapter.deliver(NAMESPACED_PLATFORM_ID, null, { kind: 'chat', content: { text: 'again' } });
    await new Promise((resolve) => setTimeout(resolve, 40));

    expect(publishPing).toHaveBeenCalledTimes(1);
  });

  it('pings at once with the question kind when an ask_question card is delivered', async () => {
    const publishPing = vi.fn(async () => {});
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore(), publishPing, notifyIntervalMs: 5 });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    await adapter.deliver(NAMESPACED_PLATFORM_ID, null, {
      kind: 'chat-sdk',
      content: { type: 'ask_question', questionId: 'q-1', title: 'Pick', question: 'Which?', options: ['a'] },
    });

    expect(publishPing).toHaveBeenCalledTimes(1);
    expect(publishPing).toHaveBeenCalledWith('question');
  });

  it('cancels the running turn and reports whether anything was running', async () => {
    const cancel = vi.fn(() => true);
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore(), turns: { cancel } });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/cancel', { method: 'POST', token: TOKEN });
    expect(res.status).toBe(202);
    expect(await res.json()).toEqual({ cancelled: true });
    expect(cancel).toHaveBeenCalledTimes(1);
    expect(cancel).toHaveBeenCalledWith(SESSION, NAMESPACED_PLATFORM_ID);
  });

  it('answers cancelled false when nothing is running and 404 without a session', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, {
      store: fakeStore(),
      turns: { cancel: () => false },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);
    const res = await request('/webhook/mobile/cancel', { method: 'POST', token: TOKEN });
    expect(res.status).toBe(202);
    expect(await res.json()).toEqual({ cancelled: false });

    const noSession = createAdapter(TOKEN, RAW_PLATFORM_ID, {
      store: fakeStore({ resolveSession: () => undefined }),
      turns: { cancel: () => false },
    });
    await noSession.setup({ onInbound: async () => {} } as unknown as ChannelSetup);
    expect((await request('/webhook/mobile/cancel', { method: 'POST', token: TOKEN })).status).toBe(404);
    expect((await request('/webhook/mobile/cancel', { method: 'POST' })).status).toBe(401);
  });

  it('reports the at-a-glance state with a computed context percent', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/state', { token: TOKEN });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      session_id: 'sess-1',
      agent: 'Marvin',
      provider: 'anthropic',
      model: 'claude-sonnet-4-5',
      context_tokens: 24000,
      context_max: 200000,
      context_percent: 12,
      container: 'idle',
      last_active: '2026-12-31T09:58:00.000Z',
    });
  });

  it('answers the state with nulls when there is no session yet, and 401 without the token', async () => {
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore({ resolveSession: () => undefined }) });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/state', { token: TOKEN });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      session_id: null,
      agent: null,
      provider: null,
      model: null,
      context_tokens: null,
      context_max: null,
      context_percent: null,
      container: null,
      last_active: null,
    });
    expect((await request('/webhook/mobile/state')).status).toBe(401);
  });

  it('answers a pending question through onAction, rejecting unknown or off-option answers', async () => {
    const onAction = vi.fn();
    const questions = {
      find: (id: string) =>
        id === 'q-1'
          ? {
              channelType: 'mobile',
              platformId: NAMESPACED_PLATFORM_ID,
              options: [
                { label: 'Yes', value: 'yes' },
                { label: 'No', value: 'no' },
              ],
            }
          : null,
    };
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore(), questions });
    await adapter.setup({ onInbound: async () => {}, onAction } as unknown as ChannelSetup);

    const accepted = await request('/webhook/mobile/answer', {
      method: 'POST',
      token: TOKEN,
      body: { question_id: 'q-1', value: 'yes' },
    });
    expect(accepted.status).toBe(202);
    expect(onAction).toHaveBeenCalledTimes(1);
    expect(onAction).toHaveBeenCalledWith('q-1', 'yes', NAMESPACED_PLATFORM_ID);

    expect(
      (
        await request('/webhook/mobile/answer', {
          method: 'POST',
          token: TOKEN,
          body: { question_id: 'q-1', value: 'maybe' },
        })
      ).status,
    ).toBe(400);
    expect(
      (
        await request('/webhook/mobile/answer', {
          method: 'POST',
          token: TOKEN,
          body: { question_id: 'q-9', value: 'yes' },
        })
      ).status,
    ).toBe(404);
    expect(
      (await request('/webhook/mobile/answer', { method: 'POST', token: TOKEN, body: { question_id: 'q-1' } })).status,
    ).toBe(400);
    expect((await request('/webhook/mobile/answer', { method: 'POST', token: TOKEN, body: [] })).status).toBe(400);
    expect(
      (await request('/webhook/mobile/answer', { method: 'POST', body: { question_id: 'q-1', value: 'yes' } })).status,
    ).toBe(401);
    expect(onAction).toHaveBeenCalledTimes(1);
  });

  it('does not answer a question that belongs to another channel', async () => {
    const onAction = vi.fn();
    const questions = {
      find: () => ({
        channelType: 'matrix',
        platformId: NAMESPACED_PLATFORM_ID,
        options: [{ label: 'Yes', value: 'yes' }],
      }),
    };
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore(), questions });
    await adapter.setup({ onInbound: async () => {}, onAction } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/answer', {
      method: 'POST',
      token: TOKEN,
      body: { question_id: 'q-1', value: 'yes' },
    });
    expect(res.status).toBe(404);
    expect(onAction).not.toHaveBeenCalled();
  });

  it('lists the platform sessions newest first with the active one flagged', async () => {
    const store = fakeStore({
      sessions: () => [
        { id: 'sess-2', createdAt: '2026-12-31T10:00:00Z', lastActive: null, active: true },
        { id: 'sess-1', createdAt: '2026-12-27T09:00:00Z', lastActive: '2026-12-30T08:00:00Z', active: false },
      ],
    });
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/sessions', { token: TOKEN });
    expect(res.status).toBe(200);
    expect(await res.json()).toEqual({
      sessions: [
        { id: 'sess-2', created_at: '2026-12-31T10:00:00Z', last_active: null, active: true },
        { id: 'sess-1', created_at: '2026-12-27T09:00:00Z', last_active: '2026-12-30T08:00:00Z', active: false },
      ],
    });
    expect((await request('/webhook/mobile/sessions')).status).toBe(401);
  });

  it('starts a new session with POST /sessions and answers 409 when no agent is wired', async () => {
    const newSession = vi.fn(
      () =>
        ({
          id: 'sess-2',
          agent_group_id: 'ag-1',
          messaging_group_id: 'mg-1',
          thread_id: null,
          status: 'active',
          container_status: 'stopped',
          last_active: null,
          created_at: '2026-12-31T10:00:00Z',
        }) as Session,
    );
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore({ newSession }) });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    const res = await request('/webhook/mobile/sessions', { method: 'POST', token: TOKEN });
    expect(res.status).toBe(201);
    expect(await res.json()).toEqual({
      session: { id: 'sess-2', created_at: '2026-12-31T10:00:00Z', last_active: null, active: true },
    });
    expect(newSession).toHaveBeenCalledWith(NAMESPACED_PLATFORM_ID);

    const none = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore({ newSession: () => undefined }) });
    await none.setup({ onInbound: async () => {} } as unknown as ChannelSetup);
    expect((await request('/webhook/mobile/sessions', { method: 'POST', token: TOKEN })).status).toBe(409);
  });

  it('pins a submitted turn to an active session_id and refuses unknown or closed ones', async () => {
    const captured: InboundMessage[] = [];
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, { store: fakeStore() });
    await adapter.setup({
      onInbound: async (_platformId: string, _threadId: string | null, message: InboundMessage) => {
        captured.push(message);
      },
    } as unknown as ChannelSetup);
    const post = (body: unknown) => request('/webhook/mobile/messages', { method: 'POST', token: TOKEN, body });

    const ok = await post({ idempotency_key: 'sess-ok', text: 'hi', session_id: SESSION.id });
    expect(ok.status).toBe(202);
    expect(captured).toHaveLength(1);
    expect(captured[0]!.sessionId).toBe(SESSION.id);

    expect((await post({ idempotency_key: 'sess-closed', text: 'hi', session_id: CLOSED_SESSION.id })).status).toBe(
      409,
    );
    expect((await post({ idempotency_key: 'sess-unknown', text: 'hi', session_id: 'sess-other' })).status).toBe(404);
    expect((await post({ idempotency_key: 'sess-bad', text: 'hi', session_id: 7 })).status).toBe(400);
    expect((await post({ idempotency_key: 'sess-blank', text: 'hi', session_id: '' })).status).toBe(400);
    expect(captured).toHaveLength(1);
  });

  it('reads events, state, attachments and cancels one named session with ?session=', async () => {
    const readEvents = vi.fn(() => ({ events: [], nextCursor: 0 }));
    const readAttachment = vi.fn(() => null);
    const sessionState = vi.fn(() => ({
      agent: 'Marvin',
      provider: 'anthropic',
      model: 'claude-sonnet-4-5',
      contextTokens: null,
      contextMax: null,
      container: 'stopped',
      lastActive: null,
    }));
    const cancel = vi.fn(() => true);
    const adapter = createAdapter(TOKEN, RAW_PLATFORM_ID, {
      store: fakeStore({ readEvents, readAttachment, sessionState }),
      turns: { cancel },
    });
    await adapter.setup({ onInbound: async () => {} } as unknown as ChannelSetup);

    expect((await request('/webhook/mobile/events?session=' + SESSION.id, { token: TOKEN })).status).toBe(200);
    expect(readEvents).toHaveBeenCalledWith(SESSION, 0, 50);
    expect((await request('/webhook/mobile/events?session=nope', { token: TOKEN })).status).toBe(404);

    const state = await request('/webhook/mobile/state?session=' + CLOSED_SESSION.id, { token: TOKEN });
    expect(state.status).toBe(200);
    expect(((await state.json()) as { session_id: string }).session_id).toBe(CLOSED_SESSION.id);
    expect(sessionState).toHaveBeenCalledWith(CLOSED_SESSION);
    expect((await request('/webhook/mobile/state?session=nope', { token: TOKEN })).status).toBe(404);

    const cancelled = await request('/webhook/mobile/cancel?session=' + CLOSED_SESSION.id, {
      method: 'POST',
      token: TOKEN,
    });
    expect(cancelled.status).toBe(202);
    expect(cancel).toHaveBeenCalledWith(CLOSED_SESSION, NAMESPACED_PLATFORM_ID);

    const attachment = await request('/webhook/mobile/attachments?seq=2&name=photo.jpg&session=' + CLOSED_SESSION.id, {
      token: TOKEN,
    });
    expect(attachment.status).toBe(404);
    expect(readAttachment).toHaveBeenCalledWith(CLOSED_SESSION, 2, 'photo.jpg');
    expect(
      (await request('/webhook/mobile/attachments?seq=2&name=photo.jpg&session=nope', { token: TOKEN })).status,
    ).toBe(404);
  });
});

describe('CompletionNotifier', () => {
  it('waits for the agent to go idle, pings once, and pings again on a new reply', () => {
    vi.useFakeTimers();
    try {
      let idle = false;
      let maxSeq = 7;
      const publishPing = vi.fn(async () => {});
      const notifier = new CompletionNotifier({ maxReplySeq: () => maxSeq, isIdle: () => idle, publishPing }, 1000);

      notifier.onDelivered();
      vi.advanceTimersByTime(3000);
      expect(publishPing).not.toHaveBeenCalled();

      idle = true;
      vi.advanceTimersByTime(1000);
      expect(publishPing).toHaveBeenCalledTimes(1);
      expect(notifier.notifiedSeq).toBe(7);

      vi.advanceTimersByTime(10_000);
      expect(publishPing).toHaveBeenCalledTimes(1);

      maxSeq = 9;
      notifier.onDelivered();
      vi.advanceTimersByTime(1000);
      expect(publishPing).toHaveBeenCalledTimes(2);
      expect(notifier.notifiedSeq).toBe(9);
    } finally {
      vi.useRealTimers();
    }
  });

  it('gives up after maxWaitMs while the agent never goes idle', () => {
    vi.useFakeTimers();
    try {
      const publishPing = vi.fn(async () => {});
      let idle = false;
      const notifier = new CompletionNotifier({ maxReplySeq: () => 5, isIdle: () => idle, publishPing }, 1000, 3000);

      notifier.onDelivered();
      vi.advanceTimersByTime(5000);
      idle = true;
      vi.advanceTimersByTime(5000);
      expect(publishPing).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });
});

describe('mapEvents', () => {
  const inbound: InboundRow[] = [
    { id: 'in-1:ag', seq: 2, timestamp: 't2', content: JSON.stringify({ text: 'hello', idempotency_key: 'k1' }) },
    { id: 'in-2:ag', seq: 6, timestamp: 't6', content: JSON.stringify({ text: '' }) },
  ];
  const outbound: OutboundRow[] = [
    { id: 'out-1', seq: 3, in_reply_to: 'in-1:ag', timestamp: 't3', content: JSON.stringify({ text: 'hi back' }) },
    { id: 'out-2', seq: 5, in_reply_to: 'in-1:ag', timestamp: 't5', content: JSON.stringify({ card: true }) },
  ];

  it('merges both tables by seq, skips non-text rows, and maps fields', () => {
    const { events, nextCursor } = mapEvents(inbound, outbound, 0, 50);
    expect(events).toEqual([
      { seq: 2, type: 'user', text: 'hello', timestamp: 't2', client_key: 'k1' },
      { seq: 3, type: 'reply', text: 'hi back', timestamp: 't3', reply_to: 'in-1:ag' },
    ]);
    expect(nextCursor).toBe(3);
  });

  it('echoes a stored reaction on the user event', () => {
    const rows: InboundRow[] = [
      {
        id: 'in-3:ag',
        seq: 4,
        timestamp: 't4',
        content: JSON.stringify({
          text: 'Reacted \u2705',
          idempotency_key: 'k2',
          reaction: { emoji: '\u2705', target_seq: 3 },
        }),
      },
    ];
    const { events } = mapEvents(rows, [], 0, 50);
    expect(events).toEqual([
      {
        seq: 4,
        type: 'user',
        text: 'Reacted \u2705',
        timestamp: 't4',
        client_key: 'k2',
        reaction: { emoji: '\u2705', target_seq: 3 },
      },
    ]);
  });

  it('drops a stored reaction that fails validation', () => {
    const rows: InboundRow[] = [
      {
        id: 'in-4:ag',
        seq: 5,
        timestamp: 't5',
        content: JSON.stringify({ text: 'something', reaction: { emoji: '\u{1F525}', target_seq: 3 } }),
      },
    ];
    const { events } = mapEvents(rows, [], 0, 50);
    expect(events).toEqual([{ seq: 5, type: 'user', text: 'something', timestamp: 't5' }]);
  });

  it('keeps a message with an empty caption when it carries an attachment', () => {
    const rows: InboundRow[] = [
      {
        id: 'in-5:ag',
        seq: 6,
        timestamp: 't6',
        content: JSON.stringify({
          text: '',
          idempotency_key: 'k3',
          attachments: [
            { type: 'image', name: 'photo-1.jpg', mimeType: 'image/jpeg', localPath: 'inbox/in-5:ag/photo-1.jpg' },
          ],
        }),
      },
      { id: 'in-6:ag', seq: 7, timestamp: 't7', content: JSON.stringify({ text: '' }) },
    ];
    const { events } = mapEvents(rows, [], 0, 50);
    expect(events).toEqual([
      {
        seq: 6,
        type: 'user',
        text: '',
        timestamp: 't6',
        client_key: 'k3',
        attachments: [{ name: 'photo-1.jpg', mimeType: 'image/jpeg' }],
      },
    ]);
  });

  it('maps an ask_question card to a question event with its options', () => {
    const rows: OutboundRow[] = [
      {
        id: 'q-1',
        seq: 8,
        in_reply_to: null,
        timestamp: 't8',
        content: JSON.stringify({
          type: 'ask_question',
          questionId: 'q-1',
          title: 'Pick a repo',
          question: 'Which repo should I look at?',
          options: [
            { label: 'Talk', selectedLabel: 'Talk', value: 'Talk' },
            { label: 'Other', selectedLabel: 'Other', value: 'other' },
          ],
        }),
      },
    ];
    const { events } = mapEvents([], rows, 0, 50);
    expect(events).toEqual([
      {
        seq: 8,
        type: 'question',
        text: 'Which repo should I look at?',
        timestamp: 't8',
        question_id: 'q-1',
        title: 'Pick a repo',
        options: [
          { label: 'Talk', value: 'Talk' },
          { label: 'Other', value: 'other' },
        ],
      },
    ]);
  });

  it('caps a question at four options and drops a card with none', () => {
    const five = ['a', 'b', 'c', 'd', 'e'];
    const rows: OutboundRow[] = [
      {
        id: 'q-2',
        seq: 8,
        in_reply_to: null,
        timestamp: 't8',
        content: JSON.stringify({ type: 'ask_question', questionId: 'q-2', title: 't', question: 'q', options: five }),
      },
      {
        id: 'q-3',
        seq: 9,
        in_reply_to: null,
        timestamp: 't9',
        content: JSON.stringify({ type: 'ask_question', questionId: 'q-3', title: 't', question: 'q', options: [] }),
      },
    ];
    const { events } = mapEvents([], rows, 0, 50);
    expect(events).toHaveLength(1);
    expect(events[0]!.options!.map((o) => o.value)).toEqual(['a', 'b', 'c', 'd']);
  });

  it('drops a chat-sdk row that is not an ask_question card even when it carries text', () => {
    const rows: OutboundRow[] = [
      {
        id: 'c-1',
        seq: 8,
        in_reply_to: null,
        timestamp: 't8',
        kind: 'chat-sdk',
        content: JSON.stringify({ type: 'card', text: 'an approval card' }),
      },
      {
        id: 'c-2',
        seq: 9,
        in_reply_to: null,
        timestamp: 't9',
        kind: 'chat',
        content: JSON.stringify({ text: 'a real reply' }),
      },
    ];
    const { events } = mapEvents([], rows, 0, 50);
    expect(events).toEqual([{ seq: 9, type: 'reply', text: 'a real reply', timestamp: 't9' }]);
  });

  it('maps a cancelled status row to a status event and ignores unknown states', () => {
    const rows: OutboundRow[] = [
      {
        id: 's-1',
        seq: 10,
        in_reply_to: null,
        timestamp: 't10',
        kind: 'chat',
        content: JSON.stringify({ type: 'status', state: 'cancelled' }),
      },
      {
        id: 's-2',
        seq: 11,
        in_reply_to: null,
        timestamp: 't11',
        kind: 'chat',
        content: JSON.stringify({ type: 'status', state: 'something-new' }),
      },
    ];
    const { events } = mapEvents([], rows, 0, 50);
    expect(events).toEqual([{ seq: 10, type: 'status', state: 'cancelled', timestamp: 't10' }]);
  });

  it('keeps an option value exactly as stored so the answer round-trips', () => {
    const rows: OutboundRow[] = [
      {
        id: 'q-4',
        seq: 8,
        in_reply_to: null,
        timestamp: 't8',
        kind: 'chat-sdk',
        content: JSON.stringify({
          type: 'ask_question',
          questionId: 'q-4',
          title: 't',
          question: 'q',
          options: [{ label: ' Yes ', selectedLabel: ' Yes ', value: ' yes ' }],
        }),
      },
    ];
    const { events } = mapEvents([], rows, 0, 50);
    expect(events[0]!.options).toEqual([{ label: ' Yes ', value: ' yes ' }]);
  });

  it('honours after and limit', () => {
    const first = mapEvents(inbound, outbound, 0, 1);
    expect(first.events).toHaveLength(1);
    expect(first.nextCursor).toBe(2);

    const rest = mapEvents(inbound, outbound, 2, 50);
    expect(rest.events.map((event) => event.seq)).toEqual([3]);
    expect(rest.nextCursor).toBe(3);

    const none = mapEvents([], [], 9, 50);
    expect(none).toEqual({ events: [], nextCursor: 9 });
  });
});

describe('isApprovalId', () => {
  it('matches approval ids across the approval tables and tolerates missing ones', () => {
    const db = new Database(':memory:');
    try {
      db.exec('CREATE TABLE pending_approvals (approval_id TEXT PRIMARY KEY)');
      db.exec('CREATE TABLE pending_sender_approvals (id TEXT PRIMARY KEY)');
      db.exec("INSERT INTO pending_approvals (approval_id) VALUES ('appr-1')");
      db.exec("INSERT INTO pending_sender_approvals (id) VALUES ('sappr-1')");

      expect(isApprovalId(db, 'appr-1')).toBe(true);
      expect(isApprovalId(db, 'sappr-1')).toBe(true);
      // No pending_channel_approvals table in this fixture is tolerated, not a throw.
      expect(isApprovalId(db, 'msg-1')).toBe(false);
    } finally {
      db.close();
    }
  });
});

describe('publishPingFromEnv', () => {
  it('posts an opaque ping to ntfy with bearer auth', async () => {
    const calls: Array<{ url: string; init: RequestInit }> = [];
    const fakeFetch = (async (url: string | URL | Request, init?: RequestInit) => {
      calls.push({ url: String(url), init: init ?? {} });
      return { ok: true, status: 202 } as Response;
    }) as unknown as typeof fetch;

    const ping = publishPingFromEnv(
      {
        MOBILE_NTFY_URL: 'https://ntfy.example',
        MOBILE_NTFY_TOPIC: 'topic-x',
        MOBILE_NTFY_TOKEN: 'tk',
        MOBILE_DEEP_LINK: 'nanoclawtalk://open',
        ASSISTANT_NAME: 'Marvin',
      },
      fakeFetch,
    );
    expect(ping).toBeDefined();
    await ping!();

    expect(calls).toHaveLength(1);
    expect(calls[0]!.url).toBe('https://ntfy.example');
    const headers = calls[0]!.init.headers as Record<string, string>;
    expect(headers.Authorization).toBe('Bearer tk');
    const body = JSON.parse(String(calls[0]!.init.body)) as Record<string, unknown>;
    expect(body.topic).toBe('topic-x');
    expect(body.message).toBe('Marvin replied — tap to open');
    expect(body.click).toBe('nanoclawtalk://open');
    expect(JSON.stringify(body)).not.toContain('reply text');
  });

  it('says a question is waiting when pinged for a question, still without content', async () => {
    const calls: Array<{ url: string; init: RequestInit }> = [];
    const fakeFetch = (async (url: string | URL | Request, init?: RequestInit) => {
      calls.push({ url: String(url), init: init ?? {} });
      return { ok: true, status: 202 } as Response;
    }) as unknown as typeof fetch;

    const ping = publishPingFromEnv(
      { MOBILE_NTFY_URL: 'https://ntfy.example', MOBILE_NTFY_TOPIC: 'topic-x', MOBILE_NTFY_TOKEN: 'tk' },
      fakeFetch,
    );
    await ping!('question');

    const body = JSON.parse(String(calls[0]!.init.body)) as Record<string, unknown>;
    expect(body.message).toBe('NanoClaw asks a question — tap to open');
  });

  it('is undefined when ntfy configuration is incomplete', () => {
    expect(publishPingFromEnv({ MOBILE_NTFY_URL: 'https://ntfy.example' })).toBeUndefined();
    expect(publishPingFromEnv({})).toBeUndefined();
  });
});

describe('resolveInboundAttachment', () => {
  it('accepts a regular file inside the inbox and refuses escapes, symlinks and bad metadata', () => {
    const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'mobile-attach-'));
    try {
      const inbox = path.join(tmp, 'inbox');
      const rowId = 'mobile-1:ag-1';
      const dir = path.join(inbox, rowId);
      fs.mkdirSync(dir, { recursive: true });
      const file = path.join(dir, 'photo-1.jpg');
      fs.writeFileSync(file, Buffer.from([0xff, 0xd8, 0xff]));
      const content = JSON.stringify({
        text: '',
        attachments: [
          { type: 'image', name: 'photo-1.jpg', mimeType: 'image/jpeg', localPath: `inbox/${rowId}/photo-1.jpg` },
        ],
      });

      expect(resolveInboundAttachment(inbox, rowId, content, 'photo-1.jpg')).toEqual({
        mimeType: 'image/jpeg',
        filePath: file,
      });
      expect(resolveInboundAttachment(inbox, rowId, content, 'other.jpg')).toBeNull();
      expect(resolveInboundAttachment(inbox, rowId, content, '../photo-1.jpg')).toBeNull();

      fs.symlinkSync('/etc/hosts', path.join(dir, 'link.jpg'));
      const linkContent = JSON.stringify({
        attachments: [{ name: 'link.jpg', mimeType: 'image/jpeg', localPath: `inbox/${rowId}/link.jpg` }],
      });
      expect(resolveInboundAttachment(inbox, rowId, linkContent, 'link.jpg')).toBeNull();

      const badPath = JSON.stringify({
        attachments: [{ name: 'photo-1.jpg', mimeType: 'image/jpeg', localPath: 'inbox/other/photo-1.jpg' }],
      });
      expect(resolveInboundAttachment(inbox, rowId, badPath, 'photo-1.jpg')).toBeNull();

      const badMime = JSON.stringify({
        attachments: [{ name: 'photo-1.jpg', mimeType: 'text/html', localPath: `inbox/${rowId}/photo-1.jpg` }],
      });
      expect(resolveInboundAttachment(inbox, rowId, badMime, 'photo-1.jpg')).toBeNull();
    } finally {
      fs.rmSync(tmp, { recursive: true, force: true });
    }
  });
});
