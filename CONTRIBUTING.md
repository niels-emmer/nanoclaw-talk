# Contributing

Thanks for taking a look. This is a personal project that is public because it may be
useful to other self-hosted NanoClaw users; issues and focused pull requests are welcome.

## Ground rules

- Read [`AGENTS.md`](AGENTS.md) first — it lists the decisions that are already settled and
  the traps in this toolchain. The slice plan and design are in
  [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) and [`docs/decision-log.md`](docs/decision-log.md).
- **Never commit secrets** — no keystores, tokens, `.env` files, or host details. Run
  `scripts/secret-scan.sh` before opening a PR; CI runs it too.
- Don't add a dependency without saying why in the PR; prefer the standard library and
  existing pinned libraries.

## Working locally

No Android SDK is needed:

```bash
scripts/android-build.sh test spotlessCheck lint   # the gate CI runs
scripts/android-build.sh fix                       # auto-format Kotlin/Gradle sources
```

See [`docs/DEVELOPMENT.md`](docs/DEVELOPMENT.md) for the toolchain, test conventions and
how to add a library to the version catalog.

## Pull requests

- One logical change per PR; describe what and why.
- Tick the gate (green CI) before asking for review.
- Update docs that the change invalidates — README, ARCHITECTURE, decision log — in the
  same PR.
- Update `CHANGELOG.md` under `[Unreleased]`.

## Reporting security issues

Do not open a public issue; see [`SECURITY.md`](SECURITY.md).
