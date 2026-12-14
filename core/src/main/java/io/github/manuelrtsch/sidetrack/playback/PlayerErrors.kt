package io.github.manuelrtsch.sidetrack.playback

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.HttpDataSource

/**
 * Whether a player error describes a connection that may work again rather than an item the
 * service will not play.
 *
 * The distinction is the difference between losing a track and losing the queue. A refused item —
 * region, removal, a format this device cannot decode — is the queue's business: the owner moves
 * on. A fetch that timed out, a connection that dropped or a server that answered 503 says nothing
 * about the item, and skipping it walks the user's queue for a reason no skip can fix. Those
 * answer `true`, and the owner keeps its place.
 *
 * Anything unrecognised answers `false`, which is the behaviour that existed before the
 * distinction: a player error the classifier does not know is treated as a refusal. Guessing
 * "transient" on an unknown error would leave the queue stuck on an item that never plays.
 */
fun Throwable.isTransientPlaybackFailure(): Boolean {
    val playback = this as? PlaybackException ?: return false
    return when (playback.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_TIMEOUT -> true

        // A status code is both: 403 on an expired signed URL and 404 on a deleted track are
        // refusals, while 5xx and 429 are a server asking to be tried again.
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> {
            val code =
                (playback.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
            code != null && (code >= 500 || code == 429)
        }

        else -> false
    }
}
