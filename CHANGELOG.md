# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project uses
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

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
