# Architecture

> Status: **Slices 0–1 built** (foundations; async transport + text chat). Sections marked
> *(Slice 2)* describe the agreed design that is not in the code yet. Decisions and rejected
> alternatives are in [`decision-log.md`](decision-log.md).

## System shape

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
  token. `diagnostics/` renders the app/device facts and the share-sheet report. `ui/`
  holds the theme, root state switch and screens. `di/` is the Hilt composition root.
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

**Replay events** — `GET …/events?after=<cursor>&limit=50`

```json
{ "events": [
    { "seq": 2, "type": "user",  "text": "…", "timestamp": "…", "client_key": "<uuid>" },
    { "seq": 3, "type": "reply", "text": "Full markdown reply…", "timestamp": "…", "reply_to": "mobile-…:ag-…" }
  ],
  "next_cursor": 3 }
```

Events are the mobile thread's own rows across the session's `messages_in` (user, even seq)
and `messages_out` (reply, odd seq), merged by the monotonic session `seq`. A reply row
with no text (cards, edits, reactions) is skipped in v1. Replaying from cursor 0 **is** the
history sync — there is no separate history endpoint; the app pages until `next_cursor`
stops advancing and stores the cursor locally. The host's own ntfy ping is published when
the agent's heartbeat goes stale after a delivered reply: one opaque ping per completed
turn (`<assistant> replied — tap to open`, click URL `nanoclawtalk://open`).

The host-side routes are mounted on the existing webhook server (`WEBHOOK_PORT`, port 3000
on office-pc) under `/webhook/mobile/*`, and exposed tailnet-only by the existing
`tailscale serve` on office-pc as `https://office-pc.tail8ccade.ts.net/nanoclaw` (the
serve path prefix is stripped before proxying). The app's base URL is that prefix-included
URL.

## Client behaviour *(Slice 1–2)*

- **Outbound queue** — unsent/submitted turns persist in Room (`thread.db`: `pending_turns`,
  `messages`, `sync_state`); a `CoroutineWorker` retries with the same `idempotency_key`
  when connectivity returns; a failed turn stays visible with a Retry action.
- **Cursor sync** — the app stores `next_cursor`; on resume or notification tap it replays
  everything after it. Zero lost chunks, zero duplicate submissions.
- **Follow-ups while busy** — messages queue on the host; the input never locks. Progress is
  a silent "working…" line; only turn completion notifies (or speaks, when foregrounded).
- **Voice *(Slice 2)*** — tap-to-talk with voice-activity auto-stop. Microphone foreground
  service only while recording; `SpeechRecognizer.createOnDeviceSpeechRecognizer` (NL + EN);
  transcript is editable and goes into the chat. Replies are spoken via `TextToSpeech` with
  Markdown stripped, `AudioAttributes.USAGE_ASSISTANT`; a playback foreground service runs
  only while speaking. Nothing is held while waiting for the agent.
- **No push SDK in the app** — the ntfy app shows the notification; our app only handles the
  deep link (`nanoclawtalk://open`, `MainActivity` `singleTop` + VIEW intent filter) and
  replays the cursor on resume (`LifecycleResumeEffect` in the conversation screen).
- **HTTPS enforced by the platform** — `network_security_config.xml` disables cleartext
  except loopback; `usesCleartextTraffic="false"`.

## Utilities

- **Watching the host** — "Marvin is working…" is derived from the mobile channel's own
  job state (status events), not from the telemetry dashboard.
- **No approval surface** in v1: OneCLI approval prompts are handled on the host's other
  channels.

## Slices and gates

| Slice | Scope | Gate |
|---|---|---|
| **0 — Foundations** (built) | Scaffold, toolchain image, CI, release workflow, settings, diagnostics placeholder | CI green; signed APK on GitHub Releases installs and launches on the S24 |
| **1 — Transport + text chat** | `mobile` adapter + tailnet serve; Room queue, cursor sync, chat UI, retry, idempotency; ntfy user/topic/ACL + opaque publish; deep link | Mock endpoint sleeping 12 min, dropping TCP mid-flight, emitting a completion ping → zero duplicates, zero lost chunks; real text round trip; airplane-mode mid-turn resumes; notification tap lands on the reply; follow-up while busy queues |
| **2 — Voice** | Tap-to-talk + VAD auto-stop, mic FGS, NL+EN on-device STT, editable transcript, TTS, playback FGS, release engines after turn | Real NL and EN voice round trips on the S24; mic FGS ends on stop; nothing held while waiting; latency/memory captured in Diagnostics and accepted |
| **3 — Hardening → daily driver** | Airplane-mode and Wi-Fi↔5G toggles, force-stop mid-turn, 20 consecutive voice turns, reinstall restores history, 401/unreachable states | Two weeks daily driver with zero lost/duplicated turns; then retire the Tasker channel token |

## Trust boundaries

1. **Phone storage** — token sealed with a Keystore key; excluded from backup; never logged.
2. **Phone ↔ host** — Tailscale tailnet + HTTPS + bearer token. Nothing public.
3. **Host ↔ ntfy** — public HTTPS publish with a dedicated token; payload is opaque.
4. **Repo ↔ CI ↔ releases** — keystore only in GitHub Actions secrets, decoded to the
   runner temp dir for the build, deleted afterwards; APK signature verified before upload.
5. **Host filesystem / nanoclaw** — unchanged; the adapter uses the existing channel and
   session machinery rather than touching SQLite directly.
