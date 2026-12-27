# Threat model — Slice 2 (voice)

Date: 2026-12-27. Scope: microphone capture, on-device speech recognition, text-to-speech
playback, the two foreground-service types, and the diagnostics added for them.
Companions: [`slice-0.md`](slice-0.md) and [`slice-1.md`](slice-1.md).

## Assets

| Asset | Why it matters |
|---|---|
| Microphone audio | Raw speech — the most sensitive voice asset; must stay on the device |
| Recognized transcript | Goes into the composer, then the normal message path (tailnet only) |
| Reply text being spoken | Read aloud only while the app is foregrounded |
| Voice diagnostics | Availability, STT duration, TTS start latency, FGS state, memory; no content |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Microphone → app | Audio leaving the device (cloud recognizer, recordings stored) | **Mitigated**: `SpeechRecognizer.createOnDeviceSpeechRecognizer` only (never the default/network recognizer); no audio is recorded, written to disk or sent; the host receives text only, over the Slice 1 transport. |
| 2 | Microphone capture | Recording without the user's knowledge or after they left | **Mitigated**: `RECORD_AUDIO` is requested on the first Talk tap (no launch-time prompt); listening ends automatically on silence (VAD), on a second tap, on error, or when the screen pauses/destroys (`onPaused` → `cancel`). |
| 3 | Foreground service | Holding `microphone`/`mediaPlayback` beyond the work (battery, Android 15 caps, mic privacy indicator stuck on) | **Mitigated**: `VoiceService` starts `microphone` only between `start()` and the recognizer's result/error/cancel, and `mediaPlayback` only for the utterance; each stop path removes the notification and stops the service when both are inactive. Nothing runs while waiting for the agent. |
| 4 | TTS output | Speaking content the user did not expect (history, background replies) | **Mitigated**: auto-speak only fires for replies that arrive while the conversation is resumed; the first items emission is a baseline; pausing marks further replies silent. |
| 5 | TTS output | Sensitive markup read aloud (code, URLs, tokens in a link) | **Mitigated**: `SpeechSanitizer.toSpoken` omits fenced code blocks, table rows and bare URLs, turns links into their text, strips HTML tags and Markdown markers before speaking. |
| 6 | Voice notification | Transcript or reply text on the lock screen | **Mitigated**: the FGS notification text is one of three fixed strings ("Listening…", "Speaking reply…", both); no user content. |
| 7 | Diagnostics | Voice measurements leaking content | **Mitigated**: the metrics are numbers/flags only (no text); held in-process and shared only through the user-initiated share sheet. |
| 8 | Bluetooth/audio route | Route switch clipping speech, or assistant audio ducking wrongly | **Mitigated (design)**: `USAGE_ASSISTANT` audio attributes and a 250 ms lead-in silence before the reply. |

## Accepted risks (Slice 2)

- **The on-device recognizer and the system TTS engine are Google/OEM services.** "On-device"
  is enforced by the OS API (`createOnDeviceSpeechRecognizer`), not verifiable by the app; an
  OEM could still ship an implementation with its own behaviour. Voice-quality data therefore
  rests on the platform promise.
- **STT language follows the device locale.** One recognizer session uses the default
  language (Dutch or English depending on the phone's settings); there is no per-utterance
  language picker in Slice 2.
- **Speech is audible nearby.** Playback uses the phone's active audio route (speaker or
  Bluetooth); echo/Bluetooth privacy is the user's environment.
- **No independent security review**; this model and the subagent reviews are the record.

## Required before Slice 3 (hardening) lands

- Airplane-mode / Wi-Fi↔5G / force-stop / 20-turn soak checks on the S24, including the
  Android privacy indicator going dark after each voice turn.
- Reinstall restores the thread from the server (cursor 0) and the token must be re-entered.
- Re-run this model if any voice path starts talking to a network service.
