/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): motion tokens. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.unit.dp

/**
 * Motion constants recovered from Obsidian's `theme/AnimationTokens.kt`,
 * `theme/Motion.kt` and the player screen, plus the recovered title transition.
 * Durations are in milliseconds.
 */
object MetroLoopMotionTokens {
    // theme/AnimationTokens.kt
    val JellySpring: SpringSpec<Float> = spring(0.55f, 300f)
    val SoftSpring: SpringSpec<Float> = spring(0.75f, 400f)
    val SnappySpring: SpringSpec<Float> = spring(0.65f, 600f)

    const val STANDARD_DURATION_MS = 550
    const val FAST_DURATION_MS = 300
    const val COLOR_DURATION_MS = 400

    val StandardEasing = FastOutSlowInEasing

    val TextBlurInRadius = 16.dp
    const val TEXT_BLUR_IN_SCALE = 0.92f
    const val CARD_ENTRANCE_SCALE = 0.85f
    val CardEntranceOffsetStart = 12.dp
    const val TAP_SQUISH_SCALE_DOWN = 0.92f
    val CardCornerRadius = 26.dp

    // theme/Motion.kt (MetroLoopMotion)
    val SpringSnap: SpringSpec<Float> = spring(1f, 10000f)
    val SpringBouncy: SpringSpec<Float> = spring(0.5f, 400f)
    val SpringSmooth: SpringSpec<Float> = spring(0.75f, 1500f)
    val SpringGentle: SpringSpec<Float> = spring(1f, 200f)

    val TweenFast: TweenSpec<Float> = tween(150, easing = FastOutSlowInEasing)
    val TweenMedium: TweenSpec<Float> = tween(250, easing = FastOutSlowInEasing)
    val TweenSlow: TweenSpec<Float> = tween(350, easing = FastOutSlowInEasing)
    val TweenHero: TweenSpec<Float> = tween(400, easing = FastOutSlowInEasing)

    const val PLAYER_ENTER_MS = 380
    const val PLAYER_EXIT_MS = 320
    const val SCREEN_ENTER_MS = 320
    const val SCREEN_EXIT_MS = 280

    // Player morph.
    val PlayerMorphSpring: SpringSpec<Float> = spring(0.86f, 295f)
    val FluidMorphCurve = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    // Press squish.
    val PressSquishSpring: SpringSpec<Float> = spring(0.85f, 450f)
    const val PRESS_SQUISH_SCALE = 0.92f
    const val PRESS_SQUISH_PARAM_MIN_SCALE = 0.85f
    const val PRESS_SQUISH_PARAM_MAX_SCALE = 1f
    const val PRESS_SQUISH_VALUE_MIN_SCALE = 0.8f
    const val PRESS_SQUISH_VALUE_MAX_SCALE = 1.15f

    // Recovered title transition.
    const val TITLE_ENTER_FADE_MS = 350
    const val TITLE_EXIT_FADE_MS = 200
    val TitleSlideSpring: SpringSpec<Float> = spring(0.75f, 400f)
    const val TITLE_SLIDE_OFFSET_FRACTION = 0.25f

    fun staggerDelayFor(index: Int): Int = (index * 30).coerceIn(0, 300)
}

/**
 * Whether custom timelines and springs may animate. Android reports "remove
 * animations" as a [androidx.compose.ui.MotionDurationScale] of zero, and the
 * reduced-motion flag covers platforms that expose it separately.
 */
fun motionEnabled(
    durationScale: Float,
    reducedMotion: Boolean,
): Boolean = durationScale > 0f && !reducedMotion
