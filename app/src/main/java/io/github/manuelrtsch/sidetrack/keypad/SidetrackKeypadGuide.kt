package io.github.manuelrtsch.sidetrack.keypad

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import hrln.interactive.sidekit.design.components.SidekitText
import hrln.interactive.sidekit.design.input.KeypadModule
import hrln.interactive.sidekit.design.theme.SidekitTheme
import hrln.interactive.sidekit.sdk.settings.KeypadGuide
import io.github.manuelrtsch.sidetrack.R

/**
 * The key reference and, when a custom mapping replaces the printed labels, the line that says so.
 *
 * The first-run guide and Settings' keyboard page both append exactly these items, so the
 * reference is written once and the caveat cannot drift between the two. Each caller keeps its own
 * framing - the setup step's progress badge and intro, the settings row's Show/Hide toggle - and
 * only [noteStyle] differs, so every page keeps the type scale it already uses.
 */
internal fun LazyListScope.keypadGuideItems(
    module: KeypadModule,
    customMapping: Boolean,
    noteStyle: TextStyle
) {
    if (customMapping) {
        item(key = "guideCustom") {
            SidekitText(
                LocalContext.current.resources.getString(R.string.onboarding_guide_custom),
                Modifier.padding(horizontal = 18.dp),
                style = noteStyle,
                color = SidekitTheme.colors.surfaceA6,
                maxLines = 2
            )
        }
    }
    item(key = "guide") { KeypadGuide(module) }
}
