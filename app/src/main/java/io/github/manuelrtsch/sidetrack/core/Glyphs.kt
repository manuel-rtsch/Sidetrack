package io.github.manuelrtsch.sidetrack.core

import hrln.interactive.sidekit.design.icons.SidekitIcon

/**
 * The two membership vocabularies, named once so a call site cannot pick the other one by accident.
 *
 * The heart is *Liked Songs* — a track added to the one list every service has. The bookmark is the
 * user's library object: an album, playlist or show saved as a thing. They look alike in a 40 dp
 * tile and are easy to swap while editing a screen, so every site reads one of these instead of a
 * literal: Now Playing's Save, the Save-to page's tile, both row actions and the library filter on
 * one side; the collection pages, the podcast page and the collection row action on the other.
 */
internal val likeGlyph: SidekitIcon = SidekitIcon.Favorite

/** The heart in its two styles: outlined for the action, filled for the active state mark. */

internal fun likedGlyph(saved: Boolean): SidekitIcon =
    if (saved) SidekitIcon.FavoriteFill else SidekitIcon.Favorite

/** The library glyph: filled once the collection is saved, outlined while it is not. */
internal fun savedCollectionGlyph(saved: Boolean): SidekitIcon =
    if (saved) SidekitIcon.BookmarkFill else SidekitIcon.Bookmark

/** The artist glyph: filled while followed, outlined otherwise. */
internal fun followGlyph(followed: Boolean): SidekitIcon =
    if (followed) SidekitIcon.ArtistFill else SidekitIcon.Artist
