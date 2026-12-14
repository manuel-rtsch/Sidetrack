package io.github.manuelrtsch.sidetrack.core

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.manuelrtsch.sidetrack.app.with

/**
 * One piece of user-facing copy, kept as a resource reference until the moment it is drawn.
 *
 * View models and controllers do not own a [Resources] object, so they cannot resolve a string
 * themselves. They carry [UiText] instead: a state change names the string and its arguments, and
 * the composable or notification that renders it resolves against the locale the process is in.
 * That also means a locale change does not leave stale translations in state.
 *
 * Content (a track title, an artist name, a server's own playlist owner) is not [UiText]. It is
 * data from the service and travels as a [String].
 */
sealed interface UiText {

    /** A resource with no format arguments. */
    data class Plain(@param:StringRes val id: Int) : UiText

    /** A resource whose format arguments are resolved with [Resources.getString]. */
    data class Formatted(@param:StringRes val id: Int, val args: List<Any>) : UiText

    /**
     * A quantity resource. [quantity] selects the plural form and is also passed as the first
     * format argument, which is the Android convention for `%1$d` inside a plural.
     */
    data class Quantity(
        @param:PluralsRes val id: Int,
        val quantity: Int,
        val args: List<Any> = emptyList()
    ) : UiText

    companion object {

        /** A string resource, with format arguments when there are any. */
        fun of(@StringRes id: Int, vararg args: Any): UiText =
            if (args.isEmpty()) Plain(id) else Formatted(id, args.toList())

        /** A plural resource; [quantity] picks the form and fills `%1$d`. */
        fun quantity(@PluralsRes id: Int, quantity: Int, vararg args: Any): UiText =
            Quantity(id, quantity, args.toList())
    }
}

/** Resolves copy outside composition: notifications, services, and tests. */
fun UiText.resolve(resources: Resources): String = when (this) {
    is UiText.Plain -> resources.getString(id)

    is UiText.Formatted -> resources.getString(
        id,
        *args.map {
            it.resolveIn(resources)
        }.toTypedArray()
    )

    is UiText.Quantity -> resources.getQuantityString(
        id,
        quantity,
        quantity,
        *args.map {
            it.resolveIn(resources)
        }.toTypedArray()
    )
}

/** Resolves copy in composition, so it follows configuration and locale changes. */
@Composable
fun UiText.asString(): String = when (this) {
    is UiText.Plain -> stringResource(id)

    is UiText.Formatted -> stringResource(id, *args.map { it.resolveComposed() }.toTypedArray())

    is UiText.Quantity -> pluralStringResource(
        id,
        quantity,
        quantity,
        *args.map {
            it.resolveComposed()
        }.toTypedArray()
    )
}

private fun Any.resolveIn(resources: Resources): Any =
    if (this is UiText) resolve(resources) else this

@Composable
private fun Any.resolveComposed(): Any = if (this is UiText) asString() else this
