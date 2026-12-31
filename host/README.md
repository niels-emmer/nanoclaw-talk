# Host-side setup (`host/`)

The phone app is this repo. The other half is the `mobile` channel adapter plus a few rows
in the host's `data/v2.db` and environment variables. Everything for that host side ships
in this repo — no fork branch, no separate package, no network fetch:

| File | What it is |
|---|---|
| [`nanoclaw/src/channels/mobile*.ts`](nanoclaw/src/channels/) | the vendored adapter (`mobile.ts`) and its tests |
| [`nanoclaw/core.patch`](nanoclaw/core.patch) | the small generic seams in NanoClaw core (session pin, `startNewSession`, session list query, host seq fix, `failPendingMessages`, `WEBHOOK_HOST`/`WEBHOOK_PORT`, barrel import) |
| [`install-mobile.sh`](install-mobile.sh) | applies both to a clean NanoClaw checkout (refuses an unsupported baseline, `--dry-run` supported) |
| [`wire-mobile.sh`](wire-mobile.sh) | run **on the NanoClaw host** after the adapter is installed: backs up `data/v2.db`, idempotently creates the mobile messaging group, shared wiring, destination, users/member rows and scoped admin role for `/compact`, then verifies integrity. Reads no secrets; stops on a schema mismatch. |
| [`ORCHESTRATOR_PROMPT.md`](ORCHESTRATOR_PROMPT.md) | copy-paste prompt for the agent/orchestrator on the NanoClaw host to do all of the above, set env vars, restart and verify |

```bash
# on the NanoClaw host, from this repo (clean NanoClaw checkout at ~/nanoclaw)
bash host/install-mobile.sh --nanoclaw ~/nanoclaw
# build/test the host (see the installer output), then:
bash host/wire-mobile.sh --host-repo ~/nanoclaw --agent-folder <agent-folder> --platform-id niels-app
```

## Supported NanoClaw baseline

The vendored adapter and `core.patch` target a clean upstream NanoClaw **v2.1.x** checkout at
commit **`b28c9179`** (`package.json` 2.1.25, `v2.1.17-79-gb28c9179`). `install-mobile.sh`
verifies the patch applies before changing anything and refuses any other baseline with a
clear message. Current upstream NanoClaw (2.2+/2026.12) moved to an async `DbDriver` and the
mailbox seam; porting the adapter there is a separate job and is not included yet.

## How it fits together

- The adapter registers itself with NanoClaw's channel registry and adds `/webhook/mobile/*`
  to the host's **existing** webhook server — there is no separate webhook service in this
  repo. Tailscale serve (`--set-path=/nanoclaw`) or NPM (`/webhook/mobile/` path whitelist)
  is only how that server is exposed.
- `/compact` is admin-gated by the host: `wire-mobile.sh` grants
  `mobile:<platform-id>` a scoped `admin` role on the chosen agent group unless you pass
  `--no-admin`.
- Wake notifications are optional: set `MOBILE_NTFY_URL`, `MOBILE_NTFY_TOPIC`,
  `MOBILE_NTFY_TOKEN` in the host `.env` (plus `MOBILE_NTFY_USER` if it has a username);
  `MOBILE_PUSH_ALLOWED_HOST` defaults to the ntfy host, and `data/mobile-push.json` is
  written by the adapter after the app registers.
- The host `.env` keeps all secrets; the scripts never read or print them, and the prompt
  forbids the host orchestrator from echoing them.
- Supported host versions and what changes on a newer upstream are recorded in
  [`nanoclaw/README.md`](nanoclaw/README.md) and [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md).
