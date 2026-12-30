# Threat model — voice

Scope: microphone capture, on-device speech recognition, text-to-speech playback, the two
foreground-service types, and the voice diagnostics built for them.
Companions: [`storage-and-build.md`](storage-and-build.md),
[`transport.md`](transport.md), [`push-and-ptt.md`](push-and-ptt.md).

## Assets

| Asset | Why it matters |
|---|---|
| Microphone audio | Raw speech — the most sensitive voice asset; must stay on the device |
| Recognized transcript | Goes into the composer, then the normal message path (selected connection method: tailnet by default, public HTTPS opt-in) |
| Reply text being spoken | Read aloud only while the app is foregrounded |
| Voice diagnostics | Availability, STT duration, TTS start latency, FGS state, memory; no content |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Microphone → app | Audio leaving the device (cloud recognizer, recordings stored) | **Mitigated**: `SpeechRecognizer.createOnDeviceSpeechRecognizer` only (never the default/network recognizer); no audio is recorded, written to disk or sent; the host receives text only, over the selected HTTPS transport (tailnet by default; public HTTPS is opt-in — see [`public-https.md`](public-https.md)). |
| 2 | Microphone capture | Recording without the user's knowledge or after they left | **Mitigated**: `RECORD_AUDIO` is requested on the first Talk tap (no launch-time prompt); listening ends automatically on silence (VAD), on a second tap, on error, or when the app pauses (`onPaused` → `cancel` in the conversation; `onStop` → `cancel` in the PTT overlay). |
| 3 | Foreground service | Holding `microphone`/`mediaPlayback` beyond the work (battery, Android 15 caps, mic privacy indicator stuck on) | **Mitigated**: `VoiceService` starts `microphone` only between `start()` and the recognizer's result/error/cancel, and `mediaPlayback` only for the utterance; each stop path removes the notification and stops the service when both are inactive. Nothing runs while waiting for the agent. |
| 4 | TTS output | Speaking content the user did not expect (history, background replies) | **Mitigated**: auto-speak only fires for replies that arrive while the conversation is resumed; the first items emission is a baseline; pausing marks further replies silent. |
| 5 | TTS output | Sensitive markup read aloud (code, URLs, tokens in a link) | **Mitigated**: `SpeechSanitizer.toSpoken` omits fenced code blocks, table rows and bare URLs, turns links into their text, strips HTML tags and Markdown markers before speaking. |
| 6 | Voice notification | Transcript or reply text on the lock screen | **Mitigated**: the FGS notification text is one of three fixed strings ("Listening…", "Speaking reply…", both); no user content. |
| 7 | Diagnostics | Voice measurements leaking content | **Mitigated**: the metrics are numbers/flags only (no text); held in-process and shared only through the user-initiated share sheet. |
| 8 | Bluetooth/audio route | Route switch clipping speech, or assistant audio ducking wrongly | **Mitigated (design)**: `USAGE_ASSISTANT` audio attributes and a 250 ms lead-in silence before the reply. |

## Accepted risks

- **The on-device recognizer and the system TTS engine are Google/OEM services.** "On-device"
  is enforced by the OS API (`createOnDeviceSpeechRecognizer`), not verifiable by the app; an
  OEM could still ship an implementation with its own behaviour. Voice-quality data therefore
  rests on the platform promise.
- **STT language follows the device locale.** One recognizer session uses the default
  language (Dutch or English depending on the phone's settings); there is no per-utterance
  language picker.
- **Speech is audible nearby.** Playback uses the phone's active audio route (speaker or
  Bluetooth); echo/Bluetooth privacy is the user's environment.
- **No independent security review**; this model and the subagent reviews are the record.

Manual device checks for this model live in [`../VERIFICATION.md`](../VERIFICATION.md) §2.
