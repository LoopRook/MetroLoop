/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the artwork expand state machine of Immersive Player Mode.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

/** After a pause the art stays expanded this long, so a quick pause and resume does not flap. */
const val ARTWORK_PAUSE_COLLAPSE_DEBOUNCE_MS = 280L

/** Idle time before a collapsed player expands again. */
const val AUTO_EXPAND_DELAY_MS = 4000L

/**
 * What a change of playback state does to the expanded flag: true expands, false collapses, null leaves it.
 *
 * Canvas mode (an animated cover is showing) and the lyrics view own the artwork, so playback never touches the flag
 * there. With Immersive off the art is never expanded. A buffering player keeps the current state.
 */
internal fun resolveArtworkExpansionOnPlaybackChange(
    playing: Boolean,
    buffering: Boolean,
    immersive: Boolean,
    canvasMode: Boolean,
    lyricsOpen: Boolean,
): Boolean? =
    when {
        canvasMode || lyricsOpen -> null
        !immersive -> false
        playing -> true
        buffering -> null
        else -> false
    }

/** Expanding is immediate. Collapsing after a pause waits [ARTWORK_PAUSE_COLLAPSE_DEBOUNCE_MS]; switching Immersive off does not wait. */
internal fun artworkExpansionDelayMs(
    target: Boolean,
    immersive: Boolean,
): Long = if (!target && immersive) ARTWORK_PAUSE_COLLAPSE_DEBOUNCE_MS else 0L

/** A new song expands the art when it plays, unless the lyrics are open (then the flag is left alone). */
internal fun artworkExpansionOnSongChange(
    playing: Boolean,
    immersive: Boolean,
    lyricsOpen: Boolean,
    current: Boolean,
): Boolean = if (lyricsOpen) current else playing && immersive

/** A tap on the artwork flips the flag. Null while the lyrics are open. */
internal fun artworkExpansionOnTap(
    expanded: Boolean,
    lyricsOpen: Boolean,
): Boolean? = if (lyricsOpen) null else !expanded

internal fun autoExpandDelayMs(): Long = AUTO_EXPAND_DELAY_MS

/**
 * Whether the idle timer is armed. It restarts on every interaction and song change, so only its conditions matter here.
 * As in the app it was measured from, it does not look at "playing": a paused, idle player expands again too.
 *
 * It never runs while a moving cover is shown ([movingCover], see [movingCoverShown]): the animation owns the artwork,
 * so the idle timer must not expand a poster over it. (The original's 5 s canvas-mode timer is dropped with that rule.)
 * [overlayOpen] covers every sheet and editor in front of the player, the queue included.
 */
internal fun autoExpandTimerRuns(
    playerVisible: Boolean,
    lyricsOpen: Boolean,
    overlayOpen: Boolean,
    crossfading: Boolean,
    expanded: Boolean,
    immersive: Boolean,
    movingCover: Boolean,
): Boolean = playerVisible && !lyricsOpen && !overlayOpen && !crossfading && !expanded && immersive && !movingCover

/**
 * Whether a pending expand or collapse (waiting out the pause debounce) still writes the flag. A tap while it waited
 * wins: the user has already decided, so the late collapse must not undo it.
 */
internal fun shouldApplyPendingExpansion(
    target: Boolean,
    current: Boolean,
    tapsWhenScheduled: Int,
    tapsNow: Int,
): Boolean = tapsWhenScheduled == tapsNow && current != target

/**
 * What the player treats as "an animated cover is showing" (the original's canvas mode): the song on screen draws a
 * canvas or animated cover, the playing song has one (so the incoming one does not flash a poster), or the change
 * involves one on either side and Metrolist's own cover fade is still running ([changeInvolvesMovingCover]).
 * One predicate, used by the expand state machine, the idle timer, the transition slot, the top bar and the artwork layer.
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
 * Whether the status bar is hidden. Lyrics never hide it; canvas mode hides it with the controls; otherwise it hides
 * while the art is expanded and Immersive is on. [derivedExpanded] is the sheet-derived "expanded" input of the
 * original rule; this app passes false and relies on the artwork flag.
 */
internal fun shouldHideStatusBar(
    canvasMode: Boolean,
    controlsHidden: Boolean,
    derivedExpanded: Boolean,
    artworkExpanded: Boolean,
    lyricsOpen: Boolean,
    immersivePref: Boolean,
): Boolean =
    when {
        lyricsOpen -> false
        canvasMode -> controlsHidden
        else -> (derivedExpanded || artworkExpanded) && immersivePref
    }
