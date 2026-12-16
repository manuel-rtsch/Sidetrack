package io.github.manuelrtsch.sidetrack.core

import hrln.interactive.sidekit.design.action.ActionTone
import hrln.interactive.sidekit.design.action.SideAction
import hrln.interactive.sidekit.design.icons.SidekitIcon

/* Undo's window and bar primitives come from Sidekit; this app's prompts live in PromptBars.kt. */

/**
 * The app's one destructive verb, so every screen's Delete looks and reads the same. [description]
 * is optional and says where the verb goes when the label alone would not: clearing a queue and
 * clearing a history both read "Clear", and the spoken form tells them apart.
 */
fun SideAction.Companion.delete(
    key: String,
    label: String,
    description: String? = null,
    onClick: () -> Unit
) = SideAction(
    key,
    label,
    SidekitIcon.DeleteForever,
    tone = ActionTone.Destructive,
    contentDescription = description,
    onClick = onClick
)

fun SideAction.Companion.cancel(key: String, label: String, onClick: () -> Unit) =
    SideAction(key, label, tone = ActionTone.Muted, onClick = onClick)
