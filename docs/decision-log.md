# Decision log

Architecture and product decisions with the reasoning and what was rejected. New decisions
append at the bottom; do not rewrite history — supersede with a new entry.

## D1 — Bring-your-own-host client, Android only (2026-12-27)

The app talks to any NanoClaw host via a configurable server URL + bearer token; nothing
personal is baked in. The author's host is the first test deployment. Kotlin + Compose,
single `:app` module, minSdk 31, targetSdk 36, arm64-v8a only.

*Rejected:* a single-user app with the host hardcoded (closes the door to publishing);
Flutter/React Native (no reason to leave the platform stack); minSdk 26 (no device in scope
needs it; 31 gives on-device speech recognition and modern foreground-service rules).

## D2 — Toolchain: containerised Gradle, pinned like marv2go (2026-12-27)

No JDK/Gradle/Android SDK on the dev machine; the Docker image (linux/amd64, JDK 21, SDK 37)
is the build. Kotlin 2.4.21, AGP 9.4.1, Compose BOM 2026.09.00, Hilt (KSP), ktlint 1.8 via
Spotless. Pins are copied from the proven marv2go toolchain rather than re-derived.

*Rejected:* installing a local Android SDK (two toolchains drift); kapt (incompatible with
AGP 9); detekt (no stable Gradle-9 release).

## D3 — Async transport with cursor replay, never a blocking request (2026-12-27)

`POST …/messages` returns `202 {job_id, cursor}` immediately; `GET …/events?after=<cursor>`
replays status/final/error events. Idempotency key makes retries safe. Server (the nanoclaw
mobile channel's session) is the source of truth for history; the app cache is disposable.

*Rejected:* synchronous HTTP long-poll (the existing Tasker channel's 25 s timeout → 504;
mobile NAT, Doze and OEM task killers make it unreliable); a separate bridge poking SQLite
directly (brittle vs the channel-adapter extension point).

## D4 — New native `mobile` channel adapter in the nanoclaw fork (2026-12-27)

Implemented beside `tasker.ts` using the existing channel registration and webhook-server
path, wired to the agent group (`Marvin` / `dm-with-niels`). `MOBILE_AUTH_TOKEN` is a
separate env var from `TASKER_WEBHOOK_TOKEN`. Tasker stays wired as a fallback until the app
is trusted.

*Rejected:* extending nanoclaw-dashboard's FastAPI backend into a BFF (it is read-only
telemetry and a second place to touch auth); reusing the Tasker channel as-is.

## D5 — Own mobile thread on the same agent: `session_mode: shared` (2026-12-27)

The new `mobile` messaging group is wired to Marvin with `session_mode: shared`: same memory,
workspace and personality, its own conversation thread. WhatsApp, Matrix, CLI and Tasker
wiring is untouched.

*Rejected:* `agent-shared` (one conversation across all surfaces — bigger blast radius,
larger context); taking over the Tasker session (breaks the fallback while it is still
needed).

## D6 — Tailscale-only exposure (2026-12-27) — superseded by D21 (2026-12-30)

The mobile API is served over the existing `tailscale serve` on office-pc
(`office-pc.tail8ccade.ts.net`), tailnet-only, HTTPS, bearer token on top. Base URL stays
configurable so a public proxy is only a URL change. The phone keeps Tailscale active.

*Rejected:* a public reverse proxy for the mobile API (nothing needs it; the Tasker endpoint's
public bearer-only exposure is not a model to copy).

## D7 — ntfy for wakeup, opaque payload, app shows nothing itself (2026-12-27)

Wakeup uses the existing self-hosted ntfy at `https://ntfy.macjuu.com`: a dedicated ntfy user
and token, a long random topic with anonymous access denied, published from nanoclaw over
HTTPS. The payload is an opaque ping ("replied — tap to open") with a deep-link click URL.
The ntfy Android app displays the notification (self-hosted ⇒ its own persistent connection,
no FCM); tapping opens NanoClaw Talk, which replays the cursor over the tailnet and fetches
the content.

*Rejected:* FCM (the user chose no FCM); ntfy.sh public server (pings through a third party);
UnifiedPush receiver in the app (more moving parts for v1); putting reply text in the
notification (content must stay on the tailnet).

## D8 — Voice: on-device system engines first, no bundled models in v1 (2026-12-27)

Hard requirement: audio never leaves the phone except as text to your own host. v1 uses
`SpeechRecognizer.createOnDeviceSpeechRecognizer` (NL + EN) and `TextToSpeech` (English
replies, Markdown stripped). If the system engines fail the latency/quality bar on the S24,
bundled sherpa-onnx Piper (TTS) and whisper.cpp/Zipformer (STT) with a `:tts` process are a
follow-on.

*Rejected:* starting with bundled ONNX models and the whole model matrix (hours of work and
hundreds of MB before a single round trip is proven); Kokoro fp32 (RTF ~3.5 — too slow).

## D9 — Interaction model (2026-12-27)

Tap-to-talk with voice-activity auto-stop (not hold-to-talk); auto-speak replies when
foregrounded; notification + tap-to-play when backgrounded. Follow-ups queue while the agent
is busy; input never locks. Progress is a silent "working…" line; only turn completion
notifies/speaks. No wake word, no Bluetooth specifics, no approvals, no sub-agent view or
multi-agent picker in v1.

*Rejected:* hold-to-talk (awkward while walking); background foreground-service wait
(Android 15+ dataSync/mediaProcessing caps; mic FGS only while recording, playback FGS only
while speaking).

## D10 — History and settings (2026-12-27)

Server-backed mobile thread (paginated history + cursor replay) so a reinstall or second
device restores it. Settings are manual: server URL + access token, validated (HTTPS off
loopback), token sealed with a non-exportable Android Keystore AES-GCM key, excluded from
backup. QR pairing is a later nicety.

*Rejected:* device-local-only thread; plaintext token in preferences; QR pairing in v1.

## D11 — Distribution: signed APK on GitHub Releases; no adb; Play later (2026-12-27)

Builds are signed in GitHub Actions from repository secrets and attached to GitHub Releases;
the phone installs from the browser. No adb / developer options on the S24 (they break the
user's banking apps). A fresh keystore `~/.android-keys/nanoclawtalk-release.keystore`
(alias `nanoclawtalk`) is the app's identity. Play Store production is a later option
(personal accounts need a 12-tester / 14-day closed test before production; privacy policy,
Data safety, mic + foreground-service declarations).

*Rejected:* Play internal testing now (no Play account in use; adds setup before the app
works); debug builds as the daily driver (a debug key is not an identity and debug builds
carry extra surface).

## D12 — adb-free verification model (2026-12-27)

Evidence is: CI JVM + Robolectric tests (transport state machine, idempotency, cursor replay,
12-minute mock turn, socket-drop), the in-app Diagnostics screen (STT/TTS latency, memory via
`ActivityManager`, foreground-service state, shareable report), server-side logs on office-pc,
a short manual checklist per slice on the S24, and Play pre-launch reports if Play is used.

*Rejected:* Gemini's `adb logcat` / `dumpsys meminfo` / `am compat` gates — unavailable
without developer options.

## D13 — Design direction: Technical, fixed brand palette, Inter, library Markdown (2026-12-27)

Chosen from three Roborazzi concept directions (A Quiet & tactile, B Technical, C Material You
Expressive): **B. Technical** — 12 dp radii, monospace labels/timestamps/code, dark-first slate
with cyan accent plus a light variant. Colour is a **fixed brand palette** in light and dark (no
wallpaper-driven Material You dynamic colour), so the identity is identical on every device. Type
**bundles Inter (SIL OFL 1.1)** for Latin with the system fallback for other scripts. Reply
Markdown is rendered with **`com.mikepenz:multiplatform-markdown-renderer-m3` 0.46.0** (Apache-2.0,
Maven Central, actively maintained, full GFM tables/alerts; 0.46.0 builds against Compose 1.12.1 and Kotlin 2.4.21, matching the project pins and compileSdk 37.0) with a custom code-block component for
the copy button; `SpeechSanitizer` and the read-aloud path are untouched.

*Rejected:* the Quiet & tactile and Material You Expressive concept directions; dynamic colour
(device-dependent identity); system-only type; an in-house Markdown parser (dependency avoided but
more edge-case surface to own).

## D14 — UnifiedPush via ntfy, PTT from the lock screen, silent/DND rule, Good Lock trigger (2026-12-27)

The timeboxed S24 spike was **green**: with the app swiped from Recents and the screen locked,
an opaque UnifiedPush push (connector 3.3.6, distributor = ntfy 1.21.1+) let the app legally
start the `mediaPlayback` FGS inside the raise-to-foreground window, sync over Tailscale and
speak the reply. UnifiedPush therefore stays the wake transport; the FCM high-priority
fallback stays documented but unused. **PTT from the lock screen is allowed** (`showWhenLocked`,
`turnScreenOn=false`, screen stays dark; falls back to unlocked-only if One UI blocks mic
capture). **Silent/vibrate/DND never speaks** — it still notifies and leaves the reply
unclaimed for an explicit notification tap (a "always/never" setting is a possible follow-up).
The S24 trigger is **Good Lock Routines+/RegiStar**, so the app exposes `PttActivity` directly
(`action.PTT`, `nanoclawtalk://ptt`), a **"Talk" launcher alias** and a static `ptt` shortcut;
two launcher entries are deliberate. Push facts: host stores the endpoint in
`data/mobile-push.json` (0600, host allow-list), publishes an opaque `reply` body with the
ntfy token and falls back to the plain-topic ping; `last_spoken_seq` lives in a backup-excluded
DataStore (plaintext endpoint accepted as low-value, see the push-and-ptt threat model).

*Rejected:* FCM high-priority (needs Firebase + google-services + a service account; keep as
documented fallback only); PTT unlocked-only (verified lockscreen-capable); a changing ptt
entry point per trigger app; an always/never speech setting in this slice.

## D15 — Settings polish: app-side ntfy settings, voice controls, theme switcher (2026-12-28)

Feedback on v0.5.0. (1) The **Notifications card** holds the ntfy server URL, topic, username,
password and access token inside the app (secrets sealed with the Keystore AES-GCM cipher,
backup-excluded; stored-value hints + explicit clear actions). It is used for the **Test**
button, which publishes one opaque test notification through `NtfyApi` (bearer token preferred,
else Basic auth, else anonymous) and reports sent/unauthorized/unreachable. The ntfy **app**
still owns the subscription and the **host** still owns completion pings — the app does not
try to reconfigure the ntfy app or replace the host publisher; the card says so. (2) The
**Voice card** reports the device TTS engine (available, engine label, English voice data) via
`AndroidTtsProbe`, offers a speech-rate slider (0.7×–1.5×, applied by `VoiceSpeaker`), a
**Speak replies** policy (Always / Not in silent mode or DND / Never — default keeps the v0.5
silent/DND rule; `ReplyAnnouncer` reads it per utterance) and a button opening the system
text-to-speech settings (the one reliably portable place for engine/language choices).
(3) **Theme switcher** (System / Light / Dark) in an Appearance card, persisted in the
settings DataStore and applied in `MainActivity`; the fixed brand palettes already existed in
light and dark. The Connection card's **Test** label is shortened from "Test connection" so
it no longer wraps.

*Rejected:* trying to drive the ntfy app's subscription from NanoClaw Talk (not possible
without relying on vendor-specific intents); per-app TTS engine selection (not portable);
host-side notification settings pushed from the app (the host `.env` stays the host owner's
configuration).

## D16 — Prefill ntfy settings from the host; TTS probe follows the system default (2026-12-28)

v0.6.0 phone check: the Notifications card opened empty because the working ntfy config lived
in the host `.env` / ntfy app, and the TTS probe reported Google's engine while the system TTS
settings screen showed Samsung's onboard engine as default. Fix: the host exposes
`GET /webhook/mobile/notifications` (same bearer auth as the other mobile routes) returning its
configured ntfy server/topic/publish token and optional username (`MOBILE_NTFY_USER`); the app
prefills empty, untouched fields, keeps the token masked with a from-host hint until Save, and
never overwrites stored local values. The host publish token is returned because it is the
credential that makes the in-app Test publish work out of the box; it travels only over the
tailnet API and is sealed locally when saved. `AndroidTtsProbe` now reads
`Settings.Secure.TTS_DEFAULT_SYNTH`, binds that engine explicitly (falling back to the default
constructor if binding fails) and reports its label — following the system default rather than
adding a separate in-app engine picker. The Voice card shows the TTS status under its header.

*Rejected:* hardcoding the author's ntfy host/topic in the app; an in-app TTS engine picker
(the system TTS settings screen already owns that choice).

## D17 — In-app TTS engine picker; system default is the initial choice (2026-12-28)

v0.6.1 phone check: the probe still reported Google's engine while One UI's system TTS settings
showed Samsung's onboard engine as preferred — on this device the system default resolved to
Google for the API. Following the system default alone is therefore not enough to respect the
user's choice, so the Voice card now lists **System default** plus every installed TTS engine
(`PackageManager` query for `android.intent.action.TTS_SERVICE`) as radio rows; the selected
package is persisted (`tts_engine`) and used by the probe and by `VoiceSpeaker` (rebinds on the
next utterance, falls back once to the default constructor if the chosen engine cannot be
bound). System default stays the initial value (null preference).

*Rejected:* only reading `TTS_DEFAULT_SYNTH` (unreliable on One UI); replacing the system
settings shortcut (it stays for engine preferences/language/voice data).

## D18 — Message reactions: four fixed emoji, sent as a hidden text turn + echoed field (2026-12-28)

Feature request: long-press a reply from Marvin to react with a fixed set — 👍 good bot,
👎 bad bot, ✅ agree / confirm, ❓ I do not understand — as a one-tap response, shown as an
emoji badge on the bubble, with the equivalent text sent to the agent hidden from the chat.
Design: a reaction is an ordinary user turn. The app sends a readable text for the agent
(`Reacted 👍 (good bot) to your message #142: "<160-char excerpt>"`) plus an optional structured
`reaction: { emoji, target_seq }` on `POST /webhook/mobile/messages`; the host validates the
object (fixed allowlist, positive integer target), stores it on the inbound row and echoes it
on the `user` event. The app caches the echoed event as a `messages` row with reaction columns
(Room v2, `MIGRATION_1_2`) and renders the latest reaction per target as a pill under the
bubble instead of a bubble, so history replay/reinstall reconstructs it. The reaction turn
rides the existing pending-turn queue (retry/idempotency, WorkManager) and counts as a sent
turn for `sentSinceLaunch`; an echoed reaction keeps the working indicator up until the reply
arrives (`ChatItem.awaitingReply`). Long-press on a **user** bubble still copies; on an **agent**
bubble it toggles the reaction bar (4 emoji + Copy, exposed as TalkBack custom actions). Same
emoji again is a no-op; a different pick replaces an un-submitted turn under the same key, or
queues a new one after submit. A failed reaction gets an error outline on its badge and taps to retry
(`retryFailed`).

*Rejected:* app-only text markers without a host echo (a reinstall would resurface reactions as
plain user bubbles, and the contract would live only in the app); free-form emoji reactions
(the four meanings are the contract Marvin can rely on); metadata-only reactions that do not
trigger an agent turn (the point is a one-tap reply to Marvin).

*Deferred:* photo/vision messages — feasible (the host's attachment staging and the
multimodal `opencode/deepseek-v4.1-flash` model exist) but needs a host upload route, the
`OPENCODE_MODEL_INPUT_MODALITIES=image` flag, agent-runner wiring and an attachment download
route; tracked for the next slice — delivered as D19.

## D19 — Photos for Marvin: camera capture, attachment upload, host echo + attachment fetch (2026-12-28)

Feature request: give Marvin vision — at least take a picture and send it to the nanoclaw agent.
Design: a photo is a turn with one optional image attachment. The app composer gets a camera
button that launches the system camera (`ActivityResultContracts.TakePicture`) into a cache file
through the unexported `FileProvider` (no `CAMERA` permission is declared — declaring it would
force a runtime request, and `ACTION_IMAGE_CAPTURE` needs none). `AndroidPhotoCompressor`
re-encodes the capture with `ImageDecoder` to a JPEG of at most 1280 px on the long side
(orientation applied, EXIF/GPS dropped); `ThreadRepository.sendImage` keeps that JPEG in
app-private `AttachmentFiles.sentDir` and queues a pending turn (`imagePath`/`imageName`/
`imageMime`, caption = the current draft, may be empty). `processPendingTurn` base64-uploads it
as `attachments: [{name, mimeType, size, data}]` on `POST /webhook/mobile/messages`.

Host (nanoclaw fork, `src/channels/mobile.ts`): one image allowed — jpeg/png, ≤ 2 MiB decoded,
≤ 4096 px a side, validated by base64 format, MIME allowlist, magic bytes and header-only
dimension parsing (no pixel decode on the host); body cap 4 MiB with an attachment, 64 KiB
text-only. Text may be empty only with an attachment. Bytes are staged by the existing
`extractAttachmentFiles` into the session inbox and the agent receives
`[image: name — saved to /workspace/inbox/…]`; `OPENCODE_MODEL_INPUT_MODALITIES=image` in the
host `.env` opens OpenCode's image-modality gate for `opencode/deepseek-v4.1-flash` (natively
multimodal), and the agent reads the file from the inbox. Live probe: a generated red PNG with
"what colour?" → Marvin answered "red". `GET /webhook/mobile/events` echoes `attachments:
[{name, mimeType}]` on the user event (empty text allowed), and a new bearer-authed
`GET /webhook/mobile/attachments?seq=<seq>&name=<file>` streams the stored inbox image
(regular non-symlink file, realpath inside the inbox, allowed MIME) for replay/reinstall. The
app resolves `ChatImage.Remote` from the own sent copy first, then a download cache, then that
endpoint. Room v3 (`MIGRATION_2_3`) adds the attachment columns to `messages` and the image
columns to `pending_turns`.

*Rejected:* host-side JPEG re-encode with sharp (not a direct host dependency; the app already
re-encodes and the host validates magic + dimensions without decoding), allowing webp on the
upload (no header dimension parser without a decoder), a staged preview before sending (tap
camera → capture → send with the draft as caption, one step), gallery picker in v1 (camera is
the request; the picker can follow).

*Notes:* a photo leaves the phone only when the user sends it; it goes to their own host and
from there to the agent's model provider as vision input (recorded in the threat model).

## D20 — 1.0 hardening from the pre-release audits (2026-12-28)

Three audits ran before 1.0 (docs drift, whole-tree code review, security). What changed:

- **PTT entry points.** Only the launcher entry (ACTION_MAIN + LAUNCHER — the "Talk" alias, the
  static shortcut now declared as a launcher intent, a hardware-key routine) auto-listens;
  `action.PTT` and `nanoclawtalk://ptt` open the overlay in a *Tap to talk* state. `onStop`
  cancels a live recording when the overlay is left; `onNewIntent` dismisses a re-trigger. The
  residual (any app can forge a launcher-shaped intent to the exported activity) is recorded in
  the threat model; a caller-package allow-list is on the roadmap.
- **Speech dedupe.** `ReplyAnnouncer` commits the spoken seq before releasing its in-memory
  claim (a concurrent caller could double-speak in the gap). `VoiceSpeaker` fires the previous
  `onFailed` when a not-yet-started utterance is replaced, so its claim cannot leak.
- **Turn scheduling.** `WorkManagerSendScheduler` honours `replace` (`ExistingWorkPolicy.REPLACE`)
  so retries are not dropped in a backoff window; changing a queued reaction cancels the
  superseded job before deleting the row.
- **Settings prefill.** A user-touched ntfy token is never refilled by the host config; a
  DataStore `IOException` reports a save failure instead of "encryption failed"; a permanent
  4xx on sync maps to *Set up* rather than *unreachable*.
- **Image downloads.** Capped at the upload limit and checked for a JPEG/PNG signature before
  caching; attachment names are validated as plain basenames; cache writes use a unique temp
  file; the validator no longer accepts `http://[::1]` (the OS cleartext policy does not).
- **Release guard.** The release workflow refuses a tag that does not match `versionName`;
  release pointers in scripts/gradle/AGENTS point at `docs/RELEASING.md`.
- **Docs.** Drift fixed: push-SDK/UnifiedPush contradiction, cursor advance, working indicator,
  golden list, env-var table, lock-screen PTT scope, signature-check wording.

## D21 — Connection method: Tailscale (default) or Public HTTPS (opt-in) (2026-12-30)

Supersedes the exposure half of D6. Android Auto objects to the Tailscale VPN while driving,
and the host already had a public HTTPS entry point for Marvin, so the app now offers a
**connection method** in Settings → Connection: **Tailscale** (default, unchanged) or
**Public HTTPS** (explicit opt-in). The setting stores two base URLs — the tailnet URL and the
public URL — and one `connection_mode` preference; `HostSettings.activeBaseUrl` is the single
resolver used by submit, sync, attachments, push registration/clear, the notifications
prefill and the conversation host label. One bearer token covers both URLs.

**Invariant:** both URLs reach the same host. The shared cursor (`sync_state`) and pending
turns' idempotency keys are portable across methods, so switching never loses or duplicates a
turn; a deployment where they pointed at different hosts would need per-URL cursors.

**Public path.** `marv1n.macjuu.com` (nginx-proxy-manager on homeserver → the webhook server
on office-pc) is the only public HTTPS entry point for Marvin and now carries a **path
whitelist** in its NPM Advanced configuration: `/webhook/mobile/` and `/webhook/github`
(GitHub hookshots are active) proxy; everything else returns 404. A new service on that
hostname must be added to the whitelist explicitly. HSTS is enabled on the vhost. The Tasker
channel is retired (replaced by this app), so `/webhook/tasker` is not whitelisted.
`TASKER_WEBHOOK_TOKEN` and `TASKER_REPLY_TIMEOUT_MS` were removed from the host's `.env` and
the nanoclaw service restarted: no Tasker adapter registers and the local route returns 404
(the mobile, github and matrix channels still register).

*Rejected:* automatic VPN detection with fallback (a wrong guess stalls a request for the
connect timeout; an explicit opt-in is simpler and predictable); a separate bearer token for
the public path (same host, same scope; no revocation benefit); a single public URL only
(loses the private default and the on-LAN path); per-mode hostname allow-listing in the app
(the validator already requires HTTPS off loopback).

## D22 — One seq ordering across both session tables; the app reconciles a skipped echo (2026-12-30)

A turn could sit at "sending" (status pill "working") while its reply rendered and was spoken.
Root cause was on the host: `messages_in` (host, even seq) and `messages_out` (container, odd
seq) share one seq ordering, but `nextEvenSeq` allocated inbound rows from
`MAX(messages_in.seq)` alone, while the container allocates outbound rows from the max over
**both** tables. Once replies ran ahead of inbound (out 55 vs in 50), a new user row landed
below a client's cursor: `GET …/events?after=<cursor>` never returned its `client_key` echo,
so the pending row could never clear (the reply still rendered — its seq was above the
cursor).

- **Host fix** (`nanoclaw` `src/db/session-db.ts`, office-pc `e1e8c310`): `nextEvenSeq` reads
  the sibling `outbound.db` and allocates above `MAX(seq)` over both tables;
  `writeOutboundDirect` uses it too, so host rows stay even and globally monotonic. Unit tests
  cover the crossed case (in 50 / out 55 → next even 56).
- **App fix** (`ThreadRepository.sync`): when the incremental sync is caught up but a
  `SUBMITTED` pending turn remains, replay from cursor 0 once (bounded `MAX_RECONCILE_PAGES`;
  upserts are idempotent and the stored cursor never moves backwards) so an echo below the
  cursor still clears the row. This also drains rows already stuck on installed apps; new
  sends worked as soon as the host fix was live.

*Rejected:* relying on the host fix alone (it fixes new turns but cannot repair pending rows
already on a phone without a reinstall); clearing a pending row when any reply arrives (a
reply does not prove which turn it answers).

## D25 — Day separators are keyed by their anchor message (2026-12-31)

v1.1.1/v1.1.2 crashed on open with `IllegalArgumentException: Key "day-2026-12-29" was
already used` (LazyColumn). `buildChatRows` inserts a `ChatRow.Day` whenever the local date
changes, keyed `day-<date>` — assuming dates only move forward. They do not: messages are
ordered by `seq`, and after the D22 echo reconciliation restored the three previously
skipped user rows, the dates in seq order bounced `28 → 29 → 28 → 30 → 29 → 30` (user rows
carry ISO client timestamps, replies SQLite UTC timestamps, and a replayed inbound can sit
behind a later reply). The repeated date produced a duplicate key and the list threw.
The separator key now includes its anchor item key (`day-<date>-<item.key>`), so repeated
dates stay unique and a same-day separator can legitimately appear more than once;
`ConversationRowsTest` pins the bouncing sequence.

## D24 — Host ntfy prefill must never beat stored local values (2026-12-31)

The `SettingsViewModelTest` hang on CI (`first { ntfy.topic == "local-topic" }` timing out)
was a real race, not a slow test: `maybeLoadHostNtfyConfig` filled blank screen fields when
`GET /webhook/mobile/notifications` answered **before** the stored ntfy values were seeded
into the screen state; the later seed then kept the non-blank host values, clobbering the
user's stored server/topic/user (and the host token could be pulled in where a stored token
existed). The merge is now a pure `applyHostNtfyConfig(current, stored, host, touched…)`
that fills a field only when it is untouched on screen, blank on screen **and** blank in the
stored `NtfySettings`; `NtfyPrefillTest` pins the host-first ordering, the seeded ordering,
the blank/nothing-stored case, touched fields and the stored-token block. Test timeouts in
`SettingsViewModelTest` also widened to 10 s (a 2 s budget flaked under CI load).

## D23 — Launch crashes are captured without adb (2026-12-31)

There is no adb on the phone (banking apps), so a launch crash left no trace. `CrashRecorder`
is installed first in `NanoClawTalkApplication.onCreate`: on an uncaught exception it writes
the stack (app version, time, thread, exception chain — never message text or the token) to
`filesDir/crash/last-crash.txt` and to `Downloads/nanoclawtalk-crash.txt` via MediaStore, and
posts a notification with the first 1500 characters; then the previous handler runs, so the
process still stops as Android expects. The Downloads file is readable in the phone's Files
app without storage permission.

## D26 — Agent questions reach the phone as a card and notification buttons (2026-12-31)

`ask_user_question` (the container's MCP tool) writes an `ask_question` card to
`messages_out` and blocks the agent until a response lands in `messages_in`. Only the
chat-sdk channels rendered it; the mobile thread got nothing, so an agent blocked on a
question was invisible to a phone user. Now the mobile channel exposes the card:

- **Host** (`src/channels/mobile.ts`): outbound reads include `chat-sdk` rows and
  `parseQuestion` maps an `ask_question` card to a `question` event
  (`text` = the question, `question_id`, `title`, ≤ 4 normalised `options` of
  `{label, value}`). A delivered question pings at once — not through the idle-waiting
  `CompletionNotifier`, because the agent is blocked, not finishing — with its own opaque
  ntfy text (`… asks a question — tap to open`). `POST /webhook/mobile/answer
  {question_id, value}` validates the pending `pending_questions` row (this channel, this
  platform, `value` one of its stored option values) and calls `config.onAction(...)`, the
  same path chat-sdk buttons use: the interactive module writes the `question_response`
  system row and wakes the container.
- **App**: a `question` event is cached as a message row with `questionId/questionTitle/
  questionOptions` plus the local `answeredValue/answerState` (Room v4, `MIGRATION_3_4`),
  rendered by `QuestionCard` as a card with one button per option (never a bubble) —
  sending → sent, or not sent with every option tappable again. An unanswered question has
  no pending turn and does not set the working indicator. `ReplyNotifier` replaces the
  opaque reply notification with the question and one action per option, each a broadcast to
  the unexported `AnswerReceiver`, so a locked phone can answer without opening the app.
- *Accepted trade-off*: the local question notification carries the question and its option
  labels — an intentional exception to the opaque-notification rule, because without the
  labels there is nothing to answer. It is `VISIBILITY_PRIVATE` with a redacted public
  version, so a locked screen shows only "A question is waiting — tap to open"; the ntfy
  payload itself stays opaque (it only says a question is waiting).
- *Hardening*: the host's `onAction` path is shared with approval cards, so the answer route
  refuses an id that any approval table owns and accepts only a pending question of this
  channel with one of its stored option values; the app's notification path re-checks the
  question is still open and the value one of its options before posting, and a tap that
  loses the race is dropped without a request.
- *Rejected*: a new answer endpoint per option (chat-sdk button callbacks); rendering the
  question as a plain reply bubble (the agent has no way to make it clickable); waking the
  phone through the idle-waiting notifier (a blocked agent's heartbeat can stay fresh for
  minutes, so the question would arrive late or not at all).
- *Compatibility*: an old app skips the unknown event `type` and still advances its cursor;
  an old host never sends `question` events, and the app simply shows none.

## D27 — Stopping a running turn: a cancel route and a `status` row, no live status feed (2026-12-31)

A long turn had no way out: the transport is async, the agent runs in a container, and the
phone could only wait. Now the phone can stop it.

- **Host** (`src/channels/mobile.ts`): `POST /webhook/mobile/cancel` resolves the thread's
  session and calls the turn control. The default implementation requires a running container
  (`isContainerRunning`), then — in this order — (1) writes the outbound
  `{"type":"status","state":"cancelled"}` row, because without it the phone could never learn
  how the turn ended, so a failed write cancels nothing (`cancelled: false`); (2) marks every
  **pending** `messages_in` row of the thread `failed` — the turn's input is still `pending`
  when the container has not claimed it yet, and anything left pending would let the host
  sweep re-run the turn the user just stopped; (3) kills the container
  (`killContainer(..., 'mobile-cancel', onExit)`) and deletes the orphan `processing_ack`
  rows only after the process is actually gone (a read-write open of `outbound.db` is safe
  only then; the sweep is the backstop if the callback never runs). `202 {"cancelled": bool}`
  reports whether a turn was actually running; `404` means the platform has no session yet.
- **Events**: an outbound `status` row is a `status` event
  (`{"seq","type":"status","state":"cancelled","timestamp"}`) — a real row, so the cursor,
  replay and a second device agree on how the turn ended. It carries no `text`; an older app
  skips it (its `parseContent` finds nothing to show) and advances its cursor past it, and a
  newer app's `EventDto.text` defaults to `""`.
- **App**: a working turn now shows **Stop** beside the typing dots (busy/disabled while the
  request is in flight). `ThreadRepository.cancel()` posts and then syncs, so the thread ends
  on a muted centred "Stopped by you" notice instead of waiting for a reply that will never
  come; an unknown status state reads "Turn ended". The notice is not a pending turn and does
  not set the working indicator.
- *Rejected*: a host-side `working`/`idle` field on the events response. The app already
  derives working from the cached thread (a sent turn or a reaction awaiting a reply), and a
  heartbeat-derived boolean has no push of its own — it would be stale the moment the agent
  finished until the next sync, so it could show a Stop button with nothing to stop. The
  single derived state stays on the phone, and the durable record of an ended turn is a
  `status` row.
- *Accepted*: stop drops the queue too. Every pending input of the thread is marked failed,
  so a follow-up the user sent while the turn ran does not auto-start a new turn after a stop
  (its message stays in the thread, unanswered; re-sending it is explicit). The alternative —
  keeping the queue — leaves the window in which the sweep re-runs the very turn the user
  stopped. Also accepted: the kill uses `docker stop` with a short grace, so a reply the
  container had already produced can still land after the status row.

## D28 — Outbox that says so, reply from the shade, share sheet intake (2026-12-31)

Three "everywhere" conveniences. The outbound queue itself already existed (pending turns in
Room, a WorkManager worker with a network constraint and exponential backoff, same idempotency
key on every retry, network failures stay `QUEUED`); what was missing was telling the user.

- **Queued is a state, not a silent "Sending…".** `PendingVisual` gains `QUEUED`: a turn that
  was tried and could not reach the host (status `queued` **with** an error) renders
  `QUEUED — WILL RETRY` under the bubble and keeps the working state, instead of pretending to
  send or looking failed. Only a permanent rejection (4xx, auth, a malformed 2xx, a lost image)
  is `FAILED` with Retry.
- **Reply from the notification.** The app's own new-reply notification gets a `RemoteInput`
  reply action next to Stop speaking; `ReplyReceiver` (unexported) reads the typed text and
  hands it to `ThreadRepository.send`, i.e. the same outbox as the composer — offline-safe,
  same idempotency rules, no Activity.
- **Share sheet intake.** `MainActivity` now also accepts `ACTION_SEND` (`text/plain`,
  `image/*`): shared text or a link lands in the composer through `ShareTarget` (a `StateFlow`,
  so a share that arrives before the screen is composed is not lost), and a shared image is
  copied into the cache (≤ 20 MiB, refused above) and queued as a photo turn with the shared
  text as its caption. Both open the conversation. The shared text is treated as data: it is
  never sent on its own, and no other type is accepted.
- *Rejected*: auto-sending shared text (a link pasted into the composer can be annotated);
  accepting `ACTION_SEND_MULTIPLE` (the upload path takes one image; a multi-share can become
  a single entry later); a `GET`-based outbox drain (WorkManager already owns the retry loop).

## D29 — Quick nudges above an empty composer (2026-12-31)

The two things a phone user types most often while the agent works are `status?` and
`continue`. When the composer is empty, two `AssistChip`s above it send exactly that text as a
normal turn (same outbox, idempotency key and caps as the composer) — one tap, no typing.
A draft hides the chips (the user is writing their own message). The chips are sent
immediately rather than filling the composer, because the single tap is the whole value.

*Rejected*: long-press on the send button to reveal the same chips (hidden affordance, and
the send button is disabled while the draft is blank — which is exactly when nudges are
wanted); putting the nudges in the overflow menu (two taps for a one-word message).

## D30 — Thread search matches the cached thread in memory, not an FTS index (2026-12-31)

The phone already holds the whole cached thread in memory (`ThreadRepository.items`, replayed
from seq 0 on install), so search is a case-insensitive substring match over that list
(`searchMessages`), newest first — no Room schema change and no second copy of the thread to
keep in step.

- **Entry**: the top bar overflow gains **Search**; the top bar becomes a search field and the
  list shows the matches (a sender label and a two-line snippet). A blank query lists nothing,
  no matches reads `No matches`, and the close button returns to the thread.
- **Jump**: tapping a result closes search and scrolls the thread to that message; the list
  skips its usual scroll-to-end for that first frame and a later arrival brings it back.
- **Not results**: turn notices and turns that have not reached the host yet (no seq — there
  is nothing to jump to). Reaction rows never enter the item list, so they cannot match.
- *Rejected*: a Room FTS4/FTS5 index (a v5 migration and a duplicate of the thread kept in
  step with the cache, for a match over a few hundred already-loaded rows); a server-side
  search route (the phone already has the whole thread offline). Match highlighting and
  next/previous-in-thread navigation are left for later.

## D31 — The reply notification counts the unread replies (2026-12-31)

The push wake posts one notification for the newest reply; it said nothing about how many had
arrived since the thread was last looked at, so a pocketed phone gave the same "New reply" for
one as for five.

- **Seen marker**: `PushStateStore` gains `last_seen_seq`, advanced only forward
  (`markSeenThrough`) by the conversation screen: on every resume (after the sync) and
  whenever a reply lands while the screen is resumed. `last_spoken_seq` (the speech dedupe
  key) is deliberately not reused: silent mode leaves it unclaimed, so "spoken" is not "seen".
- **Unread count**: `unreadReplyCount(replies, last_seen_seq)` — cached replies with a seq
  above the marker. The wake path hands it to `ReplyNotifier`: the notification's number
  (`setNumber`, the launcher badge count / status-bar number) is the count, and above one the
  text reads "%d new replies — tap to open". A question notification keeps its question and
  options and carries no count; a failed sync has no count to show.
- *Accepted*: "seen" means the thread was on screen, not a per-reply read receipt — the app
  has one thread, so the screen being open is the only meaningful signal. *Rejected*: reusing
  `last_spoken_seq` (it does not move in silent mode or under DND, so replies the user has
  read would be reported as unread); a separate in-app badge (the thread is the only screen
  and its replies are on it).

## D32 — A read-only state chip: agent, model, context window, last activity (2026-12-31)

"State at a glance": one quiet monospace line under the top bar says who is answering, with
what model, how full its context window is and when the host was last active —
`MARVIN · CLAUDE-SONNET-4-5 · CTX 12% · 4M AGO`.

- **Host** (`src/channels/mobile.ts`): `GET /webhook/mobile/state` returns `session_id`,
  `agent`, `provider`, `model`, `context_tokens`, `context_max`, `context_percent`,
  `container`, `last_active` — every field null when this platform has no session yet. Model
  and context come from the newest assistant turn in the agent's Claude transcript
  (`data/v2-sessions/<agent-group>/.claude-shared/projects/<dir>/<continuation-id>.jsonl`;
  the continuation id is the `session_state` row in the session's outbound.db), falling back
  to the container config's model and the agent group's newest transcript. `context_max` is
  the dashboard's 200 000-token convention. The route only reads rows and files: nothing is
  written, nothing wakes the agent.
- **App**: `ThreadRepository.refreshHostState()` runs on each successful resume (best-effort;
  a failure keeps the last known state) into `HostState`. `StateChip` renders the line: the
  model id without a trailing `-YYYYMMDD` date, `CTX n%`, and a relative age (now / m / h /
  d) computed from `last_active`. It is hidden while searching and renders nothing until the
  first state arrives.
- *Rejected*: a live working/idle field (D27 — the app derives working from the thread; the
  container status travels in the payload but is not shown), model switching from the chip
  (read-only), and polling (one read per resume, nothing on a timer).

## D33 — Sessions: the app picks a session, `/new` starts one, history stays readable (2026-12-31)

One long-running NanoClaw session accumulates context until the model has no room left; the
user could not see which session they were talking to, start a fresh one from the phone, or
read an older one. (Continues the S4 plan; session switching was agreed to be a session id
in the submit payload, not new messaging groups, with the model display read-only.)

- **Host** (`src/channels/mobile.ts`, `src/router.ts`, `src/session-manager.ts`):
  `GET /webhook/mobile/sessions` lists this messaging group's thread-less sessions, newest
  first, one flagged `active`; `POST /webhook/mobile/sessions` closes the active session and
  starts a fresh one (`startNewSession`: close + create + session folders are synchronous, so
  two concurrent calls cannot leave two active sessions). `session_id` on `POST /messages`
  pins a turn to an active session (`404` unknown, `409` a closed session); `?session=<id>`
  selects one session on `GET /events`, `GET /state`, `GET /attachments` and `POST /cancel`.
  The pinned id rides the inbound event (`InboundMessage.sessionId` → `InboundEvent.sessionId`);
  `deliverToAgent` honours it only when it is an active, thread-less session of the same
  messaging group and agent group, and falls back to `resolveSession` otherwise (a turn is
  never dropped because its pin went stale). `/compact` needs no host change: it is the
  existing admin-gated slash command, so the mobile sender needs an admin/owner role row.
- **App**: Room v5 (`MIGRATION_4_5`) scopes every cached message, pending turn and cursor to
  a session (messages keyed by `(sessionId, seq)`, cursors per session; v4 rows keep the
  unscoped `''` key and are adopted onto the active session id the first time the host lists
  it). The selected session id is stored in DataStore (`selected_session`, null = follow the
  active session); a selection the host no longer lists falls back to active. The picker is
  the overflow's **Sessions** panel (same shape as search), with **New session** and
  **Compact context** beside it; the compact entry is disabled while an archived session is
  on screen. Turns always go to the active session (the submit carries its id); an archived
  session is read-only — no composer, no nudges, reactions refused — with one action back to
  the current session. The state chip, image downloads and sync follow the session on
  screen; the push wake syncs the active session (`syncActive`) so a background notification
  still speaks replies. A submit refused with `409` (its session closed meanwhile) becomes a
  `Session ended.` bubble with no Retry: no retry can succeed.
- *Accepted*: a turn running in the session that gets closed keeps running and its reply
  lands in the closed history; the old session's rows stay cached on device; a `?session` or
  `session_id` the host does not know is a 404 (the app re-reads the list on resume).
  *Rejected*: one session per `/new` as a new messaging group (would fork the agent memory);
  sending into a closed session (it would need reopening, and two active sessions of one
  messaging group are ambiguous); a separate "conversations" screen (the thread is the app);
  dropping the v4 cache on migration (adoption keeps the history and its cursor).

## D34 — The Talk overlay hands off to typing or the camera (2026-12-31)

The hardware-key Talk overlay could only speak or stop; typing a message or sending a photo
meant dismissing it and opening the app by hand. The listening card now carries two small
icon buttons beside **Stop**.

- **App**: 44 dp tonal icon buttons in `PttScreen` — keyboard ("Type instead") and camera
  ("Take a photo"). Both cancel the recording (no transcript is sent) and start
  `MainActivity` through the existing `nanoclawtalk://open` deep link with `?act=compose` or
  `?act=camera`. `MainActivity` turns the query parameter into
  `DeepLinkBus.composerFocus` / `cameraRequest` `StateFlow`s (not the `openConversation`
  `SharedFlow` — a cold-start request must not be dropped); the root switches to the
  conversation; the conversation requests focus on the composer (`FocusRequester`, then shows
  the keyboard) or invokes the existing camera launcher. The capture goes through the normal
  `sendPhoto` path, so compression, the outbox and the host contract are unchanged. These
  links do not request tap-to-play; only a plain `nanoclawtalk://open` tap does.
- **Launcher tile**: shorter `//` strokes (the same mark, scaled from 46 to 32 viewport units)
  on a slightly lighter teal-slate `#15323D` tile, so the cyan reads cleanly instead of
  sitting on near-black; the monochrome layer and the Talk shortcut tile follow the same
  background.
- *Rejected*: launching the camera from `PttActivity` (the activity is `noHistory` +
  `singleTask` and its `onStop` cancels the overlay, so the capture result would be lost);
  removing `noHistory` (changes the lock-screen/task behaviour of the overlay); a second
  composer inside the overlay (the app already has the composer, the keyboard and the outbox).

## D35 — The keyboard shifts the conversation once, not twice (2026-12-31)

With the keyboard open the conversation jumped up too far: the composer sat higher than the
keyboard and the whole screen moved with it. `MainActivity` declared no
`windowSoftInputMode`, so the system default (`adjustUnspecified`) could pick `adjustPan` and
translate the window while Compose's `imePadding()` also padded for the IME — two shifts.

- **App**: `MainActivity` declares `android:windowSoftInputMode="adjustResize"`. With
  `enableEdgeToEdge()` the window never resizes; `adjustResize` only makes the IME insets
  available to the app, so `imePadding()` stays the single applier on the conversation column.
  The Settings scroll column also takes `imePadding()`: with no window panning any more, its
  fields would otherwise sit behind the keyboard.
- *Rejected*: `adjustNothing` (same single-applier result, but it contradicts the edge-to-edge
  setup guide and hides the IME from any future View-based screen); dropping `imePadding()` and
  relying on window resize (edge-to-edge does not resize on API 30+ and the top bar would be
  pushed off screen).
