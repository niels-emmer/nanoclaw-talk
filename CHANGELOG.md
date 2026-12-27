# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.3.0] — 2026-12-27

Slice 2 — voice.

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

Slice 1 — async transport + text chat.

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

Slice 0 — foundations.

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
- Docs: architecture and slice plan, development guide, deployment/signing runbook,
  decision log, Slice 0 threat model.
