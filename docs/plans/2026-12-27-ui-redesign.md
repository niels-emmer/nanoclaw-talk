# Plan — Slice 4: UI/design overhaul

> Start a new session with this file. Read `AGENTS.md` first, then this plan.
> Branch: `feat/ui-redesign`. Do not push until the gate is green and the user says so.

## Why

Slices 0–3 are built and phone-verified: transport, chat, voice, diagnostics all work. The
look, however, is the default Material scaffold ("my first Android app"): plain text
buttons, unstyled `OutlinedTextField`s, raw Markdown in bubbles, no composer insets, a
"Talk" text button. The app should look deliberately designed.

Scope boundary: this is a **visual + interaction polish pass**. The PTT/hardware-key flow is
a separate plan (`2026-12-27-ptt-intent.md`); it will reuse the design tokens/components
created here, so the two plans share `ui/theme` and `ui/components`.

## Open decisions — confirm at session start (ask, don't guess)

1. **Visual direction.** First deliverable is 2–3 concept screenshots (Conversation screen,
   light + dark) recorded via Roborazzi so the user picks a direction before the rest is
   built. Proposed directions:
   - **A. Quiet & tactile (recommended):** warm off-white / deep charcoal surfaces, one
     saturated accent (e.g. indigo or amber), generous 24–28 dp radii, a circular voice
     orb, soft depth. Reads as a designed consumer app.
   - **B. Technical:** tighter radii, a monospace accent for code/timestamps, dark-first.
   - **C. Material You Expressive:** dynamic colour from the wallpaper, large pill
     components, playful motion.
2. **Colour source:** fixed brand palette (consistent identity; recommended) vs Material You
   dynamic colour (current behaviour; wallpaper-dependent). Could be a Settings toggle.
3. **Type:** bundle an OFL font (e.g. Inter; check licence with `@scout` first) or stay on
   system Roboto/One UI with tuned weights. Recommended: bundle one OFL family for Latin.
4. **Markdown rendering:** pick one library (licence + maintenance checked by `@scout`) or an
   in-house minimal renderer (headings, bold/italic, inline code, fenced blocks, lists,
   links, tables, blockquotes). Requirement: `SpeechSanitizer` output and all current
   behaviour stay untouched.

## Design system (`ui/theme`, `ui/components`)

- **Tokens:** `Color.kt` (light/dark schemes from one seed or brand palette), `Type.kt`
  (family + scale), `Shape.kt`, `Spacing.kt`; replace the current dynamic-only theme.
- **Components:** `AppTopBar` (brand mark, agent/host label, connection status pill,
  overflow menu), `StatusPill`, `MessageBubble` (asymmetric radii, 80 % max width, user vs
  agent variants), `MarkdownText` (styled code blocks with copy, tables, links), `TypingDots`
  (replaces the "Working…" text line), `MicOrb` (idle / listening pulse / speaking state),
  `Composer` (pill field + orb + send icon), `EmptyState` hero, inline `StatusCard` for
  setup/auth/unreachable and voice errors, `SectionCard` for Settings.
- **Splash & icon:** Android 12 SplashScreen API with the brand mark; refined adaptive icon
  (foreground, background, monochrome) and launcher preview.

## Screen work

### Conversation
- Edge-to-edge insets and **`imePadding()`** so the keyboard never covers the composer
  (currently missing).
- Top bar: title + status pill (Connected / Working / Offline / Set up) + overflow
  (Settings, Diagnostics) instead of two text buttons.
- Message list: bubbles, timestamps/day separators (minimal), Markdown reply rendering,
  long-press to copy, animated entry, auto-scroll with a scroll-to-bottom button.
- Working state: typing-dots bubble instead of a separate line.
- Pending/failed bubbles restyled; Retry stays.
- Composer: pill input, send icon button, circular Talk orb (voice states from
  `VoiceRecorder` — pulse while listening, partials in the field); listening strip and voice
  errors integrated with the status cards.
- Empty state: brand mark, one-line explanation, two hints (type / tap the orb).

### Settings
- Section cards (Connection, Voice, About); URL + token fields with show/hide toggle and
  inline validation; **"Test connection"** button (calls the events endpoint and reports
  status); **Save returns to the conversation with a snackbar** (fixes the earlier "saves
  but does not return"); optional "Speak replies" toggle (if the user wants it here).
- Diagnostics link and version.

### Diagnostics
- Sectioned cards instead of one text blob; monospace report block; Copy + Share; numbers
  unchanged (`Speech`, `Last STT`, `Last TTS start`, `Foreground service`, memory).

### App shell
- Screen transitions (`AnimatedContent`), dark-theme audit, BackHandler preserved, deep
  link (`nanoclawtalk://open`) preserved.

## Accessibility & i18n
- 48 dp touch targets, content descriptions on every icon control, WCAG AA contrast,
  TalkBack pass over all three screens; every string in EN + NL (`values`, `values-nl`);
  verify at `fontScale` 1.5 and 2.0.

## Visual verification (no adb, no emulator)
- Add **Roborazzi** screenshot tests under Robolectric (Linux container only — never record
  on macOS). Configure the output dir under `build/reports/…` so `scripts/android-build.sh`
  copies PNGs back; add a `screenshots` mode to the script if useful.
- Screenshot matrix: Conversation (empty, populated, listening, failed, setup), Settings,
  Diagnostics; light + dark; fontScale 1.5. Review the PNGs, iterate, then commit the chosen
  references under `docs/screenshots/` and run Roborazzi verify in the CI gate.
- Keep the behavioural Compose tests working alongside (update `ConversationScreenTest`
  for the new callbacks/labels).

## Phases & acceptance

| Phase | Deliverable | Acceptance |
|---|---|---|
| 0 | Open decisions answered; Roborazzi wired; 2–3 direction concepts | User picks a direction |
| 1 | Theme tokens + component library + screenshot tests | Components render in light/dark; PNGs reviewed |
| 2 | Conversation rebuild | All existing chat/voice behaviour identical (tests + phone); IME never covers composer; screenshots approved |
| 3 | Settings + Diagnostics rebuild | Save → back + snackbar; token show/hide; Test connection works; Diagnostics copy/share |
| 4 | Splash, icon, transitions, dark audit | Launcher icon + splash look right on the S24 |
| 5 | a11y/i18n/fontScale pass; docs (`docs/DESIGN.md`, README screenshots) | Gate green; `@reviewer` + `@security-auditor` findings applied |

**Gate:** `scripts/android-build.sh test spotlessCheck lint :app:assembleDebug` green, 0
new lint warnings of severity error, screenshot verify green in CI, user's phone check:
"no longer looks like my first Android app". Release `v0.4.0` (versionCode 4) via tag →
GitHub Release → install on S24.

## Risks
- Scope creep — timebox the concept round; this is polish, not new features.
- Screenshot flakiness in CI — record only in the Linux container; deterministic test data.
- Font/Markdown library licences — run the dependency gate (`@scout`, `governance`).
- Updating existing Compose tests to the new component API — keep the behavioural
  assertions (draft, send, mic, retry, status).
