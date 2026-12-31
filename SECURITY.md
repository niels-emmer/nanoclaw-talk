# Security Policy

## Scope and status

NanoClaw Talk is a self-hosted Android client for a NanoClaw host, written agentically
with human review of every design decision. There has been **no independent security
review or penetration test**. Treat the posture as designed with security in mind, not
independently verified.

## Reporting a vulnerability

Please report privately — do not open a public issue.

1. Use **GitHub's private vulnerability reporting** on this repository
   (Security → Advisories → Report a vulnerability).
2. If that is unavailable, contact the maintainer via the address in the repository's
   commit history.

Include reproduction steps and the affected component. Expect an acknowledgement, but no
SLA: this is a personal project.

## What the design protects

- **Access token at rest** — the host access token is stored only encrypted with AES-256-GCM
  under a non-exportable Android Keystore key; it is never logged, never shown again in the
  UI, and excluded from backup and device transfer (`allowBackup="false"` plus explicit
  rules). The ntfy publish token the host pre-fills for the Test publish is shown masked in
  its field until the user presses Save, and is sealed on save like the other ntfy secrets.
- **Transport** — HTTPS enforced by the platform (`network_security_config.xml`, cleartext off
  except loopback) and by the settings validator; the API is reachable on the host's
  Tailscale tailnet by default, or optionally through a path-whitelisted public HTTPS
  hostname the user opts in to (D21; `docs/threat-models/public-https.md`). Bearer token on
  every API request, never logged, never in a URL. The host caps a text-only request body at
  64 KiB and text at 16 000 characters.
- **Photos** — camera captures are re-encoded on the device (≤ 1280 px JPEG; orientation
  applied, EXIF/GPS dropped) before upload; the host accepts one jpeg/png ≤ 2 MiB decoded and
  ≤ 4096 px a side, validated by magic bytes and header dimensions without decoding. Stored
  images are served back only over the bearer-authed selected connection method; downloads are capped and
  checked for a JPEG/PNG signature before caching, and attachment names are accepted only as
  plain basenames. The agent's model receives the image as vision input (the same trust
  boundary as prompt text).
- **Wakeup privacy** — the ntfy notification carries no reply content, only an opaque ping
  and a deep link; content is fetched over the selected connection method afterwards.
- **Audio** — processed by the on-device system speech engines; audio never leaves the
  phone except as text sent to your own host.
- **Local cache** — the conversation cache (`thread.db`) is app-private and excluded from
  cloud backup and device transfer; the server stays the source of truth, so excluding it
  costs only a re-sync on reinstall.
- **Foreground services** — microphone only while recording, playback only while speaking;
  nothing held while waiting for the agent.
- **Push-to-talk** — only the launcher entry (the **Talk** alias / static shortcut / a
  hardware routine) starts listening as soon as the overlay opens. `action.PTT` and
  `nanoclawtalk://ptt` open the overlay in a *Tap to talk* state and are refused while the
  phone is locked; leaving the overlay cancels a live recording.
- **Reactions** — one of four fixed emoji on a reply from the agent; sent as an ordinary
  message turn plus a validated `reaction` field, nothing else.

Details: [`docs/threat-models/`](docs/threat-models/) and
[`docs/decision-log.md`](docs/decision-log.md).

## Known weaknesses, stated openly

- **Message cache is not encrypted at rest.** `thread.db` and the photo copies
  (`files/images/`, cache) live in app-private storage without an additional encryption
  layer (accepted: the device is the trust boundary; backup and device transfer are
  excluded).
- **The deep link is unauthenticated.** Any app can fire `nanoclawtalk://open` (and
  `?act=compose` / `?act=camera`); the result is a screen switch, a cursor replay over the
  selected connection method, a focused composer or the system camera — nothing is disclosed
  and nothing is sent without the user acting.
- **The hardware-key PTT entry auto-listens.** The exported PTT overlay starts listening on
  open only for a launcher-shaped entry (ACTION_MAIN + LAUNCHER). Another app on the device
  could still send that exact intent; the overlay appears on screen, microphone permission
  must already be granted, and the captured speech goes only to your own host. A
  caller-package check (`getLaunchedFromPackage`) is on the roadmap but cannot be verified
  against every OEM launcher/routine app without a device.
- **Body/content limits are enforced host-side after auth** — the 64 KiB text / 4 MiB
  attachment caps protect the process from an authenticated caller; a caller without the token
  gets 401 first.
- **Host-side auth is a single bearer token** (`MOBILE_AUTH_TOKEN`). Anyone who obtains it
  and can reach the host (tailnet, or the public HTTPS route when enabled) can send messages
  to the agent. Rotate it like a password.
- **Signing key lives outside this repository** by design and is not covered by review here.
  Losing it (or its password) means installed apps can never be updated by the same key.
- **Release APKs are sideloaded.** Android shows the usual "install unknown apps" prompt;
  verify the download came from this repository's Releases page and matches the SHA-256
  published beside it.
- **Secret scanning is ours** (`scripts/secret-scan.sh`) plus GitHub push protection. Both
  are bypassable; treat a leaked credential as leaked and rotate it.
