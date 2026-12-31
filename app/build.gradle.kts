import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.metrowin.metrogram"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.metrowin.metrogram"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 3
        versionName = "27.1S"
        // api_id and api_hash of the user (my.telegram.org), from local.properties, never from git. Without them the app builds and says what is missing.
        val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        buildConfigField("int", "TELEGRAM_API_ID", (local.getProperty("telegram.api_id")?.trim()?.toIntOrNull() ?: 0).toString())
        buildConfigField("String", "TELEGRAM_API_HASH", "\"" + local.getProperty("telegram.api_hash").orEmpty().trim().filter { it.isLetterOrDigit() } + "\"")
    }

    // The one key of the app, for debug and release alike (an APK of either installs over the other): keystore.properties in the root of the project, or else
    // ~/.metrogram/keystore.properties (shared by every checkout and worktree). Never committed (.gitignore): storeFile, storePassword, keyAlias and keyPassword.
    // Without that file the release build stays unsigned and debug falls back to the debug key of Android.
    val keystoreFile = rootProject.file("keystore.properties").takeIf { it.exists() } ?: File(System.getProperty("user.home"), ".metrogram/keystore.properties")
    val official = keystoreFile.takeIf { it.exists() }?.let { file ->
        val keys = Properties().apply { file.inputStream().use { load(it) } }
        signingConfigs.create("official") {
            storeFile = rootProject.file(keys.getProperty("storeFile"))
            storePassword = keys.getProperty("storePassword")
            keyAlias = keys.getProperty("keyAlias")
            keyPassword = keys.getProperty("keyPassword")
        }
    }

    buildTypes {
        // ./gradlew -Pcoverage createDebugUnitTestCoverageReport: the report of what the unit tests run (app/build/reports/coverage). Off by default.
        debug {
            if (official != null) signingConfig = official
            // The commit in the version name: on a phone it says which build is installed (without git the name stays plain).
            val sha = providers.exec { commandLine("git", "rev-parse", "--short", "HEAD"); isIgnoreExitValue = true }.standardOutput.asText.get().trim()
            if (sha.isNotEmpty()) versionNameSuffix = "-$sha"
            enableUnitTestCoverage = providers.gradleProperty("coverage").isPresent
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (official != null) signingConfig = official
            // AGP writes the hash of the git commit into the APK: a build from a checkout of the tag and one from the working tree would differ.
            vcsInfo.include = false
        }
    }

    // ./gradlew assembleRelease -PabiSplit: one APK for each processor (about 20 MB each) next to the universal one (about 65 MB). Off by default: only
    // scripts/release.sh (and so the release workflow) asks for it.
    splits {
        abi {
            isEnable = providers.gradleProperty("abiSplit").isPresent
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The classes of the start come first in the dex (src/main/baselineProfiles/startup-prof.txt).
    experimentalProperties["android.experimental.r8.dex-startup-optimization"] = true

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // F-Droid's scanner reports the dependency list the plugin signs into the APK, and it keeps the build from being reproducible.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    testOptions {
        unitTests {
            isReturnDefaultValues = true
            // Robolectric needs the merged resources and manifest for the screen tests.
            isIncludeAndroidResources = true
            all {
                it.maxHeapSize = "2g"
                // Robolectric loads its own classes: the agent must see them too.
                it.extensions.findByType(org.gradle.testing.jacoco.plugins.JacocoTaskExtension::class.java)?.let { j -> j.isIncludeNoLocationClasses = true; j.excludes = listOf("jdk.internal.*") }
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
        // The code ends many best-effort calls with runCatching { } and drops the result on purpose; Kotlin 2.5 warns about each one.
        freeCompilerArgs.add("-Xreturn-value-checker=disable")
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    // Reads and rewrites the tags of a photo (turn, position) the same on every version of Android.
    implementation(libs.androidx.exifinterface)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.animation)
    implementation(libs.kotlinx.coroutines.android)
    // Draws the QR code of the login by QR: Apache 2.0, nothing else is pulled in.
    implementation(libs.zxing.core)
    implementation(libs.lottie.compose)
    // Round video messages: recorded in the app (CameraX) and brought to the square of 640 that Telegram takes (Media3).
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.video)
    implementation(libs.androidx.camera.view)
    implementation(libs.androidx.media3.transformer)
    implementation(libs.androidx.media3.effect)
    implementation(libs.androidx.media3.common)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    // The check that the TDLib library loads and says its version (src/androidTest): needs a device or an emulator.
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
}
