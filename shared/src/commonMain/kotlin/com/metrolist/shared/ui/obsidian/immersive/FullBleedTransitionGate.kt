/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change transition on the full-bleed artwork.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import com.metrolist.shared.ui.obsidian.SongTransitionKind
import com.metrolist.shared.ui.obsidian.transition.playsOnSwipe

/**
 * True while the portrait full-bleed artwork layer (Metrolist's FULLSCREEN thumbnail style, and the Immersive
 * expanded art that reuses it) draws a still cover that the song-change transition can take over.
 *
 * Every term mirrors a branch of `FullscreenThumbnailBackground`: landscape has its own layout, an animated
 * cover or a tall canvas replaces the static bleed, and the video surface and the lyrics view hide the layer.
 * Video and canvas covers keep Metrolist's own cover cross-fade (spec 5.2).
 */
internal fun fullBleedTransitionSlotAvailable(
    usesFullBleedArtwork: Boolean,
    hasArtwork: Boolean,
    isLandscape: Boolean,
    lyricsVisible: Boolean,
    showVideoSurface: Boolean,
    animatedCoverPresent: Boolean,
    usesCanvasThumbnail: Boolean,
    canvasTall: Boolean,
): Boolean =
    usesFullBleedArtwork &&
        hasArtwork &&
        !isLandscape &&
        !lyricsVisible &&
        !showVideoSurface &&
        !animatedCoverPresent &&
        !usesCanvasThumbnail &&
        !canvasTall

/**
 * What the swipe gate asks: does the transition draw the artwork under the swipe box right now, in the compact
 * card or in the full-bleed layer? The slide stays on whenever the answer is no.
 */
internal fun artworkTransitionHostsArtwork(
    compactSlot: Boolean,
    fullBleedSlot: Boolean,
    hasArtwork: Boolean,
    transitionEnabled: Boolean,
): Boolean = (compactSlot || fullBleedSlot) && hasArtwork && transitionEnabled

/**
 * Whether Classic or Sketch Wave plays on a change in the full-bleed layer. Every change plays, swipes included
 * (owner's revised Q1). METROLIST renders Metrolist's own cross-fade and NONE (motion off) swaps instantly.
 */
internal fun fullBleedTransitionRuns(
    transition: SongTransitionKind,
    slotAvailable: Boolean,
    enabled: Boolean,
): Boolean = slotAvailable && enabled && transition.playsOnSwipe()

/** A contrast value to hand to the player, or none to keep what it has. */
internal class ContrastForward<C : Any>(
    val contrast: C?,
)

/**
 * Keeps the title colours on the art that is actually on screen while the song-change transition runs.
 *
 * Both panes of the transition report their own contrast. Only the pane that is visible may drive the colours:
 * the incoming cover's contrast is held until it is revealed (about 1.2 s into a Sketch Wave session), so the
 * text does not flip at the start of the change. [held] is the contrast of the art on screen, so a new song
 * can be handed the previous colours while its own art is still hidden.
 */
internal class FullBleedContrastGate<C : Any> {
    private val known = LinkedHashMap<String, C?>()
    private var visible: String? = null

    /** The contrast of the art on screen, as last forwarded. */
    var held: C? = null
        private set

    /** A pane reported [contrast] for [url]. Returns what to forward, or null when it is not on screen. */
    fun report(
        url: String,
        contrast: C?,
    ): ContrastForward<C>? {
        known.remove(url)
        known[url] = contrast
        if (known.size > KNOWN_LIMIT) known.remove(known.keys.first())
        if (url != visible) return null
        held = contrast
        return ContrastForward(contrast)
    }

    /** The art on screen is now [url]. Returns the contrast already known for it, if any. */
    fun show(url: String?): ContrastForward<C>? {
        visible = url
        val contrast = url?.let { known[it] } ?: return null
        held = contrast
        return ContrastForward(contrast)
    }

    private companion object {
        const val KNOWN_LIMIT = 4
    }
}
