package io.github.manuelrtsch.sidetrack

/** One row of the Licences page: what Sidetrack ships, and under which licence. */
internal data class Licence(val software: String, val licence: String)

/**
 * Everything Sidetrack ships. The Sidekit fork and librespot come along with the app; the rest
 * are libraries it links against. Each entry is a box of its own on the Licences page.
 */
internal val licences = listOf(
    Licence("Sidetrack", "MIT"),
    Licence("Sidekit fork (Harlen Postill)", "MIT"),
    Licence("librespot", "MIT"),
    Licence("Jellyfin SDK for Kotlin", "LGPL-3.0"),
    Licence("AndroidX / Jetpack Compose", "Apache 2.0"),
    Licence("Kotlin", "Apache 2.0")
)
