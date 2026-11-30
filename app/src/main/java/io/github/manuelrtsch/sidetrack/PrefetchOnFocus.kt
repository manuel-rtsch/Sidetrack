package io.github.manuelrtsch.sidetrack

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay

/**
 * How long a row must hold focus before its detail page is fetched. Lighter than a key repeat:
 * sweeping the list cancels the wait as focus moves on, while reading a row and pressing Select
 * leaves enough time for the request to start, so the destination opens onto the cache.
 */
internal const val FOCUS_PREFETCH_DELAY_MS = 250L

/**
 * Fetches [onPrefetch] once a row has held focus for [FOCUS_PREFETCH_DELAY_MS].
 *
 * Keyed by [key] so a recycled lazy row does not inherit the previous item's wait. The callback is
 * read through [rememberUpdatedState] because the row's lambdas are rebuilt every recomposition.
 * `enabled` is checked inside the effect rather than around the composable calls: a list that
 * switches a row's type in place must keep the same slot structure.
 */
@Composable
internal fun Modifier.prefetchOnFocus(
    key: Any,
    enabled: Boolean,
    onPrefetch: () -> Unit
): Modifier {
    var focused by remember(key) { mutableStateOf(false) }
    val latest by rememberUpdatedState(onPrefetch)
    LaunchedEffect(key, enabled, focused) {
        if (!enabled || !focused) return@LaunchedEffect
        delay(FOCUS_PREFETCH_DELAY_MS)
        latest()
    }
    return onFocusChanged { focused = it.hasFocus }
}
