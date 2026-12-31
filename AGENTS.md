# AGENTS.md — NanoClaw Talk

> The always-on layer: what this is, the decisions not to re-litigate, the traps that
> waste an hour, the short invariants, and where the depth lives. If it conflicts with
> the code, trust the code and fix this file.

## What this is

An Android client for talking to a self-hosted **NanoClaw** orchestrator agent ("Marvin"
on the reference host). Bring-your-own-host: configurable server URL + bearer token. Voice
uses Android's **on-device** system STT/TTS. Transport is async (202 + cursor replay).
Distribution: signed APK on GitHub Releases; Play Store is a later option.

**NanoClaw Talk 1.2 is feature-complete** (scaffold, settings, diagnostics; async transport +
chat; voice; UI design system; hardware-key PTT + UnifiedPush wake-and-speak; ntfy prefill/test,
voice controls, TTS engine picker, theme switcher; message reactions; photos; questions,
stop/cancel, share sheet, notification reply, unread count, quick nudges, search, state chip,
sessions; PTT hand-off to keyboard and camera).
Forward-looking items are in [`docs/ROADMAP.md`](docs/ROADMAP.md); the device check is
[`docs/VERIFICATION.md`](docs/VERIFICATION.md). Architecture:
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md); visual system:
[`docs/DESIGN.md`](docs/DESIGN.md); threat models:
[`docs/threat-models/`](docs/threat-models/); decisions:
[`docs/decision-log.md`](docs/decision-log.md).

## Do not re-litigate

| | |
|---|---|
| Identity | `com.macjuu.nanoclawtalk`, display "NanoClaw Talk", public MIT repo |
| Platform | minSdk **31** · targetSdk **36** · compileSdk **37** · build-tools 37.0.0 · JDK **21** · arm64-v8a |
| Stack | Kotlin 2.4.21 · Compose BOM 2026.09.00 · Hilt (KSP) · MVVM/UDF · single `:app` module |
| Transport | async only: `POST …/messages` → 202 + cursor; `GET …/events?after=` (never block for a turn) |
| Server side | new `mobile` channel adapter in the user's nanoclaw fork; bearer token = `MOBILE_AUTH_TOKEN` (distinct from Tasker) |
| Session | new `mobile` messaging group wired to the agent with `session_mode: shared`; own thread, same memory |
| Network | **Tailscale** is the default via `tailscale serve`; **Public HTTPS** is an explicit opt-in second method (D21) through one whitelisted hostname (`marv1n.macjuu.com`, NPM path whitelist: `/webhook/mobile/`, `/webhook/github`); both URLs must reach the same host |
| Wakeup | **UnifiedPush via the ntfy app as distributor** (connector 3.3.6, opaque `reply` push, raises to foreground; host stores the endpoint in `data/mobile-push.json`) with the old plain-topic ntfy ping as fallback; **no FCM** |
| Voice | Android **system on-device** STT/TTS first (`createOnDeviceSpeechRecognizer`, `TextToSpeech`); no bundled models until they fail the bar |
| Audio privacy | audio never leaves the phone except as text to your own host |
| History | server is source of truth for the mobile thread; app caches; reinstall restores |
| Distribution | GitHub Releases signed APK; fresh keystore `~/.android-keys/nanoclawtalk-release.keystore`; **no adb** on the phone (banking apps) |
| Tests | JUnit + Robolectric only (no emulator, no device automation); in-app Diagnostics + host logs + manual S24 checklist |

## Commands

No JDK/Gradle/Android SDK locally, and **no adb on the phone**. The container is the build:

```bash
scripts/android-build.sh :app:assembleDebug       # assemble
scripts/android-build.sh test                     # unit + Robolectric tests
scripts/android-build.sh test spotlessCheck lint  # full gate — run before a commit
scripts/android-build.sh fix                      # spotlessApply, formatted sources copied back
scripts/secret-scan.sh                            # scan tracked files for credentials
bash scripts/check-readme.sh README.md            # README structure/link/placeholder guard (CI: readme.yml)
```

## Traps (hard-won — copied from marv2go where the same toolchain bit)

- **AGP 9 has built-in Kotlin** — never apply `org.jetbrains.kotlin.android`; raise KGP + KSP
  in the root `buildscript`. Compose compiler plugin stays, Kotlin-version-locked.
- **Pin JDK 21 everywhere.** Never mix JDKs between local and CI.
- **Robolectric needs `--add-opens` flags on JDK 17+** — already set once in root
  `build.gradle.kts`. Without `jdk.internal.access` the runner dies before any test body.
- **Compose UI tests under Robolectric pin `@Config(sdk = [33])`** — Espresso's event
  injector reflects into `InputManager.getInstance()`, removed in API 34.
- **Android builds are linux/amd64 only, and run in a container copy** — use
  `scripts/android-build.sh`; never a bare `docker run` for Gradle. A host bind-mounted
  Gradle home reproduces cache corruption on macOS; use the named volume.
- **`spotlessApply` inside the container cannot fix your working tree** — use `scripts/android-build.sh fix`.
- **A backticked Kotlin test name cannot contain `:`** (nor `. ; [ ] / < >`) — JVM identifier rules.
- **Strings are externalised** — English default + Dutch (`values-nl`).
- **Connection method (D21)**: `SettingsRepository` stores two base URLs (`server_base_url` =
  tailnet, `public_base_url` = public HTTPS) plus `connection_mode` (`TAILSCALE` default /
  `PUBLIC`); `HostSettings.activeBaseUrl` is the **single resolver** — submit, sync,
  attachments, push registration/clear, the notifications prefill and the conversation host
  label all use it (never `serverBaseUrl` directly). One bearer token covers both URLs; both
  must reach the same host (shared cursor and idempotency keys). The settings card has
  Tailscale / Public HTTPS chips and one URL field bound to the selected method.
- **Settings holds more than the host**: `SettingsRepository` also owns `theme_mode`
  (System/Light/Dark, applied in `MainActivity`), `speech_rate` (0.7–1.5, applied by
  `VoiceSpeaker`), `speak_policy` (ALWAYS/NOT_SILENT/NEVER, read by `ReplyAnnouncer`) and the
  ntfy settings (server/topic/username; password and token sealed with the Keystore cipher).
  `NtfyApi` only performs the Test publish — the ntfy app subscribes, the host publishes
  completion pings. The Notifications fields are prefilled from the host's bearer-authed
  `GET /webhook/mobile/notifications` (server/topic/publish token/username; masked token with a
  from-host hint; local or typed values are never overwritten, and a host-prefilled non-blank
  value survives later DataStore emissions such as a TTS-engine change). `AndroidTtsProbe` lists the
  installed TTS engines and probes the user-picked engine (`tts_engine` pref) or the system
  default `TTS_DEFAULT_SYNTH`; `VoiceSpeaker` binds the same choice (fallback once to the
  default constructor if binding fails). One UI may resolve the "system default" to Google's
  engine even when Samsung's is selected in system settings — the in-app engine picker is the
  override. Listing engines needs the manifest `<queries>` entry for
  `android.intent.action.TTS_SERVICE` (Android 11+ package visibility) and `serviceInfo`
  (not `activityInfo`) on the resolve list.
- **Theme is the fixed "Technical" brand palette** (D13): `ui/theme` tokens (`AppTheme.colors`
  for bubbles/code/status/orb), bundled Inter (OFL) for Latin, monospace labels; no Material
  You dynamic colour. Shared components live in `ui/components`; see `docs/DESIGN.md`.
- **Screenshot goldens verify on every test run** — the PNGs in `app/src/test/screenshots/`;
  the Gradle test config sets `roborazzi.test.verify=true` unless a `-Proborazzi.test.*` flag
  is passed. Record only in the Linux container
  (`... ScreenshotsTest -Proborazzi.test.record=true`) and copy
  `app/build/outputs/roborazzi/goldens/*.png` back; never record on macOS.
- **Markdown renderer stays on 0.46.0** — it matches Compose 1.12.1 / Kotlin 2.4.21 /
  compileSdk 37.0; 0.47+ pulls Compose 1.13 and needs compileSdk 37.1 (not in the image).
- **No infinite animations in Compose UI** — the typing dots and voice orb rings are static
  states so compose tests and Roborazzi captures never hang on `waitForIdle`.
- **The token is sealed with a Keystore AES-GCM key** (`AndroidKeystoreCipher`) and never
  stored or logged in plaintext. A blank token input means "leave the stored token alone".
- **No adb anywhere**: no `adb install`, logcat, dumpsys or instrumented tests. Evidence is CI
  tests, the in-app Diagnostics screen, host logs, and a manual checklist on the phone.
- **Launch crashes are captured adb-free** by `CrashRecorder` (installed first in
  `NanoClawTalkApplication.onCreate`): the uncaught-exception stack (version, time, thread,
  stack — never message text or the token) is written to `filesDir/crash/last-crash.txt`,
  to `Downloads/nanoclawtalk-crash.txt` via MediaStore and into a notification, then the
  previous handler runs (the process still stops). Read the Downloads file or the
  notification when the app dies on open.
- **A tag `v*` triggers the signed release workflow** — it needs the GitHub secrets in
  `docs/RELEASING.md`, the version in `app/build.gradle.kts` must match the tag (the workflow
  enforces it).
- **Robolectric's android-all jar** is fetched at test time; Maven Central rate-limits the
  container IP (429, surfacing as a `classMethod` error in `MavenArtifactFetcher`). The root
  `build.gradle.kts` pins the Google Maven Central mirror and `scripts/android-build.sh`
  keeps the `~/.m2` cache in the `nanoclawtalk-m2-home` volume (CI: `M2_DIR`).
- **Compose tests use a phone-sized window** — `@Config(sdk = [33], qualifiers =
  "w392dp-h850dp-xhdpi")`; the default Robolectric 320×470 dp screen clips empty-state hints
  and makes assertions flaky.
- **`MainActivity` must stay `windowSoftInputMode="adjustResize"`** — with edge-to-edge and
  `imePadding()`, the default pan mode lifts the whole window AND the column (top bar off
  screen, blank gap above the keyboard). `ConversationScreen` handles the keyboard with
  `imePadding()`; `PttActivity` has no text field.
- **Retry classification**: 408/429/5xx/unreachable retry with the same key; other 4xx are
  permanent and the bubble shows "Not sent." A malformed 2xx is `ApiOutcome.Malformed`, not
  an outage. Never promise a retry that cannot happen.
- **Cursor advances by the last event actually applied** (`events.maxOf { seq }`), never by
  `next_cursor` alone. `seq` is one ordering over `messages_in` (host, even) and `messages_out`
  (container, odd) — each side allocates above the max over both; the host's `nextEvenSeq`
  must read the sibling `outbound.db` (D22). A `SUBMITTED` turn whose `client_key` echo is
  below the cursor is reconciled by `sync()` replaying from 0 once (`MAX_RECONCILE_PAGES`).
  Seq order is **not** chronological (user rows ISO, replies SQLite UTC, replays can land
  behind replies): `buildChatRows` day-separator keys include the anchor item key, never a
  bare `day-<date>` (D25).
- **Reactions are hidden user turns (D18)**: long-press an agent bubble → the four fixed emoji
  (👍 good bot, 👎 bad bot, ✅ agree / confirm, ❓ I do not understand) + Copy; `Reactions.kt` is
  the single allowlist/meaning/text source. The app posts the readable text for the agent plus
  `reaction: {emoji, target_seq}`; the host echoes `reaction` on the `user` event, which the app
  caches as a `messages` row with `reactionEmoji`/`reactionTargetSeq` (Room v2,
  `MIGRATION_1_2`) and renders as a badge, never a bubble. Same emoji again is a no-op; a
  changed pick gets a fresh key (or reuses a failed turn's key); a failed reaction retries via
  `retryFailed`.
- **Photos are user turns with an attachment (D19)**: the composer camera button launches the
  system camera (`ActivityResultContracts.TakePicture`) into `cacheDir/camera/` through the
  unexported `FileProvider` — do **not** declare `CAMERA` in the manifest (declaring it would
  force a runtime request; `ACTION_IMAGE_CAPTURE` needs none). `AndroidPhotoCompressor`
  re-encodes via `ImageDecoder` to ≤ 1280 px JPEG q82 (EXIF/GPS stripped); `sendImage` keeps the
  JPEG in `AttachmentFiles.sentDir` and queues a pending turn (`imagePath`/`imageName`/
  `imageMime`), `processPendingTurn` uploads it as `attachments: [{name, mimeType, size, data}]`
  (base64). Echoed `user` events carry `attachments: [{name, mimeType}]` and allow empty text;
  photo bubbles resolve through `ChatImage.Local` (own file) or `ChatImage.Remote` (sent copy →
  cached download → `GET …/attachments?seq=&name=`). Room v3, `MIGRATION_2_3`.
- **Questions are cards, not bubbles (D26)**: the agent's `ask_user_question` card
  (messages_out, kind `chat-sdk`) becomes a `question` event (`question_id`, `title`,
  `options` ≤ 4 with `label`/`value`). A delivered question pings at once
  (`… asks a question — tap to open`) instead of through the idle-waiting notifier, because
  the agent is blocked, not finishing. The app caches it on the message row
  (`questionId`/`questionTitle`/`questionOptions` + local `answeredValue`/`answerState`,
  Room v4, `MIGRATION_3_4`), renders `QuestionCard` instead of a bubble, and posts the pick
  to `POST …/answer` (bearer; the host requires a pending question of this channel and a
  value from its stored options, and refuses an id an approval row owns; `404` = gone, shown
  as a failed answer). `ReplyNotifier` swaps the opaque reply notification for the question
  plus one action per option through the unexported `AnswerReceiver` — the local exception
  to opaque notifications, `VISIBILITY_PRIVATE` so the lock screen shows only "a question is
  waiting"; the ntfy payload still says nothing more. An unanswered question is not a pending
  turn and does not set the working indicator.
- **Stop is a cancel route and a `status` row (D27)**: while working the typing dots carry a
  **Stop** button → `POST …/cancel` (no body). The host requires this thread's session and a
  running container: it writes the outbound `{"type":"status","state":"cancelled"}` row
  first (a failed write cancels nothing), marks every **pending** `messages_in` row of the
  thread `failed` — the in-flight input may not be claimed yet, and the queue goes with it —
  kills the container, and clears the orphan claim only after the process is gone. The row
  becomes a real `status` event (no `text`) so replay and a second device agree; an older app
  skips it. The app syncs after the call and renders a muted "Stopped by you" notice instead
  of a bubble. There is **no** host `working`/`idle` field: the app's own derived working
  state stays the single source (a heartbeat boolean would be stale until the next sync).
- **Queued is not failed (D28)**: `PendingVisual.QUEUED` = a turn tried and the host was
  unreachable (status `queued` **with** an error) — the bubble reads `Queued — will retry` and
  still counts as working; only permanent rejections (4xx, auth, malformed 2xx, lost image) are
  `FAILED` with Retry. The outbox is the existing Room `pending_turns` + WorkManager worker
  (CONNECTED constraint, exponential backoff, same idempotency key).
- **Reply from the shade + share sheet (D28)**: the reply notification carries a `RemoteInput`
  action; the unexported `ReplyReceiver` reads only `RemoteInput.getResultsFromIntent` and calls
  `ThreadRepository.send` (same caps/outbox as the composer). `MainActivity` accepts `ACTION_SEND`
  for `text/plain` and `image/*` only: text → composer via `ShareTarget` (a `StateFlow`, never
  auto-sent); image → cache copy ≤ 20 MiB → `sendImage(caption = shared text)`; the cache file is
  deleted after queueing.
- **Quick nudges (D29)**: two `AssistChip`s (`status?`, `continue`) sit above the composer
  when the draft is blank and send that text at once through `ThreadRepository.send`; a draft
  hides them. No host side.
- **Search is in memory (D30)**: `searchMessages` is a case-insensitive substring match over
  the cached item list (no Room query, no FTS); overflow → **Search** swaps the top bar for a
  field and the list for the matches, and a tap jumps to the message's `seq`. Notices and
  seq-less pending turns are never results.
- **Unread count (D31)**: `PushStateStore.last_seen_seq` (forward-only `markSeenThrough`) is
  advanced by the conversation screen while resumed — never reuse `last_spoken_seq` for it
  (silent mode leaves that unclaimed). `unreadReplyCount(replies, seen)` → the reply
  notification's `setNumber` badge + `%d new replies` text; a question notification has no
  count.
- **Sessions (D33)**: host `GET/POST /webhook/mobile/sessions` (list; close active + start
  fresh), `session_id` on the submit (404 unknown, 409 closed), `?session=` on events/state/
  cancel/attachments, and an `InboundEvent.sessionId` pin honoured by `deliverToAgent` only
  when it is active + same agent group + same messaging group + thread null. App: Room v5
  scopes `messages`/`pending_turns`/`sync_state` by `sessionId` (`UNSCOPED_SESSION = ""` holds
  v4 rows and offline turns until the active id is learned, then `adoptMessages`/
  `adoptPendingTurns`/`adoptCursor` move them); `selected_session` in DataStore (null follows
  the active one); the view session is resolved by `resolveViewSession` — vanish from the
  list → selection cleared. Turns always target the **active** session (`targetSession()`),
  an archived view is read-only (`isViewingArchived`), the push wake syncs the active session
  (`syncActive`), and each session keeps its own cursor (never reuse a cursor across ids).
  `PendingVisual.ENDED` (submit 409) renders `Session ended.` without Retry and is skipped by
  `retryFailed`. `/compact` is the host's admin-gated command: the mobile sender
  (`mobile:<platformId>`) needs an admin/owner row in `user_roles`.
- **State chip (D32)**: `GET /webhook/mobile/state` is read-only — model/context come from the
  newest assistant turn in the agent group's `.claude-shared/projects` transcript (fallback:
  container config model), `context_max` is 200k. The app refreshes it best-effort on each
  successful resume (`refreshHostState`), renders nothing until loaded, and hides the chip
  while searching. `now` is a parameter of `ConversationScreenContent` so goldens stay
  deterministic.
- **The Room DB `thread.db` is excluded from backup** (cloud + device transfer) alongside the
  datastore; the server is the source of truth, so reinstall re-syncs from cursor 0.
- **SpeechRecognizer is main-thread only** — `createOnDeviceSpeechRecognizer`, `startListening`,
  `stopListening`, `cancel`, `destroy` all run on the main looper in `VoiceRecorder`.
- **Voice FGS is scoped**: `VoiceService` holds `microphone` only while recognizing and
  `mediaPlayback` only while speaking; `onPaused` cancels listening and stops speech.
- **Auto-speak baseline**: the first `items` emission only records the max reply seq, so opening
  the app never reads history aloud; replies arriving while paused are not spoken on resume.
- **One `ReplyAnnouncer` owns speech**: foreground, push and tap-to-play all go through it
  keyed by the persisted `last_spoken_seq` (in `push_state` DataStore); never call
  `VoiceSpeaker.speak` directly for replies. Silent/vibrate/DND never speaks (leases the
  reply unclaimed; notification still posts).
- **PTT entry points**: `PttActivity` is exported by design for `action.PTT`,
  `nanoclawtalk://ptt`, the `PttAlias` ("Talk") launcher alias and the `ptt` static shortcut;
  it listens → auto-sends via `ThreadRepository.send` → finishes, never writes a draft.
  **Only the launcher entry (ACTION_MAIN + LAUNCHER — the Talk alias, the static shortcut,
  a hardware routine) auto-listens**; `action.PTT` and the deep link open a *Tap to talk*
  state (`PttPhase.READY`) — do not give them instant capture. While locked, non-launcher
  intents are refused. `onStop` cancels a live recording; `onNewIntent` dismisses it.
  `showWhenLocked=true` + `turnScreenOn=false` (fallback: unlocked-only if One UI blocks mic).
  **Hand-off buttons (D34)**: beside Stop while listening, small keyboard/camera icons
  (`ic_keyboard`, `ic_camera`) start `MainActivity` with `nanoclawtalk://open?act=compose`
  or `?act=camera` and cancel the overlay. `MainActivity` reads `act` from the open deep
  link into `DeepLinkBus` (`composerFocus` / `cameraRequest` StateFlows); the root switches
  to the conversation; `ConversationScreen` focuses the composer (`Composer.focusRequester`)
  + shows the keyboard, or runs the existing `onCameraClick` capture → `sendPhoto`. These
  links skip the tap-to-play request — only a plain `nanoclawtalk://open` tap plays.
- **Push wake path**: start the `mediaPlayback` FGS synchronously in `PushManager.onPushMessage`
  (inside the distributor's ~5 s raise window), sync over the selected connection method for the short wakelock,
  speak via `ReplyAnnouncer`, post the opaque notification. Host route
  `POST/DELETE /webhook/mobile/push` is bearer-authed with an https + ntfy-host + `/up` allow-
  list. Host code is vendored in `host/nanoclaw/` (adapter + `core.patch`, clean NanoClaw
  v2.1.x baseline `b28c9179`) with `host/install-mobile.sh` / `host/wire-mobile.sh` and
  `host/ORCHESTRATOR_PROMPT.md`; office-pc's live fork runs `feat/mobile-channel` `578b576f`.

## Invariants (non-negotiable)

- **Audio never leaves the phone except as text to your own host.** `VoiceRecorder` uses
  `createOnDeviceSpeechRecognizer` only; `VoiceSpeaker` uses the local system TTS engine.
- **Never hold a foreground service while waiting for the agent** — mic FGS only while
  recording, playback FGS only while speaking. Android 15+ caps dataSync/mediaProcessing.
- **The token never appears in logs, UI, or git.** Settings shows only "already set".
- **The base URL is HTTPS; plain HTTP only for loopback.**
- **Tailscale is the default connection; Public HTTPS is opt-in.** Both base URLs reach the
  same host (cursor + idempotency keys are shared). The public hostname is whitelist-only at the
  proxy — a new service on it must be added to the NPM Advanced config explicitly. Tasker is
  retired: `/webhook/tasker` is not whitelisted and the host's `TASKER_WEBHOOK_TOKEN` was
  removed (the adapter no longer registers).
- **The ntfy ping stays opaque** — no reply text, no spoken summary in the payload (a question
  ping says only that a question is waiting; the question itself is read from the synced
  thread for the local notification).
- **Idempotency key is stable across retries** (the same key re-sent must never duplicate a turn).
- **Host limits**: text-only request body ≤ 64 KiB (413 above); with one image attachment the
  body may be ≤ 4 MiB (image ≤ 2 MiB decoded, jpeg/png, ≤ 4096 px a side, magic + header
  dimensions validated host-side); text ≤ 16 000 characters (mirrored by the app's composer and
  `ThreadRepository.MAX_MESSAGE_LENGTH`).
- **Server is the source of truth for history**; the app cache is disposable.

## Docs, diagram and public site

- **README.md** follows the public-repo README contract (title/tagline, badges, screenshots,
  features, quick start, configuration, usage, structure, scripts, testing, deployment,
  contributing, license). No build diary or slice status — forward-looking items live in
  `docs/ROADMAP.md` and are linked from there. `bash scripts/check-readme.sh` must pass; CI runs it.
- **Architecture diagram** — `docs/diagrams/src/how-it-works.diagram.json` → `docs/diagrams/
  how-it-works.{excalidraw,svg}` and `site/how-it-works.svg` (copy). Boxes are pinned to an
  aligned grid so every connector is a straight horizontal/vertical line; rebuild with the
  recipe in `docs/diagrams/README.md` (spec → validate → `@excalidraw/cli check` → render) and
  look at the render. Never hand-edit the generated files.
- **Landing page** — `site/` is plain static HTML/CSS/JS (no CDN, no build step), deployed to
  GitHub Pages by `.github/workflows/pages.yml` at https://niels-emmer.github.io/nanoclaw-talk/.
  The hero download button points at `releases/latest/download/app-release.apk`; keep the
  screenshots in `site/assets/` copies of sanitised goldens (no real host/topic values).

## Process

- Commits prefixed `[ai]` when AI-authored; lifecycle report in the commit body for non-trivial
  changes. **Do not push without explicit user approval.**
- Record design changes in [`docs/decision-log.md`](docs/decision-log.md).
- Read the doc for the area before editing: `docs/ARCHITECTURE.md` (shape, contract),
  `docs/DEVELOPMENT.md` (toolchain, tests), `docs/DEPLOYMENT.md` (host + phone setup),
  `docs/RELEASING.md` (signing, release), `docs/VERIFICATION.md` (device check),
  `docs/threat-models/` (before touching auth or storage).
- Never print or commit secrets; `scripts/secret-scan.sh` is the backstop.
