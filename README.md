# NanoClaw Talk

An Android app for talking to your [NanoClaw](https://nanoclaw.dev) orchestrator. It is a
bring-your-own-host client: point it at your own NanoClaw host, and chat or speak to the agent
you already message on other surfaces. Voice runs through Android's on-device speech engines —
audio never leaves the phone except as text sent to your own host.

> **Status: Slices 0–2, 4 and 5 (foundations; async transport + text chat; voice; UI
> redesign; hardware-key PTT + wake-and-speak).** The app connects to a NanoClaw host's
> `mobile` channel over Tailscale, replays events by cursor, keeps an offline-friendly
> outbound queue, speaks/listens on-device, renders the conversation with a designed
> "Technical" visual system, and can talk from a hardware-key trigger and speak replies that
> arrive while the phone is locked. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md),
> [`docs/DESIGN.md`](docs/DESIGN.md) and [Roadmap](#roadmap).

## How it works

![NanoClaw Talk on the phone, the nanoclaw mobile channel on your host, the agent group behind it, and the opaque ntfy ping that wakes the app](docs/diagrams/how-it-works.svg)

The host half of the picture — the nanoclaw `mobile` channel adapter — lives in your
NanoClaw fork, not in this repo; this repo is the app. The diagram is generated from
[`docs/diagrams/src/how-it-works.diagram.json`](docs/diagrams/src/how-it-works.diagram.json)
(see [`docs/diagrams/README.md`](docs/diagrams/README.md) to rebuild it).

- **Async transport, never a blocking request.** A turn can take minutes; the app posts an
  idempotent message, gets `202 {job_id, cursor}` immediately, and replays events by cursor
  when the phone is ready. No request timeouts, no Doze pain.
- **Separate mobile thread on the same agent.** Same memory and workspace as your other
  channels; the app's thread is its own conversation, with the server as the source of truth.
- **Tailscale-only.** The API is reachable only on your tailnet; nothing new is exposed to
  the internet.
- **Opaque wakeup via ntfy.** Only a ping ("replied — tap to open") travels through ntfy;
  the reply content is fetched over the tailnet API.
- **Voice on device.** Tap the mic orb, speak, and the transcript lands in the composer for
  editing before Send. Android's on-device `SpeechRecognizer` (auto-stops on silence) and
  `TextToSpeech` speak new replies while the app is open — no bundled ONNX models, no cloud
  audio. The microphone foreground service runs only while listening; playback only while
  speaking.
- **Hardware-key PTT.** A trigger (Good Lock Routines+/RegiStar, a shortcut, or the **Talk**
  entry) opens the PTT overlay, listens immediately, auto-stops on silence, auto-sends and
  leaves — from the lock screen too, with the screen staying dark.
- **Wake-and-speak.** When Marvin replies while the phone is locked (app swiped away), the
  host sends an opaque UnifiedPush ping via the ntfy app; the app wakes in the
  raise-to-foreground window, syncs the reply over Tailscale and speaks it — no touch needed.
  Silent/vibrate/DND stays silent and only notifies; tapping the notification plays the
  latest unspoken reply once. A single persisted `last_spoken_seq` prevents double-speak.

## Screenshots

| Conversation (dark) | Conversation (light) |
|---|---|
| ![Conversation, dark](docs/screenshots/conversation-dark.png) | ![Conversation, light](docs/screenshots/conversation-light.png) |

| Settings (dark) | Diagnostics (dark) |
|---|---|
| ![Settings, dark](docs/screenshots/settings-dark.png) | ![Diagnostics, dark](docs/screenshots/diagnostics-dark.png) |

| PTT overlay (dark) | PTT permission (light) |
|---|---|
| ![PTT overlay, dark](docs/screenshots/ptt-listening-dark.png) | ![PTT permission, light](docs/screenshots/ptt-permission-light.png) |

More in [`docs/screenshots/`](docs/screenshots/) — every state is captured by the Roborazzi
screenshot tests under `app/src/test/screenshots/` (see [`docs/DESIGN.md`](docs/DESIGN.md)).

## Roadmap

| Slice | Scope | State |
|---|---|---|
| **0 — Foundations** | Repo scaffold, pinned Kotlin/Compose toolchain in Docker, CI, signed release workflow, settings (host URL + sealed token), diagnostics placeholder | **Built** |
| **1 — Async transport + text chat** | nanoclaw `mobile` channel adapter (`POST /messages`, `GET /events` cursor replay, history), Room queue + retry, chat UI, ntfy ping + deep link | **Built** |
| **2 — Voice** | Tap-to-talk with VAD auto-stop, mic foreground service while recording, on-device STT, editable transcript, TTS with Markdown stripped, playback service only while speaking | **Built** |
| **3 — Hardening → daily driver** | Airplane-mode and Wi-Fi↔5G handoffs, force-stop mid-turn, reinstall restores history, two weeks daily driver | In progress (manual soak) |
| **4 — UI/design overhaul** | "Technical" visual system — theme tokens, component library, conversation rebuild (Markdown, typing dots, voice orb, IME insets, scroll button), Settings + Diagnostics rebuild, splash + icon, a11y/i18n/fontScale, Roborazzi screenshots | **Built** |
| **5 — Hardware-key PTT + wake-and-speak** | PTT activity + shortcut, UnifiedPush wake-and-speak via ntfy, single reply announcer, host push endpoint | **Built** |

Out of scope for v1: approvals, sub-agent tree, multi-agent picker, wake word, Bluetooth
specifics, bundled STT/TTS models.

## Tech stack

Kotlin 2.4 · Jetpack Compose (Material 3, fixed brand palette, bundled Inter) · Hilt (KSP) ·
DataStore · Room · WorkManager · Ktor client (OkHttp) + kotlinx-serialization ·
multiplatform-markdown-renderer-m3 · UnifiedPush connector (ntfy distributor) · Kotlin
coroutines · Keystore AES-GCM for the token · minSdk 31 · targetSdk 36 · compileSdk 37 ·
arm64-v8a only.

Pinned versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml) — the source
of truth.

## Building

There is no JDK, Gradle or Android SDK on the development machine, and no adb on the phone.
The container is the canonical build:

```bash
scripts/android-build.sh :app:assembleDebug          # assemble
scripts/android-build.sh test spotlessCheck lint :app:assembleDebug   # full gate
scripts/android-build.sh fix                        # format; copies fixes back

# Screenshots: the gate verifies the committed goldens; record only in the container:
scripts/android-build.sh :app:testDebugUnitTest --tests "com.macjuu.nanoclawtalk.ui.ScreenshotsTest" \
  -Proborazzi.test.record=true                     # writes build/outputs/roborazzi/goldens/
```

The first run builds `docker/android-build` (linux/amd64) and takes several minutes; later
runs reuse the `nanoclawtalk-gradle-home` volume. See [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md).

## Installing on the phone

Builds are distributed as signed APKs on the [Releases](../../releases) page. Download the
APK in the phone browser and install (allow "install unknown apps" for the browser once).
No adb, no developer options. Details: [`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md).

## Configuration

In the app: **Settings → Server URL** — e.g. `https://your-host.tailnet.ts.net/nanoclaw`
(plain HTTP only for loopback) — and **Access token** (the host's `MOBILE_AUTH_TOKEN`).
The token is encrypted with a non-exportable Android Keystore key before it touches disk and
is excluded from Android backup. Tapping the ntfy notification ("… replied — tap to open")
opens the app via `nanoclawtalk://open` and replays the event cursor.

Settings also covers: **Notifications** (ntfy server/topic/credentials, sealed at rest, with
a Test publish and Save), **Voice** (device text-to-speech status, speech rate 0.7×–1.5×,
Speak replies policy — Always / not in silent mode or DND / Never — and a shortcut to the
system TTS settings), and **Appearance** (System / Light / Dark theme).

Host-side setup (nanoclaw `mobile` channel, `tailscale serve` route, ntfy user/topic):
[`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md#what-the-phone-needs-from-the-host-slice-1).

## Repository structure

```
app/                        single Gradle module (Compose + Hilt)
  src/main/kotlin/…/        application, settings, data (api/Room/repo), work, voice,
                            push, ptt, diagnostics, ui (theme, components, screens)
  src/test/kotlin/…/        JUnit + Robolectric + Roborazzi screenshot tests
  src/test/screenshots/     20 committed screenshot goldens (verified by the test run)
docker/android-build/       pinned JDK 21 + Android SDK toolchain image
scripts/                    android-build.sh, secret-scan.sh, create-release-keystore.sh
.github/workflows/          ci (gate), secrets (scan), release (signed APK)
docs/                       ARCHITECTURE, DESIGN, DEVELOPMENT, DEPLOYMENT, decision-log,
                            threat-models, screenshots, licences
docs/diagrams/              how-it-works diagram: spec → .excalidraw → rendered .svg
gradle/libs.versions.toml   version catalog (source of truth for pins)
```

## Testing

`scripts/android-build.sh test` runs JUnit + Robolectric on the JVM — there is no emulator
and no adb on the device. Compose UI tests run under Robolectric with the SDK pinned to 33
(Espresso's event injector needs `InputManager.getInstance()`, removed in API 34). Roborazzi
screenshot tests verify the committed goldens on every run (recording happens only in the
Linux container; see [`docs/DESIGN.md`](docs/DESIGN.md)). CI runs `test spotlessCheck lint`
on every push. Verification is adb-free by design: in-app diagnostics, server logs and a
manual checklist per slice.

## Security

See [`SECURITY.md`](SECURITY.md). Report vulnerabilities privately via GitHub's private
vulnerability reporting on this repository.

## Contributing

See [`CONTRIBUTING.md`](CONTRIBUTING.md).

## License

[MIT](LICENSE) © 2026 Niels Emmer
