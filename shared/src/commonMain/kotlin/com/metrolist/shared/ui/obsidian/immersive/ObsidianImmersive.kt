/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Immersive Player Mode. Re-implemented from recorded parameters;
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

private const val EXPAND_DAMPING = 0.75f
private const val EXPAND_STIFFNESS = 200f
private const val LYRICS_TWEEN_MS = 260

/**
 * The expanded flag of the artwork, and its animated progress (0 = the square card, 1 = full bleed).
 * The flag follows playback, taps and an idle timer ([resolveArtworkExpansionOnPlaybackChange] and friends);
 * the progress follows the flag, except that lyrics and a playing animated cover pull it back to the card.
 */
@Stable
internal class ObsidianImmersive {
    /** The remembered choice. The lyrics view and canvas mode ignore it for geometry but do not change it. */
    var expanded by mutableStateOf(false)
        internal set

    internal var interactions by mutableIntStateOf(0)
        private set

    /** 0 = card, 1 = full bleed. Read it in draw and layer blocks only. */
    val progress = Animatable(0f)

    /** Any touch on the player: restarts the idle timer. */
    fun onInteraction() {
        interactions++
    }

    /** A tap on the artwork. */
    fun onTap(lyricsOpen: Boolean) {
        artworkExpansionOnTap(expanded, lyricsOpen)?.let { expanded = it }
        interactions++
    }
}

/**
 * @param immersive the Immersive option is on and the layout is a portrait phone.
 * @param playerVisible the player sheet is settled open. A closed player collapses, so it expands again on the next open.
 * @param overlayOpen a dialog or the queue is open, which pauses the idle timer.
 * @param crossfading a crossfade is running, which also pauses it.
 * @param songId the playing song and [queueIndex] its place in the queue: either changing is a track change.
 * @param motionEnabled false snaps instead of animating.
 */
@Composable
internal fun rememberObsidianImmersive(
    immersive: Boolean,
    playerVisible: Boolean,
    playing: Boolean,
    buffering: Boolean,
    canvasMode: Boolean,
    lyricsOpen: Boolean,
    overlayOpen: Boolean,
    crossfading: Boolean,
    songId: Any?,
    queueIndex: Int,
    motionEnabled: Boolean,
): ObsidianImmersive {
    val state = remember { ObsidianImmersive() }
    val currentPlaying by rememberUpdatedState(playing)
    val currentLyrics by rememberUpdatedState(lyricsOpen)
    val currentImmersive by rememberUpdatedState(immersive)

    // Playback and mode changes. A pause collapses after a debounce; this effect restarts, and so cancels it, on any change.
    LaunchedEffect(immersive, playerVisible, playing, buffering, canvasMode, lyricsOpen) {
        if (!playerVisible || !immersive) {
            state.expanded = false
            return@LaunchedEffect
        }
        val target = resolveArtworkExpansionOnPlaybackChange(playing, buffering, immersive, canvasMode, lyricsOpen) ?: return@LaunchedEffect
        if (target == state.expanded) return@LaunchedEffect
        delay(artworkExpansionDelayMs(target, immersive))
        state.expanded = target
    }
    // Every new song starts from "expanded if it plays".
    LaunchedEffect(songId, queueIndex) {
        if (playerVisible) {
            state.expanded = artworkExpansionOnSongChange(currentPlaying, currentImmersive, currentLyrics, state.expanded)
        }
    }
    // Idle timer: restarts on interaction, song change and any change of its conditions.
    val timerRuns = autoExpandTimerRuns(playerVisible, lyricsOpen, overlayOpen, crossfading, state.expanded, immersive)
    LaunchedEffect(timerRuns, state.interactions, songId, queueIndex) {
        if (timerRuns) {
            delay(autoExpandDelayMs(canvasMode))
            state.expanded = true
        }
    }
    // Geometry: lyrics and canvas mode override the flag.
    val geometryExpanded = state.expanded && immersive && !lyricsOpen && !canvasMode
    LaunchedEffect(geometryExpanded, motionEnabled) {
        val target = if (geometryExpanded) 1f else 0f
        if (!motionEnabled) {
            state.progress.snapTo(target)
        } else if (lyricsOpen || canvasMode) {
            state.progress.animateTo(target, tween(LYRICS_TWEEN_MS, easing = FastOutSlowInEasing))
        } else {
            state.progress.animateTo(target, spring(dampingRatio = EXPAND_DAMPING, stiffness = EXPAND_STIFFNESS))
        }
    }
    return state
}
