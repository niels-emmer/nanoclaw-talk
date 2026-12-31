# NanoClaw Talk

> **Your agent lives on your server. This puts it in your pocket — on a hardware key.**

[![CI](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml/badge.svg)](https://github.com/niels-emmer/nanoclaw-talk/actions/workflows/ci.yml)
[![Latest release](https://img.shields.io/github/v/release/niels-emmer/nanoclaw-talk)](https://github.com/niels-emmer/nanoclaw-talk/releases/latest)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
[![Homepage](https://img.shields.io/badge/homepage-niels--emmer.github.io%2Fnanoclaw--talk-2dd4bf)](https://niels-emmer.github.io/nanoclaw-talk/)

**Why another chat client?** Because this one is a remote for the agent you already
self-host, not a tenant in someone else's cloud. Hold a hardware key, speak, and the reply
comes back while your phone is still in your pocket; open the app and the same thread is a
lean, private chat — Markdown, photos, reactions, agent questions, search, sessions —
talking only to your own NanoClaw host. No account, no cloud, no Firebase, no relay you
don't run. Built for people who run their own agent and want it reachable in one second,
without a laptop.

<p align="center">
  <img src="docs/screenshots/conversation-dark.png" alt="Dark mode conversation: a Markdown reply with a copyable code block" width="220">
  <img src="docs/screenshots/reactions-light.png" alt="Light mode: long-press reaction bar on an agent reply" width="220">
  <img src="docs/screenshots/talk-light.png" alt="Light mode: the Talk push-to-talk overlay on top of the conversation" width="220">
  <img src="docs/screenshots/settings-dark.png" alt="Dark mode settings: connection method, URL and token" width="220">
</p>

## Features

- **Push-to-talk from a hardware key.** A side-key routine pointing at **Talk** opens a
  minimal overlay — also from the lock screen, screen staying dark — that listens
  immediately, auto-stops on silence, sends the transcript and leaves. Two small buttons
  hand off to typing or the camera instead.
- **Wake-and-speak.** An opaque UnifiedPush ping wakes the app on a reply, syncs it and
  reads it aloud; silent / vibrate / Do Not Disturb stays silent and just notifies.
- **A lean chat that keeps up.** Markdown replies with one-tap copyable code blocks,
  editable voice transcripts, **Stop** for a long-running turn, and an outbox that queues
  offline and retries once with the same key.
- **Your agent can ask you.** A question arrives as a card with up to four options — and as
  a notification with the same buttons — so you answer without opening the app and the
  agent carries on.
- **Reply from the notification.** Type a reply in the shade, see an unread count on the
  notification, or share text, links and photos into the app from anywhere.
- **One-tap reactions.** Long-press a reply to send 👍 good bot, 👎 bad bot, ✅ agree /
  confirm or ❓ do not understand — readable text to the agent, a quiet pill on the bubble.
- **Photos, compressed on-device.** Shoot from the composer (or the Talk overlay) or share
  an image: at most 1280 px JPEG, EXIF/GPS stripped, sent with your draft as the caption.
- **Search, nudges and state at a glance.** Find any message and jump to it, send `status?`
  or `continue` in one tap, and see the agent, model, context use and last activity under
  the top bar.
- **Sessions and context.** Start a fresh session, read older ones without touching them,
  or ask the agent to compact its context — each session keeps its own cache, outbox and
  cursor.
- **Private by construction.** On-device speech recognition and TTS, a Keystore-sealed
  token, your host over Tailscale (default) or a whitelisted public HTTPS route, no
  analytics, no cloud account.

## How it works

![NanoClaw Talk on the phone, the nanoclaw mobile channel on your host, the agent group behind it, and the opaque ntfy ping that wakes the app](docs/diagrams/how-it-works.svg)

The phone talks to the `mobile` channel adapter in your NanoClaw fork over one bearer-token
HTTPS API — turns in, a cursor of events out (replies, questions, cancellations), plus
state, sessions and attachments. The host pings ntfy (or your UnifiedPush endpoint) with an
opaque message — never content, at most the assistant name and "replied — tap to open" /
"asks a question — tap to open" — so the app can wake, sync and speak. The app is this repo;
the host half is the adapter. Wire contract, client
behaviour and threat models: [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and
[`docs/threat-models/`](docs/threat-models/). The diagram is generated from
[`docs/diagrams/src/how-it-works.diagram.json`](docs/diagrams/src/how-it-works.diagram.json)
(see [`docs/diagrams/README.md`](docs/diagrams/README.md) to rebuild it).

## Quick start

### Install on your phone

1. Download the signed APK from the
   [latest release](https://github.com/niels-emmer/nanoclaw-talk/releases/latest/download/app-release.apk)
   in the phone browser (allow "install unknown apps" for the browser once).
2. Prepare your NanoClaw host: everything for the host side ships in this repo — the
   `mobile` channel adapter + core seams in [`host/nanoclaw/`](host/nanoclaw/) and
   [`host/install-mobile.sh`](host/install-mobile.sh) (clean NanoClaw v2.1.x at commit
   `b28c9179`), a `tailscale serve` route (optionally a whitelisted public HTTPS proxy), and
   an ntfy user/topic. The checklist is in
   [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md#what-the-phone-needs-from-the-host), or hand
   [`host/ORCHESTRATOR_PROMPT.md`](host/ORCHESTRATOR_PROMPT.md) to an agent on the host to
   install and wire it (the `host/wire-mobile.sh` script does the database rows).
3. In the app: **Settings → Connection** — pick **Tailscale** (default) or **Public HTTPS**,
   enter the URL for that method (e.g. `https://your-host.tailnet.ts.net/nanoclaw`) and the
   host's `MOBILE_AUTH_TOKEN`; press **Test**, then **Save**.
4. **Settings → Notifications** — server, topic, username and publish token are prefilled
   from your host; press **Test** to publish a test notification, then **Save**. Make the
   ntfy app the UnifiedPush distributor and set its battery to unrestricted.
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
- **Talk from a key** — the **Talk** launcher entry or the static Talk shortcut (e.g. from
  a hardware-key routine) opens the PTT overlay listening immediately: speak → auto-send →
  finish. Beside **Stop**, the keyboard button opens the app with the composer focused and
  the keyboard up, and the camera button opens the camera and sends the capture as a photo
  turn. The `com.macjuu.nanoclawtalk.action.PTT` action and `nanoclawtalk://ptt` open the
  overlay in *Tap to talk* instead.
- **Hear the answer** — foreground replies are spoken once; when the phone is locked the
  opaque UnifiedPush ping wakes the app to sync and speak (or just notify in silent/DND).
- **Search and sessions** — overflow → **Search**, **Sessions**, **New session**, **Compact
  context**.
- **Diagnostics** — app/device facts, voice timings, foreground-service state and push-wake
  status; copy or share the report (no content, no secrets).

## Tech stack

Kotlin 2.4 · Jetpack Compose (Material 3, fixed brand palette, bundled Inter) · Hilt (KSP) ·
Room · WorkManager · DataStore · Ktor (OkHttp) + kotlinx-serialization ·
multiplatform-markdown-renderer-m3 0.46.0 · UnifiedPush connector 3.3.6 · Keystore AES-GCM ·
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
host/                       NanoClaw-side bundle: adapter + seams, installer, wiring script, orchestrator prompt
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
Roborazzi screenshot tests compare against the committed goldens on every run (recorded only
in the Linux container — see [`docs/DESIGN.md`](docs/DESIGN.md)). CI runs
`test spotlessCheck lint` (on changes that can affect the build and on PRs), the secret scan
and the README check. Device verification is the short manual checklist in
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

What NanoClaw Talk does not include yet — and what is not planned — is in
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
