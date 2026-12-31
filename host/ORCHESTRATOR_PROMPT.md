# Prompt for the NanoClaw orchestrator: wire the Nanoclaw Talk host side

Paste the block below into the orchestrator/agent that runs on your **NanoClaw host** (the
machine running NanoClaw). Fill in the three inputs at the top before sending it. The agent
will inspect the host, install the `mobile` channel adapter if it is missing, set the host
environment, run [`wire-mobile.sh`](wire-mobile.sh) to create the database rows, rebuild,
restart and verify the routes.

This prompt is written for **NanoClaw v2.1.x** (the sync-SQLite line the adapter was built
against). Current upstream NanoClaw has moved to an async DB driver + mailbox seam; if the
host is on that line the agent must stop and report that the adapter needs porting rather
than hand-patching core files. See [`README.md`](README.md) for the portability notes.

---

```
You are the orchestrator on a NanoClaw host. Goal: make the host side of NanoClaw Talk
(the Android app at <MOBILE_APP_REPO>) live, using the wiring script and adapter that ship
with that repo. Work carefully and report back what you did and what the user must copy into
the app's Settings.

INPUTS
- NanoClaw repo:      <NANOCLAW_REPO>            (default ~/nanoclaw)
- Mobile app repo:    <MOBILE_APP_REPO>          (this repo, e.g. ~/nanoclaw-talk)
- Agent group folder: <AGENT_FOLDER>             (the agent this phone thread attaches to)
- Platform id:        <MOBILE_PLATFORM_ID>       (default niels-app)
- ntfy (optional):    server / topic / token     (leave blank to skip wake notifications)

RULES
- Never print, echo, or paste MOBILE_AUTH_TOKEN, MOBILE_NTFY_TOKEN, or any password/token
  into chat or logs. Write secrets only to the host's .env (existing values stay untouched).
- Do not modify other channels, other agents, other NanoClaw instances, or unrelated files.
- Do not run destructive git operations. Do not push to any remote unless the user asks.
- Back up the central DB before any SQL change (wire-mobile.sh does this); never edit
  data/v2.db by hand if the script refuses a schema mismatch — stop and report instead.

1. Inspect the host (read-only)
- Confirm $NANOCLAW_REPO is a NanoClaw checkout: package.json, src/channels/index.ts,
  src/channels/channel-registry.ts, data/v2.db, and the webhook server in
  src/webhook-server.ts. Record the version (package.json / git describe).
- Check compatibility: the mobile adapter targets NanoClaw v2.1.x and assumes the sync
  SQLite layer (src/db/connection.ts getDb(): Database.Database and src/db/session-db.ts).
  If src/mailbox/ exists or getDb() is the async DbDriver, STOP: the mobile adapter has not
  been ported to the async DB/mailbox architecture; report that blocker to the user.
- Note whether src/channels/mobile.ts already exists, whether src/channels/index.ts imports
  './mobile.js', and which agent group folder is <AGENT_FOLDER> (check the DB:
  sqlite3 "$NANOCLAW_REPO/data/v2.db" "SELECT id, folder, name FROM agent_groups;").
- Check how the host's webhook server is exposed: tailscale serve (e.g. --set-path=/nanoclaw
  http://127.0.0.1:3000) and/or an NPM reverse proxy on a hostname. This decides WEBHOOK_HOST
  (see step 3). Do not change existing proxy/tailscale configuration.

2. Install the mobile channel adapter if missing
The adapter lives on branch feat/mobile-channel of https://github.com/niels-emmer/nanoclaw
(commits: 3bd18195, 2fdcd7eb, dc6c435c, c86e66db, 58f57336, b9b5b97d, 346bfec3, 27361136,
5b3cd240, 578b576f; generic prerequisites include e1e8c310 for host seq allocation).
Do NOT merge that branch wholesale — it also carries host-specific OneCLI, egress-lockdown,
SSH and opencode changes that are not part of NanoClaw Talk. Instead:
- Copy/apply only the adapter files: src/channels/mobile.ts, src/channels/mobile.test.ts,
  src/channels/mobile-push.test.ts, src/channels/mobile-registration.test.ts.
- Add the one-line self-registration import './mobile.js' to src/channels/index.ts.
- Apply the small generic seams the adapter needs (inspect the branch diff for these files):
  * src/channels/adapter.ts — optional sessionId on InboundEvent and InboundMessage;
  * src/index.ts — forward message.sessionId onto the event;
  * src/router.ts — pinned-session handling in deliverToAgent (only an active, thread-less
    session of the same messaging group and agent group; else fall back to resolveSession);
  * src/session-manager.ts — startNewSession() (close active + create fresh) and the
    writeOutboundDirect host-seq fix;
  * src/db/sessions.ts — getSessionsByMessagingGroup();
  * src/db/session-db.ts — nextEvenSeq reading the sibling outbound max and
    failPendingMessages();
  * src/config.ts + src/webhook-server.ts — WEBHOOK_HOST bind support (default 127.0.0.1).
If the host source does not match the branch's base and a seam cannot be applied cleanly,
STOP and report exactly which file/function conflicts — do not guess around it.
- Build and test: pnpm install --frozen-lockfile (or npm install if the host uses npm),
  pnpm run typecheck, pnpm run build, and the mobile tests
  (pnpm exec vitest run src/channels/mobile.test.ts src/channels/mobile-push.test.ts
  src/channels/mobile-registration.test.ts). All must pass before continuing.

3. Configure the host environment ($NANOCLAW_REPO/.env; keep existing values)
- `MOBILE_AUTH_TOKEN` — set it (generate with `openssl rand -hex 32` only if absent). Do NOT
  print the value; tell the user the key name and file to read it from.
- MOBILE_PLATFORM_ID=<MOBILE_PLATFORM_ID> (use niels-app if blank).
- MOBILE_NTFY_URL / MOBILE_NTFY_TOPIC / MOBILE_NTFY_TOKEN (only if the user gave ntfy
  values; optional) and optional MOBILE_NTFY_USER, MOBILE_DEEP_LINK (default
  nanoclawtalk://open), MOBILE_PUSH_ALLOWED_HOST, ASSISTANT_NAME.
- If the agent uses OpenCode and should see photos: OPENCODE_MODEL_INPUT_MODALITIES=image
  (only if the model supports images; do not overwrite an existing value).
- WEBHOOK_PORT=3000 unless already set. WEBHOOK_HOST: leave 127.0.0.1 when tailscale serve
  fronts it on this host; set 0.0.0.0 (or the LAN IP) only when NPM on another host proxies
  to this machine, and say so in the report.
- If this host's install copies .env to data/env/env for containers, sync it the same way
  its own setup does.

4. Wire the database with the script (idempotent, backs up data/v2.db first)
From the mobile app repo on the host run:
  bash <MOBILE_APP_REPO>/host/wire-mobile.sh \
    --host-repo <NANOCLAW_REPO> \
    --agent-folder <AGENT_FOLDER> \
    --platform-id <MOBILE_PLATFORM_ID>
It creates the mobile messaging group, the shared wiring (pattern '.'), the agent
destination (nanoclaw-talk), the users + agent_group_members rows for mobile:<id>, and the
scoped admin role on the agent group (needed for the app's /compact command; pass
--no-admin only if the user does not want it). It prints the created ids and checks PRAGMA integrity_check.
If it reports a schema mismatch, stop and report — do not hand-edit the DB.

5. Restart and verify
- Rebuild the host ($NANOCLAW_REPO: pnpm run build or npm run build) and restart ONLY the
  NanoClaw user service that serves this checkout (find it with
  systemctl --user list-units | grep -i nanoclaw; do not touch other instances). Never
  restart by killing arbitrary processes.
- Check the log for `Mobile channel ready` (and `Mobile channel: UnifiedPush endpoint
  registered` after the phone registers).
- Route checks (must not leak the token in output; substitute $MOBILE_AUTH_TOKEN from .env):
  * curl -s -o /dev/null -w '%{http_code}\n' -X POST
    http://127.0.0.1:${WEBHOOK_PORT:-3000}/webhook/mobile/messages  -> 401
  * curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $MOBILE_AUTH_TOKEN"
    http://127.0.0.1:${WEBHOOK_PORT:-3000}/webhook/mobile/sessions  -> 200
  * same for /webhook/mobile/events?after=0 -> 200
- Confirm data/mobile-push.json appears after the app first opens (not before).

6. Report back (no secrets)
- What was installed/changed (files, commit/diff summary, script output summary, backup path).
- The base URL to enter in the app: tailscale serve URL (e.g.
  https://<host>.<tailnet>.ts.net/nanoclaw) or the public HTTPS hostname root; say which
  connection method in the app that maps to.
- That MOBILE_AUTH_TOKEN is set in <NANOCLAW_REPO>/.env (do not print it).
- Whether ntfy is configured for wake notifications, and whether /compact was enabled.
- Anything skipped, any blocker, and the exact next command if the user must act.
```
