#!/usr/bin/env bash
#
# Scans for credentials, in two modes:
#
#   scripts/secret-scan.sh            every tracked file (CI, and a manual sweep)
#   scripts/secret-scan.sh --staged   only what is about to be committed (the pre-commit hook)
#
# Why this exists: GitHub's push protection only covers some credential shapes, and this repo
# carries signing material and host tokens that must never be committed. A local pre-commit
# scan plus a CI sweep is the backstop for the shapes GitHub does not know about.
#
# Deliberate constraints, each of which is load-bearing:
#
# 1. **It never prints the value it found** — only file, line and rule name. A secret scanner
#    that echoes credentials into a terminal or a CI log is itself a leak.
# 2. **High-confidence patterns only.** There is no generic "looks like a password" heuristic,
#    because false positives are how a gate becomes something people bypass with --no-verify.
#    Add a pattern when it has a provider-specific shape; do not add a guess.
# 3. **An allow marker** is a trailing comment that carries a reason:
#    `# secret-scan:allow: <reason>`. Requiring the comment form and a reason means a stray
#    mention of the phrase in prose, or a marker without a rationale, does not disable a rule.
# 4. **--staged scans the staged blob**, not the working tree: a secret staged and then edited
#    out of the working copy must still fail the hook.

set -uo pipefail

MODE='tracked'
if [ "${1:-}" = "--staged" ]; then
    MODE='staged'
    SCOPE='staged changes'
    FILE_LIST=$(git diff --cached --name-only --diff-filter=ACMR)
else
    SCOPE='every tracked file'
    FILE_LIST=$(git ls-files)
fi

# "name|extended-regexp" — the name is what gets printed, never the match.
PATTERNS=(
    'private key block|-----BEGIN [A-Z ]*PRIVATE KEY-----'
    'github token|(gh[pousr]_[A-Za-z0-9]{36,}|github_pat_[A-Za-z0-9_]{20,})'
    'aws access key id|AKIA[0-9A-Z]{16}'
    'slack token|xox[baprs]-[A-Za-z0-9-]{10,}'
    'google api key|AIza[0-9A-Za-z_-]{35}'
    'provider secret key|sk-[A-Za-z0-9]{24,}'
    'credentials in a url|://[A-Za-z0-9._%-]+:[^@[:space:]/]{6,}@'
    'keystore blob|MII[A-Za-z0-9+/]{40,}'
    'mobile host token|MOBILE_(AUTH|NTFY)_TOKEN[[:space:]]*=[[:space:]]*[^[:space:]]+'
)

# A reviewed exception: a trailing shell-style comment with a non-empty reason at end of line.
ALLOW_MARKER_REGEX='[[:space:]]#[[:space:]]*secret-scan:allow:[[:space:]]*[^[:space:]].*$'

if [ -z "$FILE_LIST" ]; then
    echo "secret-scan: nothing to scan" >&2
    exit 0
fi

findings=0

scan_file() {
    local label="$1"
    local path="$2"
    local entry name regex hits hit
    for entry in "${PATTERNS[@]}"; do
        name="${entry%%|*}"
        regex="${entry#*|}"
        # -I skips binaries. The allow filter runs before anything is printed, so an allow-listed
        # line is never reported and never echoed.
        hits=$(grep -nIE "$regex" "$path" 2>/dev/null | grep -vE "$ALLOW_MARKER_REGEX" || true)
        [ -n "$hits" ] || continue
        while IFS= read -r hit; do
            printf '  %s:%s  %s\n' "$label" "${hit%%:*}" "$name"
        done <<< "$hits"
        findings=$((findings + 1))
    done
}

# The staged mode reads the index blob into a temp file, so what is scanned is what will be
# committed even if the working tree has already been edited.
WORK=$(mktemp)
trap 'rm -f "$WORK"' EXIT

while IFS= read -r file; do
    if [ "$MODE" = 'staged' ]; then
        git show ":$file" > "$WORK" 2>/dev/null || continue
        scan_file "$file" "$WORK"
    else
        [ -f "$file" ] || continue
        scan_file "$file" "$file"
    fi
done <<< "$FILE_LIST"

if [ "$findings" -gt 0 ]; then
    cat >&2 <<'EOF'

secret-scan: FAILED — the lines above match a credential pattern.

  They are not printed, on purpose: a scanner that echoes secrets is a second leak.

  If it is a real credential: revoke and rotate it first, then remove it from the
  file. Deleting the line does not delete it from the history it is already in —
  treat it as leaked (SECURITY.md).

  If it is a placeholder that has to stay (a test asserting a hostile value is
  refused, for instance), end that line with a comment and a reason:
      # secret-scan:allow: <reason>

EOF
    exit 1
fi

echo "secret-scan: clean — ${SCOPE} checked against ${#PATTERNS[@]} credential patterns" >&2
