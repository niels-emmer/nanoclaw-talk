/**
 * NanoClaw Talk (mobile app) channel — async, cursor-based text chat over HTTP.
 *
 * Replaces the blocking "walkie-talkie" shape of the Tasker channel for the
 * Android app: a turn can take minutes, so nothing waits for the agent.
 *
 * Wire format (all under the shared webhook server, Authorization: Bearer <MOBILE_AUTH_TOKEN>):
 *
 *   POST /webhook/mobile/messages
 *     { "idempotency_key": "<uuid>", "text": "...", "client_timestamp": "<iso>",
 *       "session_id"?: "<session id>",
 *       "reaction"?: { "emoji": "👍"|"👎"|"✅"|"❓", "target_seq": <reply seq> },
 *       "attachments"?: [ { "name": "photo-x.jpg", "mimeType": "image/jpeg", "data": "<base64>" } ] }
 *
 *     `session_id` pins the turn to one of this platform's sessions (D33); absent = the
 *     active session. Unknown → 404; a closed session → 409 (history is read-only).
 *
 *     An attachment is at most one image (jpeg/png, <= 2 MiB decoded, <= 4096 px a side;
 *     the body cap is 4 MiB with an attachment, 64 KiB without). The host validates the
 *     magic bytes and dimensions, stages the bytes in the session inbox and passes it to
 *     the agent as [image: name - saved to /workspace/inbox/...]. Text may be empty only
 *     when an attachment is present. The app re-encodes captures to a <= 1280 px JPEG
 *     (no EXIF) before upload.
 *     202 { "job_id": "<inbound id>", "cursor": <seq> }   — accepted, never waits for the turn
 *     400 { "error": "..." }                              — missing/invalid fields
 *     401 { "error": "unauthorized" }
 *
 *     Idempotent on idempotency_key: a retried POST (same key) never creates a
 *     second turn. Dedupe checks an in-memory recent-keys map first (covers the
 *     short window before the router has written the row) and then the session's
 *     messages_in table.
 *
 *   GET /webhook/mobile/events?after=<seq>&limit=<1..200>
 *     200 { "events": [ { "seq", "type": "user"|"reply"|"question", "text", "timestamp",
 *                         "client_key"?, "reply_to"?, "reaction"?, "attachments"?,
 *                         "question_id"?, "title"?, "options"? } ],
 *           "next_cursor": <seq> }
 *
 *     A user event with an image carries "attachments": [ { "name", "mimeType" } ] and
 *     text "" when there was no caption.
 *
 *     A reaction is an ordinary user turn with text for the agent plus an
 *     optional `reaction: { emoji, target_seq }`. The host stores it on the
 *     inbound row and echoes it on the `user` event, so the app renders the
 *     emoji on the target bubble instead of a separate chat bubble.
 *
 *     A `question` event is the agent's ask_user_question card (from messages_out):
 *     "text" is the question, with `question_id`, `title` and up to 4 `options`
 *     ([{ label, value }]). The agent is blocked until the app answers it with
 *     POST /webhook/mobile/answer. Older apps skip the unknown type.
 *
 *     Events are the mobile thread's own rows across messages_in (user, even seq)
 *     and messages_out (reply, odd seq), merged by the monotonic session seq.
 *     The session DBs are the source of truth: replaying from cursor 0 is also
 *     the history sync (fresh install / second device).
 *
 *   GET /webhook/mobile/attachments?seq=<user event seq>&name=<file>
 *     200 <image bytes> (Content-Type from the stored mime)
 *     400 invalid "seq" or "name"; 404 unknown message/attachment (after auth)
 *
 *     Streams a stored inbox image back to the app (history replay / reinstall).
 *
 *   POST /webhook/mobile/answer  { "question_id": "…", "value": "<option value>" }
 *     202 { "ok": true }   — the pending question for this channel was resolved
 *     400 invalid body / value not one of the question's options
 *     404 unknown or already-answered question (or one belonging to another channel)
 *
 *     Resolves the agent's ask_user_question through the host's onAction path; the
 *     question's value must be one of the options the host stored for it.
 *
 *   POST /webhook/mobile/cancel
 *     202 { "cancelled": true|false }   — false when no turn was running
 *     404 no session for this platform yet
 *
 *     Stops the running turn: the claimed input rows are dropped (not retried), the
 *     container is killed and a `status` outbound row (`state: "cancelled"`) is written
 *     so every client agrees the turn ended. A `status` event is also a real row:
 *     {"seq", "type": "status", "state": "cancelled", "timestamp"}.
 *
 *   GET /webhook/mobile/state
 *     200 { "session_id": "<id>"|null, "agent": "<name>"|null, "provider": "anthropic"|null,
 *           "model": "claude-…"|null, "context_tokens": <int>|null, "context_max": <int>|null,
 *           "context_percent": <0..100>|null, "container": "running"|"idle"|"stopped"|null,
 *           "last_active": "<iso>"|null }
 *
 *     Read-only at-a-glance state for the state chip (no session yet → all fields null).
 *     Model and context come from the agent's newest assistant turn in its Claude
 *     transcript, else the container config; nothing here changes any state.
 *
 *   GET /webhook/mobile/sessions
 *     200 { "sessions": [ { "id", "created_at", "last_active", "active" } ] }   newest first
 *
 *   POST /webhook/mobile/sessions
 *     201 { "session": { "id", "created_at", "last_active", "active": true } }
 *     409 { "error": "no agent wired" }
 *
 *     The app's session list and New session (D33): sessions are the mobile thread's
 *     sequential contexts. POST closes the active session and starts a fresh active one;
 *     the closed session stays readable as history. A turn still running in it is not
 *     killed — its reply lands in the closed history.
 *
 *   `?session=<id>` on GET /events, GET /attachments, GET /state and POST /cancel reads or
 *   acts on one of this platform's sessions (404 when it is not one of them); absent = the
 *   active session.
 *
 *   Anything else: 404 (or 405-adjacent via method check → 404 { "error": "not found" }).
 *
 * Notifications: when a chat reply is delivered, the notifier waits until the
 * agent is idle (heartbeat stale) and publishes ONE opaque ntfy ping — no reply
 * content, only "… replied — tap to open" with the app's deep link as click URL.
 * A delivered ask_question card pings at once instead ("… asks a question — tap
 * to open"): the agent is blocked on the answer, not finishing a turn.
 *
 * Env:
 *   MOBILE_AUTH_TOKEN    required — bearer token the app sends (distinct from TASKER_WEBHOOK_TOKEN)
 *   MOBILE_PLATFORM_ID   platform id for the single app thread (default: "niels-app")
 *   MOBILE_NTFY_URL      ntfy base URL (e.g. https://ntfy.macjuu.com); notifications off without it
 *   MOBILE_NTFY_TOPIC    protected ntfy topic
 *   MOBILE_NTFY_TOKEN    ntfy access token with write access to the topic
 *   MOBILE_DEEP_LINK     click URL in the ping (default: nanoclawtalk://open)
 *   ASSISTANT_NAME       used in the ping text (default: "NanoClaw")
 */
import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import type { IncomingMessage, ServerResponse } from 'http';

import { isSafeAttachmentName } from '../attachment-safety.js';
import { DATA_DIR } from '../config.js';
import { isContainerRunning, killContainer } from '../container-runner.js';
import { getDb, hasTable } from '../db/connection.js';
import type Database from 'better-sqlite3';
import { getAgentGroup } from '../db/agent-groups.js';
import { getContainerConfig } from '../db/container-configs.js';
import { getMessagingGroupAgents, getMessagingGroupByPlatform } from '../db/messaging-groups.js';
import { deleteOrphanProcessingClaims, failPendingMessages } from '../db/session-db.js';
import { findSession, getPendingQuestion, getSession, getSessionsByMessagingGroup } from '../db/sessions.js';
import { readEnvFile } from '../env.js';
import { log } from '../log.js';
import { namespacedPlatformId } from '../platform-id.js';
import {
  heartbeatPath,
  openInboundDb,
  openOutboundDb,
  openOutboundDbRw,
  sessionDir,
  startNewSession,
  writeOutboundDirect,
} from '../session-manager.js';
import type { Session } from '../types.js';
import { registerWebhookHandler } from '../webhook-server.js';
import type { ChannelAdapter, ChannelSetup, OutboundMessage } from './adapter.js';
import { registerChannelAdapter } from './channel-registry.js';

const WEBHOOK_PATH = 'mobile';
const ENV_KEYS = [
  'MOBILE_AUTH_TOKEN',
  'MOBILE_PLATFORM_ID',
  'MOBILE_NTFY_URL',
  'MOBILE_NTFY_TOPIC',
  'MOBILE_NTFY_TOKEN',
  'MOBILE_NTFY_USER',
  'MOBILE_DEEP_LINK',
  'MOBILE_PUSH_ALLOWED_HOST',
  'ASSISTANT_NAME',
] as const;

const HEARTBEAT_FRESH_MS = 6000;
const MAX_TEXT_LENGTH = 16000;
const MAX_BODY_BYTES = 64 * 1024;
const MAX_ATTACHMENT_BODY_BYTES = 4 * 1024 * 1024;
const MAX_ATTACHMENT_BYTES = 2 * 1024 * 1024;
const MAX_ATTACHMENTS = 1;
const ATTACHMENT_MIMES = ['image/jpeg', 'image/png'] as const;
const MAX_ATTACHMENT_DIMENSION = 4096;
const BASE64_PATTERN = /^[A-Za-z0-9+/]+={0,2}$/;
const MAX_IDEMPOTENCY_KEY_LENGTH = 200;
const RECENT_KEYS_LIMIT = 500;
const PUSH_FILE_NAME = 'mobile-push.json';
const PUSH_MESSAGE = 'reply';
const MAX_PUSH_ENDPOINT_LENGTH = 2048;
const MAX_PUSH_BODY_BYTES = 8 * 1024;
const PUSH_PATH_PREFIX = '/up';
const MAX_QUESTION_ID_LENGTH = 200;
const MAX_QUESTION_TITLE_LENGTH = 200;
const MAX_QUESTION_TEXT_LENGTH = 4000;
const MAX_QUESTION_LABEL_LENGTH = 120;
const MAX_QUESTION_VALUE_LENGTH = 500;
const MAX_QUESTION_OPTIONS = 4;
const MAX_ANSWER_BODY_BYTES = 4 * 1024;
const MAX_SESSION_ID_LENGTH = 200;

/** One event in the seq-ordered thread stream. */
export interface MobileEvent {
  seq: number;
  type: 'user' | 'reply' | 'question' | 'status';
  /** Absent on a `status` event, which carries `state` instead. */
  text?: string;
  timestamp: string;
  client_key?: string;
  reply_to?: string;
  /** Present on a `user` event that was a reaction (see REACTION_EMOJIS). */
  reaction?: MobileReaction;
  /** Present on a `user` event that carried image attachment(s). */
  attachments?: MobileAttachmentRef[];
  /** Present on a `question` event (the agent's ask_user_question card). */
  question_id?: string;
  title?: string;
  options?: MobileQuestionOption[];
  /** Present on a `status` event: what happened to the turn (currently `cancelled`). */
  state?: string;
}

/** One answer button of an agent question: the label shown and the value sent back. */
export interface MobileQuestionOption {
  label: string;
  value: string;
}

/** An ask_question card the agent is blocked on, as stored in messages_out. */
export interface MobileQuestion {
  questionId: string;
  title: string;
  question: string;
  options: MobileQuestionOption[];
}

/** The app's answer to a question: the card's id and the chosen option's value. */
export interface MobileAnswer {
  questionId: string;
  value: string;
}

/** One image attachment on a message: its stored name and content type. */
export interface MobileAttachmentRef {
  name: string;
  mimeType: string;
}

/**
 * The four fixed reactions (decision D18): thumbs up / thumbs down / checkmark /
 * question mark. Anything else is rejected — the app never sends a free-form emoji.
 */
export const REACTION_EMOJIS = ['👍', '👎', '✅', '❓'] as const;

export interface MobileReaction {
  emoji: string;
  target_seq: number;
}

/**
 * Validate an untrusted `reaction` value (request body or stored content):
 * an object with one of the allowed emoji and a positive integer target seq.
 */
export function parseReaction(value: unknown): MobileReaction | null {
  if (!value || typeof value !== 'object' || Array.isArray(value)) return null;
  const obj = value as Record<string, unknown>;
  if (typeof obj.emoji !== 'string' || !(REACTION_EMOJIS as readonly string[]).includes(obj.emoji)) return null;
  if (typeof obj.target_seq !== 'number' || !Number.isInteger(obj.target_seq) || obj.target_seq <= 0) return null;
  return { emoji: obj.emoji, target_seq: obj.target_seq };
}

/**
 * Parse an ask_question card (container `ask_user_question` MCP tool → messages_out).
 * Tolerant on purpose: an older host or a malformed card must never fail the events request,
 * it just produces no question event. At most MAX_QUESTION_OPTIONS options are kept.
 */
export function parseQuestion(content: string): MobileQuestion | null {
  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(content) as Record<string, unknown>;
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object' || parsed.type !== 'ask_question') return null;
  const questionId = parsed.questionId;
  const title = parsed.title;
  const question = parsed.question;
  const raw = parsed.options;
  if (typeof questionId !== 'string' || questionId.length === 0 || questionId.length > MAX_QUESTION_ID_LENGTH) {
    return null;
  }
  if (typeof title !== 'string' || typeof question !== 'string' || !Array.isArray(raw)) return null;
  const options: MobileQuestionOption[] = [];
  for (const item of raw) {
    if (options.length >= MAX_QUESTION_OPTIONS) break;
    const opt = parseQuestionOption(item);
    if (opt) options.push(opt);
  }
  if (options.length === 0) return null;
  return {
    questionId,
    title: title.slice(0, MAX_QUESTION_TITLE_LENGTH),
    question: question.slice(0, MAX_QUESTION_TEXT_LENGTH),
    options,
  };
}

/**
 * A bare string is both label and value; an object uses `label` and `value ?? label`. The
 * strings are kept exactly as stored (no trimming): the answer route matches the value the app
 * sends against the pending question's own stored option values.
 */
function parseQuestionOption(item: unknown): MobileQuestionOption | null {
  const raw =
    typeof item === 'string' ? { label: item, value: item } : (item as Record<string, unknown> | null | undefined);
  if (!raw || typeof raw !== 'object' || typeof raw.label !== 'string') return null;
  if (raw.label.trim().length === 0) return null;
  const value = typeof raw.value === 'string' && raw.value.trim().length > 0 ? raw.value : raw.label;
  return {
    label: raw.label.slice(0, MAX_QUESTION_LABEL_LENGTH),
    value: value.slice(0, MAX_QUESTION_VALUE_LENGTH),
  };
}

/**
 * Parse a `status` outbound row (the host writes `{type:"status", state:"cancelled"}` when the
 * phone stops a turn). Only a known state is surfaced; anything else is not an event.
 */
export function parseStatus(content: string): MobileStatus | null {
  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(content) as Record<string, unknown>;
  } catch {
    return null;
  }
  if (!parsed || typeof parsed !== 'object' || parsed.type !== 'status') return null;
  if (parsed.state !== 'cancelled') return null;
  return { state: 'cancelled' };
}

/** The turn-level states a status event can report. */
export interface MobileStatus {
  state: 'cancelled';
}

export interface InboundRow {
  id: string;
  seq: number;
  timestamp: string;
  content: string;
}

export interface OutboundRow {
  id: string;
  seq: number;
  in_reply_to: string | null;
  timestamp: string;
  content: string;
  /** messages_out kind; absent (older rows/tests) is treated like a plain chat reply. */
  kind?: string;
}

/** Constant-time token compare that tolerates length mismatch instead of throwing. */
function tokensMatch(presented: string, expected: string): boolean {
  const a = Buffer.from(presented);
  const b = Buffer.from(expected);
  if (a.length !== b.length) return false;
  return crypto.timingSafeEqual(a, b);
}

function readBody(req: IncomingMessage, maxBytes: number): Promise<string> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    let total = 0;
    req.on('data', (chunk) => {
      const buffer = chunk as Buffer;
      total += buffer.length;
      if (total > maxBytes) {
        // Stop buffering immediately; the caller answers 413.
        reject(new Error('payload too large'));
        return;
      }
      chunks.push(buffer);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

/** Stored attachment descriptors on a content JSON blob (name + mime; bytes live in the inbox). */
export function parseAttachmentRefs(value: unknown): MobileAttachmentRef[] {
  if (!Array.isArray(value)) return [];
  const refs: MobileAttachmentRef[] = [];
  for (const item of value) {
    if (refs.length >= MAX_ATTACHMENTS) break;
    if (!item || typeof item !== 'object') continue;
    const obj = item as Record<string, unknown>;
    if (typeof obj.name !== 'string' || obj.name.length === 0) continue;
    const mimeType = typeof obj.mimeType === 'string' && obj.mimeType.length > 0 ? obj.mimeType : 'image/jpeg';
    refs.push({ name: obj.name, mimeType });
  }
  return refs;
}

/** Extract text, the optional client key, reaction and attachment refs from a content JSON blob. */
function parseContent(
  content: string,
): { text: string; clientKey?: string; reaction?: MobileReaction; attachments?: MobileAttachmentRef[] } | null {
  try {
    const parsed = JSON.parse(content) as Record<string, unknown>;
    const text = typeof parsed.text === 'string' ? parsed.text : '';
    const attachments = parseAttachmentRefs(parsed.attachments);
    if (text.length === 0 && attachments.length === 0) return null;
    const clientKey = typeof parsed.idempotency_key === 'string' ? parsed.idempotency_key : undefined;
    const reaction = parseReaction(parsed.reaction) ?? undefined;
    return {
      text,
      ...(clientKey ? { clientKey } : {}),
      ...(reaction ? { reaction } : {}),
      ...(attachments.length > 0 ? { attachments } : {}),
    };
  } catch {
    return null;
  }
}

interface UploadedAttachment {
  name: string;
  mimeType: string;
  data: Buffer;
}

/**
 * Validate an untrusted `attachments` body field: at most one image, a safe file name,
 * an allow-listed MIME type, and base64 whose decoded size stays under the cap.
 */
export function parseUploadAttachments(
  value: unknown,
): { error: string; items?: undefined } | { error: null; items: UploadedAttachment[] } {
  if (value === undefined || value === null) return { error: null, items: [] };
  if (!Array.isArray(value)) return { error: 'invalid "attachments"' };
  if (value.length > MAX_ATTACHMENTS) return { error: 'too many attachments' };
  const items: UploadedAttachment[] = [];
  for (const item of value) {
    if (!item || typeof item !== 'object' || Array.isArray(item)) return { error: 'invalid "attachments"' };
    const obj = item as Record<string, unknown>;
    if (typeof obj.mimeType !== 'string' || !(ATTACHMENT_MIMES as readonly string[]).includes(obj.mimeType)) {
      return { error: 'unsupported attachment type' };
    }
    if (typeof obj.name !== 'string' || !isSafeAttachmentName(obj.name) || obj.name.length > 120) {
      return { error: 'invalid attachment "name"' };
    }
    if (
      typeof obj.data !== 'string' ||
      obj.data.length === 0 ||
      obj.data.length % 4 !== 0 ||
      !BASE64_PATTERN.test(obj.data)
    ) {
      return { error: 'invalid attachment "data"' };
    }
    const data = Buffer.from(obj.data, 'base64');
    if (data.length === 0) return { error: 'invalid attachment "data"' };
    if (data.length > MAX_ATTACHMENT_BYTES) return { error: 'attachment too large' };
    items.push({ name: obj.name, mimeType: obj.mimeType, data });
  }
  return { error: null, items };
}

/** Read JPEG or PNG dimensions from the header without decoding pixels. */
export function imageDimensions(data: Buffer, mimeType: string): { width: number; height: number } | null {
  if (mimeType === 'image/png') {
    if (data.length < 24) return null;
    if (data.subarray(0, 8).toString('hex') !== '89504e470d0a1a0a') return null;
    if (data.subarray(12, 16).toString('ascii') !== 'IHDR') return null;
    const width = data.readUInt32BE(16);
    const height = data.readUInt32BE(20);
    return width > 0 && height > 0 ? { width, height } : null;
  }
  if (mimeType === 'image/jpeg') {
    if (data.length < 4 || data[0] !== 0xff || data[1] !== 0xd8) return null;
    let offset = 2;
    while (offset + 9 <= data.length) {
      if (data[offset] !== 0xff) return null;
      const marker = data[offset + 1]!;
      if (marker === 0xd8 || (marker >= 0xd0 && marker <= 0xd7) || marker === 0x01) {
        offset += 2;
        continue;
      }
      const length = data.readUInt16BE(offset + 2);
      if (length < 2) return null;
      // SOF0..SOF15 except DHT (C4), JPG (C8) and DAC (CC) carry the frame dimensions.
      if (marker >= 0xc0 && marker <= 0xcf && marker !== 0xc4 && marker !== 0xc8 && marker !== 0xcc) {
        if (offset + 9 > data.length) return null;
        const height = data.readUInt16BE(offset + 5);
        const width = data.readUInt16BE(offset + 7);
        return width > 0 && height > 0 ? { width, height } : null;
      }
      offset += 2 + length;
    }
    return null;
  }
  return null;
}

/**
 * Validate an uploaded image: the magic bytes and dimensions must match the declared
 * MIME type and both sides must stay within the cap (a header-only check — the host
 * does not decode the pixels; the app re-encodes captures before upload).
 */
export function validateUploadedImage(upload: UploadedAttachment): { width: number; height: number } | null {
  const dims = imageDimensions(upload.data, upload.mimeType);
  if (!dims) return null;
  if (dims.width > MAX_ATTACHMENT_DIMENSION || dims.height > MAX_ATTACHMENT_DIMENSION) return null;
  return dims;
}

/**
 * Locate a stored inbound attachment safely: the row content must declare the name with the
 * expected inbox localPath, the mime must be an allowed image type, and the file must be a
 * regular non-symlink file whose real path stays inside the session inbox.
 */
export function resolveInboundAttachment(
  inboxRoot: string,
  rowId: string,
  content: string,
  name: string,
): { mimeType: string; filePath: string } | null {
  if (!isSafeAttachmentName(name) || !isSafeAttachmentName(rowId)) return null;
  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(content) as Record<string, unknown>;
  } catch {
    return null;
  }
  const attachments = Array.isArray(parsed.attachments) ? (parsed.attachments as Array<Record<string, unknown>>) : [];
  const att = attachments.find((a) => a && a.name === name && typeof a.localPath === 'string');
  if (!att) return null;
  if (att.localPath !== `inbox/${rowId}/${name}`) return null;
  if (typeof att.mimeType !== 'string' || !(ATTACHMENT_MIMES as readonly string[]).includes(att.mimeType)) return null;
  const filePath = path.join(inboxRoot, rowId, name);
  try {
    if (!fs.lstatSync(path.join(inboxRoot, rowId)).isDirectory()) return null;
    if (!fs.lstatSync(filePath).isFile()) return null;
    const realRoot = fs.realpathSync(inboxRoot);
    const realFile = fs.realpathSync(filePath);
    if (!realFile.startsWith(realRoot + path.sep)) return null;
  } catch {
    return null;
  }
  return { mimeType: att.mimeType, filePath };
}

function extractText(message: OutboundMessage): string | null {
  const content = message.content as Record<string, unknown> | string | undefined;
  if (typeof content === 'string') return content;
  if (content && typeof content === 'object' && typeof content.text === 'string') return content.text;
  return null;
}

/** True for the container's ask_question card (delivered to the mobile channel as chat-sdk). */
function isQuestionMessage(message: OutboundMessage): boolean {
  let raw: unknown = message.content;
  if (typeof raw === 'string') {
    try {
      raw = JSON.parse(raw) as unknown;
    } catch {
      return false;
    }
  }
  if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return false;
  const obj = raw as Record<string, unknown>;
  return obj.type === 'ask_question' && typeof obj.questionId === 'string';
}

/** Merge inbound (user) and outbound (reply) rows into one seq-ordered page. */
export function mapEvents(
  inbound: InboundRow[],
  outbound: OutboundRow[],
  after: number,
  limit: number,
): { events: MobileEvent[]; nextCursor: number } {
  const events: MobileEvent[] = [];
  for (const row of inbound) {
    if (row.seq <= after) continue;
    const parsed = parseContent(row.content);
    if (!parsed) continue;
    events.push({
      seq: row.seq,
      type: 'user',
      text: parsed.text,
      timestamp: row.timestamp,
      ...(parsed.clientKey ? { client_key: parsed.clientKey } : {}),
      ...(parsed.reaction ? { reaction: parsed.reaction } : {}),
      ...(parsed.attachments ? { attachments: parsed.attachments } : {}),
    });
  }
  for (const row of outbound) {
    if (row.seq <= after) continue;
    // An ask_question card is an event of its own: the agent is blocked until the app
    // answers it (POST /webhook/mobile/answer). It has no `text` field, so parseContent
    // would drop it.
    const question = parseQuestion(row.content);
    if (question) {
      events.push({
        seq: row.seq,
        type: 'question',
        text: question.question,
        timestamp: row.timestamp,
        question_id: question.questionId,
        title: question.title,
        options: question.options,
      });
      continue;
    }
    // Another chat-sdk card type (not an ask_question) is not a reply, whatever its content
    // happens to carry.
    if (row.kind === 'chat-sdk') continue;
    const status = parseStatus(row.content);
    if (status) {
      events.push({ seq: row.seq, type: 'status', state: status.state, timestamp: row.timestamp });
      continue;
    }
    const parsed = parseContent(row.content);
    if (!parsed) continue;
    events.push({
      seq: row.seq,
      type: 'reply',
      text: parsed.text,
      timestamp: row.timestamp,
      ...(row.in_reply_to ? { reply_to: row.in_reply_to } : {}),
    });
  }
  events.sort((a, b) => a.seq - b.seq);
  const page = events.slice(0, limit);
  return { events: page, nextCursor: page.length > 0 ? page[page.length - 1]!.seq : after };
}

/**
 * The pending ask_question a card answers (the host's `pending_questions` row). Storage seam:
 * the default reads the host DB, tests inject a fake.
 */
export interface MobilePendingQuestion {
  channelType: string | null;
  platformId: string | null;
  options: MobileQuestionOption[];
}

export interface MobileQuestionLookup {
  find(questionId: string): MobilePendingQuestion | null;
}

/**
 * True when [id] names a pending approval of any kind (module approvals, sender approvals,
 * channel-registration approvals). Answers travel through the host's generic `onAction` path,
 * which also serves approval cards, so the answer route must refuse an id that an approval
 * handler could claim instead of the question.
 */
export function isApprovalId(db: Database.Database, id: string): boolean {
  const columns: Array<[string, string]> = [
    ['pending_approvals', 'approval_id'],
    ['pending_sender_approvals', 'id'],
    ['pending_channel_approvals', 'messaging_group_id'],
  ];
  for (const [table, column] of columns) {
    if (!hasTable(db, table)) continue;
    const row = db.prepare(`SELECT 1 AS x FROM ${table} WHERE ${column} = ? LIMIT 1`).get(id);
    if (row) return true;
  }
  return false;
}

export const defaultQuestionLookup: MobileQuestionLookup = {
  find(questionId) {
    try {
      const db = getDb();
      if (!hasTable(db, 'pending_questions')) return null;
      // An id that is an approval row must never be answered as a question (see isApprovalId).
      if (isApprovalId(db, questionId)) return null;
      const pq = getPendingQuestion(questionId);
      if (!pq) return null;
      return {
        channelType: pq.channel_type,
        platformId: pq.platform_id,
        options: pq.options.map((o) => ({ label: o.label, value: o.value })),
      };
    } catch {
      // An unreadable/missing host DB is "no such question", not a 500.
      return null;
    }
  },
};

/**
 * Stops the turn running for a session (POST /webhook/mobile/cancel). Storage seam: the
 * default kills the container and edits the session DBs; tests inject a fake.
 */
export interface MobileTurnControl {
  /** Cancel the running turn and record a `status` row; false when nothing was running. */
  cancel(session: Session, platformId: string): boolean;
}

export const defaultTurnControl: MobileTurnControl = {
  cancel(session, platformId) {
    if (!isContainerRunning(session.id)) return false;
    // Record the outcome first: without the status row the phone could never learn how the
    // turn ended, so a failed write cancels nothing. The row is a real outbound row so replay,
    // other devices and the cursor agree. No `text`: an older app skips it (parseContent finds
    // nothing to show). `writeOutboundDirect` is safe while the container is still alive
    // (DELETE journal + busy_timeout, and the host's seq stays out of the container's space).
    try {
      writeOutboundDirect(session.agent_group_id, session.id, {
        id: `cancel-${Date.now()}`,
        kind: 'chat',
        platformId,
        channelType: 'mobile',
        threadId: null,
        content: JSON.stringify({ type: 'status', state: 'cancelled' }),
      });
    } catch (err) {
      log.warn('mobile: could not record the cancelled status', { err: (err as Error).message });
      return false;
    }
    // Drop every pending input of this thread before the kill: the running turn's row may
    // still be `pending` (the container had not claimed it yet), and anything pending would
    // otherwise be picked up by the host sweep after the kill and re-run the stopped turn.
    try {
      const inDb = openInboundDb(session.agent_group_id, session.id);
      try {
        const dropped = failPendingMessages(inDb);
        if (dropped > 0) log.info('mobile: cancel dropped pending inputs', { sessionId: session.id, dropped });
      } finally {
        inDb.close();
      }
    } catch (err) {
      log.warn('mobile: could not drop the pending inputs for cancel', { err: (err as Error).message });
    }
    // Stop it. The orphan processing claim is cleared only after the container process is
    // actually gone (a read-write open of outbound.db is safe only then); the host sweep is the
    // backstop if the exit callback never runs.
    killContainer(session.id, 'mobile-cancel', () => {
      try {
        const outDb = openOutboundDbRw(session.agent_group_id, session.id);
        try {
          deleteOrphanProcessingClaims(outDb);
        } finally {
          outDb.close();
        }
      } catch (err) {
        log.warn('mobile: could not clear the orphan claim after cancel', { err: (err as Error).message });
      }
    });
    return true;
  },
};

/** One session of the mobile thread, as the app's session picker sees it. */
export interface MobileSessionSummary {
  id: string;
  createdAt: string;
  lastActive: string | null;
  active: boolean;
}

/** Storage seam — the default reads the real session DBs; tests inject a fake. */
export interface MobileStore {
  /** The platform's active session (creates none). */
  resolveSession(platformId: string): Session | undefined;

  /** Every session of the platform's messaging group, newest first (active first). */
  sessions(platformId: string): MobileSessionSummary[];

  /** One specific session of the platform's messaging group, active or closed. */
  sessionFor(platformId: string, sessionId: string): Session | undefined;

  /** Close the active session and start a fresh one; undefined when no agent is wired. */
  newSession(platformId: string): Session | undefined;

  findInboundByKey(session: Session, clientKey: string): { id: string; seq: number } | undefined;

  readEvents(session: Session, after: number, limit: number): { events: MobileEvent[]; nextCursor: number };

  currentMaxSeq(session: Session): number;

  maxReplySeq(session: Session): number;

  isIdle(session: Session): boolean;

  readAttachment(session: Session, seq: number, name: string): { mimeType: string; data: Buffer } | null;

  sessionState(session: Session): MobileSessionState;
}

/** Read-only snapshot behind GET /webhook/mobile/state (the app's state chip). */
export interface MobileSessionState {
  agent: string | null;
  provider: string | null;
  model: string | null;
  contextTokens: number | null;
  contextMax: number | null;
  container: string;
  lastActive: string | null;
}

/** The dashboard's context-window convention: input + cache reads/creates against 200k. */
const CONTEXT_MAX_TOKENS = 200_000;

interface SessionContext {
  model: string | null;
  tokens: number;
}

/**
 * The session's newest assistant turn, read from the Claude state directory the container
 * mounts (`.claude-shared/projects/<dir>/<continuation-id>.jsonl`). The continuation id is in
 * the session's outbound.db (`session_state`). Falls back to the agent group's newest
 * transcript when that file is missing (older sessions, provider without transcripts).
 */
function readSessionContext(session: Session, provider: string | null): SessionContext | null {
  try {
    const projects = path.join(DATA_DIR, 'v2-sessions', session.agent_group_id, '.claude-shared', 'projects');
    if (!fs.existsSync(projects)) return null;
    let continuation: string | undefined;
    try {
      const outDb = openOutboundDb(session.agent_group_id, session.id);
      try {
        if (hasTable(outDb, 'session_state')) {
          const rows = outDb.prepare('SELECT key, value FROM session_state').all() as Array<{
            key: string;
            value: string;
          }>;
          const wanted = provider ? `continuation:${provider.toLowerCase()}` : null;
          continuation =
            rows.find((r) => r.key === wanted)?.value ??
            rows.find((r) => r.key.startsWith('continuation:'))?.value ??
            rows.find((r) => r.key === 'sdk_session_id')?.value;
        }
      } finally {
        outDb.close();
      }
    } catch {
      // No outbound DB yet — the newest transcript is still a fair answer.
    }
    const files: string[] = [];
    const walk = (dir: string): void => {
      try {
        for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
          const full = path.join(dir, entry.name);
          if (entry.isDirectory()) walk(full);
          else if (entry.name.endsWith('.jsonl')) files.push(full);
        }
      } catch {
        /* skip unreadable dir */
      }
    };
    walk(projects);
    if (files.length === 0) return null;
    const matching = continuation ? files.find((f) => path.basename(f, '.jsonl') === continuation) : undefined;
    const file =
      matching ??
      files.sort((a, b) => {
        try {
          return fs.statSync(b).mtimeMs - fs.statSync(a).mtimeMs;
        } catch {
          return 0;
        }
      })[0];
    const lines = fs.readFileSync(file, 'utf-8').split('\n');
    for (let i = lines.length - 1; i >= 0; i--) {
      if (!lines[i].trim()) continue;
      try {
        const entry = JSON.parse(lines[i]) as {
          type?: string;
          message?: {
            model?: string;
            usage?: { input_tokens?: number; cache_read_input_tokens?: number; cache_creation_input_tokens?: number };
          };
        };
        if (entry.type !== 'assistant' || !entry.message?.usage) continue;
        const u = entry.message.usage;
        const tokens = (u.input_tokens || 0) + (u.cache_read_input_tokens || 0) + (u.cache_creation_input_tokens || 0);
        return { model: entry.message.model ?? null, tokens };
      } catch {
        /* skip malformed line */
      }
    }
    return null;
  } catch {
    return null;
  }
}

export const defaultMobileStore: MobileStore = {
  resolveSession(platformId) {
    const mg = getMessagingGroupByPlatform('mobile', platformId, 'mobile');
    if (!mg) return undefined;
    return findSession(mg.id, null);
  },

  sessions(platformId) {
    const mg = getMessagingGroupByPlatform('mobile', platformId, 'mobile');
    if (!mg) return [];
    return getSessionsByMessagingGroup(mg.id).map((s) => ({
      id: s.id,
      createdAt: s.created_at,
      lastActive: s.last_active,
      active: s.status === 'active',
    }));
  },

  sessionFor(platformId, sessionId) {
    const mg = getMessagingGroupByPlatform('mobile', platformId, 'mobile');
    if (!mg) return undefined;
    const session = getSession(sessionId);
    // Another chat's session is not this platform's to read or write.
    if (!session || session.messaging_group_id !== mg.id || session.thread_id !== null) return undefined;
    return session;
  },

  newSession(platformId) {
    const mg = getMessagingGroupByPlatform('mobile', platformId, 'mobile');
    if (!mg) return undefined;
    const wiring = getMessagingGroupAgents(mg.id)[0];
    if (!wiring) return undefined;
    return startNewSession(wiring.agent_group_id, mg.id);
  },

  findInboundByKey(session, clientKey) {
    const db = openInboundDb(session.agent_group_id, session.id);
    try {
      const row = db
        .prepare(
          `SELECT id, seq FROM messages_in
            WHERE kind = 'chat' AND json_extract(content, '$.idempotency_key') = ?
            ORDER BY seq ASC LIMIT 1`,
        )
        .get(clientKey) as { id: string; seq: number } | undefined;
      return row;
    } catch {
      // Older SQLite without JSON1, or malformed content — treat as not found.
      return undefined;
    } finally {
      db.close();
    }
  },

  readAttachment(session, seq, name) {
    const db = openInboundDb(session.agent_group_id, session.id);
    let row: { id: string; content: string } | undefined;
    try {
      row = db.prepare(`SELECT id, content FROM messages_in WHERE kind = 'chat' AND seq = ? LIMIT 1`).get(seq) as
        | { id: string; content: string }
        | undefined;
    } finally {
      db.close();
    }
    if (!row) return null;
    const inboxRoot = path.join(sessionDir(session.agent_group_id, session.id), 'inbox');
    const resolved = resolveInboundAttachment(inboxRoot, row.id, row.content, name);
    if (!resolved) return null;
    try {
      return { mimeType: resolved.mimeType, data: fs.readFileSync(resolved.filePath) };
    } catch {
      return null;
    }
  },

  readEvents(session, after, limit) {
    const inDb = openInboundDb(session.agent_group_id, session.id);
    const outDb = openOutboundDb(session.agent_group_id, session.id);
    try {
      const inbound = inDb
        .prepare(
          `SELECT id, seq, timestamp, content FROM messages_in WHERE kind = 'chat' AND seq > ? ORDER BY seq ASC LIMIT ?`,
        )
        .all(after, limit) as InboundRow[];
      // 'chat-sdk' rows are read for the ask_question cards only; mapEvents emits no reply for
      // any other chat-sdk row (kind is carried on the row for that decision).
      const outbound = outDb
        .prepare(
          `SELECT id, seq, in_reply_to, timestamp, content, kind FROM messages_out
            WHERE kind IN ('chat', 'chat-sdk') AND seq > ? ORDER BY seq ASC LIMIT ?`,
        )
        .all(after, limit) as OutboundRow[];
      return mapEvents(inbound, outbound, after, limit);
    } finally {
      inDb.close();
      outDb.close();
    }
  },

  currentMaxSeq(session) {
    const inDb = openInboundDb(session.agent_group_id, session.id);
    let inMax = 0;
    try {
      const row = inDb.prepare('SELECT COALESCE(MAX(seq), 0) AS max FROM messages_in').get() as { max: number };
      inMax = row.max;
    } finally {
      inDb.close();
    }
    const outDb = openOutboundDb(session.agent_group_id, session.id);
    try {
      const row = outDb.prepare('SELECT COALESCE(MAX(seq), 0) AS max FROM messages_out').get() as { max: number };
      return Math.max(inMax, row.max);
    } finally {
      outDb.close();
    }
  },

  maxReplySeq(session) {
    const outDb = openOutboundDb(session.agent_group_id, session.id);
    try {
      // Replies only: a question is pinged directly on delivery (see deliver), and counting its
      // seq here would advance the notifier's last-notified seq past a reply in the same turn.
      const rows = outDb
        .prepare(`SELECT seq, content FROM messages_out WHERE kind = 'chat' ORDER BY seq DESC LIMIT 20`)
        .all() as Array<{ seq: number; content: string }>;
      for (const row of rows) {
        // A status row is not a reply, even if a future state ever carries text.
        if (parseStatus(row.content)) continue;
        if (parseContent(row.content)) return row.seq;
      }
      return 0;
    } finally {
      outDb.close();
    }
  },

  isIdle(session) {
    try {
      const stat = fs.statSync(heartbeatPath(session.agent_group_id, session.id));
      return Date.now() - stat.mtimeMs > HEARTBEAT_FRESH_MS;
    } catch {
      // No heartbeat file: the container has never run or is stopped.
      return true;
    }
  },

  sessionState(session) {
    const agent = getAgentGroup(session.agent_group_id);
    const config = getContainerConfig(session.agent_group_id);
    const provider = config?.provider ?? null;
    const context = readSessionContext(session, provider);
    return {
      agent: config?.assistant_name ?? agent?.name ?? null,
      provider,
      model: context?.model ?? config?.model ?? null,
      contextTokens: context?.tokens ?? null,
      contextMax: context?.tokens != null ? CONTEXT_MAX_TOKENS : null,
      container: session.container_status,
      lastActive: session.last_active,
    };
  },
};

export interface NotifierDeps {
  maxReplySeq(): number;
  isIdle(): boolean;
  publishPing(): Promise<void>;
}

/**
 * One opaque ntfy ping per completed turn.
 *
 * `onDelivered` (the host delivered a chat reply) starts polling every
 * `intervalMs`. Once the agent's heartbeat is stale (turn finished) and the
 * newest reply seq exceeds the last notified one, it publishes a single ping
 * and stops. Multiple replies in one turn collapse into one ping.
 */
export class CompletionNotifier {
  private lastNotifiedSeq = 0;
  private timer: NodeJS.Timeout | null = null;

  constructor(
    private readonly deps: NotifierDeps,
    private readonly intervalMs = 2000,
    private readonly maxWaitMs = 15 * 60_000,
  ) {}

  onDelivered(): void {
    if (this.timer) return;
    const startedAt = Date.now();
    this.timer = setInterval(() => {
      if (this.check(startedAt)) this.stop();
    }, this.intervalMs);
    this.timer.unref?.();
  }

  /** One decision: true = stop watching, false = keep polling. Public for tests. */
  check(startedAt: number): boolean {
    let maxSeq: number;
    try {
      maxSeq = this.deps.maxReplySeq();
    } catch (err) {
      log.warn('mobile: could not read reply seq for notification', { err: (err as Error).message });
      return true;
    }
    if (maxSeq <= this.lastNotifiedSeq) return true;
    if (!this.deps.isIdle()) return Date.now() - startedAt > this.maxWaitMs;
    this.lastNotifiedSeq = maxSeq;
    void this.deps.publishPing().catch((err) => {
      log.warn('mobile: ntfy ping failed', { err: (err as Error).message });
    });
    return true;
  }

  stop(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }

  get notifiedSeq(): number {
    return this.lastNotifiedSeq;
  }
}

/** A persisted UnifiedPush registration: the opaque push address for this device. */
export interface PushRegistration {
  transport: 'unifiedpush';
  endpoint: string;
  updated_at: string;
}

export interface MobilePushConfig {
  /** Only this host may be registered (the ntfy server); undefined disables registration. */
  allowedHost: string | undefined;
  read(): PushRegistration | null;
  write(registration: PushRegistration | null): void;
}

/** The push host allow-list: explicit env override, else the host of MOBILE_NTFY_URL. */
export function allowedPushHost(env: Record<string, string>): string | undefined {
  const explicit = env.MOBILE_PUSH_ALLOWED_HOST?.trim().toLowerCase();
  if (explicit) return explicit;
  const base = env.MOBILE_NTFY_URL;
  if (!base) return undefined;
  try {
    return new URL(base).hostname.toLowerCase();
  } catch {
    return undefined;
  }
}

/** Returns an error string when the endpoint is not acceptable, null when it is valid. */
export function validatePushEndpoint(endpoint: unknown, allowedHost: string | undefined): string | null {
  if (typeof endpoint !== 'string' || endpoint.length === 0) return 'missing or invalid "endpoint"';
  if (endpoint.length > MAX_PUSH_ENDPOINT_LENGTH) return 'endpoint too long';
  let url: URL;
  try {
    url = new URL(endpoint);
  } catch {
    return 'endpoint is not a URL';
  }
  if (url.protocol !== 'https:') return 'endpoint must use https';
  if (!allowedHost) return 'push host allow-list is not configured';
  if (url.hostname.toLowerCase() !== allowedHost) return 'endpoint host is not allowed';
  if (url.port && url.port !== '443') return 'endpoint port is not allowed';
  if (url.username || url.password) return 'endpoint must not carry credentials';
  if (!url.pathname.startsWith(PUSH_PATH_PREFIX)) return 'endpoint is not a UnifiedPush topic';
  return null;
}

function pushFilePath(): string {
  return path.join(DATA_DIR, PUSH_FILE_NAME);
}

export function readPushRegistration(file: string = pushFilePath()): PushRegistration | null {
  try {
    const parsed = JSON.parse(fs.readFileSync(file, 'utf8')) as Partial<PushRegistration>;
    if (parsed.transport !== 'unifiedpush' || typeof parsed.endpoint !== 'string') return null;
    return { transport: 'unifiedpush', endpoint: parsed.endpoint, updated_at: parsed.updated_at ?? '' };
  } catch {
    return null;
  }
}

export function writePushRegistration(registration: PushRegistration | null, file: string = pushFilePath()): void {
  if (registration === null) {
    try {
      fs.unlinkSync(file);
    } catch {
      // Already absent.
    }
    return;
  }
  fs.mkdirSync(path.dirname(file), { recursive: true });
  const tmp = `${file}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(registration, null, 2), { mode: 0o600 });
  fs.chmodSync(tmp, 0o600);
  fs.renameSync(tmp, file);
}

/** Publish one opaque UnifiedPush message to the stored endpoint (ntfy topic with ?up=1). */
export async function publishUnifiedPush(fetchImpl: typeof fetch, endpoint: string, token?: string): Promise<void> {
  const headers: Record<string, string> = { 'Content-Type': 'text/plain' };
  if (token) headers.Authorization = `Bearer ${token}`;
  const res = await fetchImpl(endpoint, { method: 'POST', headers, body: PUSH_MESSAGE });
  if (!res.ok) throw new Error(`unifiedpush publish returned HTTP ${res.status}`);
}

/** Notification settings the authed app may read to prefill its Notifications card. */
export interface MobileNotifierConfig {
  server?: string;
  topic?: string;
  token?: string;
  username?: string;
}

/** Why the phone is being woken: a reply is ready, or the agent is waiting on a question. */
export type PingKind = 'reply' | 'question';

export interface MobileAdapterOptions {
  store?: MobileStore;
  publishPing?: (kind?: PingKind) => Promise<void>;
  notifyIntervalMs?: number;
  push?: MobilePushConfig;
  notifierConfig?: MobileNotifierConfig;
  questions?: MobileQuestionLookup;
  turns?: MobileTurnControl;
}

export function createAdapter(
  token: string,
  rawPlatformId: string,
  options: MobileAdapterOptions = {},
): ChannelAdapter {
  const platformId = namespacedPlatformId('mobile', rawPlatformId);
  const store = options.store ?? defaultMobileStore;
  const questions = options.questions ?? defaultQuestionLookup;
  const turns = options.turns ?? defaultTurnControl;
  let ready = false;
  let config: ChannelSetup | null = null;
  const recentKeys = new Map<string, { id: string; cursor: number }>();

  const notifier = options.publishPing
    ? new CompletionNotifier(
        {
          maxReplySeq: () => {
            const session = store.resolveSession(platformId);
            return session ? store.maxReplySeq(session) : 0;
          },
          isIdle: () => {
            const session = store.resolveSession(platformId);
            return session ? store.isIdle(session) : true;
          },
          publishPing: options.publishPing,
        },
        options.notifyIntervalMs ?? 2000,
      )
    : null;

  function respondJson(res: ServerResponse, status: number, body: unknown): void {
    res.writeHead(status, { 'Content-Type': 'application/json' });
    res.end(JSON.stringify(body));
  }

  function authorized(req: IncomingMessage): boolean {
    const auth = req.headers.authorization ?? '';
    const presented = auth.startsWith('Bearer ') ? auth.slice('Bearer '.length) : '';
    return presented.length > 0 && tokensMatch(presented, token);
  }

  function rememberKey(key: string, entry: { id: string; cursor: number }): void {
    if (recentKeys.size >= RECENT_KEYS_LIMIT) {
      const oldest = recentKeys.keys().next().value;
      if (oldest !== undefined) recentKeys.delete(oldest);
    }
    recentKeys.set(key, entry);
  }

  async function handlePostMessage(req: IncomingMessage, res: ServerResponse): Promise<void> {
    const declaredLength = Number(req.headers['content-length'] ?? '0');
    if (Number.isFinite(declaredLength) && declaredLength > MAX_ATTACHMENT_BODY_BYTES) {
      respondJson(res, 413, { error: 'payload too large' });
      return;
    }
    let body: Record<string, unknown>;
    let rawLength = 0;
    try {
      const raw = await readBody(req, MAX_ATTACHMENT_BODY_BYTES);
      rawLength = Buffer.byteLength(raw);
      const parsed = JSON.parse(raw) as unknown;
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        respondJson(res, 400, { error: 'invalid JSON body' });
        return;
      }
      body = parsed as Record<string, unknown>;
    } catch (err) {
      if (err instanceof Error && err.message === 'payload too large') {
        respondJson(res, 413, { error: 'payload too large' });
        return;
      }
      respondJson(res, 400, { error: 'invalid JSON body' });
      return;
    }

    const key = body.idempotency_key;
    const text = body.text;
    if (typeof key !== 'string' || key.length === 0 || key.length > MAX_IDEMPOTENCY_KEY_LENGTH) {
      respondJson(res, 400, { error: 'missing or invalid "idempotency_key"' });
      return;
    }
    const upload = parseUploadAttachments(body.attachments);
    if (upload.error !== null) {
      respondJson(res, 400, { error: upload.error });
      return;
    }
    if (typeof text !== 'string') {
      respondJson(res, 400, { error: 'missing "text"' });
      return;
    }
    if (text.trim().length === 0 && upload.items.length === 0) {
      respondJson(res, 400, { error: 'missing "text"' });
      return;
    }
    if (upload.items.length === 0 && rawLength > MAX_BODY_BYTES) {
      respondJson(res, 413, { error: 'payload too large' });
      return;
    }
    if (text.length > MAX_TEXT_LENGTH) {
      respondJson(res, 400, { error: 'text too long' });
      return;
    }
    const contentAttachments: Array<{ type: 'image'; name: string; mimeType: string; size: number; data: string }> = [];
    for (const item of upload.items) {
      if (!validateUploadedImage(item)) {
        respondJson(res, 400, { error: 'invalid image' });
        return;
      }
      contentAttachments.push({
        type: 'image',
        name: item.name,
        mimeType: item.mimeType,
        size: item.data.length,
        data: item.data.toString('base64'),
      });
    }
    // `session_id` pins the turn to one of this platform's sessions (the app's selected
    // session). Absent = the active session. A closed session refuses new turns (409): the
    // app shows its history read-only and starts a new session instead.
    let pinnedSession: Session | undefined;
    if (body.session_id !== undefined && body.session_id !== null) {
      const rawSession = body.session_id;
      if (typeof rawSession !== 'string' || rawSession.length === 0 || rawSession.length > MAX_SESSION_ID_LENGTH) {
        respondJson(res, 400, { error: 'invalid "session_id"' });
        return;
      }
      const found = store.sessionFor(platformId, rawSession);
      if (!found) {
        respondJson(res, 404, { error: 'unknown session' });
        return;
      }
      if (found.status !== 'active') {
        respondJson(res, 409, { error: 'session closed' });
        return;
      }
      pinnedSession = found;
    }
    let reaction: MobileReaction | undefined;
    if (body.reaction !== undefined && body.reaction !== null) {
      const parsedReaction = parseReaction(body.reaction);
      if (!parsedReaction) {
        respondJson(res, 400, { error: 'invalid "reaction"' });
        return;
      }
      reaction = parsedReaction;
    }

    const recent = recentKeys.get(key);
    if (recent) {
      respondJson(res, 202, { job_id: recent.id, cursor: recent.cursor });
      return;
    }

    const session = pinnedSession ?? store.resolveSession(platformId);
    if (session) {
      const existing = store.findInboundByKey(session, key);
      if (existing) {
        rememberKey(key, { id: existing.id, cursor: existing.seq });
        respondJson(res, 202, { job_id: existing.id, cursor: existing.seq });
        return;
      }
    }

    const cursor = session ? store.currentMaxSeq(session) : 0;
    const id = `mobile-${Date.now()}-${Math.random().toString(36).slice(2, 8)}`;
    rememberKey(key, { id, cursor });

    const setup = config;
    if (setup) {
      // Fire and forget: the 202 must not wait for routing or the agent turn.
      // If routing fails, release the idempotency reservation so a client retry
      // is not answered with a 202 for a turn that was never persisted.
      let inbound: void | Promise<void>;
      try {
        inbound = setup.onInbound(platformId, null, {
          id,
          kind: 'chat',
          timestamp: new Date().toISOString(),
          // Pin the routing to the session this turn was accepted for, so a session switch
          // between accept and route cannot deliver it into the wrong thread.
          ...(session ? { sessionId: session.id } : {}),
          content: {
            text,
            sender: 'app',
            senderId: platformId,
            idempotency_key: key,
            ...(reaction ? { reaction } : {}),
            ...(contentAttachments.length > 0 ? { attachments: contentAttachments } : {}),
          },
        });
      } catch (err) {
        recentKeys.delete(key);
        log.error('Mobile: onInbound threw', { err: (err as Error).message });
        respondJson(res, 500, { error: 'could not enqueue' });
        return;
      }
      Promise.resolve(inbound).catch((err) => {
        recentKeys.delete(key);
        log.error('Mobile: onInbound rejected', { err: (err as Error).message });
      });
    }
    respondJson(res, 202, { job_id: id, cursor });
  }

  /**
   * Resolve the session a request addresses. `?session=<id>` picks one of this platform's
   * sessions (404 when it is not one of them, closed ones included — history is readable);
   * absent means the active session (null when this platform has none yet).
   */
  function sessionFromQuery(url: URL, res: ServerResponse): Session | null | 'invalid' {
    const requested = url.searchParams.get('session');
    if (!requested) return store.resolveSession(platformId) ?? null;
    const session = store.sessionFor(platformId, requested);
    if (!session) {
      respondJson(res, 404, { error: 'unknown session' });
      return 'invalid';
    }
    return session;
  }

  function handleGetSessions(res: ServerResponse): void {
    const sessions = store.sessions(platformId).map((s) => ({
      id: s.id,
      created_at: s.createdAt,
      last_active: s.lastActive,
      active: s.active,
    }));
    respondJson(res, 200, { sessions });
  }

  /**
   * POST /webhook/mobile/sessions — start a fresh session (the app's New session): the active
   * session of this thread is closed and a new active one is created. 409 when no agent is
   * wired to the mobile messaging group yet.
   */
  function handlePostSessions(res: ServerResponse): void {
    const session = store.newSession(platformId);
    if (!session) {
      respondJson(res, 409, { error: 'no agent wired' });
      return;
    }
    log.info('Mobile channel: new session', { sessionId: session.id });
    respondJson(res, 201, {
      session: {
        id: session.id,
        created_at: session.created_at,
        last_active: session.last_active,
        active: true,
      },
    });
  }

  function handleGetEvents(url: URL, res: ServerResponse): void {
    const after = Number(url.searchParams.get('after') ?? '0');
    if (!Number.isInteger(after) || after < 0) {
      respondJson(res, 400, { error: 'invalid "after"' });
      return;
    }
    const rawLimit = Number(url.searchParams.get('limit') ?? '50');
    const limit = Number.isInteger(rawLimit) ? Math.min(Math.max(rawLimit, 1), 200) : 50;

    const session = sessionFromQuery(url, res);
    if (session === 'invalid') return;
    if (!session) {
      respondJson(res, 200, { events: [], next_cursor: after });
      return;
    }
    const page = store.readEvents(session, after, limit);
    respondJson(res, 200, { events: page.events, next_cursor: page.nextCursor });
  }

  async function handlePostPush(req: IncomingMessage, res: ServerResponse): Promise<void> {
    if (!options.push) {
      respondJson(res, 404, { error: 'not found' });
      return;
    }
    if (!options.push.allowedHost) {
      respondJson(res, 503, { error: 'push host allow-list is not configured' });
      return;
    }
    let body: Record<string, unknown>;
    try {
      const parsed = JSON.parse(await readBody(req, MAX_PUSH_BODY_BYTES)) as unknown;
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        respondJson(res, 400, { error: 'invalid JSON body' });
        return;
      }
      body = parsed as Record<string, unknown>;
    } catch (err) {
      if (err instanceof Error && err.message === 'payload too large') {
        respondJson(res, 413, { error: 'payload too large' });
        return;
      }
      respondJson(res, 400, { error: 'invalid JSON body' });
      return;
    }
    if (body.transport !== 'unifiedpush') {
      respondJson(res, 400, { error: 'unsupported "transport"' });
      return;
    }
    const invalid = validatePushEndpoint(body.endpoint, options.push.allowedHost);
    if (invalid) {
      respondJson(res, 400, { error: invalid });
      return;
    }
    try {
      options.push.write({
        transport: 'unifiedpush',
        endpoint: body.endpoint as string,
        updated_at: new Date().toISOString(),
      });
    } catch (err) {
      log.warn('mobile: could not store push registration', { err: (err as Error).message });
      respondJson(res, 500, { error: 'could not store registration' });
      return;
    }
    log.info('Mobile channel: UnifiedPush endpoint registered', {
      host: new URL(body.endpoint as string).hostname,
    });
    respondJson(res, 200, { ok: true, transport: 'unifiedpush' });
  }

  /**
   * GET /webhook/mobile/notifications — the ntfy server/topic/credentials the host is
   * configured with, so the app's Notifications card can show the current values instead of
   * asking the user to retype them. Bearer-authed like every other route; no reply content.
   */
  function handleGetNotifications(res: ServerResponse): void {
    const config = options.notifierConfig ?? {};
    const ntfy: Record<string, string> = {};
    if (config.server) ntfy.server = config.server;
    if (config.topic) ntfy.topic = config.topic;
    if (config.token) ntfy.token = config.token;
    if (config.username) ntfy.username = config.username;
    respondJson(res, 200, { ntfy });
  }

  /**
   * GET /webhook/mobile/state — read-only at-a-glance state for the app's state chip: the
   * agent, its provider and model, the context window of its last turn, the container status
   * and the last activity. All fields null when this platform has no session yet. `?session=`
   * reads the state of a specific session (the one the app is showing).
   */
  function handleGetState(url: URL, res: ServerResponse): void {
    const session = sessionFromQuery(url, res);
    if (session === 'invalid') return;
    if (!session) {
      respondJson(res, 200, {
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
      return;
    }
    const state = store.sessionState(session);
    const percent =
      state.contextTokens != null && state.contextMax
        ? Math.round((state.contextTokens / state.contextMax) * 100)
        : null;
    respondJson(res, 200, {
      session_id: session.id,
      agent: state.agent,
      provider: state.provider,
      model: state.model,
      context_tokens: state.contextTokens,
      context_max: state.contextMax,
      context_percent: percent,
      container: state.container,
      last_active: state.lastActive,
    });
  }

  /**
   * POST /webhook/mobile/cancel?session= — stop the turn that is running for this thread (or
   * the named session). No body: the adapter's own platform id is the whole request.
   * `cancelled: false` means nothing was running (the turn may already have finished); 404
   * means this platform has no session yet (or the named session is not one of its own).
   */
  function handlePostCancel(url: URL, res: ServerResponse): void {
    const session = sessionFromQuery(url, res);
    if (session === 'invalid') return;
    if (!session) {
      respondJson(res, 404, { error: 'not found' });
      return;
    }
    const cancelled = turns.cancel(session, platformId);
    log.info('Mobile channel: cancel', { cancelled });
    respondJson(res, 202, { cancelled });
  }

  function handleDeletePush(res: ServerResponse): void {
    if (!options.push) {
      respondJson(res, 404, { error: 'not found' });
      return;
    }
    options.push.write(null);
    respondJson(res, 200, { ok: true });
  }

  /**
   * POST /webhook/mobile/answer — the app's answer to an agent question (a `question` event):
   * `{ question_id, value }`. The question must be a pending ask_question of this channel and
   * the value one of its options; the host resolves it through the same onAction path the other
   * channels' buttons use (the agent's ask_user_question call returns and the container wakes).
   */
  async function handlePostAnswer(req: IncomingMessage, res: ServerResponse): Promise<void> {
    let body: Record<string, unknown>;
    try {
      const parsed = JSON.parse(await readBody(req, MAX_ANSWER_BODY_BYTES)) as unknown;
      if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
        respondJson(res, 400, { error: 'invalid JSON body' });
        return;
      }
      body = parsed as Record<string, unknown>;
    } catch (err) {
      if (err instanceof Error && err.message === 'payload too large') {
        respondJson(res, 413, { error: 'payload too large' });
        return;
      }
      respondJson(res, 400, { error: 'invalid JSON body' });
      return;
    }
    const questionId = body.question_id;
    const value = body.value;
    if (typeof questionId !== 'string' || questionId.length === 0 || questionId.length > MAX_QUESTION_ID_LENGTH) {
      respondJson(res, 400, { error: 'missing or invalid "question_id"' });
      return;
    }
    if (typeof value !== 'string' || value.length === 0 || value.length > MAX_QUESTION_VALUE_LENGTH) {
      respondJson(res, 400, { error: 'missing or invalid "value"' });
      return;
    }
    const pending = questions.find(questionId);
    // Another channel's question, an already-answered one and an unknown id look the same.
    if (!pending || pending.channelType !== 'mobile' || pending.platformId !== platformId) {
      respondJson(res, 404, { error: 'unknown question' });
      return;
    }
    if (!pending.options.some((o) => o.value === value)) {
      respondJson(res, 400, { error: 'not an option of this question' });
      return;
    }
    if (!config?.onAction) {
      respondJson(res, 503, { error: 'channel not ready' });
      return;
    }
    config.onAction(questionId, value, platformId);
    log.info('Mobile channel: question answered', { questionId });
    respondJson(res, 202, { ok: true });
  }

  /** GET /webhook/mobile/attachments?seq=<seq>&name=<file> — stream a stored inbox image. */
  function handleGetAttachment(url: URL, res: ServerResponse): void {
    const seq = Number(url.searchParams.get('seq') ?? '');
    const name = url.searchParams.get('name') ?? '';
    if (!Number.isInteger(seq) || seq <= 0 || !isSafeAttachmentName(name)) {
      respondJson(res, 400, { error: 'invalid "seq" or "name"' });
      return;
    }
    const session = sessionFromQuery(url, res);
    if (session === 'invalid') return;
    if (!session) {
      respondJson(res, 404, { error: 'not found' });
      return;
    }
    const attachment = store.readAttachment(session, seq, name);
    if (!attachment) {
      respondJson(res, 404, { error: 'not found' });
      return;
    }
    res.writeHead(200, {
      'Content-Type': attachment.mimeType,
      'Content-Length': attachment.data.length,
      'Cache-Control': 'private, max-age=3600',
    });
    res.end(attachment.data);
  }

  async function handleRequest(req: IncomingMessage, res: ServerResponse): Promise<void> {
    if (!authorized(req)) {
      log.warn('Mobile webhook: rejected request with bad/missing token', {
        hadAuthHeader: Boolean(req.headers.authorization),
        method: req.method,
      });
      respondJson(res, 401, { error: 'unauthorized' });
      return;
    }
    const url = new URL(req.url ?? '/', 'http://localhost');
    const sub = url.pathname.replace(/^\/webhook\/mobile\/?/, '');
    if (req.method === 'POST' && sub === 'messages') {
      await handlePostMessage(req, res);
      return;
    }
    if (req.method === 'GET' && sub === 'events') {
      handleGetEvents(url, res);
      return;
    }
    if (req.method === 'GET' && sub === 'attachments') {
      handleGetAttachment(url, res);
      return;
    }
    if (req.method === 'POST' && sub === 'answer') {
      await handlePostAnswer(req, res);
      return;
    }
    if (req.method === 'POST' && sub === 'cancel') {
      handlePostCancel(url, res);
      return;
    }
    if (req.method === 'GET' && sub === 'sessions') {
      handleGetSessions(res);
      return;
    }
    if (req.method === 'POST' && sub === 'sessions') {
      handlePostSessions(res);
      return;
    }
    if (req.method === 'GET' && sub === 'state') {
      handleGetState(url, res);
      return;
    }
    if (req.method === 'POST' && sub === 'push') {
      await handlePostPush(req, res);
      return;
    }
    if (req.method === 'DELETE' && sub === 'push') {
      handleDeletePush(res);
      return;
    }
    if (req.method === 'GET' && sub === 'notifications') {
      handleGetNotifications(res);
      return;
    }
    respondJson(res, 404, { error: 'not found' });
  }

  const adapter: ChannelAdapter = {
    name: 'mobile',
    channelType: 'mobile',
    supportsThreads: false,

    async setup(sessionSetup: ChannelSetup): Promise<void> {
      config = sessionSetup;
      registerWebhookHandler(WEBHOOK_PATH, handleRequest);
      ready = true;
      log.info('Mobile channel ready', { platformId, path: `/webhook/${WEBHOOK_PATH}` });
    },

    async teardown(): Promise<void> {
      ready = false;
      config = null;
      notifier?.stop();
    },

    isConnected(): boolean {
      return ready;
    },

    async deliver(deliverPlatformId, _threadId, message: OutboundMessage): Promise<string | undefined> {
      if (deliverPlatformId !== platformId) return undefined;
      // An ask_question card is not a completed turn — the agent is blocked on the answer —
      // so wake the phone at once rather than waiting for the heartbeat to go stale. The
      // app syncs, sees the `question` event and shows it with its answer buttons.
      if (isQuestionMessage(message)) {
        if (options.publishPing) {
          void options
            .publishPing('question')
            .catch((err) => log.warn('mobile: question ping failed', { err: (err as Error).message }));
        }
        return undefined;
      }
      if (message.kind !== 'chat') return undefined;
      if (extractText(message) === null) return undefined;
      notifier?.onDelivered();
      return undefined;
    },
  };

  return adapter;
}

/** Build the opaque ntfy publish call from env, or undefined when notifications are unconfigured. */
export function publishPingFromEnv(
  env: Record<string, string>,
  fetchImpl: typeof fetch = fetch,
): ((kind?: PingKind) => Promise<void>) | undefined {
  const url = env.MOBILE_NTFY_URL;
  const topic = env.MOBILE_NTFY_TOPIC;
  const token = env.MOBILE_NTFY_TOKEN;
  if (!url || !topic || !token) return undefined;
  const click = env.MOBILE_DEEP_LINK || 'nanoclawtalk://open';
  const assistant = env.ASSISTANT_NAME || 'NanoClaw';
  return async (kind: PingKind = 'reply') => {
    const res = await fetchImpl(url, {
      method: 'POST',
      headers: {
        Authorization: `Bearer ${token}`,
        'Content-Type': 'application/json',
      },
      body: JSON.stringify({
        topic,
        title: 'NanoClaw Talk',
        // Opaque on purpose: no reply content leaves the tailnet via ntfy. Only which of
        // the two things happened — a reply is ready, or the agent is waiting on a question.
        message:
          kind === 'question' ? `${assistant} asks a question — tap to open` : `${assistant} replied — tap to open`,
        click,
        tags: ['speech_balloon'],
      }),
    });
    if (!res.ok) throw new Error(`ntfy publish returned HTTP ${res.status}`);
  };
}

export interface CompletionPublisherOptions {
  fetchImpl?: typeof fetch;
  readRegistration?: () => PushRegistration | null;
}

/**
 * The one opaque notification per completed turn: publish to the stored UnifiedPush endpoint
 * when there is one, else (or on failure) fall back to the plain-topic ntfy ping.
 */
export function createCompletionPublisher(
  env: Record<string, string>,
  options: CompletionPublisherOptions = {},
): ((kind?: PingKind) => Promise<void>) | undefined {
  const fetchImpl = options.fetchImpl ?? fetch;
  const readRegistration = options.readRegistration ?? (() => readPushRegistration());
  const topicPing = publishPingFromEnv(env, fetchImpl);
  if (!topicPing && !readRegistration()) return undefined;
  const token = env.MOBILE_NTFY_TOKEN;
  return async (kind: PingKind = 'reply') => {
    const registration = readRegistration();
    if (registration) {
      try {
        await publishUnifiedPush(fetchImpl, registration.endpoint, token);
        return;
      } catch (err) {
        log.warn('mobile: UnifiedPush publish failed; falling back to topic ping', {
          err: (err as Error).message,
        });
        if (!topicPing) throw err;
      }
    }
    if (topicPing) await topicPing(kind);
  };
}

registerChannelAdapter('mobile', {
  factory: () => {
    const env = readEnvFile([...ENV_KEYS]);
    if (!env.MOBILE_AUTH_TOKEN) return null;
    return createAdapter(env.MOBILE_AUTH_TOKEN, env.MOBILE_PLATFORM_ID || 'niels-app', {
      publishPing: createCompletionPublisher(env),
      push: {
        allowedHost: allowedPushHost(env),
        read: () => readPushRegistration(),
        write: (registration) => writePushRegistration(registration),
      },
      notifierConfig: {
        server: env.MOBILE_NTFY_URL,
        topic: env.MOBILE_NTFY_TOPIC,
        token: env.MOBILE_NTFY_TOKEN,
        username: env.MOBILE_NTFY_USER,
      },
    });
  },
});
