/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Immersive Player Mode. Re-implemented from recorded parameters;
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember

private const val LYRICS_TWEEN_MS = 260

/**
 * How much of the full-bleed art is shown: 1 while it is on screen, 0 while it is not (Immersive off, or the lyrics open).
 * It starts at its target, so the art is simply there when the player opens. Only the lyrics move it, with a short fade.
 */
@Stable
internal class MetroLoopImmersive(
    initial: Float,
) {
    /** 0 = hidden, 1 = full bleed. Read it in draw and layer blocks only. */
    val progress = Animatable(initial)
}

/**
 * @param immersive the Immersive option is on and the layout is a portrait phone.
 * @param lyricsOpen the lyrics view is open: the art fades out and comes back when it closes ([immersiveArtShown]).
 * @param motionEnabled false snaps instead of fading.
 */
@Composable
internal fun rememberMetroLoopImmersive(
    immersive: Boolean,
    lyricsOpen: Boolean,
    motionEnabled: Boolean,
): MetroLoopImmersive {
    val shown = immersiveArtShown(immersive, lyricsOpen)
    val state = remember { MetroLoopImmersive(if (shown) 1f else 0f) }
    LaunchedEffect(shown, motionEnabled) {
        val target = if (shown) 1f else 0f
        if (!motionEnabled) {
            state.progress.snapTo(target)
        } else {
            state.progress.animateTo(target, tween(LYRICS_TWEEN_MS, easing = FastOutSlowInEasing))
        }
    }
    return state
}
