plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

// The Baseline Profile producer. It exists only as an instrumented suite on a device: it launches
// `:app`'s `fixture` variant, walks the journeys the profile is for, and hands the collected rules
// back to `:app` (see `generateFixtureBaselineProfile`). No application code and no release build
// reads anything from this module.
android {
    namespace = "io.github.manuelrtsch.sidetrack.baselineprofile"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The app module this suite drives; the build type of the same name is the variant it installs.
    targetProjectPath = ":app"

    buildTypes {
        // Mirrors `:app`'s fixture build type. The test APK itself is debuggable; only the target
        // stays an install the tooling can profile.
        create("fixture") {
            isDebuggable = true
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }

    testOptions {
        // The journeys time nothing, but a profile collected while animations are disabled misses
        // the interpolators and frame callbacks the glide itself runs.
        animationsDisabled = false
    }
}

baselineProfile {
    // A connected device is the only producer here: the profile is generated from the app's own
    // build, and a Gradle-managed device would have to download an aosp image first.
    useConnectedDevices = true
}

// The connected test task installs the test APK and runs it, but the app under test is installed by
// the app module's own task. Without this dependency a run would profile whichever fixture build
// happened to be on the device, and a fresh device would fail to find the package at all. A
// reinstall preserves app data, so the account the run needs survives it.
tasks.matching {
    it.name.startsWith("connected") && it.name.endsWith("AndroidTest")
}.configureEach {
    val variant = name.removePrefix("connected").removeSuffix("AndroidTest")
    dependsOn(":app:install$variant")
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.junit)
    implementation(libs.androidx.uiautomator)
}
