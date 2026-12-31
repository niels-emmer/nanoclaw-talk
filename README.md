# NanoClaw Talk

> A self-hosted Android client for your [NanoClaw](https://nanoclaw.dev) agent — voice-first
> push-to-talk and spoken replies while the phone is locked, plus a quick, lean chat with
> photos and one-tap reactions. No cloud account, no Firebase, no relay you don't run.

[![CI](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml/badge.svg)](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/niels-emmer/nanoclaw-talk)](https://github.com/niels-emmer/nanoclaw-talk/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Homepage](https://img.shields.io/badge/homepage-niels--emmer.github.io%2Fnanoclaw--talk-2dd4bf)](https://niels-emmer.github.io/nanoclaw-talk/)

<p align="center">
  <img src="docs/screenshots/conversation-dark.png" alt="NanoClaw Talk conversation in dark mode" width="280">
  <img src="docs/screenshots/reactions-dark.png" alt="Long-press reaction bar on an agent reply" width="280">
  <img src="docs/screenshots/photo-dark.png" alt="A photo bubble sent to the agent" width="280">
</p>

NanoClaw Talk is a bring-your-own-host Android app for talking to the agent you already
message on other surfaces. Point it at your own NanoClaw host and it becomes three things
in one: a **hardware-key push-to-talk remote** that speaks the answer back while the phone
is in your pocket, a **quick, lean chat client** for the same thread (Markdown replies,
photos, one-tap reactions, an offline queue), and nothing you have to host a cloud for.
Voice runs through Android's on-device speech engines, photos are compressed on the device
before they leave, the API is reachable over your Tailscale tailnet by default (or a
path-whitelisted public HTTPS route you opt in to), and wakeups come through the ntfy app via
UnifiedPush.

## Features

- **Push-to-talk from a hardware key.** A Good Lock Routines+/RegiStar gesture pointing at
  the **Talk** launcher entry opens a minimal PTT overlay straight from the lock screen,
  with the display staying dark. It listens immediately, auto-stops on silence, sends the
  transcript and leaves — no draft, no editing step. The static shortcut, the
  `action.PTT` intent and `nanoclawtalk://ptt` open the same overlay and wait for a tap.
- **Wake-and-speak.** An agent reply while the phone is locked and the app swiped away wakes
  the app through an opaque UnifiedPush push (distributor: the ntfy app), syncs the reply over
  the selected connection method (Tailscale, or the public HTTPS route when you opt in) and
  reads it aloud. Silent / vibrate / Do Not Disturb stays silent and just
  notifies; a notification tap plays the latest unspoken reply once.
- **A quick, lean chat client.** Open the app and you are in the thread: type a message or
  tap the voice orb, read Markdown replies with easily copied code blocks, keep following up
  while the agent is still working — and tap **Stop** to cancel a long turn. Unsent turns
  queue offline and retry idempotently, day separators and a status pill keep the context
  honest, and the whole thread replays from your host after a reinstall.
- **One-tap reactions.** Long-press a reply from your agent and pick 👍 good bot, 👎 bad bot,
  ✅ agree / confirm or ❓ do not understand — the emoji shows as a pill on the bubble while
  your agent gets a readable text response hidden from the chat. (Long-press also offers Copy.)
- **Photos for your agent.** Tap the camera button in the composer to take a photo; it is
  compressed on the device (≤ 1280 px JPEG, EXIF/GPS stripped) and sent with the current
  draft as an optional caption. The photo shows in the conversation as a bubble and is
  fetched back from your host on replay.
- **Answer your agent's questions.** When your agent stops to ask something, the question
  arrives as a card with up to four option buttons — and as a notification with the same
  buttons, so you can answer without opening the app. Your agent picks the answer up and
  carries on.
- **Two nudges, one tap.** With the composer empty, `status?` and `continue` sit right above
  it — tap one to send.
- **Search the thread.** Overflow → Search turns the top bar into a field; matching messages
  are listed newest first and a tap jumps to that message in the conversation.
- **Share to your agent.** Share text or a link from any app and it lands in the composer for
  you to add to; share a photo and it goes out as a photo turn with the shared text as its
  caption.
- **State at a glance.** A quiet line under the top bar says who answers and how —
  `MARVIN · CLAUDE-SONNET-4-5 · CTX 12% · 4M AGO`: agent, model, context window in use,
  last activity. Read-only, refreshed when you open the app.
- **Sessions.** Overflow → **New session** starts a fresh context for the agent and keeps
  the old thread as history; **Sessions** lists them (the active one tagged `CURRENT`) so you
  can read an older one any time, and **Compact context** asks the agent to summarise its
  context instead of starting over. Older sessions are read-only in the app.
- **Reply from the notification — and survive no signal.** The new-reply notification has a
  direct-reply field plus an unread count (badge number and `N new replies` when more than
  one arrived since you last looked), so you can answer without opening the app. A message sent while offline
  sits in the outbox as `Queued — will retry` and goes out once the host is reachable, once
  only, same idempotency key.
- **Voice that stays on the phone.** Android's on-device `SpeechRecognizer` (live partials
  in the composer, VAD auto-stop, editable transcript before sending) and system
  `TextToSpeech` (Markdown stripped to prose, configurable speech rate, engine picker).
  Audio is never recorded or uploaded — only text goes to your host.
- **Your host, nothing else.** Async transport (`POST …/webhook/mobile/messages` → `202` +
  cursor, `GET …/webhook/mobile/events?after=`) over HTTPS — your Tailscale tailnet by
  default, or a path-whitelisted public hostname if you opt in (e.g. when Android Auto needs
  the VPN off) — a bearer token sealed by the Android Keystore, photos staged in your host's
  session inbox. No cloud account, no analytics, no Firebase.
- **A designed "technical" UI.** Fixed slate/cyan (dark-first) and paper/ink (light) palettes,
  bundled Inter, monospace labels, 12 dp radii, System / Light / Dark theme switch.
- **Settings that test themselves.** Test the host connection and the ntfy test publish
  before saving; check the device TTS engine and English voice; tune speech rate and when
  replies are spoken; credentials stay sealed at rest.

## How it works

![NanoClaw Talk on the phone, the nanoclaw mobile channel on your host, the agent group behind it, and the opaque ntfy ping that wakes the app](docs/diagrams/how-it-works.svg)

The host half — the nanoclaw `mobile` channel adapter — lives in your NanoClaw fork; this
repo is the app. Wire contract, client behaviour and threat models:
[`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/threat-models/`](docs/threat-models/).
The diagram is generated from
[`docs/diagrams/src/how-it-works.diagram.json`](docs/diagrams/src/how-it-works.diagram.json)
(see [`docs/diagrams/README.md`](docs/diagrams/README.md) to rebuild it).

## Quick start

### Install on your phone

1. Download the signed APK from the
   [latest release](https://github.com/niels-emmer/nanoclaw-talk/releases/latest/download/app-release.apk)
   in the phone browser (allow "install unknown apps" for the browser once).
2. Prepare your NanoClaw host: the `mobile` channel adapter, a `tailscale serve` route
   (optionally a whitelisted public HTTPS proxy), and an ntfy user/topic — the checklist is
   in [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md#what-the-phone-needs-from-the-host).
3. In the app: **Settings → Connection** — pick **Tailscale** (default) or **Public HTTPS**,
   enter the URL for that method (e.g. `https://your-host.tailnet.ts.net/nanoclaw`) and the
   host's `MOBILE_AUTH_TOKEN`; press **Test**, then **Save**.
4. **Settings → Notifications** — server, topic and publish token are prefilled from your
   host; press **Test** to publish a test notification, then **Save**. Make the ntfy app
   the UnifiedPush distributor and set its battery to unrestricted.
5. Optional: map **Talk** to a side-button gesture (Modes & Routines / Routines+ or
   RegiStar) for lock-screen push-to-talk.

No adb, no developer options, no Play Services.

### Build from source

There is no need for a local JDK, Gradle or Android SDK — the Docker toolchain is the
canonical build (linux/amd64, JDK 21, Android SDK 37):

```bash
git clone https://github.com/niels-emmer/nanoclaw-talk
cd nanoclaw-talk

scripts/android-build.sh :app:assembleDebug            # build a debug APK
scripts/android-build.sh test spotlessCheck lint :app:assembleDebug   # full gate
scripts/android-build.sh fix                          # spotlessApply, formatted sources copied back
scripts/secret-scan.sh                                # credential scan over tracked files
```

The first run builds `docker/android-build` and warms the `nanoclawtalk-gradle-home` volume;
later runs reuse it. Artefacts land where a normal Gradle build would put them
(`app/build/outputs/apk/debug/app-debug.apk`, `app/build/reports/…`). More in
[`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

## Configuration

### Host environment (nanoclaw fork, not this repo)

| Variable | Required | Purpose |
|---|---|---|
| `MOBILE_AUTH_TOKEN` | yes | Bearer token the app sends over the selected connection method (tailnet or public HTTPS) |
| `MOBILE_PLATFORM_ID` | no | Platform id for the single mobile thread (default `niels-app`) |
| `MOBILE_NTFY_URL` | for push | Base URL of your ntfy server |
| `MOBILE_NTFY_TOPIC` | for push | Protected topic for the opaque completion ping |
| `MOBILE_NTFY_TOKEN` | for push | ntfy access token (write access to the topic) |
| `MOBILE_NTFY_USER` | no | ntfy username returned by the notifications-config route |
| `MOBILE_DEEP_LINK` | no | Click URL in the ping (default `nanoclawtalk://open`) |
| `MOBILE_PUSH_ALLOWED_HOST` | no | Allow-list for UnifiedPush endpoint registration (default: host of `MOBILE_NTFY_URL`) |
| `ASSISTANT_NAME` | no | Name used in the opaque notification text |
| `OPENCODE_MODEL_INPUT_MODALITIES` | for photos | `image` — lets the agent's OpenCode model receive the image part of a photo turn |

### In the app

| Setting | Where | Notes |
|---|---|---|
| Connection method (Tailscale / Public HTTPS) + one URL per method + access token | Settings → Connection | Tailscale is the default; Public HTTPS is an explicit opt-in for when Tailscale must be off (e.g. Android Auto); HTTPS off loopback; token sealed with a Keystore AES-GCM key, excluded from backup; **Test** calls the selected method's events endpoint |
| ntfy server, topic, username, password, access token | Settings → Notifications | Prefilled from the host's `GET /webhook/mobile/notifications` (token masked until Save, local values never overwritten); secrets sealed; **Test** publishes one opaque notification; clear-stored actions |
| TTS engine, speech rate, Speak replies | Settings → Voice | Engine picker (System default + every installed TTS engine), 0.7×–1.5× rate, policy Always / Not in silent mode or DND / Never, system TTS settings shortcut |
| Theme | Settings → Appearance | System / Light / Dark, persisted and applied on launch |

## Usage

- **Chat** — type, or tap the voice orb: the live transcript fills the composer and is sent
  only when you press Send. Long-press a bubble to copy its raw text.
- **React** — long-press an agent reply and pick one of the four reactions (or Copy).
- **Photo** — tap the camera button; capture; the draft becomes the caption (optional).
- **Talk from a key** — the **Talk** launcher entry (hardware-key routine) opens the PTT
  overlay listening immediately: speak → auto-send → finish. The static shortcut, the
  `com.macjuu.nanoclawtalk.action.PTT` action and `nanoclawtalk://ptt` open the overlay in
  *Tap to talk* instead.
- **Hear the answer** — foreground replies are spoken once; when the phone is locked the
  opaque UnifiedPush push wakes the app to sync and speak (or just notify in silent/DND).
- **Diagnostics** — app/device facts, voice timings, foreground-service state and push-wake
  status; copy or share the report (no content, no secrets).

## Screenshots

| Conversation (dark) | Reactions | Photo | Settings (dark) |
|---|---|---|---|
| ![Conversation, dark](docs/screenshots/conversation-dark.png) | ![Reaction bar](docs/screenshots/reactions-dark.png) | ![Photo bubble](docs/screenshots/photo-dark.png) | ![Settings full, dark](docs/screenshots/settings-full-dark.png) |

Every state in [`app/src/test/screenshots/`](app/src/test/screenshots/) is a Roborazzi golden
verified by the test run — light and dark, font scales 1.5/2.0, PTT, failed/setup states.
See [`docs/DESIGN.md`](docs/DESIGN.md).

## Tech stack

Kotlin 2.4 · Jetpack Compose (Material 3, fixed brand palette, bundled Inter) · Hilt (KSP) ·
Room · WorkManager · DataStore · Ktor (OkHttp) + kotlinx-serialization ·
multiplatform-markdown-renderer-m3 · UnifiedPush connector 3.3.6 · Keystore AES-GCM ·
minSdk 31 · targetSdk 36 · compileSdk 37 · arm64-v8a only.

Pinned versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml) — the source
of truth.

## Repository structure

```
app/                        single Gradle module (Compose + Hilt)
  src/main/kotlin/…/        settings, data (api/Room/repository/photos), work, voice,
                            push, ptt, diagnostics, ui (theme, components, screens)
  src/test/kotlin/…/        JUnit + Robolectric + Roborazzi screenshot tests
  src/test/screenshots/     committed screenshot goldens (verified by the test run)
docker/android-build/       pinned JDK 21 + Android SDK toolchain image
scripts/                    android-build.sh, secret-scan.sh, create-release-keystore.sh, check-readme.sh
.github/workflows/          ci (gate), release (signed APK), pages (site), secrets, readme
docs/                       ARCHITECTURE, DESIGN, DEVELOPMENT, DEPLOYMENT, RELEASING, ROADMAP,
                            VERIFICATION, decision-log, threat-models, screenshots, licences
docs/diagrams/              how-it-works diagram: spec → .excalidraw → rendered .svg
site/                       GitHub Pages landing page (static HTML/CSS/JS)
gradle/libs.versions.toml   version catalog (source of truth for pins)
```

## Scripts

| Command | What it does |
|---|---|
| `scripts/android-build.sh :app:assembleDebug` | Build a debug APK in the Linux container |
| `scripts/android-build.sh test` | JUnit + Robolectric + Roborazzi verify (the screenshot goldens) |
| `scripts/android-build.sh test spotlessCheck lint :app:assembleDebug` | Full gate |
| `scripts/android-build.sh fix` | `spotlessApply`; copies formatted Kotlin/Gradle sources back |
| `scripts/android-build.sh :app:testDebugUnitTest --tests "com.macjuu.nanoclawtalk.ui.ScreenshotsTest" -Proborazzi.test.record=true` | Re-record screenshot goldens into `build/outputs/roborazzi/goldens/` |
| `scripts/secret-scan.sh` | Credential scan over tracked and staged files |
| `scripts/check-readme.sh` | Structural README check (sections, links, placeholders) |
| `scripts/create-release-keystore.sh` | One-time release signing key creation |
| `node docs/diagrams/tools/spec-to-diagram.mjs docs/diagrams/src/how-it-works.diagram.json` | Rebuild the architecture diagram from its spec (then render + validate, see `docs/diagrams/README.md`) |

## Testing

`scripts/android-build.sh test` runs JUnit + Robolectric on the JVM — there is no emulator,
and no adb on the device. Compose UI tests run under Robolectric with the SDK pinned to 33.
Roborazzi screenshot tests compare against the 24 committed goldens on every run (recorded
only in the Linux container — see [`docs/DESIGN.md`](docs/DESIGN.md)). CI runs
`test spotlessCheck lint` (on changes that can affect the build and on PRs), the secret
scan and the README check. Device verification is the short manual checklist in
[`docs/VERIFICATION.md`](docs/VERIFICATION.md).

## Deployment

- **Releases** — pushing a `v*` tag runs `.github/workflows/release.yml`, which builds a
  signed APK in the container, verifies its certificate fingerprint, and attaches the APK +
  checksum to a GitHub Release. Installing and host setup:
  [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md); cutting a release: [`docs/RELEASING.md`](docs/RELEASING.md).
- **Homepage** — `site/` is published to GitHub Pages by `.github/workflows/pages.yml` at
  <https://niels-emmer.github.io/nanoclaw-talk/>.
- **Host** — the nanoclaw `mobile` channel runs in your own NanoClaw fork; see
  [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Roadmap

What 1.0 does not include yet — and what is not planned — is in
[`docs/ROADMAP.md`](docs/ROADMAP.md).

## Contributing

Fork, branch, run the gate, open a PR — see [`CONTRIBUTING.md`](CONTRIBUTING.md). Security
issues go through private reporting, not a public issue: [`SECURITY.md`](SECURITY.md).

## Credits

- **Built with [OpenCode](https://opencode.ai)** — the open-source coding agent — running
  **DeepSeek V4.1 Flash** (opencode-go). The `mobile` host channel, the app and these docs
  were written in that pairing, with a human making every design call; an early research
  pass used Gemini.
- **[NanoClaw](https://nanoclaw.dev)** — the self-hosted agent framework this client talks to.
- **[ntfy](https://ntfy.sh)** and the **UnifiedPush** connector — self-hosted notifications
  and wake-and-speak.
- **Kotlin, Jetpack Compose, Room, WorkManager, DataStore, Ktor, Hilt** — the Android stack;
  **multiplatform-markdown-renderer** for GFM replies; **Roborazzi** for screenshot goldens;
  **Inter** (SIL OFL) for the typeface. Licences in [`THIRD_PARTY.md`](THIRD_PARTY.md).

## License

[MIT](LICENSE) © 2026 Niels Emmer. Third-party components and their licences are listed in
[`THIRD_PARTY.md`](THIRD_PARTY.md).
