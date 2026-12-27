// AGP 9 has built-in Kotlin support, so the `org.jetbrains.kotlin.android`
// plugin is deliberately NOT applied anywhere — it is incompatible with AGP 9's
// new DSL. See docs/DEVELOPMENT.md -> Toolchain traps.
//
// AGP 9.4.1 bundles an older Kotlin Gradle Plugin and KSP; raising both here puts
// the pinned pair on the buildscript classpath, where Gradle's highest-version-wins
// resolution selects them, so Kotlin, KSP and the Compose compiler agree.
buildscript {
    dependencies {
        classpath(libs.kotlin.gradle.plugin)
        classpath(libs.ksp.gradle.plugin)
    }
}

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.spotless)
}

// The lint gate: ktlint via Spotless. Android Lint ships with AGP and needs no
// configuration. detekt is deliberately deferred until 2.0.0 is stable.
//
// Robolectric reflects into JDK internals that have been strongly encapsulated since JDK 17.
// Without these the runner dies before any test body runs with "Failed to interact with raw
// FileDescriptor internals", which reads like a Robolectric bug but is the module system
// refusing access. Declared once here because it is a property of the host JDK.
subprojects {
    tasks.withType<Test>().configureEach {
        jvmArgs(
            "--add-opens=java.base/java.io=ALL-UNNAMED",
            "--add-opens=java.base/java.lang=ALL-UNNAMED",
            "--add-opens=java.base/java.net=ALL-UNNAMED",
            "--add-opens=java.base/java.security=ALL-UNNAMED",
            "--add-opens=java.base/java.text=ALL-UNNAMED",
            "--add-opens=java.base/java.util=ALL-UNNAMED",
            "--add-opens=java.base/sun.nio.ch=ALL-UNNAMED",
            "--add-opens=java.base/sun.security.util=ALL-UNNAMED",
            // The one that actually bites: Robolectric's FileDescriptorInterceptor reaches for
            // jdk.internal.access.SharedSecrets, so without this the runner dies before any
            // test body runs — with a message blaming raw FileDescriptor internals.
            "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
            "--add-opens=java.base/jdk.internal.misc=ALL-UNNAMED",
        )
        // Robolectric downloads its android-all jar from Maven Central by default, and
        // Maven Central rate-limits this egress IP (HTTP 429) — which fails the suite before
        // any test runs. The Google-operated Maven Central mirror serves the same artifact.
        systemProperty("robolectric.dependency.repo.id", "google-maven-central")
        systemProperty(
            "robolectric.dependency.repo.url",
            "https://maven-central.storage-download.googleapis.com/maven2/",
        )
    }
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target("**/*.gradle.kts")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
}
