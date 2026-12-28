# Architecture

> Status: **all feature work through v0.7.0 is built** — foundations, async transport + text
> chat, voice, UI/design overhaul, hardware-key PTT + wake-and-speak, the settings polish
> (ntfy prefill + test publish, voice controls incl. TTS engine picker, theme switcher) and
> message reactions (D18). The
> only open work item is the Slice 3 manual daily-driver soak
> ([`hardening-checklist.md`](hardening-checklist.md)). Decisions and rejected alternatives
> are in [`decision-log.md`](decision-log.md); the visual system is described in
> [`DESIGN.md`](DESIGN.md).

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
│   [Slice 1] ThreadRepository ── Room queue/cache + cursor sync         │
│  [Slice 2] VoiceController ── on-device SpeechRecognizer + TextToSpeech│
└───────────────┬───────────────────────────────────────┬─────────────────┘
                │ HTTPS over Tailscale (bearer token)   │ ntfy app (deep link)
                ▼                                       ▼
┌──── office-pc: nanoclaw fork ────┐        ┌── homeserver: ntfy ─────────┐
│ src/channels/mobile.ts  (Slice 1)│        │ https://ntfy.macjuu.com     │
│  POST …/messages → 202 + cursor  │        │ protected random topic      │
│  GET  …/events?after=<cursor>    │        │ opaque ping only            │
│  GET  …/history (paginated)      │        └─────────────────────────────┘
│   ↕ inbound.db / outbound.db     │
│  agent group "Marvin"            │
└──────────────────────────────────┘
```

### Components

- **App (`:app`)** — single module. `settings/` owns the host URL and the sealed access
  token plus the appearance/voice preferences and the notification (ntfy) settings
  (`SettingsRepository`, `NtfyApi`, `SettingsViewModel`/`SettingsScreen`). `diagnostics/` renders the app/device facts and the share-sheet report. `ui/` holds
  the root state switch, conversation screen and row/day helpers; `ui/theme` is the fixed
  "Technical" design system (slate/cyan palette, bundled Inter, monospace labels, 12 dp
  radii) and `ui/components` the shared component library. `di/` is the Hilt composition
  root.
- **Host channel adapter *(Slice 1)*** — a new native channel in the nanoclaw fork, built
  on the same `registerChannelAdapter` / `registerWebhookHandler` path as the existing
  `tasker` channel. It is wired to the agent's existing agent group with
  `session_mode: shared`: same memory, workspace and personality, its own thread.
  Exposed tailnet-only through the existing `tailscale serve` on office-pc.
- **ntfy *(Slice 1)*** — self-hosted at `https://ntfy.macjuu.com`. The host publishes an
  **opaque** ping when a turn completes, with the app's deep link as the click URL. A
  dedicated ntfy user owns the topic; anonymous access to it is denied.
- **The phone** — the ntfy Android app shows the notification. Tapping it opens NanoClaw
  Talk, which replays the event cursor over Tailscale and renders (and speaks) the reply.
  *(Slice 5)* the ntfy app also acts as the **UnifiedPush distributor**: the app registers,
  uploads its endpoint to the host and receives an opaque push (via the distributor's
  raise-to-foreground window) that wakes the app to sync and speak while the phone is locked.
- **PTT (`ptt/`)** — `PttActivity` + `PttViewModel` + `PttScreen`: the hardware-key/shortcut/
  deep-link entry point (`com.macjuu.nanoclawtalk.action.PTT`, `nanoclawtalk://ptt`, the
  **Talk** launcher alias, static `ptt` shortcut). Listen → VAD auto-stop → auto-send → finish,
  with `showWhenLocked` + `turnScreenOn=false`.
- **Push (`push/`)** — `PushManager` (UnifiedPush registration + endpoint upload + wake
  handler), `PushServiceImpl` (internal connector sink), `ReplyAnnouncer` (single
  `last_spoken_seq` owner), `ReplyNotifier` (opaque notification + Stop speaking action),
  `StopSpeechReceiver`, `PushStateStore` (endpoint + last_spoken_seq), `PushDiagnostics`,
  `TapToPlaySignal`, `PushEndpointValidation`.

## Agreed transport contract *(Slice 1)*

All endpoints require `Authorization: Bearer <MOBILE_AUTH_TOKEN>` and HTTPS (tailnet).
The token is a separate env var on the host from `TASKER_WEBHOOK_TOKEN`.

**Submit an utterance** — `POST …/messages`

```json
{ "idempotency_key": "uuid-v4", "text": "…", "client_timestamp": "2026-12-27T07:53:00Z" }
```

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
and `messages_out` (reply, odd seq), merged by the monotonic session `seq`. A reply row
with no text (cards, edits, reactions) is skipped in v1. A `user` event carrying `reaction` is
cached as a reaction row, not rendered as a bubble; one carrying `attachments` is an image
bubble (an empty `text` is allowed) whose bytes the app fetches by event seq. Replaying from
cursor 0 **is** the
history sync — there is no separate history endpoint; the app pages until `next_cursor`
stops advancing and stores the cursor locally. The host's own ntfy ping is published when
the agent's heartbeat goes stale after a delivered reply: one opaque ping per completed
turn (`<assistant> replied — tap to open`, click URL `nanoclawtalk://open`).

The host-side routes are mounted on the existing webhook server (`WEBHOOK_PORT`, port 3000
on office-pc) under `/webhook/mobile/*`, and exposed tailnet-only by the existing
`tailscale serve` on office-pc as `https://office-pc.tail8ccade.ts.net/nanoclaw` (the
serve path prefix is stripped before proxying). The app's base URL is that prefix-included
URL.

**Fetch an attachment** — `GET …/attachments?seq=<user event seq>&name=<file>`

Returns the stored image bytes with the stored `Content-Type` (`200`), `400` for an invalid
`seq`/`name`, `404` when the message or attachment is unknown (all after bearer auth). The
host refuses anything that is not a regular non-symlink file whose real path stays inside the
session inbox and whose MIME is an allowed image type.

## Client behaviour *(Slice 1–2)*

- **Outbound queue** — unsent/submitted turns persist in Room (`thread.db`: `pending_turns`,
  `messages`, `sync_state`); a `CoroutineWorker` retries with the same `idempotency_key`
  when connectivity returns; a failed turn stays visible with a Retry action.
- **Reactions (D18)** — long-pressing an agent bubble opens a reaction bar: the four fixed
  emoji (👍 good bot, 👎 bad bot, ✅ agree / confirm, ❓ I do not understand) plus Copy (all as
  TalkBack custom actions too). A tap queues a hidden user turn through the same pending-turn
  queue (readable text for the agent + `reaction: {emoji, target_seq}` on the wire) and shows
  the emoji as a small pill under the target bubble; a reaction event echoed by the host is
  stored as a reaction row in `messages` (v2 columns via `MIGRATION_1_2`) and rendered as the
  badge, never as a bubble. The newest reaction on a reply is the badge; the same emoji again
  is a no-op; a failed reaction gets an error-outlined badge that taps to retry; an echoed
  reaction keeps "working…" up until Marvin's reply arrives. Everything lives in
  `Reactions.kt` (allowlist, meanings, text).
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
- **Cursor sync** — the app stores `next_cursor`; on resume or notification tap it replays
  everything after it. Zero lost chunks, zero duplicate submissions.
- **Follow-ups while busy** — messages queue on the host; the input never locks. Progress is
  a silent "working…" line; only turn completion notifies (or speaks, when foregrounded).
- **Voice (Slice 2, built)** — the composer has a **Talk** button (→ **Stop** while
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
- **No push SDK in the app** — the ntfy app shows the notification; our app only handles the
  deep link (`nanoclawtalk://open`, `MainActivity` `singleTop` + VIEW intent filter) and
  replays the cursor on resume (`LifecycleResumeEffect` in the conversation screen).
- **HTTPS enforced by the platform** — `network_security_config.xml` disables cleartext
  except loopback; `usesCleartextTraffic="false"`.
- **UI (Slice 4, built)** — fixed brand palette in light and dark (no dynamic colour),
  Inter (OFL) for Latin, monospace for labels/timestamps/code. Reply bubbles render GFM
  Markdown (multiplatform-markdown-renderer-m3 0.46.0) with copy-able code blocks.
  Conversation: top bar with host label + status pill (Set up/Offline/Working/Connected) +
  overflow menu, day separators/timestamps, typing-dots bubble, scroll-to-latest button,
  status cards, `imePadding()` composer with the voice orb. Settings: carded form with token
  show/hide, inline validation, Test connection (events endpoint), Save → conversation +
  snackbar. Diagnostics: App/Voice/Report cards built from one formatter, Copy + Share.
  Splash screen and adaptive icon use the brand mark; Roborazzi goldens in
  `app/src/test/screenshots/` are verified by the normal test gate.
- **Settings (v0.6.x)** — Connection card (host URL + sealed token, inline
  validation, Test = events endpoint, Save → conversation + snackbar); Notifications card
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

- **Watching the host** — "Marvin is working…" is derived from the mobile channel's own
  job state (status events), not from the telemetry dashboard.
- **No approval surface** in v1: OneCLI approval prompts are handled on the host's other
  channels.
- **Landing page** — `site/` is a static GitHub Pages page (no build step, no CDN) deployed by
  `.github/workflows/pages.yml` at <https://niels-emmer.github.io/nanoclaw-talk/>; its hero
  download button points at the latest GitHub release. README structure/link checks run in
  `.github/workflows/readme.yml` (`scripts/check-readme.sh`).

## Slices and gates

| Slice | Scope | Gate |
|---|---|---|
| **0 — Foundations** (built) | Scaffold, toolchain image, CI, release workflow, settings, diagnostics placeholder | CI green; signed APK on GitHub Releases installs and launches on the S24 |
| **1 — Transport + text chat** (built) | `mobile` adapter + tailnet serve; Room queue, cursor sync, chat UI, retry, idempotency; ntfy user/topic/ACL + opaque publish; deep link | Mock endpoint sleeping 12 min, dropping TCP mid-flight, emitting a completion ping → zero duplicates, zero lost chunks; real text round trip; airplane-mode mid-turn resumes; notification tap lands on the reply; follow-up while busy queues |
| **2 — Voice** (built) | Tap-to-talk + VAD auto-stop, mic FGS, on-device STT, editable transcript, TTS, playback FGS, release engines after turn | Real NL and EN voice round trips on the S24; mic FGS ends on stop; nothing held while waiting; latency/memory captured in Diagnostics and accepted |
| **3 — Hardening → daily driver** | Airplane-mode and Wi-Fi↔5G toggles, force-stop mid-turn, 20 consecutive voice turns, reinstall restores history, 401/unreachable states | Two weeks daily driver with zero lost/duplicated turns; then retire the Tasker channel token |
| **4 — UI/design overhaul** (built) | "Technical" design system, component library, screen rebuilds, splash/icon, a11y/i18n, Roborazzi goldens | Gate green with screenshot verify; S24 looks designed; v0.4.0 |
| **5 — PTT + wake-and-speak** (built) | PTT activity + alias/shortcut/deep link; UnifiedPush via ntfy; single `ReplyAnnouncer`; host push route + publisher fallback; threat model | S24: hardware trigger → PTT → auto-send; locked phone reply spoken with no touch; no double-speak; silent/DND silent; tap-to-play; v0.5.0 |
| **6 — Settings polish** (built) | Notifications card with host-prefilled ntfy settings and test publish; Voice card (TTS status, engine picker, speech rate, speak policy, system TTS settings); Appearance theme switcher; host notifications config route | Gate green with 22 goldens verified; S24 checks; v0.6.0–v0.6.4 |
| **7 — Message reactions** (built) | Long-press reaction bar on agent bubbles (👍 👎 ✅ ❓ + Copy), hidden reaction turns with a readable text for the agent, `reaction` {emoji, target_seq} on the wire echoed by the host, badge pill under the target reply, Room v2 migration; host `mobile.ts` parse/validate/echo + tests | Gate green with 23 goldens verified; host tests + tsc/eslint clean; v0.6.5; S24 round trip verified |
| **8 — Photos / vision** (built) | Composer camera button (system camera + FileProvider, no CAMERA permission), on-device JPEG compress (≤ 1280 px, EXIF stripped), `attachments` upload + echo, `GET /attachments` history fetch, Room v3 migration; host `mobile.ts` validation + inbox staging, `OPENCODE_MODEL_INPUT_MODALITIES=image` for Marvin | Gate green with goldens verified; host tests + live round trip (Marvin described a probe image); v0.7.0; S24 photo round trip to check |

## Trust boundaries

1. **Phone storage** — token sealed with a Keystore key; excluded from backup; never logged.
2. **Phone ↔ host** — Tailscale tailnet + HTTPS + bearer token. Nothing public.
3. **Host ↔ ntfy** — public HTTPS publish with a dedicated token; payload is opaque.
4. **Repo ↔ CI ↔ releases** — keystore only in GitHub Actions secrets, decoded to the
   runner temp dir for the build, deleted afterwards; APK signature verified before upload.
5. **Host filesystem / nanoclaw** — unchanged; the adapter uses the existing channel and
   session machinery rather than touching SQLite directly.
6. **Push endpoint *(Slice 5)*** — the UnifiedPush endpoint is a capability stored host-side
   in `data/mobile-push.json` (0600, host allow-listed to the ntfy server) and on the phone in
   a backup-excluded DataStore; it never appears in logs, Diagnostics or the share report.
   The push payload stays opaque (`reply`); content is always fetched over the tailnet API.
7. **Photos *(D19)*** — a photo the user sends travels phone → host session inbox (≤ 2 MiB,
   jpeg/png, validated headers) and is handed to the agent's model provider as vision input;
   the image stays in the session inbox on the host. The app re-encodes captures on device, so
   camera EXIF/GPS never leaves the phone.
