package io.github.manuelrtsch.sidetrack

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import hrln.interactive.sidekit.design.components.SidekitTextField
import hrln.interactive.sidekit.design.components.rememberT9Active
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.input.LocalKeypad
import hrln.interactive.sidekit.design.theme.SidekitTheme

/**
 * The search landing field: the box that holds the query, decides whether it takes the keyboard,
 * and submits from the Search action, the IME's Done and the letterless keypads.
 *
 * The field's policy lives here too, next to the widget that reads it: what a too-short term says,
 * when the field takes the keyboard on entry, and which keys submit. The screen stays the draft's
 * owner — the body below reads and clears the same field state.
 */
@Composable
internal fun SearchFieldHeader(
    field: TextFieldState,
    typed: String,
    query: String,
    submit: () -> Unit,
    focusDismissed: Boolean,
    onDismissFocus: () -> Unit,
    onRestoreFocus: () -> Unit
) {
    val resources = LocalContext.current.resources
    val keypad = LocalKeypad.current
    // A too-short term is told to the field: the hint that would explain it is what the IME covers.
    val tooShort = searchFieldStateDescription(typed)
    // Spelled out only once the placeholder is gone: the empty field's placeholder already reads as
    // "Search", and labelling it too made TalkBack say the word twice.
    val fieldLabel = if (typed.isEmpty()) null else resources.getString(R.string.action_search)
    val searchFocus = remember { FocusRequester() }
    // Only a term to refine or a keypad that types takes the keyboard; a dismissal lasts the visit,
    // so clearing the history never reopens it over the Undo that was just offered.
    val keypadTypes = rememberT9Active()
    val autoFocus = searchFieldAutoFocus(query, keypadTypes, focusDismissed)
    Box(
        Modifier.fillMaxWidth().height(SidekitTheme.spacing.headerHeight)
            .padding(
                horizontal = SidekitTheme.spacing.itemPadding
            ).padding(top = SidekitTheme.spacing.headerPaddingTop)
    ) {
        SidekitTextField(
            field,
            Modifier.fillMaxWidth().semantics {
                if (fieldLabel != null) contentDescription = fieldLabel
                if (tooShort != null) stateDescription = tooShort.resolve(resources)
            }
                // Coming back to the field asks for the keyboard; leaving it puts it away.
                .onFocusChanged { focus ->
                    if (focus.hasFocus) {
                        onRestoreFocus()
                    } else if (typed.isNotEmpty()) {
                        onDismissFocus()
                    }
                }
                .onPreviewKeyEvent { event ->
                    // The typing keypads own Enter: their OK takes the suggestion and submits.
                    if (event.type != KeyEventType.KeyDown ||
                        event.nativeKeyEvent.repeatCount != 0
                    ) {
                        false
                    } else if (isSearchSubmitKey(event.key, keypad?.module)) {
                        submit()
                        true
                    } else {
                        false
                    }
                },
            textStyle = SidekitTheme.typography.title,
            placeholder = resources.getString(R.string.action_search),
            // This screen already gives the keyboard the whole page and keeps the category
            // row; let it own that layout instead of stacking the keyboard focus bar on it.
            keyboardFocusBar = false,
            focusRequester = searchFocus,
            // Only while focused: after Up / Down the keypad navigates the page, so typing
            // must not take focus back.
            focusOnKeypad = false,
            singleLine = true,
            // Decided above; see searchFieldAutoFocus for why history wins on an empty field.
            autoFocus = autoFocus,
            onDone = submit
        )
    }
}

/**
 * What the field says about a term that is not searchable yet, or null when it is. The rule lives on
 * the field because the drawn hint is not read with the text, and is absent behind the keyboard.
 * Only while violated: an empty field keeps the placeholder's plain "Search".
 */
internal fun searchFieldStateDescription(typed: String): UiText? = if (typed.isNotBlank() &&
    typed.trim().length < 2
) {
    UiText.of(R.string.search_hint_too_short)
} else {
    null
}

/**
 * Whether the landing field takes the keyboard on entry: a term worth refining, or a keypad that
 * types. Everything else leaves the history readable, and a dismissal lasts the visit.
 */
internal fun searchFieldAutoFocus(
    query: String,
    keypadTypes: Boolean,
    dismissed: Boolean
): Boolean = !dismissed && (query.isNotEmpty() || keypadTypes)

/**
 * Keys that submit the field. T9 and QWERTY own Enter while they type, so only the letterless
 * keypads are handled here.
 */
internal fun isSearchSubmitKey(key: Key, module: KeypadModule?): Boolean {
    if (module?.typesOnKeypad == true) return false
    return when (key) {
        Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> true
        Key.ButtonA -> module == KeypadModule.GamePad
        Key.MediaPlayPause -> module == KeypadModule.Sundial
        else -> false
    }
}
