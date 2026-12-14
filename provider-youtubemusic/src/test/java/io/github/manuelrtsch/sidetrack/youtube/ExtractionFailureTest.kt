package io.github.manuelrtsch.sidetrack.youtube

import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.StreamResolveException.Reason
import io.github.manuelrtsch.sidetrack.data.ServiceFailure
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What an extraction refusal becomes in the app's vocabulary.
 *
 * `StreamResolveException` is an `IllegalStateException`, so before this mapping it fell through the
 * catalog's `catch` into `ServiceFailure.Network` — an age-gated track that is retried forever and
 * reported as a connection problem. The reasons are the library's own list, and the split is one
 * question: did this attempt fail, or is the track unplayable?
 */
class ExtractionFailureTest {

    @Test
    fun `a network reason is the only retryable one`() {
        val failure = failure(Reason.NETWORK, "connect timed out")

        assertEquals(ServiceFailure.Network, failure.failure)
        assertEquals("NETWORK: connect timed out", failure.message)
    }

    @Test
    fun `every other reason is a fact about the track`() {
        val reasons = Reason.entries - Reason.NETWORK

        reasons.forEach { reason ->
            assertEquals("$reason", ServiceFailure.TrackUnavailable, failure(reason, "no").failure)
        }
    }

    @Test
    fun `the reason travels as the diagnostic, and a silent one still names itself`() {
        assertEquals(
            "AGE_RESTRICTED: confirm your age",
            failure(Reason.AGE_RESTRICTED, "confirm your age").message
        )
        assertEquals("UNAVAILABLE", failure(Reason.UNAVAILABLE, "").message)
    }

    private fun failure(reason: Reason, message: String) =
        StreamResolveException(reason, message).toServiceFailure()
}
