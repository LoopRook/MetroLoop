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
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.metroloop.lyrics.kinetic.KineticLyricsBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.timeline.LyricsBackdropSignal
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.timeline.TimelineBackdropSpec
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

    /**
     * Chosen: from this backdrop alpha it counts as covering the player, so the mesh and the scrim are not composed. Kinetic reaches
     * it at 48% of the open progress, Timeline (whose base fades with the open progress) at 99.5%.
     */
    const val COVERED_AT = 0.995f

    /**
     * Chosen: while the backdrop on screen is at least this opaque, the player's text, controls and system bar icons are light; below
     * it they follow the player's own background again. Half way is where the dark backdrop and the player's background weigh the same.
     */
    const val LIGHT_CONTENT_AT = 0.5f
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

/**
 * How opaque [style]'s backdrop is at an open progress: Kinetic as recorded (`clamp(open / 0.48)`); Timeline's base and artwork follow
 * the open progress itself (chosen: the recording does not show how they fade). 0 for anything else.
 */
fun lyricsBackdropAlpha(
    style: MetroLoopLyricsStyle?,
    open: Float,
): Float =
    when (style) {
        MetroLoopLyricsStyle.KINETIC -> kineticBackdropAlpha(open)
        MetroLoopLyricsStyle.TIMELINE -> open.coerceIn(0f, 1f)
        else -> 0f
    }

/**
 * True while the style's backdrop covers the whole player on its way in or held, so the mesh, the background style and the scrim need
 * not be composed. On the way out ([target] null, or another style) it is false from the first frame, so they are back under it before
 * it starts to show through.
 */
fun lyricsBackdropCovers(
    target: MetroLoopLyricsStyle?,
    drawn: MetroLoopLyricsStyle?,
    open: Float,
): Boolean = target != null && drawn == target && lyricsBackdropAlpha(drawn, open) >= LyricsBackdropSpec.COVERED_AT

/**
 * True while the player's text, controls and status and navigation bar icons must be light: the backdrop actually on screen is at
 * least half opaque. Follows the backdrop's own fade both ways, so on close they stay light until it has faded enough for the player's
 * own colours, and on open they turn light once it is dark enough.
 */
fun lyricsBackdropLightContent(
    drawn: MetroLoopLyricsStyle?,
    open: Float,
): Boolean = drawn != null && lyricsBackdropAlpha(drawn, open) >= LyricsBackdropSpec.LIGHT_CONTENT_AT

/**
 * Timeline's wash and halo alphas at an open progress, as recorded: every stop is multiplied by it once, and below 0.004 nothing is
 * drawn. In order: the top wash, the middle stop, the bottom wash, the halo glow, the halo accent.
 */
fun timelineWashAlphas(open: Float): FloatArray {
    val o = open.coerceIn(0f, 1f)
    if (o <= LyricsBackdropSpec.TIMELINE_WASH_MIN_OPEN) return FloatArray(5)
    return floatArrayOf(
        o * TimelineBackdropSpec.WASH_TOP_ALPHA,
        o * TimelineBackdropSpec.WASH_MIDDLE_ALPHA,
        o * TimelineBackdropSpec.WASH_BOTTOM_ALPHA,
        o * TimelineBackdropSpec.HALO_ALPHA,
        o * TimelineBackdropSpec.HALO_ACCENT_ALPHA,
    )
}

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

    /**
     * Where the Kinetic stage last put its disc centre, in window dp, or null before it ever has; the wash centres on the same point.
     * Kept when the stage leaves (a song gap), so the wash does not jump while the backdrop is held.
     */
    var kineticDiscCenterYDp: Float? by mutableStateOf(null)

    private val coversState = derivedStateOf { lyricsBackdropCovers(target, drawn, open) }
    private val lightState = derivedStateOf { lyricsBackdropLightContent(drawn, open) }

    /** True while the backdrop covers the player completely. Changes twice per open and close, not every frame. */
    val covers: Boolean get() = coversState.value

    /** True while the player's text and the system bar icons must be light ([lyricsBackdropLightContent]). Flips, never per frame. */
    val lightContent: Boolean get() = lightState.value

    /**
     * True while the player's backdrop layer is on screen and shows, or is about to show, [style]'s backdrop. What the Kinetic disc
     * and the inline Timeline backdrop ask, rather than whether some player is on screen.
     */
    fun layerShows(style: MetroLoopLyricsStyle): Boolean =
        LyricsBackdropSignal.layerPresent && (drawn == style || LyricsBackdropSignal.style == style)

    /** The player left: nothing is shown or fading, so a returning player never flashes the last backdrop. */
    internal fun resetForPlayer() {
        target = null
        drawn = null
        open = 0f
    }

    /** Test hook. */
    internal fun resetForTest() {
        resetForPlayer()
        kineticDiscCenterYDp = null
    }
}

/**
 * For the Android theme (T31): true while a lyrics style's dark backdrop is on screen, so the navigation bar icons are light whatever
 * the app theme; false otherwise, which gives the theme its own value back.
 */
fun metroLoopLyricsBackdropLightSystemBars(): Boolean = LyricsBackdrop.lightContent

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
            layerOnScreen = LyricsBackdropSignal.layerPresent,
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
    DisposableEffect(Unit) { onDispose { LyricsBackdrop.resetForPlayer() } }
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
        LyricsBackdropSignal.layerEntered()
        onDispose {
            LyricsBackdropSignal.layerLeft()
            // The player is leaving (sheet collapsed, dismissed, fullscreen or picture-in-picture): forget what was shown.
            LyricsBackdrop.resetForPlayer()
        }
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
                // The new backdrop fades in over the old one, which stays opaque until it is covered, so nothing shows through.
                fadeIn(tween(LyricsBackdropSpec.STYLE_SWAP_MS, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(durationMillis = 0, delayMillis = LyricsBackdropSpec.STYLE_SWAP_MS))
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
                // The wash and halo fade with the open progress as recorded; the base and the artwork, whose fade the recording does
                // not show, follow it too (chosen). Each part fades once.
                TimelineBackdrop(
                    artworkUrl = artworkUrl,
                    openProgress = open,
                    baseAlpha = { lyricsBackdropAlpha(MetroLoopLyricsStyle.TIMELINE, open()) },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            else -> {
                Box(Modifier.fillMaxSize())
            }
        }
    }
}
