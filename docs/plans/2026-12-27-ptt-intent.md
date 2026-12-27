# Plan — Slice 5: hardware-key PTT intent + wake-and-speak

> Start a new session with this file. Read `AGENTS.md` first, then this plan.
> Branch: `feat/ptt-intent`. Host changes go on the nanoclaw fork (`office-pc:feat/mobile-channel`).

## Goal

Press a hardware key (or shortcut) on the S24 → the phone **listens immediately**, sends
the transcript to Marvin and **exits** (no chat screen). When Marvin answers, the phone
**wakes itself from the notification push, fetches the reply over Tailscale and speaks it**
— usually with nobody looking at the app.

Two tracks:
- **Trigger + PTT capture** (app only; deterministic).
- **Wake-and-speak** (push + background playback; one uncertain platform step, spiked first).

## Trigger options on the S24 (all target the same entry point)

Facts established from Samsung docs/community: the S24 can map a hardware gesture to
"open an app", and lists apps (and each app's in-app shortcuts) in those pickers:
- Settings → Advanced features → **Side button → Double press → Apps** (can pick any app;
  shows a gear when the app exposes in-app shortcuts).
- Good Lock **Routines+** inside Modes & Routines: trigger **Button action (Side)** →
  action "Open an app or do an app action".
- Good Lock **RegiStar**: Back-Tap (double/triple) or Side-Key press-and-hold → Open App.
- Pinned **static app shortcut** (`res/xml/shortcuts.xml`) "Talk" for shortcut-aware pickers.

So the app exposes:
1. **`PttAlias` activity-alias** (LAUNCHER category) targeting `PttActivity`, with its own
   short label ("Talk") and mic-oracle icon. In the Side-button "Apps" list the user picks
   **Talk** (not NanoClaw Talk). It shows in the launcher too; that is acceptable and makes
   the app pickable twice.
2. **`PttActivity`** exported with intent filters: custom action
   `com.macjuu.nanoclawtalk.action.PTT` and deep link `nanoclawtalk://ptt` — so Tasker,
   Routines/Modes & Routines actions, or any "launch intent" picker can invoke it.
3. **Static shortcut** `ptt` → same activity (for pickers that list shortcuts).
4. Optional later: Quick Settings tile, 1×1 home widget (out of core scope).

Manifest details: `PttActivity` → `exported="true"`, `excludeFromRecents="true"`,
`noHistory="true"`, `taskAffinity=""`, translucent/edge-to-edge theme, `launchMode`
chosen so a trigger while MainActivity is backgrounded never brings the chat task forward.

### PTT capture flow (`PttActivity` + a small `PttViewModel`)
1. Entry (onCreate/onNewIntent) → start the existing on-device `VoiceRecorder`.
   - First ever use: `RECORD_AUDIO` permission prompt shown in the PTT overlay (big
     "Allow microphone" button); auto-start on grant.
   - Denied / unavailable: short haptic + inline message, finish after ~1.5 s.
2. Minimal overlay card: pulsing orb, live partial transcript, Stop (finish early), ✕
   cancel. Tap-outside or Back cancels. Voice-activity auto-stop as in the chat.
3. On final transcript: **auto-send** via `ThreadRepository.send(text)` (same idempotency
   key + WorkManager queue; offline stays queued), brief haptic/beep confirmation, then
   `finish()` — the activity is gone within a moment of the speech ending.
4. No editing step in PTT (editing is the chat screen's job); no draft is written to the
   conversation composer.

**Open decision:** allow PTT from the lockscreen? (`showWhenLocked` + `turnScreenOn=false`
on `PttActivity`, so a double-press works while the screen is locked and stays dark).
Recommended: yes if the S24 allows microphone capture from a show-when-locked activity;
verify during the spike, fall back to "unlocked only" if One UI blocks it.

## Wake-and-speak

### Push transport decision (already made, with a fallback)
Use **UnifiedPush with the ntfy app as distributor** — no Firebase:
- ntfy-android implemented UnifiedPush's **"raise to foreground"** requirement (merged
  2025-12-30; released in ntfy-android **1.21.1**, 2026-01-04): the distributor binds the
  app's `RAISE_TO_FOREGROUND` service for ~5 s while delivering, which grants foreground
  importance and therefore the legal right to start a foreground service from the
  background on Android 12+. A real-world report (Samsung S22 Ultra, Android 16, ntfy
  1.25.2 as distributor) shows FGS start allowed after the app was swiped away, ~2.7 s
  after publish.
- App dependency: `org.unifiedpush.android:connector:3.3.6` (Maven Central; verify licence
  with `@scout`).
- **Spike first** (see below). If the spike fails on the S24/One UI 16, the fallback is
  **FCM high-priority** (the one documented exemption to the FGS-from-background ban) —
  swap only the `PushWakeTransport` implementation; needs a Firebase project,
  `google-services.json`, `firebase-messaging` + google-services plugin, and an FCM HTTP v1
  service account on office-pc. Decision goes back to the user at that point.
- Kept fallback: the current plain-topic ntfy ping still works (ntfy app notification →
  tap → app opens and speaks the latest unspoken reply).

### App side
- **UnifiedPush registration:** register on app start / after settings save; receive
  `NEW_ENDPOINT`; store endpoint locally; **POST it to the host** (new endpoint below);
  unregister/clear on reset. User setup: ntfy app installed (already) and selected as
  UnifiedPush distributor (OS distributor picker / ntfy settings).
- **Manifest per UP spec:** exported `MessageReceiver` (connector actions), exported
  `RaiseToForegroundService` (action `org.unifiedpush.android.connector.RAISE_TO_FOREGROUND`,
  bind-only, no data) — required for the foreground-importance grant.
- **On push message** (opaque constant, e.g. `"reply"`):
  1. Start the playback FGS (`mediaPlayback`) immediately (allowed by the raise window).
  2. `repository.sync()` over Tailscale (short wakelock; do NOT rely on WorkManager's
     network constraint here — its connectivity check can clash with VPNs).
  3. Find replies newer than the persisted **`last_spoken_seq`** (new column / row in
     Room). If any and speaking is enabled → `VoiceSpeaker.speak(joined)`.
  4. Post our own notification (opaque "… replied" text; tap → `nanoclawtalk://open`; add
     a "Stop speaking" action); FGS stops when the utterance ends.
  5. If the sync fails (no tailnet): post the notification with a "Tap to retry" hint and
     stop the FGS; no speech.
- **Single announcer:** move the auto-speak decision into one `ReplyAnnouncer` shared by
  the foreground ViewModel path and the push path, keyed by `last_spoken_seq`, so a reply
  is never spoken twice. Foreground keeps today's rule (only live replies while resumed, no
  history). A **notification tap / deep link** sets a one-shot "speak the latest unspoken
  reply" flag so tap-to-play still works when the push was missed or suppressed.
- **Quiet hours / silent mode (open decision):** default to not speaking when the phone is
  in silent/DND ringer mode (still notifies); setting "Speak replies: always / not in
  silent mode / never" if cheap.

### Host side (nanoclaw fork, `src/channels/mobile.ts`)
- New bearer-authed route `POST /webhook/mobile/push` `{ "transport": "unifiedpush",
  "endpoint": "https://ntfy.macjuu.com/up…?up=1" }` → persist to `data/mobile-push.json`
  (0600); validate scheme/host allow-list (our ntfy host) and length. `DELETE` clears it.
- `CompletionNotifier` on turn completion: if an endpoint is stored → POST the opaque body
  to the endpoint (ntfy UP publish) with the ntfy access token (grant `nanoclaw-mobile`
  write access to the `up*` topic); else fall back to today's topic ping. Same "one ping
  per completed turn, opaque payload" invariant.
- Tests: endpoint validation, persist/load, publish preference + fallback, no content in
  payload; redeploy on office-pc (build + restart at a quiet moment).
- ntfy (homeserver): confirm the `up*` topic is writable by the `nanoclaw-mobile` user (ACL
  per registered topic, or the existing `up*` write rule for private servers).

## Spike (do this FIRST, timeboxed)
1. Minimal UnifiedPush registration in a debug build → select **ntfy** as distributor →
   endpoint received → log it (no secrets in logs).
2. From office-pc, publish an opaque message to the endpoint with the app **swiped away
   from recents**, screen locked, device idle.
3. Confirm: receiver fires; the app starts the `mediaPlayback` FGS (`Background started
   FGS: Allowed` on logcat is unavailable on the S24 — use the in-app Diagnostics screen /
   a notification proof instead); TTS speaks.
4. Also test: after **force-stop** (platform rule: app receives nothing until manually
   reopened — document this limitation); after reboot; with battery restriction on ntfy
   removed (document the ntfy battery setting).
5. Outcome: green → build the full track. Red → present the FCM fallback decision.

## Acceptance / gate
- Unit tests: PTT intent → capture → auto-send (no draft); `last_spoken_seq` dedupe
  (foreground vs push vs tap); endpoint payload build/validate; host publisher preference +
  fallback; announcer state machine.
- S24 checks:
  - Side-button double-press (or chosen trigger) → PTT overlay listens immediately →
    auto-stops on silence → sends → activity gone (absent from Recents).
  - Lock the phone; trigger PTT; ask a question; **without touching the phone** the reply
    is spoken when Marvin finishes; notification appears; unlocking/opening the chat does
    **not** speak it again.
  - Foreground chat flow still speaks once; no double speech between paths.
  - Missing tailnet at push time → notification without speech; tapping later speaks.
  - Silent/DND behaviour matches the chosen rule.
  - Old ntfy-topic fallback still works with UP unregistered.
- Gate: container gate green; `@reviewer` + `@security-auditor` findings applied; release
  `v0.5.0`; docs (`ARCHITECTURE`, `DEPLOYMENT` ntfy/UP setup, `threat-models/slice-5.md`,
  `AGENTS.md` pointer). Threat-model notes: exported UP receiver/service, endpoint stored
  host-side, opaque payload, last-spoken state, lockscreen PTT.

## Risks / notes
- UnifiedPush + One UI background behaviour — spike decides; FCM is the fallback.
- ntfy app must stay exempt from Samsung battery optimisation (its foreground connection);
  document in setup.
- Force-stopped apps receive no push until reopened (Android rule) — document.
- PTT overlay + lockscreen: verify mic capture over lock screen; fall back to unlocked-only.
- The two-launcher-entry approach (normal icon + "Talk" alias) is deliberate so the S24
  pickers can target PTT directly; explain it in Settings/README.
