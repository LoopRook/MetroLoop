/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change transition. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.transition

import com.metrolist.shared.ui.obsidian.SongTransitionKind

/** What a horizontal swipe on the player artwork does. */
internal enum class SwipeArtworkMode {
    /** Swipe-to-change is off. */
    OFF,

    /** Metrolist's pane slide with neighbour artwork (Metrolist style, or motion off). */
    SLIDE,

    /** No slide and no neighbour panes: the swipe only changes the song and the song-change transition plays. */
    TRANSITION,
}

/**
 * Decides slide versus transition for a swipe.
 *
 * @param swipeEnabled swipe-to-change is on and allowed (setting, not TV, no touch exploration, not a guest).
 * @param transition the resolved song-change transition. NONE (motion off) keeps the slide, as Metrolist does today.
 * @param transitionHostsArtwork true only while [ObsidianArtworkTransition] draws the artwork under the swipe
 * box. The fullscreen, canvas, video and beside-title artwork and the lyrics view are not drawn by it,
 * so a swipe there keeps the slide.
 */
internal fun swipeArtworkMode(
    swipeEnabled: Boolean,
    transition: SongTransitionKind,
    transitionHostsArtwork: Boolean,
): SwipeArtworkMode =
    when {
        !swipeEnabled -> SwipeArtworkMode.OFF
        transitionHostsArtwork && transition.playsOnSwipe() -> SwipeArtworkMode.TRANSITION
        else -> SwipeArtworkMode.SLIDE
    }

/** CLASSIC and SKETCH_WAVE play on every track change, swipes included. */
internal fun SongTransitionKind.playsOnSwipe(): Boolean = this == SongTransitionKind.CLASSIC || this == SongTransitionKind.SKETCH_WAVE
