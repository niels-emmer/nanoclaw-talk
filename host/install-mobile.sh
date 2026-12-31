#!/usr/bin/env bash
# install-mobile.sh — apply the NanoClaw Talk mobile channel to a clean NanoClaw checkout.
#
# Copies the vendored channel adapter + tests (host/nanoclaw/src/channels/) into the
# NanoClaw repo and applies host/nanoclaw/core.patch (the small generic core seams:
# sessionId pin, startNewSession, getSessionsByMessagingGroup, host seq fix,
# failPendingMessages, WEBHOOK_HOST/PORT, channel barrel import).
#
# Supported baseline: clean upstream NanoClaw commit b28c9179 (package 2.1.25, v2.1.x line).
# Newer upstream (2.2+/2026.12, async DbDriver + mailbox seam) is NOT supported by this
# patch — the script refuses rather than half-applying. Nothing is fetched from the network.
#
# Usage:
#   host/install-mobile.sh [--nanoclaw <path>] [--dry-run]

set -euo pipefail

HERE=$(cd "$(dirname "$0")" && pwd)
BUNDLE="$HERE/nanoclaw"
NANOCLAW="${NANOCLAW_DIR:-$HOME/nanoclaw}"
DRY_RUN=0

usage() {
  sed -n '2,18p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

fail() {
  printf 'install-mobile: %s\n' "$*" >&2
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --nanoclaw)
      NANOCLAW="${2:?--nanoclaw needs a path}"
      shift 2
      ;;
    --dry-run)
      DRY_RUN=1
      shift
      ;;
    -h | --help)
      usage 0
      ;;
    *)
      printf 'install-mobile: unknown option %s\n\n' "$1" >&2
      usage 2
      ;;
  esac
done

[ -f "$BUNDLE/core.patch" ] || fail "missing bundle file: $BUNDLE/core.patch"
[ -d "$NANOCLAW/src/channels" ] || fail "NanoClaw checkout not found at $NANOCLAW (pass --nanoclaw)"
NANOCLAW=$(cd "$NANOCLAW" && pwd)

command -v git >/dev/null 2>&1 || fail "git is required"
HEAD_SHA=$(git -C "$NANOCLAW" rev-parse --short HEAD 2>/dev/null) ||
  fail "$NANOCLAW is not a git checkout — use a clean clone of upstream NanoClaw"

if [ -e "$NANOCLAW/src/channels/mobile.ts" ]; then
  printf 'install-mobile: %s already has src/channels/mobile.ts — leaving the host untouched.\n' "$NANOCLAW"
  exit 0
fi

if ! git -C "$NANOCLAW" apply --check "$BUNDLE/core.patch" 2>/dev/null; then
  cat >&2 <<EOF
install-mobile: host/core.patch does not apply to $NANOCLAW (HEAD $HEAD_SHA).

This bundle targets a clean NanoClaw v2.1.x checkout at upstream commit b28c9179
(package 2.1.25). Newer upstream (2.2+/2026.12, async DbDriver + mailbox seam) needs a
port. Check out b28c9179 in a clean clone and re-run, or report this blocker instead of
patching by hand.
EOF
  exit 1
fi

if [ "$DRY_RUN" = "1" ]; then
  printf 'install-mobile: dry-run OK — core.patch applies to %s (HEAD %s); would copy 4 adapter files.\n' "$NANOCLAW" "$HEAD_SHA"
  exit 0
fi

git -C "$NANOCLAW" apply "$BUNDLE/core.patch"

for f in mobile.ts mobile.test.ts mobile-push.test.ts mobile-registration.test.ts; do
  cp "$BUNDLE/src/channels/$f" "$NANOCLAW/src/channels/$f"
done

grep -q "import './mobile.js';" "$NANOCLAW/src/channels/index.ts" ||
  fail "core.patch applied but src/channels/index.ts has no mobile import"
for f in mobile.ts mobile.test.ts mobile-push.test.ts mobile-registration.test.ts; do
  [ -f "$NANOCLAW/src/channels/$f" ] || fail "missing $f after install"
done

cat <<EOF
install-mobile: mobile channel installed into $NANOCLAW (from clean baseline $HEAD_SHA).

Next, from the host repo:
  cd "$NANOCLAW"
  pnpm install --frozen-lockfile     # or: npm install
  pnpm run typecheck && pnpm run build
  pnpm exec vitest run src/channels/mobile.test.ts src/channels/mobile-push.test.ts \\
    src/channels/mobile-registration.test.ts src/host-core.test.ts

Then set the host environment and wire the database from this repo:
  bash "$HERE/wire-mobile.sh" --host-repo "$NANOCLAW" \\
    --agent-folder <agent-folder> --platform-id niels-app
  # see $HERE/ORCHESTRATOR_PROMPT.md for env vars, restart and route checks
EOF
