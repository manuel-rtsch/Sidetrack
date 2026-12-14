package io.github.manuelrtsch.sidetrack.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import io.github.manuelrtsch.sidetrack.ui.SETTLE_MS
import kotlinx.coroutines.delay

/**
 * Fetches [onPrefetch] once a row has held focus for [SETTLE_MS]: a held D-pad's repeats are
 * faster than that, so scrubbing the list never fires a prefetch.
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
        delay(SETTLE_MS.toLong())
        latest()
    }
    return onFocusChanged { focused = it.hasFocus }
}
