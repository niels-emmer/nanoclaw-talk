# Security Policy

## Scope and status

NanoClaw Talk is a personal, self-hosted Android client for a NanoClaw host. It is built
and shipped agentically, with human review of every design decision. There is no tagged
release yet (Slice 0 only), and **no independent security review or penetration test has
been performed**. Treat the posture as designed with security in mind, not independently
verified.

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
- **Transport** — HTTPS required off loopback (enforced by the settings validator today; the
  OS-level network security config that makes it a platform guarantee lands with the transport
  slice); the API is reachable only on the host's Tailscale tailnet (nothing new exposed to the
  internet). Bearer token on every request.
- **Wakeup privacy** — the ntfy notification carries no reply content, only an opaque ping
  and a deep link; content is fetched over the tailnet API afterwards.
- **Audio** — processed by the on-device system speech engines; audio never leaves the
  phone except as text sent to your own host.
- **Foreground services** — microphone only while recording, playback only while speaking;
  nothing held while waiting for the agent.

Details: [`docs/threat-models/`](docs/threat-models/) and
[`docs/decision-log.md`](docs/decision-log.md).

## Known weaknesses, stated openly

- **Slice 0 only.** The transport, auth on the host side and push plumbing do not exist
  yet; the threat model is updated with each slice before the code lands.
- **Host-side auth is a single bearer token** (`MOBILE_AUTH_TOKEN`). Anyone who obtains it
  and is on the tailnet can send messages to the agent. Rotate it like a password.
- **Signing key lives outside this repository** by design and is not covered by review here.
  Losing it (or its password) means installed apps can never be updated by the same key.
- **Release APKs are sideloaded.** Android shows the usual "install unknown apps" prompt;
  verify the download came from this repository's Releases page and matches the SHA-256
  published beside it.
- **Secret scanning is ours** (`scripts/secret-scan.sh`) plus GitHub push protection. Both
  are bypassable; treat a leaked credential as leaked and rotate it.
