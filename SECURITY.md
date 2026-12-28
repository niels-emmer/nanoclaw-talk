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

- **Access token at rest** — stored only encrypted with AES-256-GCM under a non-exportable
  Android Keystore key. Never logged, never shown again in the UI, excluded from backup and
  device transfer (`allowBackup="false"` plus explicit rules).
- **Transport** — HTTPS enforced by the platform (`network_security_config.xml`, cleartext off
  except loopback) and by the settings validator; the API is reachable only on the host's
  Tailscale tailnet (nothing new exposed to the internet). Bearer token on every request, never
  logged, never in a URL. The host caps a text-only request body at 64 KiB and text at 16 000
  characters.
- **Photos** — camera captures are re-encoded on the device (≤ 1280 px JPEG; orientation
  applied, EXIF/GPS dropped) before upload; the host accepts one jpeg/png ≤ 2 MiB decoded and
  ≤ 4096 px a side, validated by magic bytes and header dimensions without decoding. Stored
  images are served back only over the bearer-authed tailnet route, and the agent's model
  receives the image as vision input (the same trust boundary as prompt text).
- **Wakeup privacy** — the ntfy notification carries no reply content, only an opaque ping
  and a deep link; content is fetched over the tailnet API afterwards.
- **Audio** — processed by the on-device system speech engines; audio never leaves the
  phone except as text sent to your own host (voice slice).
- **Local cache** — the conversation cache (`thread.db`) is app-private and excluded from
  cloud backup and device transfer; the server stays the source of truth, so excluding it
  costs only a re-sync on reinstall.
- **Foreground services** — microphone only while recording, playback only while speaking;
  nothing held while waiting for the agent.
- **Reactions** — one of four fixed emoji on a reply from the agent; sent as an ordinary
  message turn plus a validated `reaction` field, nothing else.

Details: [`docs/threat-models/`](docs/threat-models/) and
[`docs/decision-log.md`](docs/decision-log.md).

## Known weaknesses, stated openly

- **Message cache is not encrypted at rest.** `thread.db` and the photo copies
  (`files/images/`, cache) live in app-private storage without an additional encryption
  layer (accepted: the device is the trust boundary; backup and device transfer are
  excluded).
- **The deep link is unauthenticated.** Any app can fire `nanoclawtalk://open`; the result
  is only a screen switch and a cursor replay over the tailnet — nothing is disclosed.
- **Body/content limits are enforced host-side after auth** — the 64 KiB text / 4 MiB
  attachment caps protect the process from an authenticated caller; a tailnet peer without
  the token gets 401 first.
- **Host-side auth is a single bearer token** (`MOBILE_AUTH_TOKEN`). Anyone who obtains it
  and is on the tailnet can send messages to the agent. Rotate it like a password.
- **Signing key lives outside this repository** by design and is not covered by review here.
  Losing it (or its password) means installed apps can never be updated by the same key.
- **Release APKs are sideloaded.** Android shows the usual "install unknown apps" prompt;
  verify the download came from this repository's Releases page and matches the SHA-256
  published beside it.
- **Secret scanning is ours** (`scripts/secret-scan.sh`) plus GitHub push protection. Both
  are bypassable; treat a leaked credential as leaked and rotate it.
