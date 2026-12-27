# android-build — the canonical build image

There is no JDK, Gradle or Android SDK on the development machine, and the phone has
no adb (developer options would trip the user's banking apps). This image is **the**
build entrypoint: local iteration, CI and release all use it, so there is one
toolchain instead of two that can drift.

## Build the image

```bash
docker build --platform linux/amd64 -t nanoclawtalk-android-build docker/android-build
```

**`--platform linux/amd64` is required, not optional.** Google publishes Linux
Android cmdline-tools and build-tools for **x86_64 only** — there is no
linux-aarch64 variant. On an Apple Silicon machine an arm64 container fails with a
cryptic `qemu-x86_64: Could not open '/lib64/ld-linux-x86-64.so.2'`. The image
checks its own architecture and refuses to build with the correct command in the
error message, but you still have to pass the flag.

## Build the app

Every command goes through the script, which runs Gradle in a container-native copy
of the tree and copies artefacts back:

```bash
scripts/android-build.sh :app:assembleDebug
scripts/android-build.sh test
scripts/android-build.sh test spotlessCheck lint      # full gate
scripts/android-build.sh :app:test --tests "com.macjuu.nanoclawtalk.settings.ServerUrlValidatorTest"
scripts/android-build.sh fix                          # spotlessApply, formatted sources copied back
```

A bare `docker run` is possible for one-off tools inside the image (for example
`apksigner`, which the release workflow uses to verify the signed APK).

## Caching

The script keeps a named Docker volume (`nanoclawtalk-gradle-home`) as the Gradle
home, so dependencies download once. **Use a named volume, not a host bind mount**:
a host mount reproduces the Gradle cache failures on Docker Desktop's macOS
filesystem, and a freshly created named volume is root-owned while the image runs
as a non-root user — the script creates it and the image owns `/gradle-home`.

## What is pinned, and why

| | |
|---|---|
| Base | `eclipse-temurin:21-jdk-noble` — pinned tag, not `21-jdk` |
| JDK | 21 — Gradle's JVM window is 17–27 and AGP 9.4's floor is 17 |
| cmdline-tools | build `16111833` |
| SDK | `platforms;android-37.0`, `build-tools;37.0.0` |

All SDK components are installed at image build time. If one is missing, AGP tries
to download it mid-build, which makes builds slow and non-deterministic.

## Not here

No `EXPOSE` and no `HEALTHCHECK`: nothing listens. This image builds, it does not
serve. Device deployment is separate — install the signed APK from the GitHub
Release page on the phone (see `docs/DEPLOYMENT.md`).
