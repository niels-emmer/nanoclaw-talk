# Threat model — Slice 0 (foundations)

Date: 2026-12-27. Scope: the app skeleton that exists — settings storage, diagnostics
screen, the lifecycle of the release key through GitHub Actions, and the public repo.
The transport, host-side auth, ntfy publish and deep link (Slice 1) and microphone/TTS
(Slice 2) are **not built yet**; the boundaries for them are recorded at the end as
required work before that code lands.

## Assets

| Asset | Why it matters |
|---|---|
| Host access token (`MOBILE_AUTH_TOKEN`, arrives Slice 1) | Sends messages as the user to the agent; identical to a password |
| Release signing key | Binds package `com.macjuu.nanoclawtalk`; loss = cannot update installs |
| Host URL / tailnet hostname | Reveals the private endpoint (low sensitivity alone) |
| Diagnostics report | Device model, Android version, ABIs, app version; no secrets |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Device storage | Token read by another app / backup / device-transfer | **Mitigated (design)**: sealed with a non-exportable Keystore AES-GCM key; `allowBackup="false"` plus explicit exclusion rules. Applied to the token the moment it is stored. |
| 2 | Device storage | Token leaked via logs, UI, or crash dumps | **Mitigated**: UI only ever shows "already set"; the view model never reads the token; no logging of settings values. Recheck each slice that touches the token. |
| 3 | Local network | Cleartext request carrying the token | **Mitigated (design)**: `ServerUrlValidator` rejects `http://` off loopback; the transport slice must also add a network security config / cleartext policy so the guarantee is enforced by the OS, not just the form. **Gap until Slice 1** — no network code exists yet. |
| 4 | Repo publication | Secret / keystore / host detail committed | **Mitigated**: `.gitignore` covers keystores and `.env`; `scripts/secret-scan.sh` in pre-commit and CI; repo is public so GitHub push protection also applies. Human discipline remains the limit. |
| 5 | CI / release supply chain | Malicious or compromised action exfiltrates the keystore | **Partly mitigated**: actions pinned by commit SHA; keystore decoded only to `$RUNNER_TEMP` and deleted in an `always()` step; build runs in the container copy with the key read-only. **Accepted**: a compromised workflow step could still read the decoded key while it exists. |
| 6 | Release artefact | User installs a tampered APK | **Partly mitigated**: APK signature verified with `apksigner` before upload; SHA-256 published alongside. Users should verify, or rely on Android's signature check for updates. |
| 7 | Dependency supply chain | A new library brings a vulnerability | **Mitigated by process**: pinned versions, Dependabot, no dynamic versions; additions are justified in the PR and reviewed under the dependency gate. |
| 8 | Diagnostics share sheet | User shares a report with more than expected | **Low**: report contains only version/device facts; the chooser requires the user to pick a destination. |

## Accepted risks (Slice 0)

- **Keystore present in CI memory during release builds** — necessary for a no-Play signed
  APK flow; limited to the release job on a tag pushed by the maintainer.
- **Public repository reveals the app's existence and the general design** — deliberate.
  No token, ntfy topic or secret is in the repo. The author's own public identifiers appear in
  docs and tests by convention: the tailnet hostname (`office-pc.tail8ccade.ts.net`, not
  resolvable off the tailnet), the public ntfy host (`ntfy.macjuu.com`), the agent-group name
  and the author's name in `LICENSE`. A reader can see that an ntfy server exists; they cannot
  subscribe to or publish on the app's protected topic.
- **No independent security review** — the project is agent-built with human review; stated
  in `SECURITY.md`.

## Required before Slice 1 lands — status

Slice 1 has landed; see [`slice-1.md`](slice-1.md) for the review of each item below.

- Android network security config: cleartext disabled except loopback, so HTTPS is an OS
  guarantee, not only a form validation.
- Bearer token: constant-time compare on the host; never logged; separate from Tasker's.
- ntfy: dedicated user/token; anonymous denied on the app's topic; publish payload opaque
  (no reply content, no job text).
- Deep link: validate the intent data (only a known scheme/host, no tokens in the URL);
  a hostile app firing the deep link only causes a harmless cursor replay.
- Idempotency: a retry with the same key never duplicates a turn.
- Host-side revoke path for `MOBILE_AUTH_TOKEN`, documented.
- Update this model with the phone↔host, host↔ntfy and deep-link boundaries.
