package io.github.manuelrtsch.sidetrack.app

import hrln.interactive.sidekit.design.action.NoticeKind
import io.github.manuelrtsch.sidetrack.core.UiText

/**
 * The transient bar message: the one line at the bottom of the screen that reports a failed save,
 * an unavailable track or a finished autoplay.
 *
 * It is its own collaborator because almost every feature reports something, and none of them
 * should need the ViewModel to say it.
 */
internal class Notifier(private val store: UiStateStore) {

    fun say(text: UiText, kind: NoticeKind = NoticeKind.Other) = store.update {
        it.copy(notice = text, noticeKind = kind)
    }

    /** Clears the message and answers whether there was one to clear. */
    fun dismiss(): Boolean {
        var had = false
        store.update {
            had = it.notice != null
            it.copy(notice = null)
        }
        return had
    }
}
