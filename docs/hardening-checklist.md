# Hardening checklist — Slice 3

The Slice 3 gate is verification-first: the features are built (Slices 0–2); this is the
script for proving they hold up, and the daily-driver soak that ends the slice.

Run on the S24 with the current release APK. Record the result beside each line.

## 1. Transport resilience

| # | Do | Expect |
|---|---|---|
| 1.1 | Send a message, immediately turn **airplane mode on** | Composer shows the message `Sending…`; no crash, no error banner |
| 1.2 | Turn airplane mode off after ~30 s | The message is delivered once, one reply arrives — no duplicate turn |
| 1.3 | While offline, send **two** messages, then reconnect | Both delivered in order, two replies, no duplicates |
| 1.4 | Send on Wi-Fi, switch to **5G** (Tailscale active) while waiting | Reply arrives (via sync on resume/notification tap) |
| 1.5 | Send a message, **force-stop** the app mid-turn, wait for the turn, open the app | The reply is there (cursor replay) |
| 1.6 | Send a message, **lock the phone** mid-turn, wait | Notification "… replied — tap to open" arrives; tapping opens the thread on the reply; nothing is spoken while locked |

## 2. Voice resilience

| # | Do | Expect |
|---|---|---|
| 2.1 | **20 consecutive voice turns** (Talk → speak → auto-stop → Send → spoken reply) | Each one works; mic indicator goes dark after each; no growing lag; TTS stays intelligible |
| 2.2 | Tap Talk, then immediately leave the app | Listening stops; no mic service / notification left behind |
| 2.3 | Deny the microphone permission, then tap Talk again | Permission is re-requested; nothing crashes |
| 2.4 | Reply with a long Markdown answer (code block / table / links) | Code and tables are not read aloud; links are spoken as their text |
| 2.5 | After a voice turn, open **Diagnostics** | `Speech: on-device STT available`, Last STT and Last TTS start numbers, `Foreground service: none`, memory line |

## 3. State and recovery

| # | Do | Expect |
|---|---|---|
| 3.1 | **Uninstall + reinstall** the APK, enter URL + token | History replays from cursor 0; a new message works |
| 3.2 | Change `MOBILE_AUTH_TOKEN` in `~/nanoclaw/.env` on office-pc and restart the service | App shows the auth-error strip on send; updating the token in Settings makes it work again |
| 3.3 | (Host) check `journalctl`/`logs/nanoclaw.log` for repeated `Mobile webhook: rejected` with no token leak | Only `hadAuthHeader`/method logged |

## 4. Daily-driver soak

- Use the app as the primary way to talk to Marvin for **two weeks** (text + voice).
- Log any lost turn, duplicate turn, spoken-history mistake, or foreground-service leak.
- Gate: **zero lost or duplicated turns** for two weeks.

## 5. After the soak

- **Retire Tasker:** remove `TASKER_WEBHOOK_TOKEN` from `~/nanoclaw/.env` (or delete the
  Tasker channel wiring) and restart; confirm the Tasker endpoint is gone.
- **Optional — Play Store:** a personal Play developer account needs a closed test with 12
  testers for 14 consecutive days before production access. Prepare a privacy policy URL,
  the Data safety form, and the `RECORD_AUDIO` / foreground-service declarations
  (see `docs/DEPLOYMENT.md`).
