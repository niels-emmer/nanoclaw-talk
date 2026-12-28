## What

<!-- One paragraph: what changes and why. Link the issue if there is one. -->

## How

<!-- Key implementation notes, decisions, trade-offs. -->

## Verification

- [ ] `scripts/android-build.sh test spotlessCheck lint :app:assembleDebug` is green
- [ ] New or changed behaviour has a test (unit / Robolectric / screenshot golden re-recorded if UI changed)
- [ ] `scripts/secret-scan.sh` is clean
- [ ] `bash scripts/check-readme.sh` passes when docs or scripts changed
- [ ] Docs updated in this PR if a stated fact changed (README, `docs/`, decision log)

## Notes for the reviewer

<!-- Anything risky, intentionally deferred, or needing a phone check on a device. -->
