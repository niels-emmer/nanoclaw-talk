# Canonical Android build environment for NanoClaw Talk.
#
# The development machine has no JDK, Gradle or Android SDK, so this image is the
# single build entrypoint — local iteration, CI and release all use it. The layout
# and pins are copied from the proven marv2go toolchain (2026-10).
#
#   docker build --platform linux/amd64 -t nanoclawtalk-android-build docker/android-build
#   docker run --platform linux/amd64 --rm -v "$PWD":/src -w /src nanoclawtalk-android-build \
#     ./gradlew :app:assembleDebug
#
# Normal use is scripts/android-build.sh, never a bare docker run.
#
# WHY linux/amd64: Google publishes Linux Android cmdline-tools and build-tools for
# x86_64 only — there is no linux-aarch64 variant (only macOS has -darwin-aarch64).
# An arm64 container therefore cannot run them. Pinning amd64 also means local
# builds use the *same* architecture as CI.
#
# JDK is pinned deliberately: Gradle runs on JVM 17-27 and AGP 9.4's floor is 17,
# so 21 (LTS) is a chosen middle. Never mix JDKs between this image and CI.

# Pinned to a specific tag — floating tags move under you.
FROM eclipse-temurin:21-jdk-noble

# Fail fast, with the fix in the message, instead of surfacing a cryptic
# "qemu-x86_64: Could not open '/lib64/ld-linux-x86-64.so.2'" much later.
RUN if [ "$(uname -m)" != "x86_64" ]; then \
      echo ""; \
      echo "ERROR: this image must be linux/amd64, but the container is $(uname -m)."; \
      echo "Google ships Linux Android SDK tooling for x86_64 only."; \
      echo ""; \
      echo "  docker build --platform linux/amd64 -t nanoclawtalk-android-build docker/android-build"; \
      echo "  docker run --platform linux/amd64 --rm -v \"\$PWD\":/src -w /src nanoclawtalk-android-build ./gradlew :app:assembleDebug"; \
      echo ""; \
      exit 1; \
    fi

# Verified against https://dl.google.com/android/repository/repository2-3.xml on 2026-10-18.
ARG CMDLINE_TOOLS_BUILD=16111833
# compileSdk 37 is required by the pinned AndroidX train. Minor-version packages are
# the only form available for 37: there is no bare platforms;android-37.
ARG SDK_PLATFORM=android-37.0
ARG SDK_BUILD_TOOLS=37.0.0

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_USER_HOME=/gradle-home \
    DEBIAN_FRONTEND=noninteractive

# Package caches are cleared in the same layer that populated them.
RUN apt-get update \
 && apt-get install -y --no-install-recommends ca-certificates curl git unzip \
 && rm -rf /var/lib/apt/lists/*

# The layout sdkmanager expects is cmdline-tools/latest, not cmdline-tools.
RUN mkdir -p "${ANDROID_HOME}/cmdline-tools" \
 && curl -fsSL -o /tmp/cmdline-tools.zip \
      "https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS_BUILD}_latest.zip" \
 && unzip -q /tmp/cmdline-tools.zip -d "${ANDROID_HOME}/cmdline-tools" \
 && mv "${ANDROID_HOME}/cmdline-tools/cmdline-tools" "${ANDROID_HOME}/cmdline-tools/latest" \
 && rm -f /tmp/cmdline-tools.zip

ENV PATH="${PATH}:${ANDROID_HOME}/cmdline-tools/latest/bin:${ANDROID_HOME}/platform-tools"

# sdkmanager reports itself deprecated in favour of a newer `android sdk` CLI, and
# says `--licenses` is no longer required. It still works, so it stays for now.
RUN yes | sdkmanager --licenses > /dev/null 2>&1 || true

# Every component is installed at image build time. If one is missing, AGP downloads
# it mid-build, which makes builds slow and non-deterministic — the point of baking
# them in.
RUN yes | sdkmanager --install \
      "platform-tools" \
      "platforms;${SDK_PLATFORM}" \
      "build-tools;${SDK_BUILD_TOOLS}"

# Build as a non-root user. This is a build toolchain, not a deployed service:
# nothing listens, so there is no EXPOSE and no HEALTHCHECK.
RUN useradd --create-home --shell /bin/bash builder \
 && mkdir -p "${GRADLE_USER_HOME}" /home/builder/.m2 \
 && chown -R builder:builder "${ANDROID_HOME}" "${GRADLE_USER_HOME}" /home/builder/.m2

# HOME must be set explicitly: Docker does not derive it from USER, and Gradle and
# the Kotlin toolchain write caches relative to it. Without this, HOME resolves to
# /root and every tool that uses it fails with permission denied.
ENV HOME=/home/builder

USER builder

WORKDIR /src
