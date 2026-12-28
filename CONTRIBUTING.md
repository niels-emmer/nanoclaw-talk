# Contributing

Thanks for taking a look. This is a personal project that is public because it may be
useful to other self-hosted NanoClaw users; issues and focused pull requests are welcome.

## Ground rules

- Read [`AGENTS.md`](AGENTS.md) first — it lists the decisions that are already settled and
  the traps in this toolchain. Architecture and the transport contract are in
  [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md), the visual system in
  [`docs/DESIGN.md`](docs/DESIGN.md), decisions in [`docs/decision-log.md`](docs/decision-log.md),
  and forward-looking items in [`docs/ROADMAP.md`](docs/ROADMAP.md).
- **Never commit secrets** — no keystores, tokens, `.env` files, or host details. Run
  `scripts/secret-scan.sh` before opening a PR; CI runs it too.
- Don't add a dependency without saying why in the PR; prefer the standard library and
  existing pinned libraries.

## Working locally

No local Android SDK is needed — the Docker toolchain is the build:

```bash
scripts/android-build.sh test spotlessCheck lint   # the gate CI runs
scripts/android-build.sh fix                       # auto-format Kotlin/Gradle sources
```

See [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) for the toolchain, test conventions and
how to add a library to the version catalog. [`docs/VERIFICATION.md`](docs/VERIFICATION.md)
is the manual device checklist for a release.

## Pull requests

- One logical change per PR; describe what and why.
- Tick the gate (green CI) before asking for review.
- Update docs that the change invalidates — README, ARCHITECTURE, decision log — in the
  same PR.
- Update `CHANGELOG.md` under `[Unreleased]`.

## Reporting security issues

Do not open a public issue; see [`SECURITY.md`](SECURITY.md).
