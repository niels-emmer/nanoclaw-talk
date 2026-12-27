# NanoClaw Talk

An Android app for talking to your [NanoClaw](https://nanoclaw.dev) orchestrator. It is a
bring-your-own-host client: point it at your own NanoClaw host, and chat or speak to the agent
you already message on other surfaces. Voice runs through Android's on-device speech engines —
audio never leaves the phone except as text sent to your own host.

> **Status: Slices 0–2 (foundations; async transport + text chat; voice).** The app connects
> to a NanoClaw host's `mobile` channel over Tailscale, replays events by cursor, keeps an
> offline-friendly outbound queue, and speaks/listens on-device. Hardening is the remaining
> slice — see [Roadmap](#roadmap) and [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## How it works (target design)

```
Phone (NanoClaw Talk)                         Your host (NanoClaw + Tailscale)
┌────────────────────────────┐   HTTPS /    ┌──────────────────────────────────┐
│ chat + push-to-talk voice  │  Tailscale   │ nanoclaw `mobile` channel        │
│ cursor event replay        │─────────────▶│  POST …/messages  → 202 + cursor │
│ on-device STT / TTS        │◀─────────────│  GET  …/events?after=<cursor>    │
└─────────────┬──────────────┘              └──────────────────────────────────┘
              │ ntfy app (opaque ping, deep link — no message content)
              ▼
   self-hosted ntfy  ──▶  notification: "Marvin replied — tap to open"
```

- **Async transport, never a blocking request.** A turn can take minutes; the app posts an
  idempotent message, gets `202 {job_id, cursor}` immediately, and replays events by cursor
  when the phone is ready. No request timeouts, no Doze pain.
- **Separate mobile thread on the same agent.** Same memory and workspace as your other
  channels; the app's thread is its own conversation, with the server as the source of truth.
- **Tailscale-only.** The API is reachable only on your tailnet; nothing new is exposed to
  the internet.
- **Opaque wakeup via ntfy.** Only a ping ("replied — tap to open") travels through ntfy;
  the reply content is fetched over the tailnet API.
- **Voice on device.** Tap **Talk**, speak, and the transcript lands in the composer for
  editing before Send. Android's on-device `SpeechRecognizer` (auto-stops on silence) and
  `TextToSpeech` speak new replies while the app is open — no bundled ONNX models, no cloud
  audio. The microphone foreground service runs only while listening; playback only while
  speaking.

## Roadmap

| Slice | Scope | State |
|---|---|---|
| **0 — Foundations** | Repo scaffold, pinned Kotlin/Compose toolchain in Docker, CI, signed release workflow, settings (host URL + sealed token), diagnostics placeholder | **Built** |
| **1 — Async transport + text chat** | nanoclaw `mobile` channel adapter (`POST /messages`, `GET /events` cursor replay, history), Room queue + retry, chat UI, ntfy ping + deep link | **Built** |
| **2 — Voice** | Tap-to-talk with VAD auto-stop, mic foreground service while recording, on-device STT, editable transcript, TTS with Markdown stripped, playback service only while speaking | **Built** |
| **3 — Hardening → daily driver** | Airplane-mode and Wi-Fi↔5G handoffs, force-stop mid-turn, reinstall restores history, two weeks daily driver | Next |

Out of scope for v1: approvals, sub-agent tree, multi-agent picker, wake word, Bluetooth
specifics, bundled STT/TTS models.

## Tech stack

Kotlin 2.4 · Jetpack Compose (Material 3, dynamic colour) · Hilt (KSP) · DataStore ·
Room · WorkManager · Ktor client (OkHttp) + kotlinx-serialization · Kotlin coroutines ·
Keystore AES-GCM for the token · minSdk 31 · targetSdk 36 · compileSdk 37 · arm64-v8a only.

Pinned versions live in [`gradle/libs.versions.toml`](gradle/libs.versions.toml) — the source
of truth.

## Building

There is no JDK, Gradle or Android SDK on the development machine, and no adb on the phone.
The container is the canonical build:

```bash
scripts/android-build.sh :app:assembleDebug          # assemble
scripts/android-build.sh test spotlessCheck lint    # full gate
scripts/android-build.sh fix                        # format; copies fixes back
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

Host-side setup (nanoclaw `mobile` channel, `tailscale serve` route, ntfy user/topic):
[`docs/DEPLOYMENT.md`](docs/DEPLOYMENT.md#what-the-phone-needs-from-the-host-slice-1).

## Repository structure

```
app/                        single Gradle module (Compose + Hilt)
  src/main/kotlin/…/        application, settings, data (api/Room/repo), work, voice, diagnostics, ui
  src/test/kotlin/…/        JUnit + Robolectric tests
docker/android-build/       pinned JDK 21 + Android SDK toolchain image
scripts/                    android-build.sh, secret-scan.sh, create-release-keystore.sh
.github/workflows/          ci (gate), secrets (scan), release (signed APK)
docs/                       ARCHITECTURE, DEVELOPMENT, DEPLOYMENT, decision-log, threat-models
gradle/libs.versions.toml   version catalog (source of truth for pins)
```

## Testing

`scripts/android-build.sh test` runs JUnit + Robolectric on the JVM — there is no emulator
and no adb on the device. Compose UI tests run under Robolectric with the SDK pinned to 33
(Espresso's event injector needs `InputManager.getInstance()`, removed in API 34). CI runs
`test spotlessCheck lint` on every push. Verification is adb-free by design: in-app
diagnostics, server logs and a manual checklist per slice.

## Security

See [`SECURITY.md`](SECURITY.md). Report vulnerabilities privately via GitHub's private
vulnerability reporting on this repository.

## Contributing

See [`CONTRIBUTING.md`](CONTRIBUTING.md).

## License

[MIT](LICENSE) © 2026 Niels Emmer
