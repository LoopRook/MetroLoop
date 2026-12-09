/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change transition. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.transition

import com.metrolist.shared.ui.metroloop.SongTransitionKind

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
 * @param transitionHostsArtwork true only while [MetroLoopArtworkTransition] draws the artwork under the swipe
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

/**
 * The branch of the player that composes [MetroLoopArtworkTransition] (the compact thumbnail). The render
 * branch and the swipe gate both call this, so they cannot disagree. The caller adds its own check that the
 * song has artwork, because the branch smart-casts it.
 */
internal fun artworkTransitionSlotAvailable(
    showVideoSurface: Boolean,
    usesFullscreenThumbnail: Boolean,
    usesCanvasThumbnail: Boolean,
    artworkBesideTitle: Boolean,
    videoCollapsed: Boolean,
): Boolean = !showVideoSurface && !usesFullscreenThumbnail && !usesCanvasThumbnail && !artworkBesideTitle && !videoCollapsed

/** The transition's own `enabled`: sessions are off while the player content is hidden or lyrics are showing. */
internal fun artworkTransitionEnabled(
    contentActive: Boolean,
    lyricsVisible: Boolean,
): Boolean = contentActive && !lyricsVisible
