package io.github.manuelrtsch.sidetrack.app

import io.github.manuelrtsch.sidetrack.R
import io.github.manuelrtsch.sidetrack.core.UiText
import io.github.manuelrtsch.sidetrack.core.account
import io.github.manuelrtsch.sidetrack.core.library
import io.github.manuelrtsch.sidetrack.core.playback
import io.github.manuelrtsch.sidetrack.core.search
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure

/**
 * The one line the user sees when a service call fails.
 *
 * It lives outside the ViewModel because every path that talks to a service needs it — library
 * paging, search, radio, saves and playback — and none of them should phrase a failure their own
 * way.
 *
 * Catalog and playback share the mapping except where the words would be wrong: a page that could
 * not be read has nothing to do with the transport's readiness, so [catalogNotice] does not say
 * "playback" for [ServiceFailure.NotConnected].
 */
internal fun catalogNotice(error: Exception, online: Boolean): UiText =
    message(error, online, playback = false)

internal fun playbackNotice(error: Exception, online: Boolean): UiText =
    message(error, online, playback = true)

private fun message(error: Exception, online: Boolean, playback: Boolean): UiText =
    when ((error as? ServiceException)?.failure) {
        ServiceFailure.Unavailable ->
            UiText.of(
                if (playback) {
                    R.string.service_unavailable_playback
                } else {
                    R.string.service_unavailable_catalog
                }
            )

        ServiceFailure.NotConnected ->
            UiText.of(
                when {
                    playback -> R.string.service_not_ready
                    !online -> R.string.service_no_connection
                    else -> R.string.service_not_connected
                }
            )

        // The form that asked for the account is still on screen, so this names the fields it got
        // wrong instead of sending the user to look for a session that never expired.
        ServiceFailure.InvalidCredentials -> UiText.of(R.string.service_wrong_credentials)

        ServiceFailure.AuthenticationExpired -> UiText.of(R.string.service_session_expired)

        ServiceFailure.Network ->
            UiText.of(if (!online) R.string.service_no_connection else R.string.service_unreachable)

        // A 429 is a fact about a request that already made a round trip, and the notice is phrased
        // later, when the route may be gone. An offline phone is not throttled, it is offline: the
        // throttle was true of the connection that died, not of this one.
        ServiceFailure.RateLimited ->
            UiText.of(
                if (!online) R.string.service_no_connection else R.string.service_rate_limited
            )

        ServiceFailure.TrackUnavailable -> UiText.of(R.string.service_track_unavailable)

        ServiceFailure.NotAllowed -> UiText.of(R.string.service_not_allowed)

        // Keep the status subtitle to one line; the full exception is already logged by callers.
        ServiceFailure.Unknown, null -> UiText.of(R.string.service_unknown)
    }
