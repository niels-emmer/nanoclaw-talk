#!/usr/bin/env bash
# wire-mobile.sh — register the NanoClaw Talk `mobile` channel on a NanoClaw host.
#
# Runs ON the NanoClaw host, after the mobile channel adapter (src/channels/mobile.ts)
# is installed. Idempotent: backs up data/v2.db, creates the messaging group, the
# wiring, the agent destination, the agent_group_members row and (unless --no-admin)
# the scoped admin role that /compact needs, then verifies the rows and the DB.
# Targets the NanoClaw v2.1.x schema (sync SQLite); it stops with a clear error on
# an unrecognised/newer schema instead of guessing. No secrets are read or printed.
#
# Usage:
#   host/wire-mobile.sh --agent-folder <folder> [options]
#
# Options:
#   --host-repo <path>      NanoClaw checkout (default: $NANOCLAW_DIR or ~/nanoclaw)
#   --agent-folder <name>   agent group folder to attach the phone thread to (required)
#   --platform-id <id>      platform id without the "mobile:" prefix
#                           (default: $MOBILE_PLATFORM_ID or niels-app)
#   --channel-name <name>   messaging group label (default: NanoClaw Talk)
#   --destination <name>    agent_destinations.local_name (default: nanoclaw-talk)
#   --db <path>             central DB (default: <host-repo>/data/v2.db)
#   --no-admin              skip the scoped admin role (then /compact is denied)
#   -h, --help              this help

set -euo pipefail

HOST_REPO="${NANOCLAW_DIR:-$HOME/nanoclaw}"
AGENT_FOLDER=""
PLATFORM_ID="${MOBILE_PLATFORM_ID:-niels-app}"
CHANNEL_NAME="NanoClaw Talk"
DESTINATION="nanoclaw-talk"
DB_OVERRIDE=""
GRANT_ADMIN=1

usage() {
  sed -n '2,23p' "$0" | sed 's/^# \{0,1\}//'
  exit "${1:-0}"
}

fail() {
  printf 'wire-mobile: %s\n' "$*" >&2
  exit 1
}

while [ $# -gt 0 ]; do
  case "$1" in
    --host-repo)
      HOST_REPO="${2:?--host-repo needs a path}"
      shift 2
      ;;
    --agent-folder)
      AGENT_FOLDER="${2:?--agent-folder needs a folder name}"
      shift 2
      ;;
    --platform-id)
      PLATFORM_ID="${2:?--platform-id needs a value}"
      shift 2
      ;;
    --channel-name)
      CHANNEL_NAME="${2:?--channel-name needs a value}"
      shift 2
      ;;
    --destination)
      DESTINATION="${2:?--destination needs a value}"
      shift 2
      ;;
    --db)
      DB_OVERRIDE="${2:?--db needs a path}"
      shift 2
      ;;
    --no-admin)
      GRANT_ADMIN=0
      shift
      ;;
    -h | --help)
      usage 0
      ;;
    *)
      printf 'wire-mobile: unknown option %s\n\n' "$1" >&2
      usage 2
      ;;
  esac
done

[ -n "$AGENT_FOLDER" ] || fail "--agent-folder is required (see --help)"

command -v sqlite3 >/dev/null 2>&1 || fail "sqlite3 CLI is required"
[ -d "$HOST_REPO" ] || fail "NanoClaw repo not found: $HOST_REPO (pass --host-repo)"
HOST_REPO=$(cd "$HOST_REPO" && pwd)
DB="${DB_OVERRIDE:-$HOST_REPO/data/v2.db}"
[ -f "$DB" ] || fail "central DB not found: $DB (is $HOST_REPO a NanoClaw v2 install?)"

# Quote a value as a SQLite string literal.
q() {
  local s=${1//\'/\'\'}
  printf "'%s'" "$s"
}

new_id() {
  printf '%s-%s-%s' "$1" "$(date +%s)" "$(od -An -N3 -tx1 /dev/urandom | tr -d ' \n')"
}

# The script targets the NanoClaw v2.1.x central-DB schema. Fail loudly on drift.
for table in agent_groups messaging_groups messaging_group_agents agent_destinations agent_group_members user_roles; do
  found=$(sqlite3 "$DB" "SELECT 1 FROM sqlite_master WHERE type='table' AND name=$(q "$table") LIMIT 1;")
  [ "$found" = "1" ] || fail "missing table '$table' in $DB — this script targets the NanoClaw v2.1.x schema; wire manually (docs/DEPLOYMENT.md)"
done
for column in instance; do
  found=$(sqlite3 "$DB" "SELECT 1 FROM pragma_table_info('messaging_groups') WHERE name=$(q "$column") LIMIT 1;")
  [ "$found" = "1" ] || fail "messaging_groups has no '$column' column — schema is not NanoClaw v2.1.x; wire manually (docs/DEPLOYMENT.md)"
done
for column in engage_mode engage_pattern sender_scope ignored_message_policy; do
  found=$(sqlite3 "$DB" "SELECT 1 FROM pragma_table_info('messaging_group_agents') WHERE name=$(q "$column") LIMIT 1;")
  [ "$found" = "1" ] || fail "messaging_group_agents has no '$column' column — schema is not NanoClaw v2.1.x; wire manually (docs/DEPLOYMENT.md)"
done

if [ ! -f "$HOST_REPO/src/channels/mobile.ts" ]; then
  printf 'wire-mobile: WARN — %s/src/channels/mobile.ts is missing; the rows will be inert until the adapter is installed (see host/ORCHESTRATOR_PROMPT.md).\n' "$HOST_REPO" >&2
fi

AG_ID=$(sqlite3 "$DB" "SELECT id FROM agent_groups WHERE folder=$(q "$AGENT_FOLDER") LIMIT 1;")
if [ -z "$AG_ID" ]; then
  printf 'wire-mobile: agent group folder %s not found. Available folders:\n' "$AGENT_FOLDER" >&2
  sqlite3 "$DB" "SELECT '  ' || folder || ' (' || id || ')' FROM agent_groups ORDER BY folder;" >&2
  exit 1
fi

PLATFORM_RAW="${PLATFORM_ID#mobile:}"
PLATFORM_FULL="mobile:$PLATFORM_RAW"
NOW_ISO=$(date -u +%Y-%m-%dT%H:%M:%S.000Z)
SHA=$(od -An -N3 -tx1 /dev/urandom | tr -d ' \n')

# Resolve existing rows so the script is idempotent (and never fabricates a second row).
MG_ID=$(sqlite3 "$DB" "SELECT id FROM messaging_groups WHERE channel_type='mobile' AND platform_id=$(q "$PLATFORM_FULL") AND instance='mobile' LIMIT 1;")
MG_CREATED=0
if [ -z "$MG_ID" ]; then
  MG_ID="mg-$(date +%s)-$SHA"
  MG_CREATED=1
fi

MGA_ID=$(sqlite3 "$DB" "SELECT id FROM messaging_group_agents WHERE messaging_group_id=$(q "$MG_ID") AND agent_group_id=$(q "$AG_ID") LIMIT 1;")
if [ -z "$MGA_ID" ]; then
  MGA_ID="mga-$(date +%s)-$SHA"
fi

DEST_TARGET=$(sqlite3 "$DB" "SELECT target_id FROM agent_destinations WHERE agent_group_id=$(q "$AG_ID") AND local_name=$(q "$DESTINATION") LIMIT 1;")
if [ -n "$DEST_TARGET" ] && [ "$DEST_TARGET" != "$MG_ID" ]; then
  fail "destination '$DESTINATION' on $AG_ID already points at $DEST_TARGET (not the mobile messaging group) — pick another --destination"
fi

BACKUP_DIR="$(dirname "$DB")/backups"
mkdir -p "$BACKUP_DIR"
BACKUP="$BACKUP_DIR/v2.db.bak-pre-mobile-wire-$(date -u +%Y%m%dT%H%M%SZ)"
sqlite3 "$DB" ".backup \"$BACKUP\""
[ -s "$BACKUP" ] || fail "backup failed: $BACKUP"

sqlite3 -bail "$DB" <<SQL
BEGIN IMMEDIATE;
INSERT OR IGNORE INTO messaging_groups
  (id, channel_type, platform_id, instance, name, is_group, unknown_sender_policy, created_at)
VALUES
  ($(q "$MG_ID"), 'mobile', $(q "$PLATFORM_FULL"), 'mobile', $(q "$CHANNEL_NAME"), 1, 'strict', $(q "$NOW_ISO"));
INSERT OR IGNORE INTO messaging_group_agents
  (id, messaging_group_id, agent_group_id, session_mode, priority, created_at, engage_mode, engage_pattern, sender_scope, ignored_message_policy)
VALUES
  ($(q "$MGA_ID"), $(q "$MG_ID"), $(q "$AG_ID"), 'shared', 0, $(q "$NOW_ISO"), 'pattern', '.', 'all', 'drop');
UPDATE messaging_group_agents
SET session_mode = 'shared', engage_mode = 'pattern', engage_pattern = '.',
    sender_scope = 'all', ignored_message_policy = 'drop'
WHERE messaging_group_id = $(q "$MG_ID") AND agent_group_id = $(q "$AG_ID");
INSERT OR IGNORE INTO agent_destinations
  (agent_group_id, local_name, target_type, target_id, created_at)
VALUES
  ($(q "$AG_ID"), $(q "$DESTINATION"), 'channel', $(q "$MG_ID"), $(q "$NOW_ISO"));
INSERT OR IGNORE INTO users (id, kind, display_name, created_at)
VALUES ($(q "$PLATFORM_FULL"), 'mobile', NULL, $(q "$NOW_ISO"));
INSERT OR IGNORE INTO agent_group_members
  (user_id, agent_group_id, added_by, added_at)
VALUES
  ($(q "$PLATFORM_FULL"), $(q "$AG_ID"), NULL, $(q "$NOW_ISO"));
COMMIT;
SQL

if [ "$GRANT_ADMIN" = "1" ]; then
  sqlite3 -bail "$DB" <<SQL
BEGIN IMMEDIATE;
INSERT OR IGNORE INTO user_roles
  (user_id, role, agent_group_id, granted_by, granted_at)
VALUES
  ($(q "$PLATFORM_FULL"), 'admin', $(q "$AG_ID"), NULL, $(q "$NOW_ISO"));
COMMIT;
SQL
fi

INTEGRITY=$(sqlite3 "$DB" "PRAGMA integrity_check;")
[ "$INTEGRITY" = "ok" ] || fail "PRAGMA integrity_check returned: $INTEGRITY (restore $BACKUP)"

WIRING=$(sqlite3 "$DB" "SELECT count(*) FROM messaging_group_agents WHERE messaging_group_id=$(q "$MG_ID") AND agent_group_id=$(q "$AG_ID") AND session_mode='shared' AND engage_mode='pattern';")
MEMBER=$(sqlite3 "$DB" "SELECT count(*) FROM agent_group_members WHERE user_id=$(q "$PLATFORM_FULL") AND agent_group_id=$(q "$AG_ID");")
USERROW=$(sqlite3 "$DB" "SELECT count(*) FROM users WHERE id=$(q "$PLATFORM_FULL");")
DEST=$(sqlite3 "$DB" "SELECT count(*) FROM agent_destinations WHERE agent_group_id=$(q "$AG_ID") AND local_name=$(q "$DESTINATION") AND target_id=$(q "$MG_ID");")
ROLE=0
if [ "$GRANT_ADMIN" = "1" ]; then
  ROLE=$(sqlite3 "$DB" "SELECT count(*) FROM user_roles WHERE user_id=$(q "$PLATFORM_FULL") AND role='admin' AND agent_group_id=$(q "$AG_ID");")
fi
[ "$WIRING" = "1" ] || fail "wiring row missing after insert"
[ "$MEMBER" = "1" ] || fail "agent_group_members row missing after insert"
[ "$USERROW" = "1" ] || fail "users row missing after insert"
[ "$DEST" = "1" ] || fail "agent_destinations row missing after insert"
if [ "$GRANT_ADMIN" = "1" ]; then
  [ "$ROLE" = "1" ] || fail "user_roles admin row missing after insert"
fi

printf 'Wired NanoClaw Talk mobile channel\n'
printf '  host repo:       %s\n' "$HOST_REPO"
printf '  database:        %s\n' "$DB"
printf '  backup:          %s\n' "$BACKUP"
printf '  agent group:     %s (folder %s)\n' "$AG_ID" "$AGENT_FOLDER"
printf '  messaging group: %s (%s) %s\n' "$MG_ID" "$PLATFORM_FULL" "$([ "$MG_CREATED" = "1" ] && echo created || echo existing)"
printf '  wiring:          %s (session_mode=shared, engage_mode=pattern, engage_pattern=.)\n' "$MGA_ID"
printf '  destination:     %s -> %s\n' "$DESTINATION" "$MG_ID"
printf '  member:          %s (users row + agent_group_members)\n' "$PLATFORM_FULL"
if [ "$GRANT_ADMIN" = "1" ]; then
  printf '  admin role:      granted on %s (needed for /compact)\n' "$AG_ID"
else
  printf '  admin role:      skipped (--no-admin; /compact will be denied)\n'
fi
printf '  integrity_check: ok\n'
printf '\nNext: rebuild + restart NanoClaw, then check the routes (see host/ORCHESTRATOR_PROMPT.md).\n'

ENV_FILE="$HOST_REPO/.env"
if [ -f "$ENV_FILE" ]; then
  missing=""
  for key in MOBILE_AUTH_TOKEN MOBILE_PLATFORM_ID; do
    grep -q "^${key}=" "$ENV_FILE" 2>/dev/null || missing="$missing $key"
  done
  if [ -n "$missing" ]; then
    printf 'wire-mobile: NOTE — not set in %s:%s\n' "$ENV_FILE" "$missing" >&2
  fi
fi
