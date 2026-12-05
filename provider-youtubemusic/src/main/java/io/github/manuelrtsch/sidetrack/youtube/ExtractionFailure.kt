package io.github.manuelrtsch.sidetrack.youtube

import com.metrolist.innertubex.extraction.StreamResolveException
import io.github.manuelrtsch.sidetrack.data.ServiceException
import io.github.manuelrtsch.sidetrack.data.ServiceFailure

/**
 * An extraction that refused, in the app's vocabulary.
 *
 * InnerTubeX answers a track it cannot play by throwing rather than by returning null, and its
 * `StreamResolveException` is an `IllegalStateException`. Left alone it reaches the catalog's generic
 * `catch` and is reported as [ServiceFailure.Network] — so an age-gated or withdrawn track tells the
 * user to check the connection, and the driver's retry gives it one more try it can never win.
 * Mapping the reason here, once, is what makes "a named refusal" true.
 *
 * [StreamResolveException.Reason.NETWORK] is the one retryable answer: the extractor never reached
 * YouTube, so the failure is about this attempt. Every other reason is a fact about the track —
 * withdrawn, age-gated, not a music video, unsupported, or no playable format chosen — and retrying
 * it changes nothing.
 */
internal fun StreamResolveException.toServiceFailure(): ServiceException {
    val name = reason.name
    val detail = message?.takeIf(String::isNotBlank)?.let { "$name: $it" } ?: name
    val failure = when (reason) {
        StreamResolveException.Reason.NETWORK -> ServiceFailure.Network
        else -> ServiceFailure.TrackUnavailable
    }
    return ServiceException(failure, detail, this)
}
