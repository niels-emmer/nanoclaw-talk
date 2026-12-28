# Threat model — Slice 1 (async transport + text chat)

Date: 2026-12-27. Scope: the `mobile` channel adapter on the Nanoclaw host, the event
replay and send path, the Room thread cache, the deep link, and the opaque ntfy ping.
Companion: [`slice-0.md`](slice-0.md) (storage, signing key, CI). Voice (Slice 2) is not
built yet.

## Assets

| Asset | Why it matters |
|---|---|
| `MOBILE_AUTH_TOKEN` (host bearer) | Sends messages as the user to the agent; identical to a password |
| Conversation text (`messages_in`/`messages_out`, `thread.db`) | Personal content; INTERNAL |
| ntfy topic credentials (user + password/token) | Publish/subscribe on the protected topic |
| Host session DBs / other channels' threads | Must never be exposed through the mobile API |
| The deep link (`nanoclawtalk://open`) | Public trigger; must not disclose or mutate anything |

## Trust boundaries and threats

| # | Boundary | Threat | Status |
|---|---|---|---|
| 1 | Phone ↔ host (Tailscale + HTTPS) | Token or content sniffed on the network | **Mitigated**: tailnet-only `tailscale serve` with TLS; OS-level cleartext policy (`network_security_config.xml`, cleartext off except loopback); validator rejects `http://` off loopback. |
| 2 | Host HTTP handler | Unauthenticated access or auth bypass | **Mitigated**: constant-time bearer compare runs before any routing, including unknown subroutes (404 after auth). Token never logged; 401 log records only that a header was present. |
| 3 | Host HTTP handler | Memory exhaustion from a huge request body | **Mitigated**: `Content-Length` pre-check and a 64 KiB streaming cap → `413`; text is further capped at 16 000 characters (mirrored in the app composer and repository). |
| 4 | Host HTTP handler | SQL injection via `after`, `limit` or idempotency key | **Mitigated**: `after`/`limit` are integer-validated and bound; the `json_extract` lookup binds the key as a parameter. |
| 5 | Host event API | Reading another channel's or another session's messages | **Mitigated**: the adapter resolves only its own messaging group (`channel_type='mobile'`, instance `mobile`) to its own session; queries filter `kind='chat'` and only text-bearing rows; the session DBs are read-only handles. |
| 6 | Host idempotency | Duplicate turn on retry, or a lost turn answered 202 | **Mitigated**: in-memory recent-key reservation (set synchronously before the async routing dispatch) + durable `messages_in` lookup by idempotency key; the reservation is released if `onInbound` throws/rejects so a retry can resubmit. *Residual*: a process restart in the millisecond window before the row lands can still accept one duplicate; bounded by the row-write latency. |
| 7 | Host → ntfy (public HTTPS) | Reply content leaking through the push provider | **Mitigated**: payload is `<assistant> replied — tap to open` + click URL only; no text, no job ids, no summary. Topic is random, anonymous access denied, publish uses a dedicated bearer token. |
| 8 | Deep link | A hostile app firing `nanoclawtalk://open` | **Mitigated**: the intent only switches to the conversation screen; the screen's resume hook replays the event cursor over the tailnet. No data is returned to the caller and no state is mutated beyond a sync. Intent checks `ACTION_VIEW` + scheme + host. |
| 9 | On-device storage | Conversation cache leaked via backup / device transfer | **Mitigated**: `thread.db` (+ WAL/SHM) excluded in both `backup_rules.xml` and `data_extraction_rules.xml`, alongside the token datastore; `allowBackup="false"`. |
| 10 | On-device storage | App-private cache read on a rooted/compromised device | **Accepted**: `thread.db` text is not additionally encrypted; the device is the trust boundary. The token itself remains Keystore-sealed. |
| 11 | Logs / errors | Token or content in logs or UI | **Mitigated**: no Ktor logging plugin; no `Log`/`println` in app code; UI shows fixed strings; the `error` column is never rendered. |
| 12 | Build/CI | Robolectric artefact supply chain | **Mitigated**: the android-all jar is fetched from the Google Maven Central mirror over HTTPS; the mirror override is in the root build script, not a user-supplied property. |
| 14 | Host HTTP handler + attachment route (D19) | Hostile image upload, path traversal / symlink read, or photo leakage | **Mitigated**: uploads are one jpeg/png, ≤ 2 MiB decoded (4 MiB body), validated by base64 format, MIME allowlist, magic bytes and header dimensions ≤ 4096 px (no pixel decode on the host); staging goes through `extractAttachmentFiles` (safe-name, symlink and `wx` guards). The attachment GET is bearer-authed, requires `name` to be a safe basename, must match the stored `localPath`, and serves only a regular non-symlink file whose real path is under the session inbox with an allowed image MIME. The app re-encodes captures on device, so EXIF/GPS never leaves the phone; the system camera writes into the unexported `FileProvider` cache path, and the app declares no `CAMERA` permission. The photo is passed to the agent's model provider as vision input (host → provider egress, same trust as prompt text). |
| 13 | Host HTTP handler (D18) | A malformed or hostile `reaction` object from a client | **Mitigated**: `reaction` is optional and must be an object with an emoji from the four-item allowlist and a positive integer `target_seq`, else `400`; stored content is re-validated on replay and a bad value degrades to a plain message. Reactions are ordinary text turns — no new content class, same body/text caps; the app sends nothing beyond the emoji and the target seq. |

## Accepted risks (Slice 1)

- **Single bearer token** with no per-device revocation. Rotating `MOBILE_AUTH_TOKEN` in the
  host `.env` and restarting the service revokes every client.
- **Unencrypted message cache** on the device (see row 10).
- **In-memory idempotency map** is bounded at 500 keys and lost on restart; the durable
  lookup covers all persisted turns.
- **No independent security review**; this model and the two subagent reviews are the
  record.

## Required before Slice 2 (voice) lands

- Microphone permission is requested in context and only while recording; the mic
  foreground service starts on tap-to-talk and stops immediately when recording ends — never
  held while waiting for the agent.
- Playback foreground service runs only while TTS is speaking.
- Audio never leaves the device except as text sent to the own host.
- Re-run this model for the audio path (storage, logs, notification content).
