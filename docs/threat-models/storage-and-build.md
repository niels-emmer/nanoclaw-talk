# Threat model — app storage, signing and release

Scope: the app's local storage (settings and the sealed access token), the diagnostics
share sheet, the lifecycle of the release signing key through GitHub Actions, and the
public repository. Transport, chat, reactions and photos are in
[`transport.md`](transport.md); voice in [`voice.md`](voice.md); push wake and
push-to-talk in [`push-and-ptt.md`](push-and-ptt.md).

## Assets

| Asset | Why it matters |
|---|---|
| Host access token (`MOBILE_AUTH_TOKEN`) | Sends messages as the user to the agent; identical to a password |
| Release signing key | Binds package `com.macjuu.nanoclawtalk`; loss = cannot update installs |
| Host URLs (tailnet / public) | Reveal the endpoints the app talks to (low sensitivity alone) |
| Diagnostics report | Device model, Android version, ABIs, app version; no secrets |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Device storage | Token read by another app / backup / device-transfer | **Mitigated (design)**: sealed with a non-exportable Keystore AES-GCM key; `allowBackup="false"` plus explicit exclusion rules. Applied to the token the moment it is stored. |
| 2 | Device storage | Token leaked via logs, UI, or crash dumps | **Mitigated**: UI only ever shows "already set"; the view model never reads the token; no logging of settings values. |
| 3 | Local network | Cleartext request carrying the token | **Mitigated**: `ServerUrlValidator` rejects `http://` off loopback, and a network security config disables cleartext at the OS level (loopback excepted; `usesCleartextTraffic="false"`). |
| 4 | Repo publication | Secret / keystore / host detail committed | **Mitigated**: `.gitignore` covers keystores and `.env`; `scripts/secret-scan.sh` in pre-commit and CI; repo is public so GitHub push protection also applies. Human discipline remains the limit. |
| 5 | CI / release supply chain | Malicious or compromised action exfiltrates the keystore | **Partly mitigated**: actions pinned by commit SHA; keystore decoded only to `$RUNNER_TEMP` and deleted in an `always()` step; build runs in the container copy with the key read-only. **Accepted**: a compromised workflow step could still read the decoded key while it exists. |
| 6 | Release artefact | User installs a tampered APK | **Partly mitigated**: APK signature verified with `apksigner` before upload; SHA-256 published alongside. Users should verify, or rely on Android's signature check for updates. |
| 7 | Dependency supply chain | A new library brings a vulnerability | **Mitigated by process**: pinned versions, Dependabot, no dynamic versions; additions are justified in the PR and reviewed under the dependency gate. |
| 8 | Diagnostics share sheet | User shares a report with more than expected | **Low**: report contains only version/device facts; the chooser requires the user to pick a destination. |

## Accepted risks

- **Keystore present in CI memory during release builds** — necessary for a no-Play signed
  APK flow; limited to the release job on a tag pushed by the maintainer.
- **Public repository reveals the app's existence and the general design** — deliberate.
  No token, ntfy topic or secret is in the repo. A few of the author's own identifiers appear
  in docs and tests by convention (a tailnet hostname, the author's ntfy host, the reference
  agent-group name and the author's name in `LICENSE`); none of them is usable off the
  tailnet, and a reader cannot subscribe to or publish on a protected ntfy topic without
  the credentials (which are never in the repo).
- **No independent security review** — the project is agent-built with human review; stated
  in `SECURITY.md`.

The transport, ntfy and deep-link boundaries this model originally listed as required
work are reviewed in [`transport.md`](transport.md).
