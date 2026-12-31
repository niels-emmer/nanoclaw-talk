# Host-side wiring (`host/`)

The phone app is this repo. The other half is the `mobile` channel adapter in your
[NanoClaw](https://nanoclaw.dev) fork plus a few rows in the host's `data/v2.db` and
environment variables. These files make that host side repeatable:

| File | What it is |
|---|---|
| [`wire-mobile.sh`](wire-mobile.sh) | Run **on the NanoClaw host** after the adapter is installed: backs up `data/v2.db`, idempotently creates the mobile messaging group, the shared wiring, the agent destination, the `agent_group_members` row and the scoped admin role for `/compact`, then verifies integrity. It reads no secrets and targets the NanoClaw **v2.1.x** schema (it stops on a schema mismatch). |
| [`ORCHESTRATOR_PROMPT.md`](ORCHESTRATOR_PROMPT.md) | A copy-paste prompt for the agent/orchestrator running on the NanoClaw host: inspect compatibility, install the adapter and its generic seams, set the env vars, run `wire-mobile.sh`, rebuild/restart and verify the routes. |

Quicker manual path (read [`../docs/DEPLOYMENT.md`](../docs/DEPLOYMENT.md) first):

```bash
# on the NanoClaw host, from this repo
bash host/wire-mobile.sh --host-repo ~/nanoclaw --agent-folder <agent-folder> \
  --platform-id niels-app
```

## What lives where (and why it is not fully portable yet)

- The adapter itself is **not** in this repo: it is `src/channels/mobile.ts` (+ tests) on
  branch `feat/mobile-channel` of the `niels-emmer/nanoclaw` fork, on the NanoClaw v2.1.x
  line. It registers itself with NanoClaw's channel registry and adds `/webhook/mobile/*`
  to the host's **existing** webhook server — there is no separate webhook service in this
  repo. The NPM/tailscale path (`/webhook/mobile/` whitelist or `tailscale serve
  --set-path=/nanoclaw`) is only how that webhook server is exposed.
- The adapter also needs small generic seams in host core (`sessionId` pin on events,
  `startNewSession`, `getSessionsByMessagingGroup`, `nextEvenSeq` / `failPendingMessages`,
  `WEBHOOK_HOST`). They are listed in `ORCHESTRATOR_PROMPT.md`; the fork is currently on a
  NanoClaw v2.1.x base while upstream has moved to an async `DbDriver` + mailbox seam, so a
  newer upstream install needs those seams ported first.
- `/compact` is admin-gated by the host: the script grants `mobile:<platform-id>` a scoped
  `admin` role on the chosen agent group unless you pass `--no-admin`.
- Wake notifications are optional: set `MOBILE_NTFY_URL`, `MOBILE_NTFY_TOPIC`,
  `MOBILE_NTFY_TOKEN` in the host `.env` (plus `MOBILE_NTFY_USER` if it has a username).
  `MOBILE_PUSH_ALLOWED_HOST` defaults to the ntfy host; `data/mobile-push.json` is written
  by the adapter after the app registers, not by this script.
- The host `.env` keeps all secrets; `wire-mobile.sh` never reads or prints them, and the
  prompt tells the host orchestrator not to echo them.
