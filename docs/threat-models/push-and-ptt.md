# Threat model — push wake and push-to-talk

Scope: the exported PTT activity/alias/shortcut, the UnifiedPush connector and its exported
receiver/raise-to-foreground service (supplied by the library), the host
`/webhook/mobile/push` route and publisher, the push wake path (FGS start, sync, TTS,
notification), the persisted last-spoken seq, and the lockscreen behaviour.
Companions: [`storage-and-build.md`](storage-and-build.md),
[`transport.md`](transport.md), [`voice.md`](voice.md).

## Assets

| Asset | Why it matters |
|---|---|
| Microphone audio / transcript | PTT audio is captured on-device only; the transcript goes through the normal message queue |
| UnifiedPush endpoint | A push capability: anyone holding it can wake the device and trigger a sync + TTS |
| Reply text spoken aloud | Must only be spoken when intended (no history, no double-speak) |
| `last_spoken_seq` | The dedupe key across foreground, push, and notification tap |
| Host push registration (`data/mobile-push.json`, 0600) | The endpoint the host publishes to; must come only from the authed app |
| Notifications (ntfy + our own) | Opaque text for replies — no reply content (the question notification carries the question, see row 15) |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Trigger apps / launcher → PTT activity | Any app can start the exported `PttActivity` (`action.PTT`, `nanoclawtalk://ptt`, the "Talk" launcher alias, shortcut) and trigger a listen | **Mitigated**: the activity must be exported for hardware-key triggers (Good Lock Routines+/RegiStar/Tasker), but only the launcher entry (ACTION_MAIN + LAUNCHER — the "Talk" alias, the static shortcut, a hardware routine) starts listening on open. `action.PTT` and `nanoclawtalk://ptt` open the overlay in a *Tap to talk* state (`PttPhase.READY`), so an explicit third-party intent cannot silently record. Leaving the overlay (`onStop`) cancels a live recording; a second trigger (`onNewIntent`) dismisses it. `RECORD_AUDIO` is still required, the overlay is visible, nothing is sent without a transcript, and the overlay never writes a draft and only calls the normal queue. While locked, non-launcher explicit intents are refused (row 2). |
| 2 | Lock-screen PTT | Mic capture with the phone locked without the user noticing; a hostile app firing the exported intents while locked | **Mitigated**: `turnScreenOn=false` (screen stays dark), `showWhenLocked=true`; while the keyguard is locked, `pttEntryAllowed` accepts **only the standard launcher entry** (ACTION_MAIN + LAUNCHER — the "Talk" alias the hardware trigger / Good Lock picks), which is the only entry that auto-listens anyway. Explicit `action.PTT` and `nanoclawtalk://ptt` intents are refused while locked, and unlocked they only open the *Tap to talk* state. The overlay is `excludeFromRecents` + `noHistory`; no content on the lock screen beyond the live partial; leaving the overlay cancels the recording. *Residual risk*: any app can still send a launcher-shaped intent to the exported alias; accepted because the overlay is visible, mic permission is still required, and the captured speech goes only to the user's own host. A caller-package check (`getLaunchedFromPackage`) is on the roadmap — it needs real-device verification against the OEM launcher/routine app, so it was not enabled for 1.0. Fallback to unlocked-only: remove `showWhenLocked` if One UI blocks mic capture over the keyguard. |
| 3 | UnifiedPush receiver / raise-to-foreground service | Exported components reachable by other apps | **Mitigated**: the exported `MessagingReceiver` and `RaiseToForegroundService` are the library's spec-mandated components; they only forward distributor events to the unexported `PushServiceImpl`; the raise service is bind-only with no data. Our own `StopSpeechReceiver` is unexported. |
| 4 | Push payload | Content leaking via the push provider | **Mitigated**: the payload is the constant `reply`; the endpoint host is allow-listed (the configured `MOBILE_NTFY_URL` host, or `MOBILE_PUSH_ALLOWED_HOST`), HTTPS, `/up…` only; the host publishes the same opaque body; our notification text is a fixed string ("New reply — tap to open" / "retry"); TTS content is fetched over the API of the selected connection method (tailnet by default) only. A question wake uses the same constant payload; the question content comes locally from the synced thread (row 15). |
| 15 | Question notification + answer buttons (D26) | Question content on the lock screen; a hostile app (or a stale notification button) firing an answer | **Mitigated**: the question notification is composed on the phone from the synced thread — title, question and option labels — **after unlock only**: it is `VISIBILITY_PRIVATE` with a redacted public version ("A question is waiting — tap to open"), so a locked screen shows no question, no options. The ntfy payload still only says a question is waiting. The `AnswerReceiver` is unexported and action-checked, so no other app can call it, and it answers only the question that is still open with one of that question's option values (`answerIfOpen`); the host repeats the same checks on `POST /webhook/mobile/answer` (transport row 15). It clears the notification only when the host accepted the answer; a notification replaced by a later reply removes stale buttons, and the app declines to offer a question once a reply is newer than it (`openQuestion`). |
| 16 | Notification direct reply (D28) | A reply typed in the shade bypassing the composer (spoofed broadcast, unbounded text) | **Mitigated**: the reply action's `RemoteInput` result is read only from the intent `ReplyReceiver` was handed (`RemoteInput.getResultsFromIntent`), the receiver is unexported and action-checked, and the text goes through `ThreadRepository.send` — the same length cap (16 000 characters), outbox and idempotency rules as the composer. Nothing shared or replied is stored beyond the normal pending turn. |
| 5 | Host push registration | A rogue client storing an arbitrary URL (SSRF) | **Mitigated**: bearer auth on `POST/DELETE /webhook/mobile/push`; endpoint validation (https, host allow-list derived from `MOBILE_NTFY_URL` or `MOBILE_PUSH_ALLOWED_HOST`, `/up` path, no userinfo, default port, ≤ 2048 chars); file persisted atomically with mode 0600; the app repeats the same shape check before storing/uploading. |
| 6 | Endpoint at rest on the phone | Endpoint leaked from `push_state` DataStore | **Accepted**: plaintext DataStore is excluded from backup (`allowBackup=false`, datastore excluded in both rules files); the endpoint never appears in logs, Diagnostics, or the share report. Worst case is a spurious wake + sync with no content. To be sealed with `CredentialCipher` if the threat model tightens. |
| 7 | Push wake path | Background FGS start refused, or an illegal start | **Mitigated (verified on the reference device)**: the distributor's raise-to-foreground window (>ntfy 1.21.1) lets the app start the `mediaPlayback` FGS synchronously in `onPushMessage`; if the OS refuses, `VoiceService` records `start refused` in Diagnostics and stops. FGS runs only for the utterance/sync, never while waiting. |
| 8 | TTS output | Double-speak across foreground / push / notification tap, or history read aloud | **Mitigated**: one `ReplyAnnouncer` owns the persisted `last_spoken_seq`; the foreground baseline marks history spoken (never read on open); push and tap-to-play both go through the announcer, so a reply already spoken is never spoken again. |
| 9 | Silent / DND | Speaking in a place the user expects silence | **Mitigated**: `ReplyAnnouncer.shouldSpeakNow()` requires ringer mode NORMAL **and** `currentInterruptionFilter == INTERRUPTION_FILTER_ALL` (One UI DND does not change ringer mode). Anything else never speaks — the notification still posts and the reply stays unclaimed for an explicit tap. |
| 10 | Notification tap / deep link | A hostile app firing `nanoclawtalk://open` to make the phone speak | **Mitigated**: the tap-to-play flag only speaks replies newer than `last_spoken_seq` via the announcer (no arbitrary text); it still requires the app's own notification/deep link; the worst case is speaking an unspoken reply the user already has. The overlay hand-off links (`?act=compose` / `?act=camera`, D34) skip tap-to-play entirely and only focus the composer or open the camera. |
| 11 | Wake lock | Battery drain | **Mitigated**: `PARTIAL_WAKE_LOCK` with a 30 s timeout, acquired only per push message and released in `finally`; the sync itself is a short HTTPS call. |
| 12 | Host publisher fallback | Missing/expired endpoint leaving the user unnotified | **Mitigated**: if the UnifiedPush publish fails, the host falls back to the plain-topic ntfy ping (still opaque); unregistering in the app clears the host registration (DELETE). |
| 13 | Android platform limits | Force-stopped app receives no pushes; rebooted phone needs the app opened once | **Accepted**: documented in DEPLOYMENT/README (platform rule); ntfy app battery setting "Unrestricted" required for the distributor connection. |
| 14 | Diagnostics | Push facts leaking content | **Mitigated**: only distributor package, registered/upload booleans, error codes (no endpoint URL), last wake HH:mm:ss and outcome label; never the endpoint or a payload. |

## Accepted risks

- **Exporting the PTT activity** is required for the hardware trigger; any app on the device
  could open the PTT overlay (it still needs the mic permission and shows visibly).
- **Endpoint unencrypted at rest** on the phone (see row 6) — excluded from backup, never
  logged or shared.
- **The speech policy is a global setting.** Replies are not spoken in silent/vibrate/DND,
  and Settings → Voice offers Always / Not in silent mode or DND / Never; a per-conversation
  override is on the roadmap.
- **UnifiedPush via ntfy** depends on one UI's background handling; verified on the S24 for
  the spike (screen locked, app swiped). If it regresses, the documented fallback is FCM
  high-priority (not adopted).
- **No independent security review**; this model and the subagent reviews are the record.

Manual device checks for this model live in [`../VERIFICATION.md`](../VERIFICATION.md) §1–2;
re-check the ntfy battery / force-stop notes in [`../DEPLOYMENT.md`](../DEPLOYMENT.md) after
any Android / One UI update.
