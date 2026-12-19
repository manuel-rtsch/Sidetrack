package io.github.manuelrtsch.sidetrack

/**
 * Runs [block] for its effect and swallows any [Throwable] where the caller cannot act on failure:
 * focus requests, cleanup and fire-and-forget writes.
 *
 * Named so the discarded failure is a deliberate choice rather than a lost `runCatching` result.
 */
inline fun ignoreFailure(block: () -> Unit) {
    try {
        block()
    } catch (_: Throwable) {
        // Best-effort: the caller cannot act on the failure.
    }
}
