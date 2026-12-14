package io.github.manuelrtsch.sidetrack.core

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import hrln.interactive.sidekit.design.components.SidekitCard
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.components.SidekitTextField
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.design.theme.drawFocusRing
import io.github.manuelrtsch.sidetrack.app.say
import io.github.manuelrtsch.sidetrack.ui.FOCUS_ANIM_MS

/**
 * The list rows' focus feedback for a field card: a white ring and a slight lift while the field
 * inside has focus. Up / Down are the field's own: Sidekit leaves a one-line field on Down to its
 * typing strip and on Up to the previous control, so the card must not intercept them first.
 */
@Composable
private fun Modifier.fieldFocus(): Modifier {
    var focused by remember { mutableStateOf(false) }
    val ring by animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(FOCUS_ANIM_MS),
        label = "fieldFocusRing"
    )
    return this
        .onFocusChanged { focused = it.hasFocus }
        .drawWithContent {
            drawContent()
            if (ring > 0f) drawFocusRing(ring)
        }
}

/**
 * A labelled one-line Sidekit field in an item card, the boxed form used across Sidekit's apps.
 * The label sits inside the card so the placeholder can carry an example (the demo credentials)
 * without having to say what the field is for.
 */
@Composable
internal fun FormField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String?,
    modifier: Modifier = Modifier,
    fieldDescription: String? = null,
    focusOnKeypad: Boolean = false,
    autoFocus: Boolean = false,
    startTypingOnFocus: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    autoCorrectEnabled: Boolean? = null,
    masked: Boolean = false,
    imeAction: ImeAction = ImeAction.Done,
    onNext: (() -> Unit)? = null,
    onDone: (() -> Unit)? = null,
    contentType: ContentType? = null,
    maxLength: Int? = null
) {
    SidekitCard(
        modifier.fillMaxWidth()
            // A caption and one line of text do not need the full item height. The compact row token
            // keeps the field a touch target without spending a third of the screen on it.
            .heightIn(min = SidekitTheme.spacing.compactRowHeight)
            .fieldFocus(),
        contentPadding = PaddingValues(
            horizontal = SidekitTheme.spacing.itemPadding,
            vertical = SidekitTheme.spacing.itemContentGap
        )
    ) {
        Column(Modifier.fillMaxWidth().align(Alignment.CenterStart)) {
            SidekitText(
                label,
                style = SidekitTheme.typography.caption,
                color = SidekitTheme.colors.surfaceA6,
                maxLines = 1
            )
            SidekitTextField(
                value,
                { typed -> onValueChange(if (maxLength != null) typed.take(maxLength) else typed) },
                Modifier.fillMaxWidth()
                    .then(
                        if (fieldDescription !=
                            null
                        ) {
                            Modifier.semantics { contentDescription = fieldDescription }
                        } else {
                            Modifier
                        }
                    ),
                placeholder = placeholder,
                label = label,
                focusOnKeypad = focusOnKeypad,
                singleLine = true,
                autoFocus = autoFocus,
                startTypingOnFocus = startTypingOnFocus,
                keyboardType = keyboardType,
                autoCorrectEnabled = autoCorrectEnabled,
                masked = masked,
                imeAction = imeAction,
                onNext = onNext,
                onDone = onDone,
                contentType = contentType
            )
        }
    }
}
