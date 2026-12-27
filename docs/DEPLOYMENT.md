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

## What the phone needs from the host *(Slice 1)*

Nothing in Slice 0 talks to the network. When the transport slice lands, this section will
carry the host-side checklist: `MOBILE_AUTH_TOKEN` in nanoclaw's `.env`, the `mobile` channel
wired to the agent, the `tailscale serve` route on office-pc, and the ntfy user/topic/ACL on
the homeserver.

## Google Play (later, optional)

Not started. When it becomes a goal:

- A new **personal** Play developer account must run a closed test with 12 testers for 14
  days before production access. Internal testing needs no such wait.
- Upload an `.aab` (`:app:bundleRelease`) signed with the same key, enrolled in Play App
  Signing.
- Play needs a privacy policy URL, the Data safety form, a `RECORD_AUDIO` prominent
  disclosure (voice slice) and declarations for the `microphone` / `mediaPlayback`
  foreground-service types.
