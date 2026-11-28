plugins {
    alias(libs.plugins.android.library)
}

// `*IntegrationTest` classes talk to the live YouTube InnerTube endpoints; opt in with
// -PsidetrackIntegration, exactly like the other providers' live-server suites.
val runIntegrationTests = providers.gradleProperty("sidetrackIntegration").isPresent

android {
    namespace = "io.github.manuelrtsch.sidetrack.youtubemusic"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    defaultConfig {
        minSdk = 28
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            isReturnDefaultValues = true
            all {
                if (!runIntegrationTests) it.filter.excludeTestsMatching("*IntegrationTest")
            }
        }
    }
}

dependencies {
    api(project(":core"))
    implementation(libs.innertubex)
    // InnerTubeX ships no HTTP engine and installs no content negotiation: the host owns the
    // client, which is what lets it reuse one connection pool for browse, player and media.
    implementation(libs.ktor.client.okhttp)
    implementation(libs.ktor.client.content.negotiation)
    implementation(libs.ktor.serialization.kotlinx.json)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.core.ktx)

    testImplementation(libs.junit)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.kotlinx.coroutines.test)
}
