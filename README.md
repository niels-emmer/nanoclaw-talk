# NanoClaw Talk

> An Android client for your self-hosted [NanoClaw](https://nanoclaw.dev) agent — hardware-key
> push-to-talk, spoken replies while the phone is locked, and voice that never leaves the device.

[![CI](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml/badge.svg)](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/niels-emmer/nanoclaw-talk)](https://github.com/niels-emmer/nanoclaw-talk/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Homepage](https://img.shields.io/badge/homepage-niels--emmer.github.io%2Fnanoclaw--talk-2dd4bf)](https://niels-emmer.github.io/nanoclaw-talk/)

<p align="center">
  <img src="docs/screenshots/conversation-dark.png" alt="NanoClaw Talk conversation screen in dark mode" width="300">
  <img src="docs/screenshots/ptt-listening-dark.png" alt="Push-to-talk overlay listening" width="300">
  <img src="docs/screenshots/settings-full-dark.png" alt="Settings screen with connection, notifications, voice and appearance cards" width="300">
</p>

NanoClaw Talk is a bring-your-own-host Android app for talking to the agent you already message
on other surfaces. Point it at your own NanoClaw host, and it becomes a fast, voice-first
remote: press a hardware key and talk, read Markdown replies in a deliberately designed dark or
light UI, or let it speak the answer to you while the phone is locked in your pocket. Voice runs
through Android's on-device speech engines, the API is reachable only over your Tailscale
tailnet, and wakeups arrive through the self-hosted ntfy app via UnifiedPush — no cloud
account, no Firebase, no relay you don't run.

## Features

- **Wake-and-speak.** An agent reply while the phone is locked and the app swiped away wakes the
  app through an opaque UnifiedPush push (distributor: the ntfy app), syncs the reply over
  Tailscale and reads it aloud. Silent / vibrate / Do Not Disturb stays silent and just notifies;
  a notification tap plays the latest unspoken reply once. One persisted `last_spoken_seq`
  prevents double-speak across foreground, push and notification tap.
- **Hardware-key push-to-talk.** A Good Lock Routines+/RegiStar gesture (or a shortcut / the
  **Talk** launcher entry) opens a minimal PTT overlay straight from the lock screen, with the
  display staying dark. It listens immediately, auto-stops on silence, sends the transcript and
  leaves — no draft, no editing step.
- **On-device voice.** Android's on-device `SpeechRecognizer` (live partials, VAD auto-stop,
  editable transcript) and system `TextToSpeech` (Markdown stripped to prose, configurable
  speech rate). Audio is never recorded or uploaded; only text goes to your host.
- **One-tap reactions.** Long-press a reply to react with 👍 good bot, 👎 bad bot, ✅ agree /
  confirm or ❓ don't understand — shown as a pill on the bubble while Marvin gets a readable
  text response in the background.
- **Photos for Marvin.** Tap the camera button in the composer to take a photo; it is
  compressed on the device (≤ 1280 px JPEG, no EXIF) and sent to your agent with the current
  draft as an optional caption. The image shows in the conversation and is fetched back from
  your host on replay.
- **Your host only.** Async transport (`POST …/webhook/mobile/messages` → `202` + cursor,
  `GET …/webhook/mobile/events?after=`) over a Tailscale-only HTTPS route, with an offline
  outbound queue, idempotent retries and a bearer token sealed by the Android Keystore.
- **A designed "technical" UI.** Fixed slate/cyan (dark-first) and paper/ink (light) palettes,
  bundled Inter, monospace labels, 12 dp radii, Markdown replies with copyable code blocks, day
  separators, typing dots, a voice orb and a System / Light / Dark theme switch.
- **Settings that test themselves.** Test the host connection and an ntfy test publish before
  saving; check the device TTS engine and English voice; tune speech rate and when replies are
  spoken; credentials sealed at rest.

## How it works

![NanoClaw Talk on the phone, the nanoclaw mobile channel on your host, the agent group behind it, and the opaque ntfy ping that wakes the app](docs/diagrams/how-it-works.svg)

The host half — the nanoclaw `mobile` channel adapter — lives in your NanoClaw fork; this repo
is the app. The diagram is generated from
[`docs/diagrams/src/how-it-works.diagram.json`](docs/diagrams/src/how-it-works.diagram.json)
(see [`docs/diagrams/README.md`](docs/diagrams/README.md) to rebuild it). Wire contract and
threat models: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md),
[`docs/threat-models/`](docs/threat-models/).

## Tech stack

Kotlin 2.4 · Jetpack Compose (Material 3, fixed brand palette, bundled Inter) · Hilt (KSP) ·
Room · WorkManager · DataStore · Ktor (OkHttp) + kotlinx-serialization ·
multiplatform-markdown-renderer-m3 · UnifiedPush connector 3.3.6 · Keystore AES-GCM ·
minSdk 31 · targetSdk 36 · compileSdk 37 · arm64-v8a only.

Pinned versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml) — the source of
truth.

## Quick start

### Install on your phone

1. Download the signed APK from the
   [latest release](https://github.com/niels-emmer/nanoclaw-talk/releases/latest/download/app-release.apk)
   in the phone browser (allow "install unknown apps" for the browser once).
2. Prepare your NanoClaw host: the `mobile` channel adapter, a `tailscale serve` route, and an
   ntfy user/topic — follow
   [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md#what-the-phone-needs-from-the-host).
3. In the app: **Settings → Connection** — server URL (e.g.
   `https://your-host.tailnet.ts.net/nanoclaw`) and the host's `MOBILE_AUTH_TOKEN`; press
   **Test**, then **Save**.
4. **Settings → Notifications** — the server, topic and publish token are prefilled from your
   host; press **Test** to publish a test notification, then **Save** to store the token on the
   device. Make the ntfy app the UnifiedPush distributor and set its battery to unrestricted.
5. Optional: map **Talk** to a side-button gesture (Modes & Routines / Routines+ or RegiStar)
   for lock-screen push-to-talk.

No adb, no developer options, no Play Services.

### Build from source

There is no JDK, Gradle or Android SDK on the development machine, and no adb on the phone; the
Docker toolchain is the canonical build (linux/amd64, JDK 21, Android SDK 37):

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
| `MOBILE_AUTH_TOKEN` | yes | Bearer token the app sends over the tailnet (distinct from `TASKER_WEBHOOK_TOKEN`) |
| `MOBILE_PLATFORM_ID` | no | Platform id for the single mobile thread (default `niels-app`) |
| `MOBILE_NTFY_URL` | for push | Base URL of your ntfy server |
| `MOBILE_NTFY_TOPIC` | for push | Protected topic for the opaque completion ping |
| `MOBILE_NTFY_TOKEN` | for push | ntfy access token (write access to the topic) |
| `MOBILE_DEEP_LINK` | no | Click URL in the ping (default `nanoclawtalk://open`) |
| `MOBILE_PUSH_ALLOWED_HOST` | no | Allow-list for UnifiedPush endpoint registration (default: host of `MOBILE_NTFY_URL`) |
| `ASSISTANT_NAME` | no | Name used in the opaque notification text |

### In the app

| Setting | Where | Notes |
|---|---|---|
| Server URL + access token | Settings → Connection | HTTPS off loopback; token sealed with a Keystore AES-GCM key, excluded from backup; **Test** calls the events endpoint |
| ntfy server, topic, username, password, access token | Settings → Notifications | Prefilled from the host's `GET /webhook/mobile/notifications` (token masked until Save, local values never overwritten); secrets sealed; **Test** publishes one opaque notification via `NtfyApi` (bearer or Basic auth); clear-stored actions |
| TTS engine, speech rate, Speak replies | Settings → Voice | Engine picker (System default + every installed TTS engine, used for probe and speech), 0.7×–1.5× rate, policy Always / Not in silent mode or DND / Never, system TTS settings shortcut |
| Theme | Settings → Appearance | System / Light / Dark, persisted and applied on launch |

## Usage

- **Talk in the chat** — type or tap the voice orb; the live transcript fills the composer and
  is sent only when you press Send. Replies render Markdown with copyable code blocks
  (long-press a bubble to copy its raw text).
- **Talk from a key** — the **Talk** launcher entry, the static shortcut, the
  `com.macjuu.nanoclawtalk.action.PTT` action or `nanoclawtalk://ptt` opens the PTT overlay:
  listen → auto-send → finish.
- **Hear the answer** — foreground replies are spoken once; when the phone is locked the host's
  opaque UnifiedPush push wakes the app to sync and speak (or just notify in silent/DND).
- **Diagnostics** — app/device facts, voice timings, foreground-service state and push-wake
  status; copy or share the report (no content, no secrets).

## Screenshots

| Conversation (light) | Listening | Settings (dark) | Diagnostics (dark) |
|---|---|---|---|
| ![Conversation, light](docs/screenshots/conversation-light.png) | ![Listening](app/src/test/screenshots/conversation-listening-light.png) | ![Settings full, dark](docs/screenshots/settings-full-dark.png) | ![Diagnostics, dark](docs/screenshots/diagnostics-dark.png) |

Every state in [`app/src/test/screenshots/`](app/src/test/screenshots/) is a Roborazzi golden
verified by the test run — light and dark, font scales 1.5/2.0, PTT, failed/setup states. See
[`docs/DESIGN.md`](docs/DESIGN.md).

## Repository structure

```
app/                        single Gradle module (Compose + Hilt)
  src/main/kotlin/…/        application, settings, data (api/Room/repo), work, voice,
                            push, ptt, diagnostics, ui (theme, components, screens)
  src/test/kotlin/…/        JUnit + Robolectric + Roborazzi screenshot tests
  src/test/screenshots/     committed screenshot goldens (verified by the test run)
docker/android-build/       pinned JDK 21 + Android SDK toolchain image
scripts/                    android-build.sh, secret-scan.sh, create-release-keystore.sh, check-readme.sh
.github/workflows/          ci (gate), release (signed APK), pages (site), secrets, readme
docs/                       ARCHITECTURE, DESIGN, DEVELOPMENT, DEPLOYMENT, decision-log,
                            threat-models, screenshots, licences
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

`scripts/android-build.sh test` runs JUnit + Robolectric on the JVM — there is no emulator and
no adb on the device. Compose UI tests run under Robolectric with the SDK pinned to 33.
Roborazzi screenshot tests compare against the 22 committed goldens on every run (recorded only
in the Linux container — see [`docs/DESIGN.md`](docs/DESIGN.md)). CI runs
`test spotlessCheck lint`, the secret scan and the README check on every push. Verification is
adb-free by design: in-app diagnostics, host logs and a manual checklist on the phone.

## Deployment

- **Releases** — pushing a `v*` tag runs `.github/workflows/release.yml`, which builds a signed
  APK in the container, verifies its certificate fingerprint against the repository variable,
  and attaches the APK + checksum to a GitHub Release. Details:
  [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).
- **Homepage** — `site/` is published to GitHub Pages by `.github/workflows/pages.yml` at
  <https://niels-emmer.github.io/nanoclaw-talk/>.
- **Host** — the nanoclaw `mobile` channel runs in your own NanoClaw fork; see
  [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Contributing

Fork, branch, run the gate, open a PR — see [`CONTRIBUTING.md`](CONTRIBUTING.md). Security
issues go through private reporting, not a public issue: [`SECURITY.md`](SECURITY.md).

## License

[MIT](LICENSE) © 2026 Niels Emmer. Third-party components and their licences are listed in
[`THIRD_PARTY.md`](THIRD_PARTY.md).
