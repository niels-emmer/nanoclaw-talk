# Deployment and releases

NanoClaw Talk is distributed as a **signed release APK attached to a GitHub Release**. The
phone installs it from the browser. There is no adb, no developer options and no Play
Console in the current flow — Google Play is a later, optional step.

## One-time: create the release signing key

The keystore is the app's permanent identity: package `com.macjuu.nanoclawtalk` is bound to
it. Losing it (or its password) means installed apps can never be updated again.

```bash
# builds the toolchain image if needed, then prompts for a password (min 12 chars)
scripts/create-release-keystore.sh
# → $HOME/.android-keys/nanoclawtalk-release.keystore  (alias: nanoclawtalk)
```

- The script **refuses** an in-repo path and refuses to overwrite an existing key.
- Back the keystore and its password up in a password manager (plus an encrypted copy).
- Record the SHA-256 certificate fingerprint it prints.

## One-time: GitHub Actions secrets

The release workflow signs in CI from repository secrets. Set these once (values never go in
the repo or in chat):

| Secret | Value |
|---|---|
| `NANOCLAWTALK_KEYSTORE_BASE64` | `base64 -i ~/.android-keys/nanoclawtalk-release.keystore` |
| `NANOCLAWTALK_KEYSTORE_PASSWORD` | the keystore password |
| `NANOCLAWTALK_KEY_ALIAS` | `nanoclawtalk` |
| `NANOCLAWTALK_KEY_PASSWORD` | optional — only if different from the store password |
| `NANOCLAWTALK_CERT_SHA256` (a repository **variable**, not a secret) | the key's SHA-256 certificate fingerprint, lowercase hex — the workflow refuses a release signed by any other key |

```bash
base64 < ~/.android-keys/nanoclawtalk-release.keystore | gh secret set NANOCLAWTALK_KEYSTORE_BASE64
gh secret set NANOCLAWTALK_KEYSTORE_PASSWORD   # prompts for the value, not echoed
gh secret set NANOCLAWTALK_KEY_ALIAS --body nanoclawtalk
# from the fingerprint printed by create-release-keystore.sh (colons stripped, lowercase):
gh variable set NANOCLAWTALK_CERT_SHA256 --body <sha256>
```

The workflow decodes the keystore into `$RUNNER_TEMP`, builds, runs `apksigner verify
--print-certs`, asserts the v2 signature, the DN (`CN=NanoClaw Talk`) and the pinned
fingerprint, uploads the APK + `.sha256` to the Release, and removes the decoded file in an
`always()` step.

## Cut a release

1. Bump `versionCode` (monotonic integer — required for upgrades) and `versionName` in
   `app/build.gradle.kts`; move the changelog entry from `[Unreleased]`.
2. Run the gate: `scripts/android-build.sh test spotlessCheck lint`.
3. Commit, then tag and push (pushing is an explicit, user-approved action):

   ```bash
   git tag v0.1.0
   git push origin main --follow-tags
   ```

4. The **release** workflow builds `app/build/outputs/apk/release/app-release.apk`, verifies
   the signature and creates the GitHub Release with the APK and its SHA-256.
5. Check the workflow output: `apksigner verify` must list `Verified using v2/v3 scheme:
   true` and the certificate DN `CN=NanoClaw Talk, O=NanoClaw Talk`.

Local signed build (optional, same key, without CI):

```bash
NANOCLAWTALK_KEYSTORE="$HOME/.android-keys/nanoclawtalk-release.keystore" \
  scripts/android-build.sh :app:assembleRelease      # prompts for the keystore password
```

## Install / update on the phone

1. Open the GitHub Release page on the phone and download `app-release.apk`.
2. Android asks once to allow installing from the browser ("Install unknown apps").
   This is not developer options and does not affect banking apps.
3. Install. Updates need the same signing key and a higher `versionCode`; installing an
   update keeps app data (settings, and the thread once Slice 1 lands).
4. Optional: verify the download with the published `.sha256`.

Obtainium (or any release-watching installer) can track this repository's releases if
manual downloads become tedious.

## What the phone needs from the host

The mobile channel lives in the nanoclaw fork on office-pc (`src/channels/mobile.ts`, branch
`feat/mobile-channel`; local commits `dc6c435c` for the UnifiedPush host side and `c86e66db` for
the notifications config route — **not pushed** to the fork remote). Host-side checklist:

1. **`MOBILE_AUTH_TOKEN`** in `/home/niels/nanoclaw/.env` (a long random secret, distinct from
   `TASKER_WEBHOOK_TOKEN`). Also set `MOBILE_PLATFORM_ID=niels-app`,
   `MOBILE_NTFY_URL=https://ntfy.macjuu.com`, `MOBILE_NTFY_TOPIC`, `MOBILE_NTFY_TOKEN`, and
   `MOBILE_DEEP_LINK=nanoclawtalk://open` for the opaque ping.
2. **Wiring rows** in `data/v2.db`:
   - a `messaging_groups` row (`channel_type='mobile'`, `platform_id='mobile:<MOBILE_PLATFORM_ID>'`,
     `instance='mobile'`, `is_group=1`, `unknown_sender_policy='strict'`) and a
     `messaging_group_agents` row wired to the agent group (`session_mode='shared'`,
     `engage_mode='pattern'`, `engage_pattern='.'`, `sender_scope='all'`,
     `ignored_message_policy='drop'`);
   - an **`agent_group_members`** row for the sender identity `mobile:<MOBILE_PLATFORM_ID>`
     (otherwise the strict policy drops the message as an unknown sender);
   - an **`agent_destinations`** row for the new messaging group (`local_name` e.g.
     `nanoclaw-talk`, `target_type='channel'`, `target_id=<messaging group id>`) — without
     it the agent addresses replies as `unknown:mobile:…` and wraps the text in a
     `<message …>` envelope. `writeDestinations` projects this table into the session's
     `inbound.db` on the next container wake; for an already-running container, run
     `writeDestinations(agentGroupId, sessionId)` (with the host's Node v22) or send the
     next message after the container stops.
   The session is created on the first inbound message.
3. **Tailnet route**: `tailscale serve --bg --set-path=/nanoclaw http://127.0.0.1:3000` on
   office-pc. The serve prefix is stripped before proxying, so the app's base URL is
   `https://office-pc.tail8ccade.ts.net/nanoclaw` and the endpoints are
   `{base}/webhook/mobile/messages` and `{base}/webhook/mobile/events`.
4. **ntfy** on the homeserver: a dedicated user (`nanoclaw-mobile`), a random topic with
   `rw` access for that user and anonymous access denied, plus an access token for the host
   to publish. The phone's ntfy app subscribes to the topic with the user's credentials.
5. **Restart** the nanoclaw user service (`systemctl --user restart nanoclaw-v2-f4bb9b8e.service`)
   to load the channel; the log must show `Mobile channel ready`.

No endorsement changes for Slice 0's install steps. Slice 1 is version `0.2.0` (versionCode 2).

## UnifiedPush wake-and-speak + PTT trigger

### Host (nanoclaw fork, office-pc, `feat/mobile-channel` — not in this repo)

- Optional `MOBILE_PUSH_ALLOWED_HOST` in `.env`; default = host of `MOBILE_NTFY_URL`
  (`ntfy.macjuu.com`).
- `GET /webhook/mobile/notifications` (bearer) returns the configured ntfy
  `{ ntfy: { server, topic, token, username? } }` so the app's Notifications card opens
  prefilled (token masked until Save). `MOBILE_NTFY_USER` is an optional env var for username.
- `POST /webhook/mobile/push` (bearer) `{ "transport": "unifiedpush", "endpoint": "https://ntfy.macjuu.com/up…?up=1" }`
  → stored atomically in `data/mobile-push.json` (0600); `DELETE` clears it. Validation:
  https only, allow-listed host, `/up…` path, default port, no credentials, ≤ 2048 chars.
- On turn completion the notifier publishes the opaque body `reply` to the stored endpoint
  with `MOBILE_NTFY_TOKEN`; when no endpoint is stored (or the publish fails) it falls back
  to the plain-topic ntfy ping. The `nanoclaw-mobile` token may write `up*` topics (server
  default is read-write; anonymous is currently allowed too).
- Rebuild + restart: `npm run build && systemctl --user restart nanoclaw-v2-f4bb9b8e.service`;
  the log shows `Mobile channel: UnifiedPush endpoint registered` once the phone checks in.
- Tests: `npx vitest run src/channels/mobile.test.ts src/channels/mobile-push.test.ts`.

### Phone setup on the S24

1. **Distributor**: the app selects `io.heckel.ntfy` as the UnifiedPush distributor on first
   start (or the OS picker appears). Check Diagnostics → PUSH WAKE: distributor
   `io.heckel.ntfy`, registration `registered`, endpoint `sent`.
2. **Battery**: set the ntfy app to *Unrestricted* (Settings → Apps → ntfy → Battery →
   Unrestricted) so its connection survives Doze; setting NanoClaw Talk to Unrestricted also
   helps sibling wake reliability.
3. **Do not force-stop NanoClaw Talk** — Android delivers no pushes to a force-stopped app
   until it is opened again. After a reboot, open the app once.
4. **Hardware trigger (Good Lock Routines+ / RegiStar)**:
   - Routines+: Modes & Routines → new routine → trigger **Button action (Side)** → action
     **Open an app or do an app action** → pick **Talk** (the mic-icon launcher entry) or the
     app's **Talk** shortcut.
   - RegiStar: Back-Tap / Side-Key press-and-hold → Open App → **Talk**.
   - Tasker / any launch-intent picker: action `com.macjuu.nanoclawtalk.action.PTT` or deep
     link `nanoclawtalk://ptt` (works while the device is unlocked; while locked those explicit
     intents are refused — use the **Talk** launcher entry for lock-screen PTT).
   - The normal NanoClaw Talk icon opens the full app; **Talk** opens only the PTT overlay. It
     also shows in the launcher (deliberate: app pickers list both).
5. **Lock screen**: PTT works with the screen locked and keeps it dark
   (`showWhenLocked` + `turnScreenOn=false`). If One UI blocks microphone capture over the
   keyguard, remove `android:showWhenLocked="true"` from `PttActivity` (unlocked-only
   fallback).
6. **Silent / Do Not Disturb**: replies are not spoken in silent/vibrate/DND; the notification
   still appears and tapping it plays the latest unspoken reply once. Our notification has a
   **Stop speaking** action; the orb in the chat stops speech too.
7. **Fallback path**: with UnifiedPush unregistered, the plain-topic ntfy ping still works
   (tap → app opens → speaks the latest unspoken reply).

## Google Play (later, optional)

Not started. When it becomes a goal:

- A new **personal** Play developer account must run a closed test with 12 testers for 14
  days before production access. Internal testing needs no such wait.
- Upload an `.aab` (`:app:bundleRelease`) signed with the same key, enrolled in Play App
  Signing.
- Play needs a privacy policy URL, the Data safety form, a `RECORD_AUDIO` prominent
  disclosure (voice slice) and declarations for the `microphone` / `mediaPlayback`
  foreground-service types.
