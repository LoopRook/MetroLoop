/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change transition on the full-bleed artwork.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

import com.metrolist.shared.ui.metroloop.SongTransitionKind
import com.metrolist.shared.ui.metroloop.transition.SwipeArtworkMode
import com.metrolist.shared.ui.metroloop.transition.playsOnSwipe

/**
 * True while the portrait full-bleed artwork layer (Metrolist's FULLSCREEN thumbnail style, and the Immersive
 * expanded art that reuses it) draws a still cover that the song-change transition can take over.
 *
 * Every term mirrors a branch of `FullscreenThumbnailBackground`: landscape has its own layout, an animated
 * cover or a tall canvas replaces the static bleed, and the video surface and the lyrics view hide the layer.
 * Video and canvas covers keep Metrolist's own cover cross-fade (spec 5.2). The displayed song lags the playing one
 * while a new cover loads, so the terms above describe the song on screen; [changeInvolvesVideoCover] is decided from
 * the playing, incoming and outgoing songs (see [VideoCoverChange]) and closes the slot for the whole change.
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
    changeInvolvesVideoCover: Boolean,
): Boolean =
    usesFullBleedArtwork &&
        hasArtwork &&
        !isLandscape &&
        !lyricsVisible &&
        !showVideoSurface &&
        !animatedCoverPresent &&
        !usesCanvasThumbnail &&
        !canvasTall &&
        !changeInvolvesVideoCover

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

/**
 * Whether the pane for [paneUrl] reads the contrast under the title. The pane on screen ([visibleUrl]) and the pane for
 * the current song ([songUrl], the incoming one, measured while it is hidden so its colours are ready at the reveal) do;
 * an outgoing pane that has been replaced is hidden and has nothing left to report.
 */
internal fun fullBleedPaneMeasuresContrast(
    paneUrl: String,
    songUrl: String,
    visibleUrl: String?,
): Boolean = paneUrl == songUrl || paneUrl == visibleUrl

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

/**
 * Whether the current song change involves an animated or canvas cover on either side, decided from the playing songs
 * and not from the song on screen (which lags the playing one while a cover loads, spec 5.2 item 3).
 *
 * - still to still: the transition runs.
 * - still to video: the slot is closed from the first composition of the change, so no Sketch is started and then aborted.
 * - video to still: the slot stays closed through Metrolist's own cover cross-fade ([VIDEO_COVER_FADE_HOLD_MS]), so the
 *   host does not replace that fade with a cut when the displayed song flips.
 * - video to video: Metrolist's cross-fade, as before.
 */
internal data class VideoCoverChange(
    val songKey: String? = null,
    val songHasVideo: Boolean = false,
    val involvesVideo: Boolean = false,
    val generation: Int = 0,
)

/** Metrolist's cover cross-fade is 500 ms; the hold outlasts it so the host never mounts in the middle of it. */
internal const val VIDEO_COVER_FADE_HOLD_MS = 650L

/** The most the hold waits for the new cover to be shown: a cover that never loads must not close the slot for good. */
internal const val VIDEO_COVER_HOLD_MAX_WAIT_MS = 2500L

/**
 * How long until the hold of a video to still change is released. Once the player shows the playing song it is
 * [VIDEO_COVER_FADE_HOLD_MS]; until then it waits at most [VIDEO_COVER_HOLD_MAX_WAIT_MS] from the change, then the same
 * hold, so a cover that never loads still releases.
 */
internal fun videoCoverHoldDelayMs(
    displayedIsPlaying: Boolean,
    msSinceChange: Long,
): Long =
    if (displayedIsPlaying) {
        VIDEO_COVER_FADE_HOLD_MS
    } else {
        (VIDEO_COVER_HOLD_MAX_WAIT_MS - msSinceChange).coerceAtLeast(0L) + VIDEO_COVER_FADE_HOLD_MS
    }

/**
 * Whether the T8 card's own `MetroLoopArtworkTransition` runs a session. With Immersive the card is never seen: the
 * full-bleed layer is the only artwork host and runs the one transition, so the card never does.
 */
internal fun immersiveCardTransitionActive(immersiveCapable: Boolean): Boolean = !immersiveCapable

/**
 * The compact slot as the swipe gate counts it. With Immersive the card hosts nothing, so it never counts as hosting a
 * transition; the full-bleed slot does that for a still cover.
 */
internal fun swipeCompactSlot(
    artworkTransitionSlot: Boolean,
    immersiveCapable: Boolean,
): Boolean = artworkTransitionSlot && !immersiveCapable

/**
 * Whether the swipe pans neighbour panes. Never with Immersive: the art is the full-bleed layer, outside the swipe box, so a
 * slide would only drag a floating square over static art. A swipe there changes the song at once, and the layer cross-fades
 * (or runs the transition for a still cover). Without Immersive: the slide stays except where the transition replaces it.
 */
internal fun artworkSlideEnabled(
    mode: SwipeArtworkMode,
    immersiveCapable: Boolean,
): Boolean = mode != SwipeArtworkMode.TRANSITION && !immersiveCapable

/**
 * Whether the full-bleed layer (Metrolist's FULLSCREEN style, or Immersive's expanded art) is the artwork layer at all.
 * Both run the same song-change rules, so the slot and the video/still rules are decided once for either.
 */
internal fun fullBleedLayerPresent(
    usesFullscreenThumbnail: Boolean,
    immersiveCapable: Boolean,
): Boolean = usesFullscreenThumbnail || immersiveCapable

/**
 * The next [VideoCoverChange] for the playing song [songKey] whose cover has video when [hasVideo]. A change of song
 * involves video when the outgoing or the incoming song has it. The result stays set until the song on screen is the
 * playing one, its cross-fade is over and it has no video itself ([holdElapsed]); a new change starts a new generation.
 * Pure: the caller decides when [holdElapsed] is true (a delay of [VIDEO_COVER_FADE_HOLD_MS] once the song is displayed).
 */
internal fun nextVideoCoverChange(
    previous: VideoCoverChange,
    songKey: String?,
    hasVideo: Boolean,
    holdElapsed: Boolean,
): VideoCoverChange {
    if (songKey != previous.songKey) {
        val outgoingHadVideo = previous.songKey != null && previous.songHasVideo
        // A hold that has not run out yet is carried to the next song: Metrolist's fade is still on screen.
        val involves = outgoingHadVideo || hasVideo || previous.involvesVideo
        return VideoCoverChange(songKey, hasVideo, involves, previous.generation + 1)
    }
    val involves =
        when {
            hasVideo -> true
            holdElapsed -> false
            else -> previous.involvesVideo
        }
    if (hasVideo == previous.songHasVideo && involves == previous.involvesVideo) return previous
    return previous.copy(songHasVideo = hasVideo, involvesVideo = involves)
}
