# Deployment

NanoClaw Talk is distributed as a **signed release APK attached to a GitHub Release**. The
phone installs it from the browser — no adb, no developer options, no Play Services. This
page covers installing the app and wiring it to your host. Cutting a release from source is
a maintainer task, covered in [`RELEASING.md`](RELEASING.md).

## Install on the phone

1. Open the [latest release](https://github.com/niels-emmer/nanoclaw-talk/releases/latest)
   in the phone's browser and download `app-release.apk`.
2. Android asks once to allow installing from the browser ("Install unknown apps"). This is
   not developer options and does not affect banking apps.
3. Install. Updates need the same signing key and a higher `versionCode`; installing an
   update keeps app data (settings and the cached thread).
4. Optional: verify the download with the published `app-release.apk.sha256`.

Any release-watching installer (Obtainium and the like) can track this repository's releases
if manual downloads become tedious.

## What the phone needs from the host

The app is the phone half. The other half is the `mobile` channel adapter: it ships in this
repo under [`host/nanoclaw/`](../host/nanoclaw/) and installs into a clean
[NanoClaw](https://nanoclaw.dev) v2.1.x checkout (upstream commit `b28c9179`, package
2.1.25) with [`host/install-mobile.sh`](../host/install-mobile.sh). It is an async HTTP
channel on the host's existing webhook server, authenticated with a bearer token and
reachable over your **Tailscale tailnet** (the default connection method) or — optionally —
over a **public HTTPS** hostname restricted by a path whitelist (D21). No fork branch or
external repo is needed; current upstream NanoClaw (2.2+/2026.12, async DB/mailbox) needs a
port the installer will report as an unsupported baseline.

### 1. Environment

Put these in the host's `.env` (or service environment):

| Variable | Required | Purpose |
|---|---|---|
| `MOBILE_AUTH_TOKEN` | yes | Long random bearer token the app sends (separate from any other channel's token) |
| `MOBILE_PLATFORM_ID` | no | Platform id for the single mobile thread (default `niels-app`) |
| `MOBILE_NTFY_URL` | for push | Base URL of your ntfy server |
| `MOBILE_NTFY_TOPIC` | for push | Protected topic for the opaque completion ping |
| `MOBILE_NTFY_TOKEN` | for push | ntfy access token with write access to the topic |
| `MOBILE_NTFY_USER` | no | ntfy username returned by the notifications-config route |
| `MOBILE_DEEP_LINK` | no | Click URL in the ping (default `nanoclawtalk://open`) |
| `MOBILE_PUSH_ALLOWED_HOST` | no | Allow-list for UnifiedPush endpoint registration (default: host of `MOBILE_NTFY_URL`) |
| `ASSISTANT_NAME` | no | Name used in the opaque notification text |
| `OPENCODE_MODEL_INPUT_MODALITIES` | for photos | Set to `image` so the agent's OpenCode model receives the image part of a photo turn (*your* model's modality flag; the reference model is natively multimodal) |
| `WEBHOOK_HOST` | for a LAN reverse proxy | Bind address of the host webhook server (default `127.0.0.1`; set `0.0.0.0` or the LAN IP only when NPM on another host proxies to it) |
| `WEBHOOK_PORT` | no | Port of the host webhook server (default `3000`) |

### 2. Wiring rows

**Automated (recommended):** hand [`host/ORCHESTRATOR_PROMPT.md`](../host/ORCHESTRATOR_PROMPT.md)
to the agent/orchestrator on your NanoClaw host. It installs the vendored adapter and core
seams, sets the env vars, runs the wiring script, restarts and verifies. Or run the two
scripts yourself on a clean NanoClaw v2.1.x checkout (commit `b28c9179`):

```bash
bash host/install-mobile.sh --nanoclaw ~/nanoclaw     # adapter + core.patch (no network fetch)
# build + test the host (installer prints the commands), then:
bash host/wire-mobile.sh --host-repo ~/nanoclaw --agent-folder <agent-folder> --platform-id niels-app
```

`install-mobile.sh` copies the vendored `mobile.ts` + tests and applies `core.patch`
(sessionId pin, `startNewSession`, `getSessionsByMessagingGroup`, host seq fix,
`failPendingMessages`, `WEBHOOK_HOST`/`WEBHOOK_PORT`, barrel import); it backs up nothing
because it refuses unless the patch applies cleanly (`--dry-run` checks first).
`wire-mobile.sh` backs up `data/v2.db`, idempotently creates the rows below plus the `users`
row and the scoped `admin` role on the agent group that `/compact` needs (`--no-admin` skips
that), then checks `PRAGMA integrity_check`. The vendored files and supported baseline are
documented in [`host/nanoclaw/README.md`](../host/nanoclaw/README.md).

**Manual:** in the host database (`data/v2.db`):

- a `messaging_groups` row (`channel_type='mobile'`, `platform_id='mobile:<MOBILE_PLATFORM_ID>'`,
  `instance='mobile'`, `is_group=1`, `unknown_sender_policy='strict'`) and a
  `messaging_group_agents` row wired to your agent group (`session_mode='shared'`,
  `engage_mode='pattern'`, `engage_pattern='.'`, `sender_scope='all'`,
  `ignored_message_policy='drop'`);
- an **`agent_group_members`** row for the sender identity `mobile:<MOBILE_PLATFORM_ID>`
  (otherwise the strict policy drops the message as an unknown sender);
- an **`agent_destinations`** row for the new messaging group (`local_name` e.g.
  `nanoclaw-talk`, `target_type='channel'`, `target_id=<messaging group id>`) — without it
  the agent addresses replies as `unknown:mobile:…` and wraps the text in a `<message …>`
  envelope;
- a **`users`** row (`id='mobile:<MOBILE_PLATFORM_ID>'`, `kind='mobile'`) and, so the app's
  **Compact context** (`/compact`) passes the host's admin gate, a **`user_roles`** row with
  `user_id='mobile:<MOBILE_PLATFORM_ID>'`, `role='admin'`,
  `agent_group_id=<agent group id>` (scoped admin).

The destination table is projected into the session's `inbound.db` on the next container
wake; for an already-running container, re-run the destination projection (with the host's
Node) or send the next message after the container stops. The session itself is created on
the first inbound message.

### 3. Tailscale route (default)

Expose the webhook server on the tailnet, under a path prefix:

```bash
tailscale serve --bg --set-path=/nanoclaw http://127.0.0.1:3000
```

The serve prefix is stripped before proxying, so the app's base URL is
`https://your-host.tailnet.ts.net/nanoclaw` and the endpoints are
`{base}/webhook/mobile/messages`, `{base}/webhook/mobile/events`,
`{base}/webhook/mobile/attachments`, `{base}/webhook/mobile/answer`,
`{base}/webhook/mobile/cancel`, `{base}/webhook/mobile/state`,
`{base}/webhook/mobile/sessions`, `{base}/webhook/mobile/push` and
`{base}/webhook/mobile/notifications`.

### 4. Public HTTPS route (optional)

Use this only if Tailscale has to be off on the phone (for example because Android Auto
refuses to start while a VPN is active). Add an nginx-proxy-manager proxy host for a hostname
of your choice (the reference host uses `marv1n.macjuu.com`) forwarding to the webhook server
(`http://<host>:3000`), with **Force SSL** and **HSTS** enabled, and put a **path whitelist**
in the proxy host's **Advanced** tab so the whole webhook server is not exposed:

```nginx
# Path whitelist: only these paths reach the webhook server. Add a service here
# explicitly when it needs the public hostname.
location ^~ /webhook/mobile/ {
    set $upstream <host>;
    include proxy-headers.conf;
    proxy_set_header Accept-Encoding "";
    proxy_pass http://<host>:3000$request_uri;
}

location = /webhook/github {
    set $upstream <host>;
    include proxy-headers.conf;
    proxy_set_header Accept-Encoding "";
    proxy_pass http://<host>:3000$request_uri;
}

location / {
    return 404;
}
```

Add `/webhook/<service>` entries only for services that actually need the public hostname
(GitHub webhooks are active on the reference host; the retired Tasker route is deliberately
absent). Everything else on the hostname returns 404. The app's public base URL is that
hostname root, e.g. `https://marv1n.macjuu.com`.

### 5. ntfy (for notifications and wake-and-speak)

On your ntfy server: a dedicated user (e.g. `nanoclaw-mobile`), a random topic with `rw`
access for that user and anonymous access denied, and an access token the host publishes
with. The phone's ntfy app subscribes to the topic with the user's credentials.

### 6. Restart and check

After `install-mobile.sh`, install dependencies and build the host (`pnpm install
--frozen-lockfile` or `npm install`, then `pnpm run build`), then restart the host service
and look for `Mobile channel ready` in its log. The optional
UnifiedPush endpoint is registered on first app start (`Mobile channel: UnifiedPush endpoint
registered`).

## Phone setup

**Connection method.** In **Settings → Connection** pick **Tailscale** (default; the tailnet
URL) or **Public HTTPS** (the public URL, explicit opt-in; use it when Tailscale must be
off, e.g. while driving). Each method has its own URL field; **Test** checks the selected
method's events endpoint with the access token. Both URLs must point at the same host —
the event cursor and idempotency keys are shared across the two.

1. **Notifications.** Install the ntfy app, make it the UnifiedPush distributor (the app
   selects it on first start, or the OS picker appears), and set its battery to *Unrestricted*
   so its connection survives Doze. In Settings → Notifications the server, topic and token
   are prefilled from your host (`GET /webhook/mobile/notifications`); press **Test** to
   publish one opaque notification, then **Save**. Diagnostics → PUSH WAKE shows the
   distributor, registration state and whether the endpoint was sent.
2. **Do not force-stop NanoClaw Talk** — Android delivers no pushes to a force-stopped app
   until it is opened again. After a reboot, open the app once.
3. **Hardware trigger** (optional; Good Lock Routines+ / RegiStar):
   - Routines+: Modes & Routines → new routine → trigger **Button action (Side)** → action
     **Open an app or do an app action** → pick **Talk** (the mic-icon launcher entry) or the
     app's **Talk** shortcut.
   - RegiStar: Back-Tap / Side-Key press-and-hold → Open App → **Talk**.
   - Tasker / any launch-intent picker: the **Talk** launcher entry, the
     `com.macjuu.nanoclawtalk.action.PTT` action or the deep link `nanoclawtalk://ptt`. Only
     the launcher entry starts listening as soon as the overlay opens; the action and the
     deep link open the same overlay in a *Tap to talk* state. While the keyguard is locked
     those explicit intents are refused — use the **Talk** launcher entry for lock-screen PTT.
   - The normal NanoClaw Talk icon opens the full app; **Talk** opens only the PTT overlay.
     While it is listening, the keyboard button beside **Stop** opens the app with the
     composer focused and the keyboard up; the camera button opens the camera and sends the
     capture as a photo turn.
4. **Lock screen**: PTT works with the screen locked and keeps it dark (`showWhenLocked` +
   `turnScreenOn=false`). If a vendor ROM blocks microphone capture over the keyguard,
   `PttActivity` still works unlocked.
5. **Silent / Do Not Disturb**: replies are not spoken in silent/vibrate/DND; the notification
   still appears and tapping it plays the latest unspoken reply once. The notification has a
   **Stop speaking** action; the orb in the chat stops speech too. Settings → Voice has the
   *Speak replies* policy (Always / Not in silent mode or DND / Never).
6. **Fallback path**: with UnifiedPush unregistered, the plain-topic ntfy ping still works
   (tap → app opens → speaks the latest unspoken reply).

## Troubleshooting

| Symptom | Check |
|---|---|
| `The host rejected the access token` | `MOBILE_AUTH_TOKEN` matches the host's value; update it in Settings → Connection. |
| `Can't reach the host` | The selected connection method matches the network: Tailscale is connected on the phone and `tailscale serve` exposes `/nanoclaw`, or Public HTTPS is selected with a whitelisted hostname; the host service is running. |
| Public HTTPS returns 404 | The path is not in the proxy host's whitelist (see §4); add the service to the NPM **Advanced** config. |
| Android Auto refuses to start while Tailscale is on | Switch **Settings → Connection** to Public HTTPS and turn Tailscale off (or use Tailscale's split tunnelling). |
| No notifications | ntfy app is the UnifiedPush distributor and unrestricted; the app was not force-stopped; Test publish on Settings → Notifications. |
| The agent does not see a photo | The host build includes attachment support; `OPENCODE_MODEL_INPUT_MODALITIES=image` is set for the agent's model. |
| A reaction shows as a plain text bubble | The host build predates the `reaction` field; update the host channel. |
| The PTT overlay opens but does not listen | It was opened by an explicit intent (action/deep link/shortcut); tap the orb to talk, or point the hardware routine at the **Talk** launcher entry. |

## Updates

Install the newer APK over the existing app (same signing key, higher `versionCode`). Data
is kept. A reinstall starts from cursor 0 and replays the thread, reactions and photos from
the host.
