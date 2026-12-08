/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change driver selection. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.transition

import androidx.compose.runtime.Stable
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** What caused the artwork to change. */
internal enum class ArtworkChangeSource {
    /** Next or previous pressed outside the artwork (buttons, notification, headset). */
    MANUAL,

    /** The track ended on its own. */
    AUTO,

    /** Swipe on the artwork. Metrolist's pane slide already covers it, so no transition plays. */
    SWIPE,
}

/** Which timeline driver plays a Sketch Wave session. */
internal enum class ArtworkDriver {
    /** Compressed profile: fast sweep and retract, wait for art, shortened remainder (~1.7 s). */
    MANUAL_SKIP,

    /** The full 2900 ms timeline in real time, with the same wait for art at 1220 ms. */
    NATURAL,

    /** Crossfade/automix: wall time follows the mix progress through `mixToWallMs`. */
    MIX,

    /** No transition: the art swaps in place. */
    NONE,
}

/**
 * Direction of a track change: +1 next, -1 previous. Uses the queue-index delta. A jump from the last
 * entry to the first counts as next and from the first to the last as previous (queue wrap); a
 * two-entry queue has no wrap, so its delta decides. An unchanged index (duplicate entry, new
 * queue) counts as next.
 */
internal fun artworkChangeDirection(
    previousIndex: Int,
    newIndex: Int,
    queueSize: Int,
): Int {
    val delta = newIndex - previousIndex
    if (delta == 0) return 1
    val wrapped = queueSize > 2 && abs(delta) == queueSize - 1
    val sign = if (delta > 0) 1 else -1
    return if (wrapped) -sign else sign
}

/** A track change that ended near the end of the track is an automatic advance. */
internal fun classifyArtworkChange(
    swipeMarked: Boolean,
    nearTrackEnd: Boolean,
): ArtworkChangeSource =
    when {
        swipeMarked -> ArtworkChangeSource.SWIPE
        nearTrackEnd -> ArtworkChangeSource.AUTO
        else -> ArtworkChangeSource.MANUAL
    }

/** SWIPE plays nothing; an active crossfade/automix drives the timeline; otherwise manual vs natural. */
internal fun selectArtworkDriver(
    source: ArtworkChangeSource,
    mixActive: Boolean,
): ArtworkDriver =
    when {
        source == ArtworkChangeSource.SWIPE -> ArtworkDriver.NONE
        mixActive -> ArtworkDriver.MIX
        source == ArtworkChangeSource.MANUAL -> ArtworkDriver.MANUAL_SKIP
        else -> ArtworkDriver.NATURAL
    }

/** One step of a wall-clock driver. */
internal sealed interface DriverStep {
    data class Tween(
        val toWallMs: Int,
        val durationMs: Int,
    ) : DriverStep

    data class WaitForArt(
        val maxMs: Int,
    ) : DriverStep
}

/**
 * Steps that take a session from [fromWallMs] to the end for a wall-clock [driver]. The manual-skip
 * driver follows [ManualSkipProfile]; the natural driver plays the same stages at 1 ms per ms. A step
 * that is already partly done keeps its speed for the remaining span. Returns an empty list for
 * [ArtworkDriver.MIX] and [ArtworkDriver.NONE].
 */
internal fun planDriverSteps(
    driver: ArtworkDriver,
    fromWallMs: Int,
): List<DriverStep> {
    val stages =
        when (driver) {
            ArtworkDriver.MANUAL_SKIP -> ManualSkipProfile
            ArtworkDriver.NATURAL -> naturalProfile
            ArtworkDriver.MIX, ArtworkDriver.NONE -> return emptyList()
        }
    val steps = mutableListOf<DriverStep>()
    for (stage in stages) {
        when (stage) {
            is ManualSkipStep.Tween -> {
                if (fromWallMs >= stage.toWallMs) continue
                val span = stage.toWallMs - stage.fromWallMs
                val left = stage.toWallMs - maxOf(fromWallMs, stage.fromWallMs)
                val duration = (stage.durationMs.toFloat() * left / span).roundToInt().coerceAtLeast(1)
                steps += DriverStep.Tween(stage.toWallMs, duration)
            }

            is ManualSkipStep.WaitForArt -> {
                if (fromWallMs < SKETCH_RETRACT_END_MS) steps += DriverStep.WaitForArt(stage.maxDurationMs)
            }
        }
    }
    return steps
}

/**
 * Steps for a skip that lands inside a running session below the retract end: first fast-forward to
 * the stage end given by [retarget], then play the rest of the [driver]'s plan.
 */
internal fun planRetargetSteps(
    driver: ArtworkDriver,
    elapsedMs: Int,
): List<DriverStep> {
    val plan = retarget(elapsedMs)
    if (plan.restart) return planDriverSteps(driver, 0)
    return listOf<DriverStep>(DriverStep.Tween(plan.targetWallMs, plan.durationMs)) +
        planDriverSteps(driver, plan.targetWallMs)
}

private val naturalProfile: List<ManualSkipStep> =
    listOf(
        ManualSkipStep.Tween(0, SKETCH_RETRACT_END_MS, SKETCH_RETRACT_END_MS),
        ManualSkipStep.WaitForArt(MANUAL_SKIP_ART_WAIT_MAX_MS),
        ManualSkipStep.Tween(SKETCH_RETRACT_END_MS, SKETCH_WAVE_DURATION_MS, SKETCH_WAVE_DURATION_MS - SKETCH_RETRACT_END_MS),
    )

private const val SWIPE_MARK_MAX_AGE_SECONDS = 5
private const val NEAR_END_WINDOW_MS = 2_500L
private const val NEAR_END_MARK_MAX_AGE_SECONDS = 3

/**
 * Remembers how the next artwork change was caused. [markSwipe] is called when the artwork swipe
 * navigates; [onPosition] sees the playback position so a change shortly after the track end reads
 * as an automatic advance. [consume] classifies one change and clears the marks.
 */
@Stable
internal class ArtworkChangeTracker {
    private var swipeMark: TimeMark? = null
    private var nearEndMark: TimeMark? = null

    fun markSwipe() {
        swipeMark = TimeSource.Monotonic.markNow()
    }

    fun onPosition(
        positionMs: Long,
        durationMs: Long,
    ) {
        if (durationMs > 0L && positionMs >= durationMs - NEAR_END_WINDOW_MS) {
            nearEndMark = TimeSource.Monotonic.markNow()
        }
    }

    fun consume(): ArtworkChangeSource {
        val swipe = swipeMark.isYoungerThan(SWIPE_MARK_MAX_AGE_SECONDS.seconds)
        val nearEnd = nearEndMark.isYoungerThan(NEAR_END_MARK_MAX_AGE_SECONDS.seconds)
        swipeMark = null
        nearEndMark = null
        return classifyArtworkChange(swipe, nearEnd)
    }

    private fun TimeMark?.isYoungerThan(limit: Duration): Boolean = this != null && elapsedNow() < limit
}
