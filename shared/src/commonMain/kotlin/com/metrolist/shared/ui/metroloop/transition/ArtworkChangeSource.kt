/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): song-change driver selection. Re-implemented
 * from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.transition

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

    /**
     * Swipe on the artwork. In Classic and Sketch Wave the slide is off ([SwipeArtworkMode.TRANSITION]), so a
     * swipe plays the same transition as a button skip (the manual-skip driver). In Metrolist style or with
     * motion off the tracker is never read and Metrolist's pane slide covers the change.
     */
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

/**
 * Visual direction of a swipe from the box's `settleDirection` (+1 = the finger dragged right, -1 = left).
 * Dragging right brings the new art in from the left, which is direction -1 (previous in LTR); dragging left
 * is +1. This holds in RTL as well: there a right drag is "next", but the art still enters from the left.
 */
internal fun swipeVisualDirection(settleDirection: Int): Int = if (settleDirection > 0) -1 else 1

/**
 * A swipe knows its direction from the gesture, which is right where the queue index is not: RTL mirrors
 * the swipe, and a two-entry repeat-all queue wraps ambiguously. Buttons and automatic advance have no
 * gesture and use [indexDirection].
 */
internal fun resolveArtworkDirection(
    swipeDirection: Int?,
    indexDirection: Int,
): Int = swipeDirection ?: indexDirection

/**
 * A swipe wins. Otherwise a skip that went through the player's next/previous ([manualMarked]) is MANUAL
 * even in the last seconds of a track. Only an unmarked change that follows a position near the track end
 * is an automatic advance; every other unmarked change (notification or headset skip, an error skip) is
 * treated as manual.
 */
internal fun classifyArtworkChange(
    swipeMarked: Boolean,
    manualMarked: Boolean,
    nearTrackEnd: Boolean,
): ArtworkChangeSource =
    when {
        swipeMarked -> ArtworkChangeSource.SWIPE
        manualMarked -> ArtworkChangeSource.MANUAL
        nearTrackEnd -> ArtworkChangeSource.AUTO
        else -> ArtworkChangeSource.MANUAL
    }

/**
 * An active crossfade/automix drives the timeline; otherwise a track that ended on its own plays the natural
 * timeline, and a skip (button or swipe) plays the manual-skip profile.
 */
internal fun selectArtworkDriver(
    source: ArtworkChangeSource,
    mixActive: Boolean,
): ArtworkDriver =
    when {
        mixActive -> ArtworkDriver.MIX
        source == ArtworkChangeSource.AUTO -> ArtworkDriver.NATURAL
        else -> ArtworkDriver.MANUAL_SKIP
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
 * that is already partly done keeps its speed for the remaining span. The wait for the incoming art is
 * part of the plan until [incomingVisible]; a fast-forward that stops at 1220 ms has not shown the incoming
 * pane yet, so it still waits. Returns an empty list for [ArtworkDriver.MIX] and [ArtworkDriver.NONE].
 */
internal fun planDriverSteps(
    driver: ArtworkDriver,
    fromWallMs: Int,
    incomingVisible: Boolean = fromWallMs >= SKETCH_RETRACT_END_MS,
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
                if (!incomingVisible) steps += DriverStep.WaitForArt(stage.maxDurationMs)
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
    // The incoming pane has not been shown yet, so the reveal must still wait for the new art.
    return listOf<DriverStep>(DriverStep.Tween(plan.targetWallMs, plan.durationMs)) +
        planDriverSteps(driver, plan.targetWallMs, incomingVisible = false)
}

private val naturalProfile: List<ManualSkipStep> =
    listOf(
        ManualSkipStep.Tween(0, SKETCH_RETRACT_END_MS, SKETCH_RETRACT_END_MS),
        ManualSkipStep.WaitForArt(MANUAL_SKIP_ART_WAIT_MAX_MS),
        ManualSkipStep.Tween(SKETCH_RETRACT_END_MS, SKETCH_WAVE_DURATION_MS, SKETCH_WAVE_DURATION_MS - SKETCH_RETRACT_END_MS),
    )

// Short, because the swipe direction is read from the mark: a mark left over from a swipe that changed no
// track (a restart of the current song) must not set the direction of a later button skip.
private const val SWIPE_MARK_MAX_AGE_SECONDS = 2
private const val MANUAL_MARK_MAX_AGE_SECONDS = 5
private const val NEAR_END_WINDOW_MS = 2_000L
private const val NEAR_END_MARK_MAX_AGE_SECONDS = 2

/**
 * Set by the player's next/previous. The song-change transition reads it to tell a skip from a track that
 * ended on its own, because the playback engine does not expose the transition reason to shared code.
 */
internal object ManualSkipSignal {
    private var mark: TimeMark? = null

    fun mark() {
        mark = TimeSource.Monotonic.markNow()
    }

    /** True once if a skip was marked recently. */
    fun consume(): Boolean {
        val marked = mark
        mark = null
        return marked != null && marked.elapsedNow() < MANUAL_MARK_MAX_AGE_SECONDS.seconds
    }

    fun clear() {
        mark = null
    }
}

/**
 * Decides whether a track change belongs to a crossfade. A change while the crossfade is in progress does.
 * The player's queue can also report the new track just after the crossfade ended, so the first change that
 * follows a mix within [windowMs] counts too, but only if the mix itself did not already see its change. A
 * skip after that gets its own transition.
 */
internal class MixChangeGate(
    private val windowMs: Long = MIX_TAIL_WINDOW_MS,
) {
    private var pending = false
    private var endedAtMs: Long? = null

    fun onMixStart() {
        pending = true
        endedAtMs = null
    }

    fun onMixEnd(nowMs: Long) {
        if (pending) endedAtMs = nowMs
    }

    fun routesToMix(
        mixInProgress: Boolean,
        nowMs: Long,
    ): Boolean {
        if (mixInProgress) {
            pending = false
            return true
        }
        val ended = endedAtMs ?: return false
        if (!pending) return false
        pending = false
        return nowMs - ended <= windowMs
    }
}

/**
 * Wall time for the next mix tick. The crossfade engine's progress only grows, and [mixToWallMs] is
 * monotonic, so the wall time never goes back. A progress that drops by more than [MIX_RESTART_DROP] is a new
 * crossfade and starts over.
 */
internal fun nextMixWallMs(
    previousWallMs: Int,
    previousProgress: Float,
    progress: Float,
): Int {
    val wall = mixToWallMs(progress)
    return if (progress < previousProgress - MIX_RESTART_DROP) wall else maxOf(previousWallMs, wall)
}

private const val MIX_RESTART_DROP = 0.25f
private const val MIX_TAIL_WINDOW_MS = 1_500L

/** One classified track change. [swipeDirection] is the visual direction of a swipe, else null. */
internal data class ArtworkChange(
    val source: ArtworkChangeSource,
    val swipeDirection: Int?,
)

/**
 * Remembers how the next artwork change was caused. [markSwipe] is called when the artwork swipe
 * navigates, with the direction of the gesture ([swipeVisualDirection]); [onPosition] sees the playback
 * position so a change shortly after the track end reads as an automatic advance. [consumeChange]
 * classifies one change and clears the marks.
 */
@Stable
internal class ArtworkChangeTracker {
    private var swipeMark: TimeMark? = null
    private var nearEndMark: TimeMark? = null

    private var swipeDirection = 1

    fun markSwipe(direction: Int = 1) {
        swipeMark = TimeSource.Monotonic.markNow()
        swipeDirection = direction
    }

    fun onPosition(
        positionMs: Long,
        durationMs: Long,
    ) {
        if (durationMs > 0L && positionMs >= durationMs - NEAR_END_WINDOW_MS) {
            nearEndMark = TimeSource.Monotonic.markNow()
        }
    }

    fun consume(): ArtworkChangeSource = consumeChange().source

    private var lastKey: String? = null
    private var lastChange: ArtworkChange? = null

    /**
     * [consumeChange] for a change of [trackKey], answered once. Immersive mode composes two transitions at the same
     * time (the card and the expanded art); the second one asking about the same track change gets the first one's
     * answer instead of an already cleared mark, so both agree on the source and the direction of a swipe.
     */
    fun consumeChangeFor(trackKey: String?): ArtworkChange {
        val cached = lastChange
        if (trackKey != null && trackKey == lastKey && cached != null) return cached
        return consumeChange().also {
            lastKey = trackKey
            lastChange = it
        }
    }

    fun consumeChange(): ArtworkChange {
        val swipe = swipeMark.isYoungerThan(SWIPE_MARK_MAX_AGE_SECONDS.seconds)
        val nearEnd = nearEndMark.isYoungerThan(NEAR_END_MARK_MAX_AGE_SECONDS.seconds)
        val manual = ManualSkipSignal.consume()
        swipeMark = null
        nearEndMark = null
        val source = classifyArtworkChange(swipe, manual, nearEnd)
        return ArtworkChange(source, swipeDirection.takeIf { source == ArtworkChangeSource.SWIPE })
    }

    private fun TimeMark?.isYoungerThan(limit: Duration): Boolean = this != null && elapsedNow() < limit
}
