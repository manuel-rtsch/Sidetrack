package io.github.manuelrtsch.sidetrack.playback

/** A transient line about playback upkeep the UI should surface. */
enum class PlaybackNotice {
    /** A silent drain was detected and the player is being rebuilt. */
    Reconnecting,

    /** An audio setting could not be applied until playback goes silent. */
    ReconfigureDeferred,

    /** The native access point is unreachable and browsing has fallen back to the Web API. */
    BrowsingDegraded,

    /** Recovery gave up or is waiting for a network; playback is paused, not merely silent. */
    PlaybackStopped
}
