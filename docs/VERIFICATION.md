# Device verification checklist

The automated gate (`scripts/android-build.sh test spotlessCheck lint`) covers the JVM,
Robolectric and Roborazzi level. This short checklist is the manual pass on a physical
phone (the reference device is a Galaxy S24) before a release is tagged. Record the result
beside each line. Longer-running reliability work is on the [roadmap](ROADMAP.md).

## 1. Transport resilience

| # | Do | Expect |
|---|---|---|
| 1.1 | Send a message, immediately turn **airplane mode on** | Composer shows the message `Sending…`; no crash, no error banner |
| 1.2 | Turn airplane mode off after ~30 s | The message is delivered once, one reply arrives — no duplicate turn |
| 1.3 | While offline, send **two** messages, then reconnect | Both delivered in order, two replies, no duplicates |
| 1.4 | Send on Wi-Fi, switch to **5G** (Tailscale active) while waiting | Reply arrives (via sync on resume/notification tap) |
| 1.5 | Send a message, **force-stop** the app mid-turn, wait for the turn, open the app | The reply is there (cursor replay) |
| 1.6 | Send a message, **lock the phone** mid-turn, wait | The app's `New reply — tap to open` notification arrives; tapping opens the thread on the reply; nothing is spoken while locked |

## 2. Voice resilience

| # | Do | Expect |
|---|---|---|
| 2.1 | **20 consecutive voice turns** (Talk → speak → auto-stop → Send → spoken reply) | Each one works; mic indicator goes dark after each; no growing lag; TTS stays intelligible |
| 2.2 | Tap Talk, then immediately leave the app | Listening stops; no mic service / notification left behind |
| 2.3 | Deny the microphone permission, then tap Talk again | Permission is re-requested; nothing crashes |
| 2.4 | Reply with a long Markdown answer (code block / table / links) | Code and tables are not read aloud; links are spoken as their text |
| 2.5 | After a voice turn, open **Diagnostics** | `Speech: on-device STT available`, Last STT and Last TTS start numbers, `Foreground service: none`, memory line |

## 3. Reactions and photos

| # | Do | Expect |
|---|---|---|
| 3.1 | Long-press an agent reply, pick 👍 | The pill appears under that bubble; the agent answers the reaction text |
| 3.2 | Long-press the same reply, pick ✅ | The badge replaces 👍; picking the same emoji again does nothing |
| 3.3 | React while offline (airplane mode), then reconnect | The badge shows `Sending…` dimmed, then settles after the echo; no duplicate turn |
| 3.4 | Send a photo with a caption, then a captionless photo | The photo bubble shows the image (above the caption when present); the agent describes the image |
| 3.5 | Send a photo while offline, then reconnect | One retry with the same key; delivered once |
| 3.6 | Uninstall + reinstall, enter URL + token | History, reaction badges and photos replay from cursor 0 (photos fetched from the host) |
| 3.7 | Open the static **Talk** shortcut while unlocked | The overlay listens immediately (a launcher-shaped entry); tapping the orb stops listening |
| 3.8 | While the PTT overlay is listening, tap the keyboard icon beside Stop | The overlay closes without sending; the app opens on the conversation with the composer focused and the keyboard up |
| 3.9 | While the PTT overlay is listening, tap the camera icon beside Stop | The overlay closes; the system camera opens; capturing sends a photo turn and the app shows it, cancelling returns to the app without sending |
| 3.10 | Tap the composer (and use the PTT keyboard hand-off) | The composer sits directly above the keyboard with no extra gap; the top bar and thread stay in place instead of jumping up; Settings fields scroll above the keyboard |

## 4. State and recovery

| # | Do | Expect |
|---|---|---|
| 4.1 | Change the host `MOBILE_AUTH_TOKEN` and restart the service | App shows the auth-error strip on send; updating the token in Settings makes it work again |
| 4.2 | (Host) check the service log for repeated `Mobile webhook: rejected` | Only `hadAuthHeader`/method logged — no token |
| 4.3 | Rotate the phone while the camera is open, then capture | The photo still sends |
| 4.4 | While the PTT overlay is listening, press the trigger again or switch app | The session is dismissed and no microphone service is left running |
| 4.5 | Lock the phone, press the hardware trigger (**Talk** launcher entry) | The overlay listens immediately with the screen dark; the transcript is sent |

## 5. Agent questions

| # | Do | Expect |
|---|---|---|
| 5.1 | Have the agent ask a multiple-choice question (`ask_user_question`) | A card appears in the thread with its title and one button per option; tapping one shows it chosen, then `Sent`, and the agent continues |
| 5.2 | Lock the phone, then have the agent ask a question | The lock screen shows only "A question is waiting — tap to open" (no question or options); after unlocking, the notification shows the question with one action per option, and tapping an option answers it without opening the app |
| 5.3 | Have the agent ask a question, answer it with **airplane mode on** | The card shows `Not sent — tap to try again` and every option is tappable again |
| 5.4 | Have the agent ask a question, let it time out (or answer it from another channel), then tap an option | The card shows `Not sent — tap to try again` (the host answered `404`: the question is gone); nothing is sent to the agent |

## 6. Stopping a turn

| # | Do | Expect |
|---|---|---|
| 6.1 | Send a message that takes a while, tap **Stop** while the dots are up | The dots go, a `STOPPED BY YOU` notice appears, no reply arrives for it, and the next message is answered normally |
| 6.2 | Tap Stop when nothing is running (or right after the reply landed) | The thread is unchanged (the host answers `cancelled: false`) |
| 6.3 | Send a follow-up while the first turn runs, then Stop | The running turn stops; the queued follow-up is dropped too (its message stays in the thread, unanswered) and the agent does not start a new turn until you send again |

## 7. Sharing, notification reply, offline outbox

| # | Do | Expect |
|---|---|---|
| 7.1 | Share a link or text from another app (e.g. browser) to NanoClaw Talk | The conversation opens with that text in the composer; nothing is sent until Send |
| 7.2 | Share a photo from the gallery to NanoClaw Talk | A photo bubble appears and the agent describes the image; shared text (if any) is the caption |
| 7.3 | With a new-reply notification showing, tap **Reply** and type a message | The message is sent as a normal turn, the notification clears and the agent answers — the app never opens |
| 7.4 | Send a message with airplane mode on, then turn airplane mode off | The bubble reads `QUEUED — WILL RETRY` and the thread keeps `Working…`; the turn is delivered once when the network returns, no duplicate |
| 7.5 | With the composer empty, tap `status?` (then `continue`) | Each is sent at once as a normal turn; typing anything into the composer hides both chips |
| 7.6 | Lock the phone, have the agent send two replies (two pushes), then look at the notification | It shows a count badge of 2 and reads `2 new replies — tap to open`; open the conversation and trigger one more push — the badge is 1 and the text is `New reply — tap to open` |

## 8. Search

| # | Do | Expect |
|---|---|---|
| 8.1 | Overflow → **Search**, type a word from an older reply | Only matching messages are listed, newest first, each with an `AGENT` or `YOU` label |
| 8.2 | Tap a result | Search closes and the thread scrolls to that message |
| 8.3 | Search for something not in the thread, then tap the close (×) | `No matches`; closing returns to the thread with the latest messages in view |

## 9. State chip

| # | Do | Expect |
|---|---|---|
| 9.1 | Open the app with a host that has a session | Under the top bar: `AGENT · MODEL · CTX n% · … AGO` (agent name, model without the date suffix, context percent, relative age) |
| 9.2 | Send a message and come back to the app | The chip refreshes (the age goes to `NOW`, the context percentage reflects the last turn) |
| 9.3 | Open the overflow → Search | The chip is hidden while searching; the thread returns with the chip after closing |
| 9.4 | Point the app at a host with no session yet | No chip line at all (the chip renders nothing until state arrives) |
| 9.5 | Open overflow → **Sessions** | The state chip is hidden while the session panel is open and returns when the panel closes |

## 10. Sessions

| # | Do | Expect |
|---|---|---|
| 10.1 | Overflow → **Sessions** | A panel listing the host's sessions newest first, the active one tagged `CURRENT`; the current session's row is outlined |
| 10.2 | Overflow → **New session**, then send a message | The thread is empty, the message goes to a fresh session (its context is new), and the old session is listed without `CURRENT` |
| 10.3 | Overflow → **Sessions**, pick the older session | Its messages are shown without a composer or nudges; the card reads `Older session — history only`; `Current session` returns to the live thread |
| 10.4 | In the archived view, open the overflow | **Compact context** is disabled; **New session** still works |
| 10.5 | In the current session, overflow → **Compact context** | The agent receives `/compact` and confirms; the state chip's context percentage drops. If the mobile user has no admin role the host answers `Permission denied: /compact requires admin access.` |
| 10.6 | Send a message with airplane mode on, start a new session from a second device (or the host), then turn the network back on | The queued bubble ends as `Session ended.` with no Retry, and the session list refreshes to the new active session |
| 10.7 | With an older session on screen, lock the phone and have the agent reply | The push notification still speaks/announces the reply of the active session (the app syncs the active session on push) |
