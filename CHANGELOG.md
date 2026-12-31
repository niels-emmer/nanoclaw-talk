# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- **Self-contained host side.** `host/nanoclaw/` now vendors the `mobile` channel adapter
  (`mobile.ts`) and its tests plus `core.patch` (the generic NanoClaw seams: `sessionId`
  pin, `startNewSession`, `getSessionsByMessagingGroup`, host seq fix,
  `failPendingMessages`, `WEBHOOK_HOST`/`WEBHOOK_PORT`, barrel import);
  `host/install-mobile.sh` applies them to a clean NanoClaw v2.1.x checkout (upstream
  commit `b28c9179`, package 2.1.25) with no fork branch or network fetch.
  `host/wire-mobile.sh` + `host/ORCHESTRATOR_PROMPT.md` cover DB wiring and env. Newer
  upstream NanoClaw (2.2+/2026.12 async DB/mailbox) still needs a port; the installer
  refuses it rather than half-applying.

## [1.3.1] — 2026-12-31

### Added

- **Host-side wiring script + orchestrator prompt.** `host/wire-mobile.sh` registers the
  mobile channel on a NanoClaw host idempotently (backup, messaging group, shared wiring,
  agent destination, member and scoped admin role for `/compact`, integrity check), and
  `host/ORCHESTRATOR_PROMPT.md` is a copy-paste prompt for the agent on the host to install
  the adapter, set env vars, run the script, restart and verify. `docs/DEPLOYMENT.md`
  documents `WEBHOOK_HOST`/`WEBHOOK_PORT`, the extra rows and the automated path.

### Fixed

- **Keyboard no longer lifts the conversation twice.** `MainActivity` now declares
  `windowSoftInputMode="adjustResize"`; the default pan moved the whole window up while
  `imePadding()` also padded the column, pushing the top bar off screen and leaving a blank
  gap between the composer and the keyboard.

## [1.3.0] — 2026-12-31

### Added

- **Speak, type or shoot from the Talk overlay.** Beside **Stop**, two small buttons hand off
  from push-to-talk: the keyboard opens the app on the conversation with the composer focused
  and the keyboard up; the camera opens the system camera and sends the capture as a photo
  turn (D34).

### Changed

- **Refreshed app icon.** Shorter `//` strokes on a lighter teal-slate `#15323D` tile (also
  the Talk shortcut icon).
- **README and docs accuracy pass.** The README leads with the why/who intro above a
  light/dark screenshot row, keeps ten shorter feature bullets and drops its Screenshots
  section; the golden count, "1.0" framing, tailnet-only and static-shortcut claims and the
  missing endpoint/component entries in the linked docs are corrected.

## [1.2.0] — 2026-12-31

### Added

- **Sessions.** The overflow menu gains **Sessions** (a panel of the host's sessions, the
  active one tagged `CURRENT`), **New session** (starts a fresh agent context — the old
  thread stays readable) and **Compact context** (sends the admin-gated `/compact` command).
  The cache, outbox and cursor are scoped per session (Room v5), every request carries the
  session, older sessions open read-only, and a turn the host refuses because its session
  closed reads `Session ended.` (D33).
- **State chip.** A quiet monospace line under the top bar shows the agent, the model (without
  the date suffix), the context window in use (`CTX 12%`) and how long ago the host was last
  active. Loaded from the read-only `GET /webhook/mobile/state` on each successful resume;
  hidden while searching (D32).
- **Unread count on the notification.** The push-wake reply notification carries the number of
  replies that arrived since the thread was last on screen — as its badge number and, above
  one, as `N new replies — tap to open` (D31).
- **Thread search.** The overflow menu gains **Search**: the top bar becomes a field and the
  thread list becomes the matches (newest first); tapping a result closes search and scrolls
  the conversation to that message. Matching runs over the cached thread in memory — no
  schema change, works offline (D30).
- **Quick nudges.** With the composer empty, two chips — `status?` and `continue` — sit above
  it and send that text in one tap (D29).
- **Share to NanoClaw Talk.** The app is now a share-sheet target for text and images: shared
  text (or a link) lands in the composer, a shared image is queued as a photo turn (≤ 20 MiB
  share, re-encoded on device) with the shared text as its caption (D28).
- **Reply from the notification.** The new-reply notification carries a direct-reply field;
  the typed text goes through the same outbox as the composer, without opening the app (D28).
- **Queued is visible.** A turn that could not reach the host now reads `Queued — will retry`
  under the bubble and keeps the thread working, instead of looking like a send in progress;
  only a permanent rejection shows `Not sent.` with Retry (D28).
- **Stop a running turn.** While the agent works, the typing indicator now carries a **Stop**
  button. It posts `POST /webhook/mobile/cancel`; the host drops the claimed input, stops
  the container and records a `status` event, so the thread ends on a "Stopped by you"
  notice instead of waiting for a reply that will never come. A `status` event is a real
  row, so replay and a second device agree; an older app skips it (D27).
- **Agent questions.** When the agent stops to ask something (its `ask_user_question` card),
  the phone gets a `question` event: a card in the conversation with up to four option
  buttons, and — on the push wake — a notification carrying the question and one action per
  option, answerable without opening the app. The answer is posted to the new
  `POST /webhook/mobile/answer` route, which resolves the host's pending question through the
  same `onAction` path the other channels' buttons use, so the agent continues where it
  stopped. The card shows sending / sent / not sent (tap again to retry); the room schema
  moves to v4 (`MIGRATION_3_4`). An old host simply never sends `question` events, and an old
  app skips the unknown event type.
- **A question ping.** A delivered ask_question pings the phone at once instead of waiting
  for the agent to go idle, with its own opaque ntfy text (`… asks a question — tap to open`).

## [1.1.3] — 2026-12-31

### Fixed

- **Crash on open when a day separator repeats.** Messages are ordered by seq, which is not
  chronological; after the echo reconciliation restored the three skipped user rows, their
  dates bounced (`… 29 → 28 → 30 → 29 …`) and two day separators got the same
  `day-2026-12-29` LazyColumn key (`IllegalArgumentException: Key … was already used`).
  Separator keys now include their anchor message's key, so any date order stays unique
  (D25).
- **Host ntfy prefill can no longer overwrite stored local notification settings.** If the
  host's `GET /webhook/mobile/notifications` answered before the stored ntfy values were
  seeded on screen, the fill saw blank fields and wrote the host's server/topic/user — and
  the later seed refused to replace non-blank host values. The merge now also checks the
  repository's stored ntfy settings, so stored values win regardless of ordering (D24).

## [1.1.2] — 2026-12-31

### Added

- **Launch-crash capture without adb.** An uncaught exception now writes its stack (version,
  time, thread, exception chain — no message text or token) to
  `Downloads/nanoclawtalk-crash.txt` and posts a notification with the trace, then the app
  stops as before. Read the file in the phone's Files app to report a launch crash (D23).

### Changed

- **Echo reconciliation is best-effort.** A failure during the cursor-0 replay no longer
  escapes `sync()` (as documented); the incremental sync's result stands.

## [1.1.1] — 2026-12-30

### Fixed

- **A turn stuck on "sending" while the reply arrived.** The status pill stayed on
  "working" although Marvin's reply rendered and was spoken. The host allocated the user
  echo's seq below the app's cursor, so `events?after=<cursor>` never returned it and the
  pending row could never clear (host fix: `nextEvenSeq` allocates above both session
  tables). The app now recovers on its own: when a sync is caught up but a submitted turn
  is still pending, it replays the history from cursor 0 once (idempotent, cursor never
  moves backwards) and clears the row — including rows already stuck after updating (D22).

## [1.1.0] — 2026-12-30 — public access option

Public access option: take the Tailscale VPN out of the way when Android Auto needs it.

### Added

- **Connection method.** Settings → Connection offers **Tailscale** (default) or **Public
  HTTPS** (explicit opt-in), each with its own saved URL and a shared access token. Use
  Public HTTPS when Tailscale has to be off (for example while driving with Android Auto);
  **Test** checks the selected method's events endpoint. Both URLs reach the same host, so
  the event cursor and queued-turn idempotency keys carry across a switch.
- **Public host lockdown.** The public HTTPS entry point is restricted by an
  nginx-proxy-manager path whitelist (`/webhook/mobile/` and `/webhook/github` proxy;
  everything else 404) with HSTS, and its threat model is recorded
  (`docs/threat-models/public-https.md`).

### Removed

- **Tasker channel retired.** The host's `TASKER_WEBHOOK_TOKEN` and timeout were removed;
  the adapter no longer registers and `/webhook/tasker` returns 404.

## [1.0.0] — 2026-12-28

First stable release: the feature set of 0.7.0 (photos for your agent) plus

### Changed

- **Push-to-talk entry points are safer.** Only the launcher entry (the **Talk** alias, the
  static shortcut, a hardware-key routine) starts listening as soon as the overlay opens.
  The `action.PTT` intent and `nanoclawtalk://ptt` open the overlay in a *Tap to talk*
  state. Leaving the overlay cancels a live recording; a second trigger dismisses it.
- **Release safety.** The release workflow refuses a tag that does not match the app's
  `versionName`.

### Fixed

- A speech-dedupe race could speak a reply twice when a push wake and the foreground
  conversation overlapped; a replaced not-yet-started utterance could leak its claim.
- Retries of a failed turn could be dropped while the old job was in its backoff window
  (WorkManager `KEEP` ignored the replace flag); changing a queued reaction now cancels the
  superseded job.
- A user-typed ntfy token is no longer refilled by the host config after being cleared; a
  storage write failure is reported as a save error, not an encryption error; a permanent
  4xx from the host shows the setup prompt instead of "unreachable".
- Host-returned images are size-capped and signature-checked before caching; attachment
  names must be plain basenames; `http://[::1]` is rejected (the OS blocks it anyway).

## [0.7.0] — 2026-12-28

### Added

- **Photos for Marvin (vision).** Tap the camera button in the composer to take a photo; it is
  compressed on the device to a ≤ 1280 px JPEG (no EXIF/GPS) and sent to your agent with the
  current draft as an optional caption. The photo appears in the conversation as a bubble and
  is fetched back from your host on replay/reinstall; a captionless photo is allowed.
  Requires the host half: `attachments` on `POST /webhook/mobile/messages` and the `user`
  event, `GET /webhook/mobile/attachments`, and `OPENCODE_MODEL_INPUT_MODALITIES=image` so the
  agent's model receives the image.

## [0.6.5] — 2026-12-28

### Added

- **Reactions on replies.** Long-press a message from your agent to pick one of four fixed
  reactions — 👍 good bot, 👎 bad bot, ✅ agree / confirm, ❓ I do not understand — or Copy. The
  emoji appears as a small pill under the reply (a failed one taps to retry); the app sends
  Marvin a readable text with the reply it points at, hidden from the chat, and the host echoes
  the structured reaction so history replay and reinstall keep the badge. Requires the host
  half (`reaction` field on `POST /webhook/mobile/messages` and the `user` event).

## [0.6.4] — 2026-12-28

Settings fix from the v0.6.3 phone check.

### Fixed

- **Host-prefilled ntfy fields survive unrelated setting changes.** Changing the TTS engine
  (or theme, speech rate, policy) writes to the same DataStore and re-emitted the stored ntfy
  settings, which were blank locally and therefore wiped the host-prefilled server/topic
  fields on the next Settings visit. The fields now keep a host-prefilled non-blank value
  across emissions; user-touched fields (including an intentional clear) still keep what the
  user entered.

## [0.6.3] — 2026-12-28

Settings voice fix from the v0.6.2 phone check.

### Fixed

- **TTS engine picker is visible on-device.** The installed-engine list was empty on Android
  11+ for two reasons: package visibility hides `android.intent.action.TTS_SERVICE` services
  unless the manifest declares a `<queries>` entry, and the resolve list read
  `activityInfo` on service `ResolveInfo`s (now `serviceInfo`, with `resolvePackageName`
  fallback). The Engine radio rows now appear whenever any TTS engine is installed.

## [0.6.2] — 2026-12-28

Settings voice fix from the v0.6.1 phone check.

### Added

- **TTS engine picker** in the Voice card: **System default** (named with the system's
  preferred engine when known) plus every installed text-to-speech engine. The choice is
  persisted (`tts_engine`), used by the Voice card probe and by `VoiceSpeaker` for replies
  (rebinds on the next utterance; falls back to the default engine once if the chosen engine
  cannot be bound). One UI's system default can resolve to Google's engine even when Samsung's
  is selected in system settings — the picker lets you choose the engine you actually want.

## [0.6.1] — 2026-12-28

Settings fixes from the v0.6.0 phone check.

### Fixed

- **Notifications card starts populated.** The host now exposes
  `GET /webhook/mobile/notifications` (bearer-authed) with its configured ntfy server, topic,
  publish token and optional username; the app fetches it when Settings opens (and after a
  connection change) to prefill the Notifications fields instead of asking you to retype what
  is already working. The token is kept masked with a "Loaded from your host — Save to store it
  on this device" hint; locally stored or typed values are never overwritten.
- **Text-to-speech now follows the system default engine.** The Voice card probe reads
  `Settings.Secure.TTS_DEFAULT_SYNTH` and binds that engine explicitly (falling back to the
  default constructor only if it cannot be bound), so the engine it reports matches the one the
  system TTS settings screen shows as preferred.
- **Voice card layout** — the TTS status line sits underneath the `TEXT-TO-SPEECH` header
  instead of beside it.

## [0.6.0] — 2026-12-28

Settings polish (feedback on v0.5.0).

### Added

- **Notifications card (ntfy)**: server URL, topic, username, password and access token fields
  (password and token sealed with the Keystore AES-GCM cipher, backup-excluded like the host
  token; "stored — type to replace" hints and clear actions), **Test** (publishes one opaque
  test notification via `NtfyApi` with bearer token or Basic auth and reports sent /
  unauthorized / unreachable) and **Save**. The card explains that the ntfy app owns the
  subscription and the host owns completion pings.
- **Voice card**: device TTS engine probe (available / engine label / English voice data
  present or missing, via `AndroidTtsProbe`), **speech rate** slider 0.7×–1.5× applied by
  `VoiceSpeaker`, **Speak replies** policy (Always / Not in silent mode or Do Not Disturb /
  Never — `ReplyAnnouncer` respects it; default keeps the silent/DND rule), and a shortcut to
  the system text-to-speech settings.
- **Appearance card**: theme switcher **System / Light / Dark**, persisted and applied on
  launch (the app already shipped light + dark brand palettes; now you can pick one).

### Changed

- Connection card **Test** button label shortened from "Test connection" to "Test" so it no
  longer wraps at phone width.
- Settings screen reordered: Connection → Notifications → Voice → Appearance → About.

## [0.5.0] — 2026-12-27

Hardware-key PTT + UnifiedPush wake-and-speak.

### Added

- **PTT overlay** (`PttActivity`): exported `com.macjuu.nanoclawtalk.action.PTT` action,
  `nanoclawtalk://ptt` deep link, **"Talk" launcher alias** (second launcher entry for app
  pickers) and static `ptt` shortcut. Trigger → listen immediately (on-device recognizer,
  VAD auto-stop) → auto-send through the normal queue → finish; minimal overlay with live
  partial, Stop and ✕ cancel; no editing step, no draft written to the composer. First use
  shows an "Allow microphone" button; denied/unavailable shows a short error then finishes.
  `showWhenLocked` + `turnScreenOn=false` (works from the lock screen, screen stays dark).
- **UnifiedPush wake-and-speak** (`org.unifiedpush.android:connector:3.3.6`, distributor =
  the ntfy app): registration on app start and after settings changes, endpoint uploaded to
  the host (`POST /webhook/mobile/push`), push → immediate `mediaPlayback` FGS start inside
  the raise-to-foreground window → cursor sync over Tailscale (short wakelock) → reply
  spoken → opaque notification with a **Stop speaking** action. Unregister clears the host
  registration (DELETE).
- **Single `ReplyAnnouncer`** keyed by the persisted `last_spoken_seq` shared by foreground
  speech, the push path and notification tap; silent/vibrate/DND never speaks but still
  notifies (the reply stays unclaimed for a later explicit tap). Notification tap /
  `nanoclawtalk://open` sets a one-shot tap-to-play flag that speaks the latest unspoken
  reply on resume. Former hard `SpeechSanitizer` behaviour unchanged.
- **Diagnostics**: Push wake card (distributor, registration, endpoint sent, last wake /
  sync / speech outcome) — content-free, never the endpoint URL.
- PTT overlay screenshots in the Roborazzi matrix (20 goldens); `docs/threat-models/push-and-ptt.md`;
  DEPLOYMENT notes for ntfy as UnifiedPush distributor (battery exemption, force-stop
  limitation) and the S24 trigger setup (Good Lock Routines+/RegiStar).

### Host (nanoclaw fork, office-pc — not in this repo)

- `src/channels/mobile.ts`: `POST /webhook/mobile/push` (bearer auth, https + allowed-host +
  `/up` topic validation, atomic 0600 persistence in `data/mobile-push.json`),
  `DELETE /webhook/mobile/push`, and a completion publisher that prefers the stored
  UnifiedPush endpoint (opaque `reply` body) and falls back to the plain-topic ntfy ping.
  Tests: 30 vitest cases (mobile + mobile-push).

## [0.4.0] — 2026-12-27

UI/design overhaul ("Technical" direction, D13).

### Added

- Design system: fixed brand palette (slate/cyan dark-first + paper/ink light), bundled
  **Inter** (SIL OFL 1.1) for Latin, monospace labels/code, tight 12 dp radii, spacing scale.
  Tokens in `ui/theme` (`Color.kt`, `Type.kt`, `Shape.kt`, `Spacing.kt`, `Theme.kt`) and the
  `AppTheme.colors` semantic layer.
- Component library in `ui/components`: `BrandMark`, `StatusPill`, `AppTopBar`,
  `ScreenTopBar`, `MessageBubble` (asymmetric 80 %-width bubbles, long-press copy, pending /
  failed states), `MarkdownText` (GFM via multiplatform-markdown-renderer 0.46.0: headings,
  lists, tables, quotes, links, alerts; terminal code blocks with a copy button),
  `TypingDots`, `MicOrb`, `Composer`, `EmptyState`, `StatusCard`, `SectionCard`.
- Conversation rebuild: top bar with host label + status pill (Set up / Offline / Working /
  Connected) + overflow menu; day separators and HH:mm timestamps; typing-dots bubble;
  scroll-to-latest button; status cards for setup/auth/unreachable/listening/voice errors;
  composer with `imePadding()` so the keyboard never covers it; empty-state hero.
- Settings rebuild: Connection / Voice / About cards; token show/hide; inline validation;
  **Test connection** (calls the host events endpoint and reports ok / unauthorized /
  unreachable); Save returns to the conversation with a snackbar; version + Diagnostics link.
- Diagnostics rebuild: App / Voice / Report cards from one formatter, monospace report block,
  Copy (with snackbar) and Share.
- Splash screen (brand mark on the slate brand colour) and refined adaptive icon (cyan `//`
  foreground, slate background, monochrome layer).
- Cross-fade between screens; BackHandler and `nanoclawtalk://open` preserved.
- Roborazzi screenshot tests (16 goldens in `app/src/test/screenshots/`, light + dark,
  fontScale 1.5/2.0) — verified by the normal test run and CI, recorded only in the Linux
  container. Docs: `docs/DESIGN.md`, README screenshots.
- Accessibility/i18n pass: 48 dp touch targets, content descriptions on every icon control,
  TalkBack copy actions on bubbles, every string in EN + NL.

### Changed

- Theme no longer uses Material You dynamic colour; the brand palette is fixed.
- Reply bubbles render Markdown instead of raw text.
- Diagnostics report line `Android 16 (API 36)` is now `Android: 16 (API 36)` (values
  unchanged) so the report is the exact flattening of the screen's cards.

## [0.3.0] — 2026-12-27

Voice.

### Added

- Tap-to-talk in the composer (`Talk` / `Stop`): on-device `SpeechRecognizer`
  (`createOnDeviceSpeechRecognizer`, API 31+), live partial transcript in the input field,
  voice-activity auto-stop from the recognizer's endpointing, early finish on a second tap.
  The final transcript stays editable; nothing is sent until `Send`.
- `RECORD_AUDIO` permission requested at the first Talk tap (not at launch).
- Automatic spoken replies: system `TextToSpeech` (English), `USAGE_ASSISTANT` audio
  attributes, 250 ms lead-in silence, Markdown stripped to prose (fenced code, tables and
  bare URLs omitted; links keep their text), long replies chunked under 3 500 characters.
  Only replies that arrive while the conversation is foregrounded are spoken; leaving the
  app cancels listening and stops speech; opening the app never reads history aloud.
- `VoiceService` foreground service with two scoped types: `microphone` only while
  recognizing, `mediaPlayback` only while speaking; both stop as soon as their work ends.
- Diagnostics: memory (used / max / heap class), on-device STT availability, last STT
  duration, last TTS start latency, and the current foreground-service state.

## [0.2.0] — 2026-12-27

Async transport + text chat.

### Added

- Conversation screen: seq-ordered user/reply bubbles, optimistic pending turns, a silent
  "Working…" line, a setup/auth/unreachable status strip, Retry for failed turns, and a
  composer capped at the host's 16 000-character limit.
- Room-backed thread store (`thread.db`: `pending_turns`, `messages`, `sync_state`) with a
  cursor replay loop that advances only by the events it actually applied.
- Ktor/OkHttp client for the nanoclaw `mobile` channel (`POST /webhook/mobile/messages` →
  202 + cursor, `GET /webhook/mobile/events?after=`), with 401/408/429/5xx/unreachable/
  malformed outcomes distinguished.
- WorkManager send worker: byte-identical retries with the same idempotency key; explicit
  retries replace a still-running worker for that key.
- Deep link `nanoclawtalk://open` (the ntfy ping's click URL) routed through `MainActivity`
  into the conversation screen; cursor replay runs on every resume.
- Platform-enforced HTTPS: `network_security_config.xml` (cleartext off, loopback only);
  `INTERNET` permission.
- Backup rules now also exclude `thread.db` (+ WAL/SHM) from cloud backup and device transfer.

### Changed

- Robolectric fetches its android-all jar from the Google Maven Central mirror (Maven Central
  rate-limits the container egress IP with HTTP 429); the artefact cache lives in the
  `nanoclawtalk-m2-home` volume locally and is cached in CI via `M2_DIR`.

### Host (nanoclaw fork, office-pc — not in this repo)

- `src/channels/mobile.ts`: the `mobile` channel adapter with bearer auth, idempotent 202
  accepts, cursor event replay, and one opaque ntfy ping per completed turn.

## [0.1.0] — 2026-12-27

Foundations.

### Added

- Android project skeleton: Kotlin 2.4.21, Compose BOM 2026.09.00, Hilt (KSP), single `:app`
  module, minSdk 31 / targetSdk 36 / compileSdk 37, arm64-v8a only.
- Containerised Android toolchain (`docker/android-build`, linux/amd64, JDK 21, SDK 37)
  driven by `scripts/android-build.sh`.
- Settings screen with host URL validation (HTTPS required off loopback) and an access
  token sealed with a non-exportable Android Keystore AES-GCM key; excluded from backup.
- Diagnostics screen: app version, device, Android level, ABIs, share-as-text; placeholder
  for voice/memory/service diagnostics.
- CI (`test spotlessCheck lint` + secret scan), Dependabot, and a tag-driven release
  workflow that builds a signed APK and attaches it (plus SHA-256) to a GitHub Release.
- Release keystore creation script, secret-scan script and pre-commit hook.
- Docs: architecture, development guide, deployment/signing runbook, decision log,
  threat models.
