# Threat model — public HTTPS connection method

Date: 2026-12-30. Scope: the optional **Public HTTPS** connection method (D21): the
`marv1n.macjuu.com` nginx-proxy-manager vhost, its path whitelist, the bearer credential and
the app setting that selects between Tailscale and public. Companions:
[`transport.md`](transport.md) (the API itself — rows already cover auth, body caps, SQLi,
idempotency and attachments, and apply to both methods), [`push-and-ptt.md`](push-and-ptt.md).

## What changed

The API is served by the same webhook server either way. Tailscale is the default; Public
HTTPS is an explicit opt-in that the user selects in Settings → Connection (for example
because Android Auto refuses to start with the Tailscale VPN active). Both base URLs point at
the **same host**, so the cursor and idempotency keys are shared and a method switch neither
loses nor duplicates a turn.

The public hostname is the single HTTPS entry point for Marvin. It forwards only whitelisted
paths (`/webhook/mobile/`, `/webhook/github` on the reference host) to the webhook server and
returns 404 for everything else; HSTS and HTTP→HTTPS redirect are enabled in the proxy manager.

## Assets

Same as [`transport.md`](transport.md), plus the proxy's whitelist itself — the list of what
the public hostname will forward.

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Public HTTPS vhost → webhook server | Other services exposed publicly (tasker, matrix, admin routes) | **Mitigated**: the vhost has an explicit path whitelist (`location ^~ /webhook/mobile/`, `location = /webhook/github`, `location / { return 404; }`). Everything else on the hostname is 404. Adding a service requires editing the whitelist explicitly. The Tasker route is retired and not whitelisted; on the reference host its `TASKER_WEBHOOK_TOKEN`/timeout were removed from `office-pc`'s `.env` and the service restarted — no Tasker adapter registers and `POST 127.0.0.1:3000/webhook/tasker` → 404 (the mobile, github and matrix channels still start). |
| 1a | Public HTTPS vhost | Whitelist bypass by path traversal / encoding | **Mitigated (probed against the live vhost)**: nginx normalises the URI before location matching; `--path-as-is` probes `…/webhook/mobile/../webhook/tasker` (and `%2e%2e`, `..%2f`, double-slash, uppercase variants) all returned 404. `/webhook/mobile/%2fwebhook%2ftasker` passes the mobile prefix and is answered by the mobile handler's bearer gate before any routing (401), not by Tasker. The raw `$request_uri` passthrough cannot leave the matched mobile prefix. Re-run these probes after any change to the whitelist. |
| 1b | Public HTTPS vhost → `/webhook/github` | The GitHub route is reachable from the internet on the same hostname (needed: hookshots are active) without the bearer token | **Mitigated (host, verified)**: the GitHub channel verifies the `X-Hub-Signature-256` HMAC-SHA256 with a timing-safe compare and returns 401 without it (probed: unsigned POST → 401); the adapter does not register at all when `GITHUB_WEBHOOK_SECRET` is unset. It shares the hostname only because GitHub delivers there; it is not a mobile-API path. |
| 2 | Phone → public vhost | Token or content sniffed / downgraded in transit | **Mitigated**: nginx-proxy-manager forces HTTPS (HTTP 301→HTTPS) and sends HSTS; the app validator refuses `http://` off loopback and the platform cleartext policy (`network_security_config.xml`, `usesCleartextTraffic="false"`) blocks plaintext at the OS. The certificate is a public CA (Let's Encrypt) validated by the Android trust store; no pinning, as the CA rotates certificates. |
| 3 | Phone → public vhost | Network-layer protection lost (no Tailscale device identity / WireGuard) | **Accepted**: with Public HTTPS the bearer token (`Authorization: Bearer <MOBILE_AUTH_TOKEN>`) is the only authentication, exactly as on the tailnet path. The token stays Keystore-sealed on the phone and is never logged or shown; it is sent only as a header to the saved base URLs (the test guard only reuses the stored token for an already-saved URL). The same token covers both paths (no separate public token — same host, same scope). Tailscale is the default; Public HTTPS is an explicit per-user choice. |
| 4 | Public vhost | Token brute force / credential stuffing | **Mitigated (in principle)**: the token is a long random value; the host compares in constant time before any routing and 401s without disclosing whether a subroute exists. No application-level rate limiting is added here — the npm host's fail2ban/access-log tooling remains the throttle; if that is not enough, add rate limiting on the vhost. |
| 5 | Public vhost | Request flooding / DoS on the webhook server | **Accepted**: the node process is exposed to internet traffic on the whitelisted paths; body caps (64 KiB text / 4 MiB image) and text caps (16 000 chars) bound each request (see [`transport.md`](transport.md) rows 3 and 14). |
| 6 | App settings | Wrong URL sends the token to the wrong host | **Mitigated**: `ServerUrlValidator` requires `https://` off loopback and rejects userinfo/query/fragment. **Test** attaches the stored token only when the URL on screen equals (in normal form) one of the two saved base URLs; any other URL gets a `SETUP` result unless the user types a token for it, and that typed token is by definition sent to the URL on screen (the user's own action). Save stores both URLs normalised and only for the selected method's validation; an invalid unused slot keeps its stored value. |
| 6a | App settings | Shared-token surprise across methods | **Accepted (UI)**: one bearer token covers both URLs; the Public note says so and the token field is the same for both methods. |
| 7 | App settings | Cursor/idempotency mismatch across methods | **Mitigated by invariant**: both URLs must reach the same host (documented in `HostSettings.activeBaseUrl` and D21). The cursor (`sync_state`) and pending-turn idempotency keys are shared, so switching methods mid-conversation neither skips nor duplicates events. A deployment with different hosts per path would need per-URL cursors — not supported. |
| 8 | Public vhost logs | Request paths/query (e.g. `after=<cursor>`) and client IPs logged at the proxy | **Accepted**: no message content or token is in the URL; the query parameter is only a cursor integer. Standard reverse-proxy access logging applies (same as the other public vhosts). |
| 9 | Network observer (ISP / Wi-Fi) | Metadata: the phone's connection to the home's public IP, SNI and traffic timing/size become visible where the tailnet hid them | **Accepted (privacy delta)**: Public HTTPS is opt-in for the user who accepts this; content remains TLS-encrypted. Tailscale (default) keeps the metadata off the public network. The active host name is also shown under the app's wordmark (host label), so the public hostname can appear in screenshots — it is not a secret. |

## Accepted risks

- **Public exposure is real.** The only auth on the public path is the bearer token. Anyone
  holding it can read the thread and submit turns. Mitigation is the same single-token model as
  the rest of the app: rotate `MOBILE_AUTH_TOKEN` on the host (restart), which revokes both
  paths (see [`transport.md`](transport.md) accepted risks).
- **Metadata privacy is lower** on Public HTTPS than on the tailnet (row 9).
- **Path whitelist is the safety net** for the shared hostname: a new service is not reachable
  publicly until someone adds it explicitly.
- **No independent security review**; this model and the subagent reviews are the record.

## Required before the next change touching the public path

- Keep the whitelist explicit (new services added by hand, never a catch-all proxy).
- Re-verify from outside the LAN after any vhost change: `/webhook/mobile/events` → 401,
  non-whitelisted path → 404, HTTP → HTTPS 301, HSTS header present, unsigned
  `POST /webhook/github` → 401, and the traversal/encoding probes of row 1a still do not
  reach another service.
- If the webhook server's health/rate-limit posture changes, revisit rows 4 and 5.
