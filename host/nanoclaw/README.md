# Vendored NanoClaw host half (`host/nanoclaw/`)

These are the host-side files needed for NanoClaw Talk, kept inside this repo so a clean
NanoClaw install needs nothing from another fork or registry.

| Path | What |
|---|---|
| `src/channels/mobile.ts` | the `mobile` channel adapter: HTTP routes under `/webhook/mobile/*` on NanoClaw's shared webhook server, events/cursor, questions, cancel, state, sessions, photos, reactions and the opaque ntfy/UnifiedPush ping |
| `src/channels/mobile*.test.ts` | adapter + push + registration tests (95 tests alongside `host-core.test.ts`) |
| `core.patch` | the generic seam changes in NanoClaw core: `sessionId` on inbound events + router pin, `startNewSession`, `getSessionsByMessagingGroup`, `nextEvenSeq` host-seq fix, `failPendingMessages`, `WEBHOOK_HOST`/`WEBHOOK_PORT`, and the `./mobile.js` barrel import |

Install both into a clean checkout with [`../install-mobile.sh`](../install-mobile.sh):

```bash
bash host/install-mobile.sh --nanoclaw ~/nanoclaw
```

## Supported baseline

`core.patch` is generated against **clean upstream NanoClaw commit `b28c9179`**
(`package.json` 2.1.25, `v2.1.17-79-gb28c9179`, the v2.1.x line with the synchronous
SQLite DB). It applies cleanly to a fresh clone at that commit; on a different checkout
`install-mobile.sh` refuses with the baseline mismatch instead of half-applying.

Newer upstream NanoClaw (2.2+/2026.12) moved the central DB to an async `DbDriver` and the
session store to the mailbox seam, so the adapter and seams need a port before they can be
installed there. That port is not included yet.

`wire-mobile.sh` (this directory's parent) creates the database rows on the same v2.1.x
schema and refuses an unrecognised schema for the same reason.
