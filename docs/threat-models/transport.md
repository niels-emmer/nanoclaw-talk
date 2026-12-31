# Threat model — transport, chat, reactions and photos

Date: 2026-12-27 (updated 2026-12-28 for reactions and photos, 2026-12-30 for the
connection method). Scope: the `mobile`
channel adapter on the nanoclaw host, the event replay and send path, image attachment
upload and fetch, the Room thread cache, the deep link, and the opaque ntfy ping.
Companions: [`storage-and-build.md`](storage-and-build.md) (storage, signing key, CI),
[`voice.md`](voice.md), [`push-and-ptt.md`](push-and-ptt.md),
[`public-https.md`](public-https.md) (the optional public HTTPS connection method, D21).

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
| 1 | Phone ↔ host (HTTPS; Tailscale default, public HTTPS opt-in) | Token or content sniffed on the network | **Mitigated**: the default path is `tailscale serve` with TLS; the opt-in public path is a path-whitelisted HTTPS vhost with HSTS (see [`public-https.md`](public-https.md)); OS-level cleartext policy (`network_security_config.xml`, cleartext off except loopback); validator rejects `http://` off loopback. |
| 2 | Host HTTP handler | Unauthenticated access or auth bypass | **Mitigated**: constant-time bearer compare runs before any routing, including unknown subroutes (404 after auth). Token never logged; 401 log records only that a header was present. |
| 3 | Host HTTP handler | Memory exhaustion from a huge request body | **Mitigated**: `Content-Length` pre-check and a streaming cap → `413` — 64 KiB for a text-only turn, 4 MiB when one image attachment is present; text is further capped at 16 000 characters (mirrored in the app composer and repository); image uploads are capped at 2 MiB decoded (row 14). |
| 4 | Host HTTP handler | SQL injection via `after`, `limit` or idempotency key | **Mitigated**: `after`/`limit` are integer-validated and bound; the `json_extract` lookup binds the key as a parameter. |
| 5 | Host event API | Reading another channel's or another session's messages | **Mitigated**: the adapter resolves only its own messaging group (`channel_type='mobile'`, instance `mobile`) to its own session; queries filter `kind IN ('chat','chat-sdk')` and map only text/reaction/image rows and `ask_question` cards (other chat-sdk cards parse to nothing and are dropped); the session DBs are read-only handles. |
| 6 | Host idempotency | Duplicate turn on retry, or a lost turn answered 202 | **Mitigated**: in-memory recent-key reservation (set synchronously before the async routing dispatch) + durable `messages_in` lookup by idempotency key; the reservation is released if `onInbound` throws/rejects so a retry can resubmit. *Residual*: a process restart in the millisecond window before the row lands can still accept one duplicate; bounded by the row-write latency. |
| 7 | Host → ntfy (public HTTPS) | Reply content leaking through the push provider | **Mitigated**: payload is `<assistant> replied — tap to open` (or `… asks a question — tap to open`) + click URL only; no text, no job ids, no summary. Topic is random, anonymous access denied, publish uses a dedicated bearer token. |
| 8 | Deep link | A hostile app firing `nanoclawtalk://open` (optionally with `?act=compose` or `?act=camera`, D34) | **Mitigated**: the intent switches to the conversation screen and, with `?act=`, asks to focus the composer or open the system camera — both need the user to act (typing, pressing the shutter) and neither sends anything on its own; a plain open replays the cursor over the selected connection method (tailnet or public HTTPS). No data is returned to the caller and no state is mutated beyond a sync. Intent checks `ACTION_VIEW` + scheme + host. |
| 9 | On-device storage | Conversation cache leaked via backup / device transfer | **Mitigated**: `thread.db` (+ WAL/SHM) excluded in both `backup_rules.xml` and `data_extraction_rules.xml`, alongside the token datastore; `allowBackup="false"`. |
| 10 | On-device storage | App-private cache read on a rooted/compromised device | **Accepted**: `thread.db` text is not additionally encrypted; the device is the trust boundary. The token itself remains Keystore-sealed. |
| 11 | Logs / errors | Token or content in logs or UI | **Mitigated**: no Ktor logging plugin; no `Log`/`println` in app code; UI shows fixed strings; the `error` column is never rendered. |
| 12 | Build/CI | Robolectric artefact supply chain | **Mitigated**: the android-all jar is fetched from the Google Maven Central mirror over HTTPS; the mirror override is in the root build script, not a user-supplied property. |
| 13 | Host HTTP handler (D18) | A malformed or hostile `reaction` object from a client | **Mitigated**: `reaction` is optional and must be an object with an emoji from the four-item allowlist and a positive integer `target_seq`, else `400`; stored content is re-validated on replay and a bad value degrades to a plain message. Reactions are ordinary text turns — no new content class, same body/text caps; the app sends nothing beyond the emoji and the target seq. |
| 14 | Host HTTP handler + attachment route (D19) | Hostile image upload, path traversal / symlink read, or photo leakage | **Mitigated**: uploads are one jpeg/png, ≤ 2 MiB decoded (4 MiB body), validated by base64 format, MIME allowlist, magic bytes and header dimensions ≤ 4096 px (no pixel decode on the host); staging goes through `extractAttachmentFiles` (safe-name, symlink and `wx` guards). The attachment GET is bearer-authed, requires `name` to be a safe basename, must match the stored `localPath`, and serves only a regular non-symlink file whose real path is under the session inbox with an allowed image MIME. The app re-encodes captures on device, so EXIF/GPS never leaves the phone; the system camera writes into the unexported `FileProvider` cache path, and the app declares no `CAMERA` permission. The photo is passed to the agent's model provider as vision input (host → provider egress, same trust as prompt text). |
| 15 | Host HTTP handler (D26) | The answer route resolving the wrong question — or an approval card — or accepting a free-form value as an answer | **Mitigated**: `POST /webhook/mobile/answer` is bearer-authed and body-capped (4 KiB); `question_id` and `value` are length-checked strings; the pending question must exist and belong to **this** channel and platform (an unknown, already-answered or other-channel id is `404`, revealing nothing), and `value` must be one of the option values the host stored for that question (`400` otherwise). Because the host's generic `onAction` path also serves approval cards, an id present in `pending_approvals`, `pending_sender_approvals` or `pending_channel_approvals` is refused (`isApprovalId`), so a mobile answer can never claim an approval row. No caller-supplied text reaches the agent: the answer becomes the `question_response` system row. A question with no options is never emitted as an event. A chat-sdk row that is not an `ask_question` card is never mapped to an event. |
| 16 | Host HTTP handler (D27) | A rogue or repeated cancel: stopping another thread's turn, or leaving a cancelled input to be retried | **Mitigated**: `POST /webhook/mobile/cancel` is bearer-authed and bodyless; it resolves **only this adapter's** session (`404` otherwise) and only acts when that session's container is running (`isContainerRunning`). The `status` row is written first (a failed write cancels nothing); every pending `messages_in` row of the thread — claimed or not — is marked `failed` before the kill, so neither the dying container nor the host sweep re-runs the turn; the orphan `processing_ack` rows are cleared after the process is gone, doing what the sweep would do, immediately. A repeat call is a no-op (`202 cancelled: false`); the route logs the boolean only. |
| 17 | Share sheet (`ACTION_SEND`, D28) | A hostile app sharing an oversized or malformed image, or text that becomes a turn unasked | **Mitigated**: the manifest filter accepts only `text/plain` and `image/*`; shared text lands **in the composer** and is never sent on its own; a shared image stream is copied into the app cache with a 20 MiB cap (larger is refused) and then goes through the same compressor and upload path as a camera photo (≤ 1280 px JPEG, EXIF/GPS stripped, ≤ 2 MiB, validated on the host). The cache copy is deleted once the turn is queued. The activity is exported already (launcher/deep link); a share carries no authority beyond what the user sees in the composer. |

## Accepted risks

- **Single bearer token** with no per-device revocation. Rotating `MOBILE_AUTH_TOKEN` in the
  host `.env` and restarting the service revokes every client.
- **Unencrypted message cache** on the device (see row 10).
- **In-memory idempotency map** is bounded at 500 keys and lost on restart; the durable
  lookup covers all persisted turns.
- **A photo leaves the host again as model input.** The image is staged in the host's
  session inbox and handed to the agent's model provider as vision input — the same trust
  boundary as the prompt text itself. The app re-encodes captures on device, so camera
  EXIF/GPS never leaves the phone.
- **No independent security review**; this model and the subagent/self reviews are the
  record.
