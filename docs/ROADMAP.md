# Roadmap

NanoClaw Talk 1.2 covers the whole scope: a voice-first Android client for a self-hosted
NanoClaw agent that doubles as a lean chat client (text, photos, reactions, questions,
sessions). This
page lists what is **not** in it yet. Nothing here is a promise — items move when they are
actually started. Decisions behind what already ships are in
[`decision-log.md`](decision-log.md).

## Next

- **Photo gallery picker and multiple photos.** The app captures from the camera only, one
  image per message. A picker and multi-image turns reuse the same upload path
  (`attachments[]` on the host is already a list, capped at one today).
- **Play Store distribution (optional).** The app ships as a signed APK on GitHub Releases.
  A listing would need an `.aab` signed with the same key, a privacy-policy URL, the Data
  safety form, a `RECORD_AUDIO` disclosure and the `microphone` / `mediaPlayback`
  foreground-service declarations — plus a personal developer account's closed test (12
  testers, 14 days) before production access.
- **Longer daily-driver soak.** [`VERIFICATION.md`](VERIFICATION.md) is the short
  pre-release pass; a two-week soak (zero lost or duplicated turns, no spoken-history
  mistakes, no foreground-service leaks) is still the recommended confidence gate for
  long-term daily use.
- **Quick Settings tile and home-screen widget** for push-to-talk, beside the hardware-key
  gesture, the **Talk** launcher entry and the static shortcut.

## Exploring

- **QR pairing.** Put the host URL and a one-time pairing token in a QR code so setup is a
  scan instead of two fields.
- **Caller-package check for the PTT launcher entry.** Limiting auto-listen to the launcher
  shaped intent removed the explicit-intent path; a `getLaunchedFromPackage` allow-list
  would narrow it further, but the launcher/routine packages differ per OEM and need device
  verification before it can be enabled.
- **Encrypt the on-device chat cache at rest.** `thread.db` is app-private and excluded from
  backup, but not additionally encrypted (the device is the trust boundary in 1.2).
- **FCM high-priority wake as an optional fallback.** UnifiedPush through the ntfy app
  works on the reference device; a Firebase-backed fallback is the documented escape hatch
  if a distributor misbehaves, though it contradicts the no-Google goal.
- **WebP uploads and host-side re-encoding.** Captures are re-encoded to JPEG on the device;
  accepting WebP would need a decoder on the host.
- **Per-chat speech settings.** "Speak replies" is global today (Always / Not in silent
  mode or Do Not Disturb / Never); a per-conversation override is a natural follow-up.
- **Independent security review.** The threat models and reviews in this repo are
  self-assessments; an external review or penetration test has not happened.

## Not planned

- A cloud account, analytics, ads, or a relay you do not run.
- Free-form emoji reactions: the four fixed reactions (👍 good bot, 👎 bad bot, ✅ agree /
  confirm, ❓ do not understand) are the contract the agent can rely on.
- Driving the ntfy app's subscription from NanoClaw Talk — the ntfy app owns it.
