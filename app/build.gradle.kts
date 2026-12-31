plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

// --- Release signing -------------------------------------------------------------------
//
// Opt-in through the environment, and absent by default. That is the whole design: the key
// never has to exist anywhere in this repository, and a build without the key produces an
// UNSIGNED release APK rather than silently substituting the debug key.
//
// Create the key with scripts/create-release-keystore.sh; see docs/DEPLOYMENT.md.
val releaseKeystore: String? = System.getenv("NANOCLAWTALK_KEYSTORE")?.takeIf { it.isNotBlank() }
val releaseStorePassword: String? =
    System.getenv("NANOCLAWTALK_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyPassword: String? =
    System.getenv("NANOCLAWTALK_KEY_PASSWORD")?.takeIf { it.isNotBlank() } ?: releaseStorePassword
val releaseKeyAlias: String =
    System.getenv("NANOCLAWTALK_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "nanoclawtalk"
val hasReleaseKey = releaseKeystore != null && releaseStorePassword != null

// Fail loudly when a keystore is named without its password: falling through to the
// unsigned path produces an APK that LOOKS like a successful release build.
if (releaseKeystore != null && releaseStorePassword == null) {
    throw GradleException(
        "NANOCLAWTALK_KEYSTORE is set but NANOCLAWTALK_KEYSTORE_PASSWORD is not. " +
            "Refusing to continue: the release apk would come out UNSIGNED. " +
            "See docs/DEPLOYMENT.md -> Release signing.",
    )
}

// Roborazzi reads its mode from test-JVM system properties, not from Gradle properties.
// Forward `-Proborazzi.test.record|verify|compare=true` to the unit-test JVM.
val roborazziProperties: List<Pair<String, String>> =
    listOf("roborazzi.test.record", "roborazzi.test.verify", "roborazzi.test.compare")
        .mapNotNull { key -> providers.gradleProperty(key).orNull?.let { key to it } }

android {
    namespace = "com.macjuu.nanoclawtalk"
    compileSdk = 37
    buildToolsVersion = "37.0.0"

    defaultConfig {
        applicationId = "com.macjuu.nanoclawtalk"
        minSdk = 31
        targetSdk = 36
        versionCode = 20
        versionName = "1.3.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Agreed device floor: arm64-v8a only. Enforced here so no dependency can quietly
        // reintroduce 32-bit or x86 native libraries.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(releaseKeystore!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildFeatures {
        compose = true
        // The Diagnostics screen reports BuildConfig.VERSION_NAME / VERSION_CODE.
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    testOptions {
        unitTests {
            // Robolectric needs Android resources on the unit-test classpath.
            isIncludeAndroidResources = true
            all { test ->
                // Roborazzi reads its record/verify/compare mode from test-JVM system
                // properties. Forward the Gradle -Proborazzi.test.* properties so the
                // screenshot tests work without the Roborazzi Gradle plugin.
                roborazziProperties.forEach { (key, value) -> test.systemProperty(key, value) }
                // No explicit roborazzi mode -> verify. The normal gate (and CI) checks the
                // committed screenshot goldens instead of silently skipping or rewriting them.
                if (roborazziProperties.isEmpty()) test.systemProperty("roborazzi.test.verify", "true")
                // More accurate pixel copy for Roborazzi screenshots under Robolectric.
                test.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Signing is applied only when the key is present. See docs/DEPLOYMENT.md.
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)

    // Slice 4: reply Markdown rendering (GFM tables, alerts, custom components).
    implementation(libs.markdown.renderer)
    implementation(libs.markdown.renderer.m3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    // Slice 1: transport, local queue/cache and retry.
    implementation(libs.ktor.client.core)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)

    // Slice 5: UnifiedPush connector (wake-and-speak via the ntfy app as distributor).
    implementation(libs.unifiedpush.connector)

    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    testImplementation(libs.ktor.client.mock)

    // Slice 4: Roborazzi screenshot tests (Robolectric native graphics).
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
}
