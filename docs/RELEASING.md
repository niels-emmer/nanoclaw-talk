# Releasing

Maintainer steps for cutting a signed release. Installing the app and wiring a host are in
[`DEPLOYMENT.md`](DEPLOYMENT.md).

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
| `NANOCLAWTALK_KEYSTORE_BASE64` | `base64 < ~/.android-keys/nanoclawtalk-release.keystore` (macOS: `base64 -i …`) |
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

The workflow decodes the keystore into `$RUNNER_TEMP`, checks that the pushed tag matches
`versionName` in `app/build.gradle.kts`, builds, runs `apksigner verify --print-certs`,
asserts `Verified using v2 scheme … : true`, the certificate DN `CN=NanoClaw Talk` and the
pinned SHA-256 fingerprint, uploads the APK + `.sha256` to the Release, and removes the
decoded file in an `always()` step.

## Cut a release

1. Bump `versionCode` (monotonic integer — required for upgrades) and `versionName` in
   `app/build.gradle.kts`; move the changelog entry from `[Unreleased]` to the new version.
   Goldens that render the version label (Settings, Diagnostics) need re-recording for the
   new version; record them in the Linux container and copy the PNGs into
   `app/src/test/screenshots/` (and `docs/screenshots/` where referenced).
2. Run the gate: `scripts/android-build.sh test spotlessCheck lint :app:assembleDebug`.
3. Walk [`VERIFICATION.md`](VERIFICATION.md) on a physical phone for the release candidate.
4. Commit, then tag and push (pushing is an explicit, maintainer action):

   ```bash
   git tag vX.Y.Z
   git push origin main --follow-tags
   ```

5. The **release** workflow checks the tag against `versionName`, builds
   `app/build/outputs/apk/release/app-release.apk`, verifies the signature and creates the
   GitHub Release with the APK and its SHA-256.
6. Check the workflow output: it must report `Verified using v2 scheme … : true`, the
   certificate DN `CN=NanoClaw Talk, O=NanoClaw Talk`, and the pinned SHA-256 fingerprint.

Local signed build (optional, same key, without CI):

```bash
NANOCLAWTALK_KEYSTORE="$HOME/.android-keys/nanoclawtalk-release.keystore" \
  scripts/android-build.sh :app:assembleRelease      # prompts for the keystore password
```

## Release notes

Release notes are generated from the merged pull requests since the previous tag; the
changelog entry in `CHANGELOG.md` is the curated version of the same window.
