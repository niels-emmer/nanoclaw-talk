# Design system

The visual system — "Technical" (decision [D13](decision-log.md)): tight 12 dp radii,
monospace labels/timestamps/code, a dark-first slate palette with a cyan accent and a
paper/ink light variant. A **fixed brand palette** in both modes (no wallpaper-driven dynamic
colour). Every screen is built from the tokens and components in `ui/theme` and `ui/components`.

## Tokens (`ui/theme`)

| File | What it owns |
|---|---|
| `Color.kt` | `LightColorScheme` / `DarkColorScheme` (Material 3) plus `AppColors` — the tokens Material 3 does not carry: bubbles, code blocks, inline code, status pill tones, brand mark, voice orb, field, divider, snackbar. Reached through `AppTheme.colors`. |
| `Type.kt` | Bundled **Inter** (`res/font/inter_*.ttf`, SIL OFL 1.1 — licence in `docs/licenses/Inter-OFL.txt`) for Latin, system fallback for other scripts; `AppTypography` scale; `MonoLabel`, `MonoCode`, `MonoWordmark` (platform monospace). |
| `Shape.kt` | `AppShapes` (4/8/12/16/20 dp) and named shapes: `BubbleShapeUser`, `BubbleShapeAgent` (12 dp, 4 dp tail), `CodeShape`, `FieldShape`, `OrbShape`, `CardShape`, `PillShape`. |
| `Spacing.kt` | 4 dp grid: `xxs 2`, `xs 4`, `sm 8`, `md 12`, `lg 16`, `xl 20`, `xxl 24`, `huge 32`. |
| `Theme.kt` | `NanoClawTalkTheme(darkTheme)` — provides both schemes through `MaterialTheme` and `LocalAppColors`. |

## Components (`ui/components`)

| Component | Notes |
|---|---|
| `BrandMark` | Cyan `//` strokes in a bordered 8 dp tile; drawn on a `Canvas` (no stray text semantics). |
| `StatusPill` | Uppercase monospace chip + dot, four tones (OK / BUSY / WARN / OFF). |
| `AppTopBar` | Brand mark, uppercase wordmark + host label, status pill, overflow menu (Settings, Diagnostics). 48 dp menu button. |
| `ScreenTopBar` | Back button + wordmark title for Settings and Diagnostics. |
| `MessageBubble` | User = accent fill, right; agent = bordered surface, left, Markdown-rendered. Max 80 % width, asymmetric radii, long-press copy on user bubbles; agent bubbles open the reaction bar on long-press (four emoji pills + Copy, also TalkBack custom actions) and show a reaction badge pill under the bubble (pending dims, a failed one gets an error outline and retries on tap). A photo bubble shows its image above the caption (max 240×280 dp, 8 dp clip) with a `PHOTO` placeholder block while it loads and a tap-to-retry placeholder when the load failed. Pending / failed states, optional HH:mm label. |
| `QuestionCard` | An agent question (D26) instead of a bubble: ghost-bordered agent surface, uppercase mono title, Markdown question, one full-width option button per option (≤ 4, outlined; the chosen one filled and locked once sending/sent), a quiet state line (`Sending…` / `Sent` / `Not sent — tap to try again`), HH:mm below. Max 80 % width, same radii as an agent bubble. |
| `MarkdownText` | `multiplatform-markdown-renderer-m3` 0.46.0 (GFM: headings, lists, tables, quotes, links, alerts) themed to the tokens; fenced code blocks get a terminal header (language + 48 dp copy button). Parsed synchronously (`immediate = true`) — replies are short and screenshot tests stay deterministic. |
| `TypingDots` | Three fading dots inside an agent bubble, with the **Stop** text button beside it while a turn is running (48 dp, `Stopping…` and disabled while the cancel is in flight). Static alpha steps, not an infinite animation, so Compose tests and screenshots never hang. |
| `TurnNotice` | A muted centred pill (uppercase mono, `surfaceVariant`) for a turn that ended without a reply — `STOPPED BY YOU` (D27); an unknown status state reads `TURN ENDED`. |
| `MicOrb` | 52 dp rounded-square voice control: idle (mic), listening (stop glyph + 2 dp accent ring), speaking state available. |
| `Composer` | Bordered field with a 48 dp camera button, placeholder and 48 dp send button inside + the orb beside it. `imePadding()` keeps it above the keyboard. |
| `EmptyState` | Brand mark, explanation, two hints (type / tap the orb). |
| Nudge chips | Two Material `AssistChip` pills (`status?`, `continue`) above the composer while the draft is blank; a tap sends the text (D29). |
| Search | Overflow → search field in the top bar + a result row per match (uppercase mono sender label, two-line snippet, bordered field surface) on the `LazyColumn`; `No matches` centred when empty (D30). |
| State chip | One muted uppercase mono line under the top bar — `AGENT · MODEL · CTX n% · 4M AGO` — from `HostState`; renders nothing until the host state has loaded and is hidden while searching or browsing sessions (D32). |
| Sessions | Overflow → panel top bar (`SESSIONS` + ×) and a row per session on the `LazyColumn` — uppercase mono created time (`27 DEC 2026 · 09:30`), the active one tagged `CURRENT` and its row bordered in the primary colour; tapping a row shows that session (D33). |
| Archived session | A closed session shows its thread without a composer: an info `StatusCard` in the composer's place — `Older session — history only` with one action `Current session` (D33). |
| `StatusCard` | INFO / WARN / ERROR card with optional action — setup, auth, unreachable, listening, voice errors. |
| `SectionCard` | Titled card with a monospace uppercase label for Settings and Diagnostics. |

## Screens

- **Conversation** — `AppTopBar`; `LazyColumn` of day separators (`TODAY`, `YESTERDAY`,
  localized date) and bubbles with animated item placement; typing-dots bubble while working;
  floating scroll-to-latest button when not at the end; `StatusCard`s above the composer;
  composer with `imePadding()` (the activity declares `windowSoftInputMode="adjustResize"`,
  D35, so the IME is padded once). Status pill: Set up / Offline / Working / Connected.
- **Settings** — Connection card (`FilterChip` method: Tailscale / Public HTTPS, the selected
  method's URL field — Tailscale URL or Public URL — plus a note on the public path, token with
  show/hide, inline validation, **Test** button calling the events endpoint, Save);
  Notifications card (ntfy server URL, topic,
  username, password + access token with stored hints and clear actions, Test + Save, inline
  result; prefilled from the host when fields are empty); Voice card (TTS engine status, TTS
  engine radio picker — System default + installed engines — speech-rate `Slider`,
  Speak-replies radio rows, system TTS settings button); Appearance card (`FilterChip` System/Light/Dark); About card
  (version, diagnostics link). Save (Connection) returns to the conversation with a snackbar.
- **Diagnostics** — App / Voice / Report cards built from `DiagnosticsFormatter.sections`;
  monospace report block; Copy (snackbar confirmation) and Share.
- **Shell** — `AnimatedContent` cross-fade between the three destinations, BackHandler on the
  secondary screens, deep link `nanoclawtalk://open` (and `?act=compose` / `?act=camera` from
  the PTT overlay), splash screen (brand mark on slate) and adaptive icon (shorter cyan `//`
  foreground, `#15323D` teal-slate background, monochrome layer).
- **PTT overlay** — `ptt/PttScreen.kt`: translucent dimmed scrim with a centred
  card (wordmark, 48 dp ✕, `MicOrb`, live partial in a bordered field, Stop button with two
  44 dp tonal icon buttons beside it — keyboard = open the app with the composer focused,
  camera = system camera → photo turn — or the permission ask / error phase). Tap outside or
  Back cancels; the screen stays dark when triggered from the lock screen.

## Accessibility & i18n

- 48 dp touch targets for every interactive control (`IconButton`, `MicOrb`, buttons).
- Content descriptions on every icon control (the camera button is "Take a photo", a bubble
  photo "Photo"); copy and the four reaction actions exposed through the bubble's custom
  accessibility actions; status labels are text, not colour alone.
- All UI copy lives in `values/strings.xml` and `values-nl/strings.xml`.
- PTT overlay hand-off buttons: 44 dp `FilledTonalIconButton`s beside Stop, content
  descriptions "Type instead" and "Take a photo".
- fontScale 1.5 and 2.0 are part of the screenshot matrix; long titles ellipsize rather than
  clip.
- The diagnostics **report** block stays English (it is a technical artefact shared as text);
  the section titles and chrome around it are localized.

## Screenshot testing (Roborazzi)

- Tooling: `io.github.takahirom.roborazzi:roborazzi` + `-compose` 1.84.0 (Apache-2.0) under
  Robolectric 4.17 native graphics, Linux container only.
- Goldens: 35 PNGs in `app/src/test/screenshots/` — conversation (empty, populated, listening,
  failed, setup, working, reactions light/dark, photo, question light/dark, stopped, queued,
  search, state, sessions, archived, PTT overlay light), Settings
  (light, dark, full, token test, voice, public mode), Diagnostics (light, dark), PTT
  (listening light/dark, permission, error), fontScale 1.5 and 2.0, and the type scale. The
  directory is the authoritative list.
- **The normal test run verifies** (`roborazzi.test.verify=true` is applied by the Gradle test
  configuration when no roborazzi flag is passed), so the standard gate and CI fail on any
  unrecorded visual change.
- Recording: `scripts/android-build.sh :app:testDebugUnitTest --tests
  "com.macjuu.nanoclawtalk.ui.ScreenshotsTest" -Proborazzi.test.record=true` writes PNGs to
  `build/outputs/roborazzi/goldens/` (copied back by the build script); copy them into
  `app/src/test/screenshots/` and review. Never record on macOS — the container is the
  reference renderer.
- `docs/screenshots/` holds the four hero images linked from the README (conversation dark,
  reactions light, Talk overlay light, settings dark).

## Dependencies

| Dependency | Licence | Why |
|---|---|---|
| `com.mikepenz:multiplatform-markdown-renderer` / `-m3` 0.46.0 | Apache-2.0 | GFM Markdown rendering in Compose; 0.46.0 aligns with Compose 1.12.1 / Kotlin 2.4.21 / compileSdk 37.0 |
| Inter 4.1 (`res/font/*.ttf`) | SIL OFL 1.1 (`docs/licenses/Inter-OFL.txt`) | Bundled Latin typeface |
| `io.github.takahirom.roborazzi:roborazzi` / `-compose` 1.84.0 | Apache-2.0 | Test-only screenshot capture / verify |
| `org.unifiedpush.android:connector` 3.3.6 | Apache-2.0 | UnifiedPush wake-and-speak (distributor = ntfy app) |
