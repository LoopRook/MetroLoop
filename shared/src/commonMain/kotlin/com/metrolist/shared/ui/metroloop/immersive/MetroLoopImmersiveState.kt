/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Immersive Player Mode rules (art always full bleed, status bar).
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

/**
 * Whether the full-bleed art is shown. It is shown whenever Immersive applies (a portrait phone with the option on) and
 * the lyrics are not open. Nothing else changes it: pausing, buffering, a tap, an idle player and a moving cover all
 * leave the art full bleed (owner's round 4 decision; the card of the earlier rounds is gone).
 */
internal fun immersiveArtShown(
    immersive: Boolean,
    lyricsOpen: Boolean,
): Boolean = immersive && !lyricsOpen

/**
 * What the player treats as "an animated cover is showing" (the original's canvas mode): the song on screen draws a
 * canvas or animated cover, the playing song has one (so the incoming one does not flash a poster), or the change
 * involves one on either side and Metrolist's own cover fade is still running ([changeInvolvesMovingCover]).
 * One predicate, used by the transition slot, the swipe gate and the artwork layer.
 */
internal fun movingCoverShown(
    canvasThumbnailShown: Boolean,
    animatedCoverRendered: Boolean,
    displayedSongHasMovingCover: Boolean,
    playingSongHasMovingCover: Boolean,
    changeInvolvesMovingCover: Boolean,
): Boolean =
    canvasThumbnailShown ||
        animatedCoverRendered ||
        displayedSongHasMovingCover ||
        playingSongHasMovingCover ||
        changeInvolvesMovingCover

/**
 * Whether the status bar is hidden. It stays hidden while Immersive shows full-bleed art and comes back only for the lyrics
 * (the Immersive option decides, not Metrolist's own immersive setting).
 */
internal fun immersiveHidesStatusBar(
    immersive: Boolean,
    lyricsOpen: Boolean,
): Boolean = immersiveArtShown(immersive, lyricsOpen)

/**
 * How much of the still poster shows. While an animated cover is on screen it steps aside as the animation fades in
 * ([animationShown] 0 to 1). The moment the song on screen has no animated cover the video is gone, so the poster is fully
 * there at once and never fades in from nothing, which would show the background for the length of the fade.
 */
internal fun immersivePosterAlpha(
    animatedCoverOnScreen: Boolean,
    animationShown: Float,
): Float = if (animatedCoverOnScreen) 1f - animationShown.coerceIn(0f, 1f) else 1f
