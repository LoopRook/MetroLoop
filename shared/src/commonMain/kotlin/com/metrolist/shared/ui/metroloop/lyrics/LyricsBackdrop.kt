/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * The full-screen lyrics backdrop (T31). While a fork lyrics style that owns its backdrop (Kinetic, Timeline) draws with the lyrics
 * open, the player shows that style's backdrop over the whole window, behind the status and navigation bars, in place of the Live
 * Background mesh (or Metrolist's background style) and the lyrics contrast scrim. Style design after Obsidian Music v3.5.1 by Varun
 * (github.com/Varun7009); the open progress and the fades are re-implemented from recorded numbers, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.graphicsLayer
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticLyricsBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBackdrop
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.utils.isDesktop
import kotlinx.coroutines.delay

/** The numbers of the backdrop layer. The recorded ones carry their source in `LyricsBackdropGateTest`; the rest are "chosen". */
internal object LyricsBackdropSpec {
    /** The lyrics open progress of Kinetic and Timeline: `spring(0.88, 235)`. */
    const val OPEN_DAMPING = 0.88f
    const val OPEN_STIFFNESS = 235f

    /** Kinetic's backdrop (base and wash) is fully drawn at 48% of the open progress. */
    const val KINETIC_OPEN_FULL = 0.48f

    /** Kinetic's disc and halo appear between 52% and 78% of the open progress. */
    const val KINETIC_DISC_FROM = 0.52f
    const val KINETIC_DISC_SPAN = 0.26f

    /** Kinetic's wash centre is kept within 15%..85% of the window on each axis. */
    const val KINETIC_WASH_MIN = 0.15f
    const val KINETIC_WASH_MAX = 0.85f

    /** Below this open progress Timeline draws no wash. */
    const val TIMELINE_WASH_MIN_OPEN = 0.004f

    /**
     * Chosen: how long the backdrop stays while a new song's lyrics have not started loading (the gap right after a song change).
     * Loading itself holds it for as long as it takes.
     */
    const val SONG_GAP_HOLD_MS = 600L

    /** Chosen: the crossfade when the style changes from one backdrop to the other while the lyrics stay open. */
    const val STYLE_SWAP_MS = 400

    /** Chosen: from this open progress the backdrop counts as covering the player, so the mesh and the scrim are not composed. */
    const val COVERED_AT = 0.995f
}

/**
 * Which style's backdrop the player shows, or null for the player's own background. [requested] is the style that draws right now
 * with the lyrics open and asks for its backdrop ([LyricsBackdropSignal]); [held] is the one shown until now. While a new song's
 * lyrics are on their way ([betweenSongs]) the backdrop on screen stays, so a song change never flashes the mesh; if they turn out
 * unusable for the style (unsynced, none), nothing asks again and it leaves. Desktop, closed lyrics, and a player whose backdrop layer
 * is not on screen ([layerOnScreen] false: the fullscreen sheet, picture-in-picture) never show one.
 */
fun lyricsBackdropTarget(
    requested: MetroLoopLyricsStyle?,
    held: MetroLoopLyricsStyle?,
    lyricsOpen: Boolean,
    betweenSongs: Boolean,
    isDesktop: Boolean,
    layerOnScreen: Boolean = true,
): MetroLoopLyricsStyle? =
    when {
        isDesktop || !layerOnScreen || !lyricsOpen -> null
        requested != null -> requested
        betweenSongs -> held
        else -> null
    }

/** The lyrics of a new song are on their way: loading, or empty and not loading yet within the short gap after the change. */
fun lyricsBetweenSongs(
    lyricsEmpty: Boolean,
    lyricsLoading: Boolean,
    gapHoldOver: Boolean,
): Boolean = lyricsLoading || (lyricsEmpty && !gapHoldOver)

/** True once the style's backdrop covers the whole player, so the mesh, the background style and the scrim need not be composed. */
fun lyricsBackdropCovers(
    drawn: MetroLoopLyricsStyle?,
    open: Float,
): Boolean = drawn != null && open >= LyricsBackdropSpec.COVERED_AT

/** Kinetic's backdrop alpha for an open progress: `clamp(open / 0.48)`. */
fun kineticBackdropAlpha(open: Float): Float = (open / LyricsBackdropSpec.KINETIC_OPEN_FULL).coerceIn(0f, 1f)

/** Kinetic's disc and halo alpha for an open progress: `clamp((open - 0.52) / 0.26)`. */
fun kineticDiscOpenAlpha(open: Float): Float =
    ((open - LyricsBackdropSpec.KINETIC_DISC_FROM) / LyricsBackdropSpec.KINETIC_DISC_SPAN).coerceIn(0f, 1f)

/** One axis of Kinetic's wash centre as a fraction of the window, kept within 15%..85%. */
fun kineticWashCentreFraction(
    centreDp: Float,
    extentDp: Float,
): Float = (centreDp / extentDp.coerceAtLeast(1f)).coerceIn(LyricsBackdropSpec.KINETIC_WASH_MIN, LyricsBackdropSpec.KINETIC_WASH_MAX)

/** What the player's backdrop layer shows and how far it is open. Snapshot state; one player draws it. */
internal object LyricsBackdrop {
    /** The style whose backdrop the player is moving to, or null while it moves back to its own background. */
    var target: MetroLoopLyricsStyle? by mutableStateOf(null)
        internal set

    /** The style drawn: the target, or the last one while it fades out. */
    var drawn: MetroLoopLyricsStyle? by mutableStateOf(null)
        internal set

    /** The open progress, 0 (the player's own background) to 1 (the style's backdrop); may overshoot 1 slightly (spring). */
    var open by mutableFloatStateOf(0f)
        internal set

    /** Where the Kinetic stage put its disc centre, in window dp, or null before it has; the wash centres on the same point. */
    var kineticDiscCenterYDp: Float? by mutableStateOf(null)

    private val coversState = derivedStateOf { lyricsBackdropCovers(drawn, open) }

    /** True while the backdrop covers the player completely. Changes twice per open and close, not every frame. */
    val covers: Boolean get() = coversState.value

    /** Test hook. */
    internal fun resetForTest() {
        target = null
        drawn = null
        open = 0f
        kineticDiscCenterYDp = null
    }
}

/**
 * Decides the backdrop each composition and drives its open progress: the recorded `spring(0.88, 235)` of Kinetic and Timeline, a
 * snap with reduced motion or a zero animation scale. Called by the player once (from `rememberMetroLoopPlayer`), so the decision is
 * ready before the background and the colours read it.
 */
@Composable
internal fun LyricsBackdropDriver(
    lyricsOpen: Boolean,
    lyricsEmpty: Boolean,
    lyricsLoading: Boolean,
) {
    val waiting = lyricsEmpty && !lyricsLoading
    var gapHoldOver by remember { mutableStateOf(false) }
    LaunchedEffect(waiting) {
        gapHoldOver = false
        if (waiting) {
            delay(LyricsBackdropSpec.SONG_GAP_HOLD_MS)
            gapHoldOver = true
        }
    }
    val target =
        lyricsBackdropTarget(
            requested = LyricsBackdropSignal.style,
            held = LyricsBackdrop.target,
            lyricsOpen = lyricsOpen,
            betweenSongs = lyricsBetweenSongs(lyricsEmpty, lyricsLoading, gapHoldOver),
            isDesktop = isDesktop,
            layerOnScreen = LyricsBackdropSignal.hostPresent,
        )
    SideEffect {
        LyricsBackdrop.target = target
        if (target != null) LyricsBackdrop.drawn = target
    }
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    val shown = target != null
    LaunchedEffect(shown, motionOn) {
        val to = if (shown) 1f else 0f
        if (motionOn) {
            animate(
                LyricsBackdrop.open,
                to,
                animationSpec = spring(LyricsBackdropSpec.OPEN_DAMPING, LyricsBackdropSpec.OPEN_STIFFNESS),
            ) { value, _ -> LyricsBackdrop.open = value }
        } else {
            LyricsBackdrop.open = to
        }
        if (!shown) LyricsBackdrop.drawn = null
    }
}

/**
 * The player's backdrop layer, above its background and the contrast scrim and below the Immersive art and the controls; full size
 * of the player, which covers the window behind the system bars. Draws the style's backdrop while it is open or fading; while a
 * style changes with the lyrics open, one backdrop crossfades into the other. Not on desktop, which keeps its player as it was.
 */
@Composable
internal fun MetroLoopLyricsBackdropLayer(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
) {
    if (isDesktop) return
    DisposableEffect(Unit) {
        LyricsBackdropSignal.hostEntered()
        onDispose { LyricsBackdropSignal.hostLeft() }
    }
    val visible by remember { derivedStateOf { LyricsBackdrop.drawn != null && LyricsBackdrop.open > 0f } }
    if (!visible) return
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    val reducedMotion = !motionOn
    val open = { LyricsBackdrop.open.coerceIn(0f, 1f) }
    AnimatedContent(
        targetState = LyricsBackdrop.drawn,
        transitionSpec = {
            if (motionOn) {
                fadeIn(tween(LyricsBackdropSpec.STYLE_SWAP_MS, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(LyricsBackdropSpec.STYLE_SWAP_MS, easing = FastOutSlowInEasing))
            } else {
                fadeIn(snap()) togetherWith fadeOut(snap())
            }
        },
        modifier = modifier.fillMaxSize(),
        label = "lyricsBackdrop",
    ) { style ->
        when (style) {
            MetroLoopLyricsStyle.KINETIC -> {
                KineticLyricsBackdrop(
                    artworkUrl = artworkUrl,
                    reducedMotion = reducedMotion,
                    openProgress = open,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            MetroLoopLyricsStyle.TIMELINE -> {
                // The recording does not show how the base and the artwork fade in, so the whole layer follows the open progress.
                TimelineBackdrop(
                    artworkUrl = artworkUrl,
                    openProgress = open,
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = open() },
                )
            }

            else -> {
                Box(Modifier.fillMaxSize())
            }
        }
    }
}
