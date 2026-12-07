import kotlinx.kover.gradle.plugin.dsl.AggregationType
import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kover)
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
    testImplementation(libs.ktor.client.mock)
    testImplementation(testFixtures(project(":core")))
    testImplementation(libs.kotlinx.coroutines.test)
    // The session marker is written through org.json, which is a stub on a plain JVM.
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.junit)
}

// Coverage ratchet for this module's own tests. The catalog, the anonymous session, the renderer
// walk and the SABR proxy are tested against fakes, fixtures and a real loopback socket; what stays
// uncovered is InnerTubeX itself and the live endpoints, which no JVM test can exercise. Measured
// 78.6% line / 59.7% branch when the provider landed and 80.0% / 65.7% once SABR was served, so the
// floors are the newer numbers and only move up (docs/dev/testing.md).
//
// The module then drifted to 79.19% / 65.24% — under the floor — without a test changing: the
// search filter and the sign-in page expressions arrived uncovered, and both are pure mapping
// (`SearchFilterTest`). Measured 80.8% / 65.8% with them, so the floors stay where they are.
kover {
    reports {
        variant("debug") {
            verify {
                rule("line coverage") {
                    minBound(80)
                }
                rule("branch coverage") {
                    minBound(65, CoverageUnit.BRANCH, AggregationType.COVERED_PERCENTAGE)
                }
            }
        }
    }
}
