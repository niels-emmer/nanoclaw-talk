# Development

## The container is the build

The project builds in a pinned Docker image (linux/amd64, JDK 21, Android SDK 37), so
local machines, CI and releases use the same toolchain. There is no emulator step and no
adb: verification is the JVM/Robolectric/Roborazzi suite plus the device checklist in
[`VERIFICATION.md`](VERIFICATION.md). The Docker image is the single build entrypoint:

```bash
scripts/android-build.sh :app:assembleDebug          # assemble
scripts/android-build.sh test                        # unit + Robolectric tests
scripts/android-build.sh test spotlessCheck lint    # full gate — run before a commit
scripts/android-build.sh :app:test --tests "com.macjuu.nanoclawtalk.settings.ServerUrlValidatorTest"
scripts/android-build.sh fix                        # spotlessApply, formatted sources copied back
scripts/secret-scan.sh                              # credential scan over tracked files
bash scripts/check-readme.sh README.md              # README structure/link/placeholder check
```

The first invocation builds the toolchain image (`docker/android-build`, linux/amd64, JDK 21,
SDK 37) and downloads dependencies into the `nanoclawtalk-gradle-home` volume; later runs
are warm. Artefacts land on the host where a normal Gradle build would put them
(`app/build/outputs/apk/debug/app-debug.apk`, `app/build/reports/…`).

### Toolchain traps

- **linux/amd64 is required** — Google ships no linux-aarch64 Android build tools.
- **The build runs in a container-native copy of the tree** — Gradle/Kotlin caches misbehave
  on Docker Desktop's macOS bind mounts. Never run `./gradlew` via a bare `docker run` with a
  workspace bind mount; the script does the copy, the copy-back and the named volume.
- **`fix` is the only way to format** — `spotlessApply` inside the discarded copy cannot
  change your working tree; the script copies only `.kt` / `.gradle.kts` back.
- **AGP 9 has built-in Kotlin** — never apply `org.jetbrains.kotlin.android`; the root
  `buildscript` raises KGP and KSP to the pinned pair. KSP only, never kapt.
- **JDK 21 everywhere.** Do not mix.
- **Robolectric needs the `--add-opens` flags** declared once in the root `build.gradle.kts`;
  removing them kills the runner before any test body runs.
- **Screenshots are verified by default and recorded only in the container.** The test JVM
  gets `roborazzi.test.verify=true` when no `-Proborazzi.test.*` flag is passed, so the normal
  gate fails on any unrecorded visual change. To record: run
  `scripts/android-build.sh :app:testDebugUnitTest --tests "com.macjuu.nanoclawtalk.ui.ScreenshotsTest" -Proborazzi.test.record=true`,
  then copy `app/build/outputs/roborazzi/goldens/*.png` into `app/src/test/screenshots/`.
  Never record on macOS — the Linux container is the reference renderer.
- **Markdown renderer is pinned to 0.46.0** — it builds against Compose 1.12.1 and Kotlin
  2.4.21 (the project pins). 0.47+ pulls Compose 1.13 and requires compileSdk 37.1, which the
  toolchain image does not ship; bumping it means bumping `SDK_PLATFORM` in
  `docker/android-build/Dockerfile` deliberately.

## Layout

```
app/src/main/kotlin/com/macjuu/nanoclawtalk/
  NanoClawTalkApplication.kt   @HiltAndroidApp
  MainActivity.kt              edge-to-edge, sets NanoClawTalkTheme { NanoClawTalkRoot() }
  di/AppModule.kt              DataStore, cipher, Room, HTTP client, photo compressor, scheduler
  settings/                    repository, cipher, URL validator, ntfy API, view model, screen
  data/                        MobileApi, Room database/DAO, ThreadRepository, Reactions,
                               PhotoCompressor, AttachmentFiles
  work/                        SendTurnWorker + WorkManager scheduler
  voice/                       SpeechRecognizer, TextToSpeech, VoiceService, sanitizer, probe
  push/                        UnifiedPush registration, reply announcer/notifier, tap-to-play
  ptt/                         PTT activity, view model, overlay screen
  diagnostics/                 snapshot, sectioned formatter, screen
  ui/                          root state switch, conversation screen, view model, rows/day helpers
  ui/theme/                    Color, Type (Inter), Shape, Spacing, Theme tokens
  ui/components/               BrandMark, StatusPill, AppTopBar, ScreenTopBar, MessageBubble,
                               QuestionCard, MarkdownText, TypingDots, TurnNotice, MicOrb,
                               Composer, EmptyState, StateChip, StatusCard, SectionCard
app/src/test/kotlin/…/         unit + Robolectric + Roborazzi tests
app/src/test/screenshots/      committed screenshot goldens (verified by the gate)
site/                          static GitHub Pages landing page (deployed by pages.yml)
```

The app is one module on purpose; split it only when a real need appears.

## Code conventions

- Kotlin style is enforced by **ktlint 1.8** (`ktlint_official`) through Spotless; Android
  Lint is the second gate. Run `scripts/android-build.sh fix` and commit the result.
- UI is Jetpack Compose + Material 3, MVVM with a single immutable `…UiState` per screen.
  State is collected with `collectAsStateWithLifecycle`.
- User-facing strings live in `res/values/strings.xml` (English, default) and
  `res/values-nl/strings.xml` (Dutch). Brand names are `translatable="false"`.
- Keystore/UI secrets: only `SettingsRepository.token()` reads the token back, and only for
  request use. Never log the token or the URL's query string.
- Pure logic (validators, formatters, reducers) is extracted so it can be tested on the JVM
  under `src/test`.

## Tests

- **JUnit 4 + Robolectric** only. No emulator, no instrumented tests, no device automation.
- Compose UI tests run under Robolectric and **must pin `@Config(sdk = [33])`** — Espresso's
  event injector reflects into `InputManager.getInstance()`, removed in API 34.
- Android Keystore does not exist off-device: test `SettingsRepository` with a fake
  `CredentialCipher` (see `TestSettingsFixtures.kt`); the real `AndroidKeystoreCipher` is a
  thin wrapper verified on the phone via a real save/reload.
- Prefer tests that fail for the right reason before a fix (red → green).
- **Roborazzi screenshot tests** (`ui/ScreenshotsTest.kt`, `@GraphicsMode(NATIVE)`) compare
  against `app/src/test/screenshots/*.png`. They render through `NanoClawTalkTheme` with a
  pinned locale, clock date and UTC zone, and avoid infinite animations so Compose tests stay
  idle. See [`DESIGN.md`](DESIGN.md) for the matrix and the record workflow.

## Dependencies

Add to `gradle/libs.versions.toml` first (with a one-line reason if non-obvious), then to
`app/build.gradle.kts`. Pinned versions only — no dynamic versions, no `latest`. Ktor
(client + OkHttp engine), Room (KSP) and WorkManager are in the catalog.

**Robolectric's android-all jar**: it is fetched at test time, and Maven Central
rate-limits the container egress IP with HTTP 429 (the failure is a Robolectric
`classMethod` error naming `MavenArtifactFetcher`). The root `build.gradle.kts` points
Robolectric at the Google-operated Maven Central mirror, and `scripts/android-build.sh`
keeps a named volume (`nanoclawtalk-m2-home`) for the `~/.m2` artefact cache; CI caches
the same directory via `M2_DIR`. If you see a 429 from `repo1.maven.org`, that is the
cause — do not disable the system property.

## Release signing (local)

`app/build.gradle.kts` reads `NANOCLAWTALK_KEYSTORE`, `NANOCLAWTALK_KEYSTORE_PASSWORD`,
`NANOCLAWTALK_KEY_PASSWORD` (defaults to the store password) and `NANOCLAWTALK_KEY_ALIAS`
(default `nanoclawtalk`). With none set, `assembleRelease` produces an **unsigned** APK —
by design; a missing key is never replaced by the debug key. Full procedure:
[`RELEASING.md`](RELEASING.md).
