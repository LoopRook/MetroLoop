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

/** The same timer while an animated cover plays ("canvas mode"). */
const val AUTO_EXPAND_DELAY_CANVAS_MS = 5000L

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

internal fun autoExpandDelayMs(canvasMode: Boolean): Long = if (canvasMode) AUTO_EXPAND_DELAY_CANVAS_MS else AUTO_EXPAND_DELAY_MS

/**
 * Whether the idle timer is armed. It restarts on every interaction and song change, so only its conditions matter here.
 * As in the app it was measured from, it does not look at "playing": a paused, idle player expands again too.
 */
internal fun autoExpandTimerRuns(
    playerVisible: Boolean,
    lyricsOpen: Boolean,
    overlayOpen: Boolean,
    crossfading: Boolean,
    expanded: Boolean,
    immersive: Boolean,
): Boolean = playerVisible && !lyricsOpen && !overlayOpen && !crossfading && !expanded && immersive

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
