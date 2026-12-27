#!/usr/bin/env bash
#
# Creates the release signing keystore — the app's permanent identity.
#
#   scripts/create-release-keystore.sh
#
# It runs `keytool` inside the Android build image, because this machine has no JDK and
# keytool needs one. Nothing else about the build is involved.
#
# What it deliberately does NOT do:
#
#   - write the keystore inside this repository. It refuses, loudly: a signing key in a git
#     history is a signing key you have published.
#   - overwrite an existing keystore. Replacing a key is not a routine operation.
#   - reveal the password. It is read from a prompt, never echoed, never written to disk, and
#     handed to keytool through the environment rather than on a command line (where `ps`
#     would show it).
#
# Why this matters more than a normal secret: the *package name* is tied to *this key*.
# Losing the keystore or its password means losing the ability to update an app that is
# already installed — to every device that has it, a new key is a different app.
#
# Overridable:
#   KEYSTORE=$HOME/.android-keys/nanoclawtalk-release.keystore
#   ALIAS=nanoclawtalk  DNAME="CN=NanoClaw Talk, O=NanoClaw Talk"  VALIDITY_DAYS=10000
#   IMAGE=nanoclawtalk-android-build

set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
KEYSTORE="${KEYSTORE:-$HOME/.android-keys/nanoclawtalk-release.keystore}"
ALIAS="${ALIAS:-nanoclawtalk}"
# The certificate subject is embedded in the APK and is public. Say nothing here you would not
# publish: no home address, no personal email.
DNAME="${DNAME:-CN=NanoClaw Talk, O=NanoClaw Talk}"
IMAGE="${IMAGE:-nanoclawtalk-android-build}"
# 10,000 days reaches 2054. Google requires a validity date past 2033, so this is deliberate.
VALIDITY_DAYS="${VALIDITY_DAYS:-10000}"

case "$KEYSTORE" in
    "$REPO"/*)
        echo "refusing to create a signing key inside the repository: $KEYSTORE" >&2
        echo "Choose a path outside it, e.g. \$HOME/.android-keys/nanoclawtalk-release.keystore" >&2
        exit 64
        ;;
esac

if [ -e "$KEYSTORE" ]; then
    cat >&2 <<EOF
refusing to overwrite an existing keystore: $KEYSTORE

A signing key is an identity, not a file. If an installed app is already signed with it,
replacing it means those installs can never be updated by you again. Move the old key aside
only if you are certain.
EOF
    exit 65
fi

mkdir -p "$(dirname "$KEYSTORE")"

echo "Creating a release signing key"
echo "  keystore : $KEYSTORE"
echo "  alias    : $ALIAS"
echo "  subject  : $DNAME"
echo
echo "Choose the keystore password. It will not be echoed, not stored by this script, and not"
echo "passed on a command line. WRITE IT DOWN — without it the key is unusable."
echo

while :; do
    read -r -s -p "  password: " KEYSTORE_PASSWORD
    echo
    read -r -s -p "  again:    " CONFIRM
    echo
    if [ "$KEYSTORE_PASSWORD" = "$CONFIRM" ]; then
        break
    fi
    echo "  those did not match; try again"
done

if [ "${#KEYSTORE_PASSWORD}" -lt 12 ]; then
    echo "use at least 12 characters" >&2
    exit 66
fi

export KEYSTORE_PASSWORD

KEY_DIR="$(cd "$(dirname "$KEYSTORE")" && pwd)"
KEY_FILE="$(basename "$KEYSTORE")"

echo

# The password goes in as a bare `-e NAME`, so docker takes it from the environment and it
# never reaches a command line. The rest carry explicit values: a bare `-e NAME` forwards a
# *host environment variable*, and these are shell variables here, not exported ones.
docker run --rm --platform linux/amd64 \
    -e KEYSTORE_PASSWORD \
    -e "ALIAS=$ALIAS" \
    -e "DNAME=$DNAME" \
    -e "KEY_FILE=$KEY_FILE" \
    -e "VALIDITY_DAYS=$VALIDITY_DAYS" \
    -v "$KEY_DIR":/keys \
    "$IMAGE" sh -c '
        set -e
        keytool -genkeypair \
            -keystore "/keys/$KEY_FILE" -storetype pkcs12 \
            -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity "$VALIDITY_DAYS" \
            -dname "$DNAME" \
            -storepass:env KEYSTORE_PASSWORD
        echo
        echo "Certificate, as it will appear in the APK:"
        keytool -list -v -keystore "/keys/$KEY_FILE" \
            -storepass:env KEYSTORE_PASSWORD \
            | grep -E "Alias name|Owner|Issuer|Valid from|SHA1:|SHA256:" | sed "s/^/  /"
    '

cat <<EOF

Done. Now, in this order:

1. BACK THE KEY UP, somewhere that is not this machine and not this repository — a password
   manager entry plus an encrypted copy is the usual answer. Keep the password with it.
   Losing either one means you cannot update an installed app.

2. Record the SHA-256 fingerprint above. You can print it again at any time with:
       keytool -list -v -keystore "$KEYSTORE" -alias $ALIAS

3. Build a RELEASE APK signed with this key:
       NANOCLAWTALK_KEYSTORE="$KEYSTORE" scripts/android-build.sh :app:assembleRelease
   It will prompt for the password. A DEBUG build will not do for distribution: it is signed
   with the throwaway debug key.

4. Put the keystore and its passwords into the GitHub Actions secrets so the release workflow
   can sign (see docs/DEPLOYMENT.md -> Release signing). The key itself never enters the repo.

5. When you are ready for Google Play, register the package name and upload the signed AAB.
   The upload-key certificate fingerprint is the SHA-256 printed above.
EOF
