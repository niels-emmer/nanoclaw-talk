# Architecture

> NanoClaw Talk 1.2 is a self-hosted Android client for a NanoClaw agent: async transport +
> chat, on-device voice, hardware-key push-to-talk, wake-and-speak, questions, stop/cancel,
> search, nudges, state chip, sessions, share sheet, notification reply, settings, one-tap
> reactions and photos. Forward-looking items live in [`ROADMAP.md`](ROADMAP.md); the
> device check is [`VERIFICATION.md`](VERIFICATION.md). Decisions and rejected alternatives
> are in [`decision-log.md`](decision-log.md); the visual system is in
> [`DESIGN.md`](DESIGN.md); threat models are in [`threat-models/`](threat-models/).

## System shape

Overview: [`diagrams/how-it-works.svg`](diagrams/how-it-works.svg) (generated — see
[`diagrams/README.md`](diagrams/README.md)). The block below is the finer-grained
component view.

```
┌───────────────────────── Phone: NanoClaw Talk ─────────────────────────┐
│  Compose UI                                                             │
│   conversation thread · settings · diagnostics                          │
│  ViewModels (Hilt)                                                      │
│   SettingsRepository ── DataStore + Keystore AES-GCM (token sealed)     │
│   ThreadRepository ── Room queue/cache + cursor sync + photo turn queue │
│   VoiceRecorder / VoiceSpeaker ── on-device STT + TextToSpeech          │
└───────────────┬───────────────────────────────────────┬─────────────────┘
                │ HTTPS: tailnet or public (bearer)     │ ntfy app (deep link)
                ▼                                       ▼
┌──── your host: nanoclaw fork ─────┐       ┌── your ntfy server ──────────┐
│ src/channels/mobile.ts            │       │ protected topic              │
│  POST …/messages → 202 + cursor   │       │ opaque ping only             │
│  GET  …/events?after=<cursor>     │       └──────────────────────────────┘
│  GET  …/attachments?seq=&name=    │
│   ↕ inbound.db / outbound.db      │
│  your agent group (session_mode:  │
│  shared)                          │
└───────────────────────────────────┘
```

### Components

- **App (`:app`)** — single module. `data/` holds `MobileApi`, the Room v5 database
  (`thread.db`: messages, pending turns, sync cursors per session), `ThreadRepository`
  (sync, cursor, outbox, photo queue), `Reactions`, `PhotoCompressor` and `AttachmentFiles`.
  `settings/` owns the two host URLs and the selected
  connection method, the sealed access token, the appearance/voice preferences and the
  notification (ntfy) settings
  (`SettingsRepository`, `NtfyApi`, `SettingsViewModel`/`SettingsScreen`). `diagnostics/` renders the app/device facts and the share-sheet report. `ui/` holds
  the root state switch, conversation screen and row/day helpers; `ui/theme` is the fixed
  "Technical" design system (slate/cyan palette, bundled Inter, monospace labels, 12 dp
  radii) and `ui/components` the shared component library. `di/` is the Hilt composition
  root.
- **Host channel adapter** — a native channel in the nanoclaw fork, built on the same
  `registerChannelAdapter` / `registerWebhookHandler` path as the existing `tasker`
  channel. It is wired to the agent's existing agent group with `session_mode: shared`:
  same memory, workspace and personality, its own thread. Exposed through the existing
  `tailscale serve` on the host (the default connection method), or optionally through a public
  HTTPS proxy host restricted by a path whitelist.
- **ntfy** — your own ntfy server. The host publishes an **opaque** ping when a turn
  completes, with the app's deep link as the click URL. A dedicated ntfy user owns the
  topic; anonymous access to it is denied.
- **The phone** — the ntfy Android app shows the notification. Tapping it opens NanoClaw
  Talk, which replays the event cursor over the selected connection method and renders (and
  speaks) the reply.
  The ntfy app also acts as the **UnifiedPush distributor**: the app registers, uploads
  its endpoint to the host and receives an opaque push (via the distributor's
  raise-to-foreground window) that wakes the app to sync and speak while the phone is
  locked.
- **PTT (`ptt/`)** — `PttActivity` + `PttViewModel` + `PttScreen`: the hardware-key/shortcut/
  deep-link entry point (`com.macjuu.nanoclawtalk.action.PTT`, `nanoclawtalk://ptt`, the
  **Talk** launcher alias, static `ptt` shortcut). Only the launcher-shaped entries (the
  Talk alias and the static `ptt` shortcut) auto-listen; `action.PTT` and the deep link wait
  in a *Tap to talk* state. Listen → VAD auto-stop → auto-send → finish, with `showWhenLocked` +
  `turnScreenOn=false`; leaving the overlay cancels. While listening, two small buttons
  beside Stop hand off without sending the transcript: keyboard opens `MainActivity` via
  `nanoclawtalk://open?act=compose` (composer focused, keyboard up) and camera via
  `?act=camera` (system camera → photo turn), handled by `DeepLinkBus` and the conversation
  screen (D34).
- **Push (`push/`)** — `PushManager` (UnifiedPush registration + endpoint upload + wake
  handler), `PushServiceImpl` (internal connector sink), `ReplyAnnouncer` (single
  `last_spoken_seq` owner), `ReplyNotifier` (opaque notification + Stop speaking action; the
  question notification with its answer buttons), `StopSpeechReceiver`, `AnswerReceiver`
  (an answer button → `ThreadRepository.answer`), `ReplyReceiver` (the notification's
  direct-reply text → `ThreadRepository.send`), `PushStateStore` (endpoint +
  last_spoken_seq), `PushDiagnostics`, `TapToPlaySignal`, `PushEndpointValidation`.

## Transport contract

All endpoints require `Authorization: Bearer <MOBILE_AUTH_TOKEN>` and HTTPS. The app reaches
them over one of two **connection methods**: Tailscale (the tailnet URL, default) or Public
HTTPS (the public URL, explicit opt-in — D21). The token is one env var on the host, separate
from the retired Tasker channel's.

**Submit an utterance** — `POST …/messages`

```json
{ "idempotency_key": "uuid-v4", "text": "…", "client_timestamp": "2026-12-27T07:53:00Z",
  "session_id": "sess-…" }
```

`session_id` is optional (D33): absent means the platform's active session. A closed session
answers `409` (history is read-only), an id that is not this thread's answers `404`.

→ `202 Accepted` in well under a second:

```json
{ "job_id": "…", "cursor": 142 }
```

Idempotent on `idempotency_key` — a retry with the same key never creates a second turn.
The handler writes to the session's inbound queue and returns; it never waits for the agent.

A **reaction** (D18) is the same turn plus an optional `reaction` object; the app always sends a
readable `text` for the agent and the host validates the object (one of the four fixed emoji,
positive integer target seq; anything else is a `400`):

```json
{ "idempotency_key": "uuid-v4",
  "text": "Reacted 👍 (good bot) to your message #142: \"…excerpt…\"",
  "client_timestamp": "2026-12-27T07:53:00Z",
  "reaction": { "emoji": "👍", "target_seq": 142 } }
```

`reaction` is optional and omitted for ordinary messages. The host stores it on the inbound
row and echoes it on the `user` event, so history replay reconstructs the reaction.

A **photo** (D19) is a turn with an optional single image attachment. `text` may be empty
only when an attachment is present; the body cap is 4 MiB with an attachment (64 KiB for
text-only bodies, 413 above). The host validates MIME (jpeg/png), base64, magic bytes and
header dimensions (≤ 4096 px a side; ≤ 2 MiB decoded), stages the bytes in the session inbox
and passes the agent `[image: name — saved to /workspace/inbox/…]`:

```json
{ "idempotency_key": "uuid-v4",
  "text": "what is this?",
  "client_timestamp": "2026-12-27T07:53:00Z",
  "attachments": [ { "name": "photo-<uuid>.jpg", "mimeType": "image/jpeg", "data": "<base64 JPEG>" } ] }
```

**Replay events** — `GET …/events?after=<cursor>&limit=50`

```json
{ "events": [
    { "seq": 2, "type": "user",  "text": "…", "timestamp": "…", "client_key": "<uuid>" },
    { "seq": 3, "type": "reply", "text": "Full markdown reply…", "timestamp": "…", "reply_to": "mobile-…:ag-…" },
    { "seq": 4, "type": "user",  "text": "Reacted ✅ (agree / confirm) to your message #3: \"…\"",
      "timestamp": "…", "reaction": { "emoji": "✅", "target_seq": 3 } },
    { "seq": 5, "type": "user",  "text": "", "timestamp": "…", "client_key": "<uuid>",
      "attachments": [ { "name": "photo-<uuid>.jpg", "mimeType": "image/jpeg" } ] }
  ],
  "next_cursor": 5 }
```

Events are the mobile thread's own rows across the session's `messages_in` (user, even seq)
and `messages_out` (reply, odd seq), merged by the monotonic session `seq`. `seq` is one
ordering shared by both tables: the host writes even rows and the container odd rows, and
each side allocates above the max over **both** (D22). An echo that lands below the client's
cursor is recovered by the app's replay-from-0 reconciliation. A reply row
with no text (cards, edits, reactions) is skipped. A `user` event carrying `reaction` is
cached as a reaction row, not rendered as a bubble; one carrying `attachments` is an image
bubble (an empty `text` is allowed) whose bytes the app fetches by event seq. Replaying from
cursor 0 **is** the
history sync — there is no separate history endpoint; the app pages until `next_cursor`
stops advancing and stores the cursor locally. The host's own ntfy ping is published when
the agent's heartbeat goes stale after a delivered reply: one opaque ping per completed
turn (`<assistant> replied — tap to open`, click URL `nanoclawtalk://open`).

A `question` event is the agent's `ask_user_question` card (a `messages_out` row the
container writes with kind `chat-sdk`), and the agent is blocked on its answer:

```json
{ "seq": 12, "type": "question", "text": "Which repo should I look at?", "timestamp": "…",
  "question_id": "msg-…", "title": "Pick a repo",
  "options": [ { "label": "Talk", "value": "Talk" }, { "label": "Other", "value": "other" } ] }
```

The host caps the options at four and normalises them (a bare string option uses the label as
its value); a card with no usable option produces no event. A delivered question pings the
phone at once — the agent is waiting, not finishing — with `<assistant> asks a question — tap
to open`. The app skips a `question` event with no usable id or options, still advancing the
cursor past it.

A `status` event records how a turn ended when it did not end in a reply — today only a
cancel the phone asked for (`{"seq": 14, "type": "status", "state": "cancelled",
"timestamp": "…"}`, no `text`). It is a real `messages_out` row (kind `chat`, written by the
host), so replay and a second device see it; an app that predates it skips the unknown type
and advances its cursor.

The host-side routes are mounted on the existing webhook server (`WEBHOOK_PORT`, default
3000) under `/webhook/mobile/*`. They are exposed two ways, and the app stores one base URL
per method:

- **Tailscale (default)** — the existing `tailscale serve` as
  `https://your-host.tailnet.ts.net/nanoclaw` (the serve path prefix is stripped before
  proxying). The app's base URL is that prefix-included URL.
- **Public HTTPS (opt-in)** — an nginx-proxy-manager proxy host (the reference host uses
  `https://marv1n.macjuu.com`) forwarding to the webhook server. Its NPM *Advanced* config
  carries a **path whitelist**: only `/webhook/mobile/` and `/webhook/github` proxy;
  any other path returns 404. New services on that hostname must be added there explicitly.
  The app's public base URL is that host root; HSTS is set on the vhost.

`HostSettings.activeBaseUrl` resolves the URL of the selected method; submit, sync,
attachments, push registration, the notifications prefill and the conversation host label all
use it. Both URLs are expected to reach the same host, so the shared cursor and idempotency
keys survive a method switch.

**Fetch an attachment** — `GET …/attachments?seq=<user event seq>&name=<file>`

Returns the stored image bytes with the stored `Content-Type` (`200`), `400` for an invalid
`seq`/`name`, `404` when the message or attachment is unknown (all after bearer auth). The
host refuses anything that is not a regular non-symlink file whose real path stays inside the
session inbox and whose MIME is an allowed image type.

**Answer a question** — `POST …/answer`

```json
{ "question_id": "msg-…", "value": "Talk" }
```

→ `202 { "ok": true }`. The host looks up the pending `ask_question` row, requires that it
belongs to this channel and this platform and that `value` is one of its stored option
values (`400` otherwise), then hands the answer to the same `onAction` path the chat-sdk
bridge uses for its buttons — the interactive module writes the `question_response` system
row into the session's inbound queue and wakes the container. `404` for an unknown,
already-answered or other-channel question; `400` for a malformed body; `401` without the
bearer token. A question answered on another channel (or timed out) answers `404` here, which
the app shows as a failed answer on the card.

**Stop the running turn** — `POST …/cancel` (no body)

→ `202 { "cancelled": true|false }`. The host requires this thread's session (`404`
otherwise) and a running container. It writes the `status` row (`state: "cancelled"`) first —
if that write fails nothing is cancelled (`cancelled: false`) — then marks every pending
`messages_in` row of the thread `failed` (the in-flight input may not be claimed yet, and a
pending row would let the sweep re-run the stopped turn), kills the container, and clears the
orphan `processing_ack` rows once the process is gone. `cancelled: false` means nothing was
running — the turn may already have finished. A follow-up queued while the turn ran is
dropped with it (the message stays in the thread, unanswered).

**Read the host state** — `GET …/state`

```json
{ "session_id": "…", "agent": "Marvin", "provider": "anthropic",
  "model": "claude-sonnet-4-5-20250929", "context_tokens": 24000, "context_max": 200000,
  "context_percent": 12, "container": "idle", "last_active": "2026-12-31T09:58:00.000Z" }
```

Read-only: every field is `null` when this platform has no session yet. Model and context
come from the newest assistant turn in the agent's Claude transcript, else the container
config's model. Nothing is written and nothing wakes the agent (D32).

**List sessions** — `GET …/sessions`

```json
{ "sessions": [ { "id": "sess-…", "created_at": "2026-12-31T10:00:00.000Z",
                  "last_active": null, "active": true },
                { "id": "sess-…", "created_at": "2026-12-27T09:00:00.000Z",
                  "last_active": "2026-12-30T08:00:00.000Z", "active": false } ] }
```

Newest first; exactly one session is `active` (D33). Sessions are the mobile thread's
sequential contexts — one messaging group, one active session, the rest closed history.

**Start a new session** — `POST …/sessions`

→ `201 { "session": { "id": "sess-…", "created_at": "…", "last_active": null, "active": true } }`
(`409 { "error": "no agent wired" }` when this thread has no agent yet).

The active session is closed (`status: closed`) and a fresh one is created with its own
session files; the closed one stays readable. A turn still running in it is not killed — its
reply lands in the closed history. `?session=<id>` on `GET …/events`, `GET …/attachments`,
`GET …/state` and `POST …/cancel` addresses one of the thread's sessions (`404` when it is
not one of them); absent means the active session.

## Client behaviour

- **Outbound queue** — unsent/submitted turns persist in Room (`thread.db`: `pending_turns`,
  `messages`, `sync_state`); a `CoroutineWorker` retries with the same `idempotency_key`
  when connectivity returns; a failed turn stays visible with a Retry action. A turn that was
  tried and could not reach the host stays `QUEUED` and reads `Queued — will retry` under the
  bubble (still "working"); only a permanent rejection is `FAILED` with Retry (D28).
- **Quick nudges (D29)** — with the composer empty, two `AssistChip`s above it (`status?`,
  `continue`) send that text as an ordinary turn through the normal outbox; a draft hides them.
- **Thread search (D30)** — the overflow menu's **Search** swaps the top bar for a search
  field and the list for the matches (`searchMessages` over the in-memory item list, newest
  first, notices and seq-less pending turns excluded). Tapping a result closes search and
  scrolls the thread to that message. No schema change, no server call.
- **State chip (D32)** — one muted monospace line under the top bar (`StateChip`):
  agent · model · `CTX n%` · relative last activity, loaded by `refreshHostState()` on each
  successful resume and hidden while searching or browsing sessions. Read-only: nothing on
  the chip changes host state.
- **Unread count (D31)** — `PushStateStore.last_seen_seq` advances when the conversation is
  on screen; the push wake hands `unreadReplyCount(replies, seen)` to `ReplyNotifier`, which
  sets the notification's number (launcher badge) and, above one, reads "%d new replies —
  tap to open".
- **Sessions (D33)** — the overflow's **Sessions** opens a panel of the host's sessions
  (`GET …/sessions`), the active one tagged `CURRENT`; tapping a row shows that session.
  The cache, the outbox and the cursor are scoped per session (Room v5: `sessionId` on
  `messages`, `pending_turns`, `sync_state`); every read route and the submit carry the
  session. The selected session is stored in DataStore (`selected_session`), null following
  the active one. A closed session opens read-only: the composer and nudges are replaced by
  an `Older session — history only` card with one action back to the current session.
  **New session** (`POST …/sessions`) makes a fresh active session the thread; **Compact
  context** sends the admin-gated `/compact` command as a normal turn to the active session.
  Turns always target the active session, whatever session is on screen; the push wake
  syncs the active session (`syncActive`) so a background notification still speaks replies.
  Rows cached before any session id was known live under the unscoped `''` key and are moved
  onto the active session id the first time the host lists it (`adoptUnscoped`).
- **Share sheet (D28)** — `MainActivity` accepts `ACTION_SEND` for `text/plain` and `image/*`:
  shared text lands in the composer (`ShareTarget`), a shared image is copied into the cache
  (≤ 20 MiB, refused above) and queued as a photo turn with the shared text as its caption.
  Both switch to the conversation; no other type is accepted.
- **Reactions (D18)** — long-pressing an agent bubble opens a reaction bar: the four fixed
  emoji (👍 good bot, 👎 bad bot, ✅ agree / confirm, ❓ I do not understand) plus Copy (all as
  TalkBack custom actions too). A tap queues a hidden user turn through the same pending-turn
  queue (readable text for the agent + `reaction: {emoji, target_seq}` on the wire) and shows
  the emoji as a small pill under the target bubble; a reaction event echoed by the host is
  stored as a reaction row in `messages` (reaction columns via `MIGRATION_1_2`) and rendered as the
  badge, never as a bubble. The newest reaction on a reply is the badge; the same emoji again
  is a no-op; a failed reaction gets an error-outlined badge that taps to retry; an echoed
  reaction keeps "working…" up until the agent's reply arrives. Everything lives in
  `Reactions.kt` (allowlist, meanings, text).
- **Stopping a turn (D27)** — while the thread is working, a **Stop** button sits beside the
  typing dots (it shows `Stopping…`, disabled, while the request is in flight). It posts
  `POST …/cancel` and the repository syncs, so a cancelled turn lands on a muted centred
  "Stopped by you" notice (`status` event; an unknown state reads "Turn ended") instead of
  waiting for a reply that will never come. A notice is not a pending turn and does not set
  the working indicator.
- **Questions (D26)** — a `question` event is a card in the conversation, not a bubble:
  title, question body and one button per option (at most four). Tapping an option posts
  `POST …/answer` and the card reports sending → sent, or not sent (tap again to retry,
  which re-enables every option). The choice is cached on the question row
  (`answeredValue`/`answerState`, Room v4 `MIGRATION_3_4`) so a replay after answering still
  shows it; the newest question with no answer is what the push path offers as notification
  actions. A question is not a pending turn and does not set the working indicator.
- **Photos (D19)** — the composer has a camera button that launches the system camera into a
  cache file through the unexported `FileProvider` (no `CAMERA` permission is declared).
  `AndroidPhotoCompressor` re-encodes the capture with `ImageDecoder` to a JPEG of at most
  1280 px on the long side (orientation applied, EXIF/GPS dropped). The JPEG is kept in
  app-private `files/images/` and queued as a pending turn (`imagePath`/`imageName`/`imageMime`,
  caption = the current draft, may be empty); `processPendingTurn` base64-uploads it as
  `attachments: [{name, mimeType, size, data}]`. Photo bubbles show the image above the caption:
  the local copy while sending; after sync the echoed `ChatImage.Remote` (own sent copy first,
  then a cache, then a bearer-authed `GET …/attachments?seq=&name=`), with a placeholder block
  while loading. Room v3 (`MIGRATION_2_3`) adds the attachment columns to `messages` and the
  image columns to `pending_turns`; a caption-less photo is an empty-text user event.
- **Cursor sync** — the app stores the last applied event seq (never `next_cursor` alone);
  on resume or notification tap it replays everything after it. Zero lost chunks, zero
  duplicate submissions. A `SUBMITTED` turn whose `client_key` echo sits below the cursor is
  reconciled by one bounded replay from 0 (D22).
- **Follow-ups while busy** — messages queue on the host; the input never locks. Progress is
  a silent "working…" line; only turn completion notifies (or speaks, when foregrounded).
- **Voice** — the composer has a **Talk** button (→ **Stop** while
  listening). It starts `SpeechRecognizer.createOnDeviceSpeechRecognizer` (API 31+; pre-flight
  `isOnDeviceRecognitionAvailable` on API 33+) with partial results: partials fill the composer
  live, the recognizer's own endpointing (VAD) stops on silence, a second tap finishes early.
  The final transcript stays editable and is only sent on Send. Language is the device locale.
  `RECORD_AUDIO` is requested on the first Talk tap.
  - **Foreground service** (`VoiceService`): `microphone` type only between start and the
    recognizer's result/error/cancel; `mediaPlayback` type only while an utterance speaks.
    Pausing the screen cancels listening and stops speech. Nothing is held while waiting for
    the agent.
  - **TTS** (`VoiceSpeaker`): system engine, English, `AudioAttributes.USAGE_ASSISTANT`, a
    250 ms lead-in silence, Markdown stripped to prose (`SpeechSanitizer`: code fences, tables
    and bare URLs omitted; links keep their text; markers removed) and chunked under 3 500
    characters. Auto-speak fires only for replies that arrive while the conversation is
    resumed; the first emission is a baseline, so opening the app never reads history aloud and
    replies that arrive while backgrounded stay silent (the notification covers those).
  - **Diagnostics** adds memory (used/max/heap class), on-device STT availability, last STT
    duration, last TTS start latency and the foreground-service state.
- **Notifications** — the ntfy app shows the plain-topic notification; the app also registers
  a UnifiedPush endpoint (connector 3.3.6) for wake-and-speak, and handles the deep link
  (`nanoclawtalk://open`, `MainActivity` `singleTop` + VIEW intent filter), replaying the
  cursor on resume (`LifecycleResumeEffect` in the conversation screen). The app's own
  notification is opaque for a reply (fixed text, Stop speaking plus a `RemoteInput` **Reply**
  action whose text `ReplyReceiver` sends as a normal turn — no Activity), but for a pending
  question it carries the question and one action per option, each a broadcast to the
  unexported `AnswerReceiver` — answering needs no Activity. It is `VISIBILITY_PRIVATE`: while
  the phone is locked the notification shows only a redacted "a question is waiting" version.
  The ntfy payload itself stays opaque.
- **HTTPS enforced by the platform** — `network_security_config.xml` disables cleartext
  except loopback; `usesCleartextTraffic="false"`.
- **UI** — fixed brand palette in light and dark (no dynamic colour),
  Inter (OFL) for Latin, monospace for labels/timestamps/code. Reply bubbles render GFM
  Markdown (multiplatform-markdown-renderer-m3 0.46.0) with copy-able code blocks.
  Conversation: top bar with host label + status pill (Set up/Offline/Working/Connected) +
  overflow menu, day separators/timestamps, typing-dots bubble, scroll-to-latest button,
  status cards, `imePadding()` composer with the voice orb. Settings: carded form with token
  show/hide, inline validation, Test connection (events endpoint), Save → conversation +
  snackbar. Diagnostics: App/Voice/Report cards built from one formatter, Copy + Share.
  A launch crash is recorded by `CrashRecorder` (uncaught-exception stack to
  `filesDir/crash/last-crash.txt`, `Downloads/nanoclawtalk-crash.txt` and a notification —
  the adb-free way to read it).
  Splash screen and adaptive icon use the brand mark; Roborazzi goldens in
  `app/src/test/screenshots/` are verified by the normal test gate.
- **Settings** — Connection card (connection method chips **Tailscale** / **Public HTTPS**
  with a URL field per method bound to the selected one — Tailscale URL, Public HTTPS URL — a
  note on the public path, sealed token, inline validation, Test = the selected method's events
  endpoint, Save → conversation + snackbar); Notifications card
  (ntfy server/topic/username/password/token, secrets Keystore-sealed, Test publishes one
  opaque notification through `NtfyApi` with bearer/Basic auth, Save, clear stored secret;
  prefilled from the host's `GET /webhook/mobile/notifications` — bearer-authed — without
  overwriting local values and kept across unrelated preference writes, token masked until
  Save);
  Voice card (`TtsProbe` lists installed engines, follows the system default synth unless the
  user picked an engine (`tts_engine` preference, applied by `VoiceSpeaker` with a one-shot
  fallback), reports engine status + English voice, speech-rate slider applied by
  `VoiceSpeaker`, Speak-replies policy — Always / Not in silent mode or DND / Never — read by
  `ReplyAnnouncer`, TTS engine picker — System default or an installed engine, persisted as
  `tts_engine` — system TTS settings shortcut); Appearance card (System / Light / Dark,
  persisted and applied in `MainActivity`); About card.

## Utilities

- **Watching the host** — the "working…" indicator is derived from the cached thread (a
  reply is awaited after a sent turn or a reaction), not from the telemetry dashboard.
- **Questions are the approval surface**: the agent's own `ask_user_question` cards reach the
  phone (card + notification), and any host process that sends an `ask_question` to the mobile
  channel becomes an answerable card here (D26). Other approval prompts still belong to the
  host's other channels.
- **Landing page** — `site/` is a static GitHub Pages page (no build step, no CDN) deployed by
  `.github/workflows/pages.yml` at <https://niels-emmer.github.io/nanoclaw-talk/>; its hero
  download button points at the latest GitHub release. README structure/link checks run in
  `.github/workflows/readme.yml` (`scripts/check-readme.sh`).

## Trust boundaries

1. **Phone storage** — token sealed with a Keystore key; excluded from backup; never logged.
2. **Phone ↔ host** — Tailscale tailnet + HTTPS + bearer token by default; optionally the
   public HTTPS hostname (path-whitelisted, HSTS, same bearer token) when the user opts in.
   See [`threat-models/public-https.md`](threat-models/public-https.md).
3. **Host ↔ ntfy** — public HTTPS publish with a dedicated token; payload is opaque.
4. **Repo ↔ CI ↔ releases** — keystore only in GitHub Actions secrets, decoded to the
   runner temp dir for the build, deleted afterwards; APK signature verified before upload.
5. **Host filesystem / nanoclaw** — unchanged; the adapter uses the existing channel and
   session machinery rather than touching SQLite directly.
6. **Push endpoint** — the UnifiedPush endpoint is a capability stored host-side
   in `data/mobile-push.json` (0600, host allow-listed to the ntfy server) and on the phone in
   a backup-excluded DataStore; it never appears in logs, Diagnostics or the share report.
   The push payload stays opaque (`reply`); content is always fetched over the API of the
   selected connection method.
7. **Photos** — a photo the user sends travels phone → host session inbox (≤ 2 MiB,
   jpeg/png, validated headers) and is handed to the agent's model provider as vision input;
   the image stays in the session inbox on the host. The app re-encodes captures on device, so
   camera EXIF/GPS never leaves the phone.
