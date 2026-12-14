package io.github.manuelrtsch.sidetrack.test

import io.github.manuelrtsch.sidetrack.MediaKey
import io.github.manuelrtsch.sidetrack.MediaType
import io.github.manuelrtsch.sidetrack.ServiceId

/** Test-only shorthand for a provider key; the production model has no provider-specific factory. */
fun MediaKey.Companion.spotify(type: MediaType, id: String): MediaKey =
    MediaKey(ServiceId.Spotify, type, id)
