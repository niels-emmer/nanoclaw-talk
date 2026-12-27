#!/usr/bin/env bash
#
# The canonical Android build entrypoint. See docs/DEVELOPMENT.md.
#
#   scripts/android-build.sh :app:assembleDebug
#   scripts/android-build.sh test
#   scripts/android-build.sh test spotlessCheck lint
#   scripts/android-build.sh :app:test --tests "com.macjuu.nanoclawtalk.ServerUrlValidatorTest"
#   scripts/android-build.sh fix        # run spotlessApply and copy the formatted sources back
#
# `fix` exists because the build runs in a copy: `./gradlew spotlessApply` inside it formats
# files that are then discarded, so it cannot repair the working tree the way it would in a
# normal checkout. `fix` runs the formatter and copies back ONLY Kotlin and Gradle sources —
# never build output, never anything else. It rewrites your files; that is what a formatter does.
#
# Why this is a script and not a bare `docker run`:
#
# 1. **linux/amd64 is required.** Google ships Linux Android cmdline-tools and
#    build-tools for x86_64 only; there is no linux-aarch64 variant. On an Apple
#    Silicon machine the container fails with a cryptic qemu error. Pinning amd64
#    also makes local builds match CI.
#
# 2. **The build runs in a container-native copy of the tree.** Gradle and the
#    Kotlin incremental compiler use file operations (output snapshotting, closing
#    memory-mapped cache files) that misbehave on Docker Desktop's macOS bind
#    mounts — plain reads and writes are fine, which is what makes it confusing.
#    The symptoms are "Cannot snapshot output property 'outputDirectory'" and
#    "Could not close incremental caches". Building in a copy sidesteps the entire
#    class of failures and behaves identically on Linux CI.
#
# 3. The Gradle home is a **named volume**, not a host bind mount. A host mount
#    reproduces problem 2 for Gradle's own caches; a named volume is native and
#    persists between runs, so dependencies are only downloaded once.
#
# Artefacts are copied back to their normal paths, so `app/build/outputs/apk/...`
# and test reports appear on the host exactly where a local build would put them.
#
# Environment overrides:
#
#   IMAGE            image tag to use; must already exist or it is built here
#   GRADLE_VOLUME    named volume for the Gradle home (the default)
#   GRADLE_HOME_DIR  a HOST DIRECTORY for the Gradle home instead — **Linux only**.
#                    Exists so CI can persist the dependency cache between runs, where a
#                    bind mount is an ordinary filesystem. On macOS it is refused,
#                    because there it reproduces problem 2.
#   M2_VOLUME        named volume for Robolectric's ~/.m2 artefact cache (the default)
#   M2_DIR           a HOST DIRECTORY for that cache instead — **Linux only** (CI cache)
#
# The image is rebuilt only when absent, so CI can pre-build it (for layer caching) and
# this script will use it as-is.

set -euo pipefail

IMAGE="${IMAGE:-nanoclawtalk-android-build}"
GRADLE_VOLUME="${GRADLE_VOLUME:-nanoclawtalk-gradle-home}"
M2_VOLUME="${M2_VOLUME:-nanoclawtalk-m2-home}"
REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

# `fix` switches the container from checking to formatting, and turns on the copy-back of
# formatted sources. Anything else is passed through to Gradle verbatim.
FIX="${FIX:-}"
if [ "${1:-}" = "fix" ]; then
  FIX=1
  shift
fi

if ! docker image inspect "$IMAGE" >/dev/null 2>&1; then
  echo "==> building $IMAGE (first run only)" >&2
  docker build --platform linux/amd64 -t "$IMAGE" "$REPO/docker/android-build" >&2
fi

# CI points GRADLE_HOME_DIR at a host directory so the dependency cache survives between
# runs. That is only sound on Linux, where a bind mount is a normal filesystem: on macOS
# it reproduces problem 2 above. Refuse loudly rather than fail confusingly.
if [ -n "${GRADLE_HOME_DIR:-}" ]; then
  if [ "$(uname -s)" = "Darwin" ]; then
    echo "GRADLE_HOME_DIR is for Linux CI. On macOS use the named volume:" >&2
    echo "a host mount reproduces the Gradle cache failures described at the top of the script." >&2
    exit 64
  fi
  mkdir -p "$GRADLE_HOME_DIR"
  GRADLE_MOUNT="$GRADLE_HOME_DIR:/gradle-home"
else
  docker volume create "$GRADLE_VOLUME" >/dev/null
  GRADLE_MOUNT="$GRADLE_VOLUME:/gradle-home"
fi

# Robolectric caches its android-all jar in ~/.m2 inside the container. Without a persistent
# location every run re-downloads it from the network (and fails when the mirror rate-limits).
if [ -n "${M2_DIR:-}" ]; then
  if [ "$(uname -s)" = "Darwin" ]; then
    echo "M2_DIR is for Linux CI. On macOS use the named volume." >&2
    exit 64
  fi
  mkdir -p "$M2_DIR"
  M2_MOUNT="$M2_DIR:/home/builder/.m2"
else
  docker volume create "$M2_VOLUME" >/dev/null
  M2_MOUNT="$M2_VOLUME:/home/builder/.m2"
fi

# Everything below runs inside the container. "$@" is the caller's Gradle arguments.
#
# Signing is opt-in: with no NANOCLAWTALK_KEYSTORE in the environment this adds nothing at
# all. When it is set, the key is mounted READ-ONLY for the duration of the build and its
# password is forwarded as an environment variable, so neither the key nor the password is
# ever written into the image or onto a command line.
SIGN_ARGS=()
if [ -n "${NANOCLAWTALK_KEYSTORE:-}" ]; then
  # Local signed builds prompt for the password when it is not already in the environment.
  # CI sets NANOCLAWTALK_KEYSTORE_PASSWORD, so it never reaches this branch.
  if [ -z "${NANOCLAWTALK_KEYSTORE_PASSWORD:-}" ]; then
    if [ -t 0 ]; then
      read -r -s -p "Keystore password for $(basename "$NANOCLAWTALK_KEYSTORE"): " NANOCLAWTALK_KEYSTORE_PASSWORD
      echo >&2
      export NANOCLAWTALK_KEYSTORE_PASSWORD
    else
      echo "NANOCLAWTALK_KEYSTORE is set but NANOCLAWTALK_KEYSTORE_PASSWORD is not, and stdin is not a terminal to prompt on." >&2
      exit 64
    fi
  fi
  KEY_DIR="$(cd "$(dirname "$NANOCLAWTALK_KEYSTORE")" && pwd)"
  SIGN_ARGS+=(-v "$KEY_DIR":/keys:ro)
  SIGN_ARGS+=(-e "NANOCLAWTALK_KEYSTORE=/keys/$(basename "$NANOCLAWTALK_KEYSTORE")")
  [ -n "${NANOCLAWTALK_KEYSTORE_PASSWORD:-}" ] && SIGN_ARGS+=(-e NANOCLAWTALK_KEYSTORE_PASSWORD)
  [ -n "${NANOCLAWTALK_KEY_PASSWORD:-}" ] && SIGN_ARGS+=(-e NANOCLAWTALK_KEY_PASSWORD)
  [ -n "${NANOCLAWTALK_KEY_ALIAS:-}" ] && SIGN_ARGS+=(-e NANOCLAWTALK_KEY_ALIAS)
  echo "==> signing enabled with $NANOCLAWTALK_KEYSTORE (mounted read-only)" >&2
fi

# macos ships bash 3.2, where expanding an EMPTY array under `set -u` is an unbound-variable
# error rather than an empty expansion. The ${arr[@]+"${arr[@]}"} form is the portable guard;
# `"${SIGN_ARGS[@]}"` on its own fails on this machine the moment signing is not configured.
docker run --platform linux/amd64 --rm \
  -e "FIX=$FIX" \
  ${SIGN_ARGS[@]+"${SIGN_ARGS[@]}"} \
  -v "$REPO":/src \
  -v "$GRADLE_MOUNT" \
  -v "$M2_MOUNT" \
  "$IMAGE" sh -c '
    set -e

    # Under $HOME, which the image owns. "/" is root-owned, so a work directory at
    # the filesystem root is not writable by the non-root build user.
    WORK="$HOME/work"
    rm -rf "$WORK" && mkdir -p "$WORK"

    # Fresh copy, excluding anything that is build output, VCS noise, or a Gradle home.
    #
    # A stale Kotlin cache copied in from the host mount would reintroduce problem 2. A Gradle
    # home inside the tree is worse than stale: it holds Gradle-generated Kotlin sources, which
    # Spotless then lints and fails the build on.
    tar -C /src -cf - \
      --exclude=./.git \
      --exclude=./.gradle \
      --exclude=./.gradle-home \
      --exclude="*/build" \
      --exclude=./docker/android-build \
      . | tar -C "$WORK" -xf -

    cd "$WORK"

    # NOTE: this entire block is single-quoted, so an apostrophe ANYWHERE inside it
    # terminates the quote early and breaks the script with a confusing EOF error.
    # Avoid contractions in these comments.
    #
    # Copy build outputs back even when the build fails, so reports and test results
    # from a failed build are inspectable on the host rather than trapped in a
    # discarded copy.
    status=0
    if [ "$FIX" = "1" ]; then
      ./gradlew spotlessApply --no-daemon --console=plain || status=$?

      # Copy back the formatter changes. Only Kotlin and Gradle sources are copied, and never
      # out of build output, so this cannot resurrect a stale build artefact or overwrite the
      # repository with the container copy wholesale.
      #
      # Single-quoted block: no apostrophes anywhere in these comments, or the quote ends.
      for f in $(find . -type f \( -name "*.kt" -o -name "*.gradle.kts" \) \
                   -not -path "*/build/*" -not -path "./.gradle/*" -not -path "./.gradle-home/*"); do
        mkdir -p "/src/$(dirname "$f")"
        cp "$f" "/src/$f"
      done
      echo "==> formatted sources copied back to the working tree"
    else
      ./gradlew "$@" --no-daemon --console=plain || status=$?
    fi

    for d in $(find . -type d \( -name outputs -o -name reports -o -name test-results \) -path "*/build/*"); do
      mkdir -p "/src/$d"
      cp -a "$d/." "/src/$d/"
    done
    echo "==> artefacts copied back to the working tree"
    exit $status
  ' _ "$@"
