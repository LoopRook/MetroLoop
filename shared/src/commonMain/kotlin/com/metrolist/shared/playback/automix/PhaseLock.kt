/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix phase B3: keeping the beats of a tempo-matched mix together. The scheme (median
 * of five phase samples, an 8 ms deadband, speed nudges of 3%, a settle after each nudge, active until progress 0.9) follows
 * the loop recorded from Obsidian Music v3.5.1 by Varun (github.com/Varun7009), plans/piece3-automix.md section 1.4
 * ("Phase lock"). The code is original and pure: time is passed in, so every rule runs in the JVM tests. The Android side
 * only measures the two playback positions, calls this, and applies the rate it returns.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Measuring where the beats of the two playing tracks sit against each other. */
object BeatPhase {
    /**
     * How far the incoming beat is ahead of the outgoing one, in ms of outgoing media time, wrapped to half a beat either way.
     * Positive: the incoming beat comes earlier, so the incoming track should slow down to let the other catch up; negative:
     * it should speed up. (Both are possible: the lock nudges either way around the matched rate.) Null when either position has no beat grid around it.
     *
     * Each track's distance from its own nearest beat is taken in its own timeline. The incoming one is divided by [rate]
     * (it plays that much faster, so its media milliseconds are shorter on the clock), which puts both in the same units.
     * [periodMs] is the beat period of the outgoing track. When the two grids are an octave apart (one reports twice the
     * tempo of the other) the error is still taken against the outgoing beat period, so it measures the offset against the
     * coarser of the beats actually heard together.
     */
    fun errorMs(
        outBeatsMs: IntArray,
        outPositionMs: Long,
        incBeatsMs: IntArray,
        incPositionMs: Long,
        rate: Float,
        periodMs: Double,
    ): Double? {
        if (outBeatsMs.size < 2 || incBeatsMs.size < 2 || periodMs <= 0.0 || rate <= 0f) return null
        if (outPositionMs < outBeatsMs.first() - periodMs || outPositionMs > outBeatsMs.last() + periodMs) return null
        if (incPositionMs < incBeatsMs.first() - periodMs * rate || incPositionMs > incBeatsMs.last() + periodMs * rate) return null
        val dOut = (outPositionMs - outBeatsMs[MatchedMixPlanner.nearestIndex(outBeatsMs, outPositionMs)]).toDouble()
        val dInc = (incPositionMs - incBeatsMs[MatchedMixPlanner.nearestIndex(incBeatsMs, incPositionMs)]) / rate.toDouble()
        var error = dInc - dOut
        // A coarser incoming grid (an octave apart) can give more than half a beat; wrap into the outgoing period.
        error -= round(error / periodMs) * periodMs
        return error
    }

    /**
     * Where to hold the incoming track before it starts so that, once it is actually playing, its beat meets the outgoing one.
     * The incoming track starts [startLatencyMs] after the command, and the outgoing track has by then moved on by that much
     * plus however far past [plannedStartMs] it already was ([outgoingPositionMs]); during that time the incoming one would
     * have played [rate] times as fast. There is no bias: the lock can close an error in either direction, so the cue is
     * centred on the best estimate.
     */
    fun preRolledCueMs(
        cueMs: Long,
        plannedStartMs: Long,
        outgoingPositionMs: Long,
        startLatencyMs: Long,
        rate: Float,
        userSpeed: Float = 1f,
        limitMs: Long = Long.MAX_VALUE,
    ): Long {
        val behind = (outgoingPositionMs - plannedStartMs).coerceAtLeast(0L) + (startLatencyMs * userSpeed).toLong()
        // Never before the plan's cue, and never past [limitMs] (but a limit below the cue does not pull the cue back).
        return (cueMs + (behind * rate).toLong()).coerceAtMost(maxOf(limitMs, cueMs))
    }

    /**
     * The furthest the pre-rolled cue of [inc] may go: the planner's own limit (25% of the track, at most 45 s past the audible
     * start), and early enough that the incoming track still has [fadeMs] x [rate] of music left to play during the blend.
     */
    fun cueLimitMs(
        inc: TrackAnalysis,
        fadeMs: Long,
        rate: Float,
    ): Long = minOf(AutomixPlanner.incomingSkipLimit(inc.durationMs, inc), inc.durationMs - (fadeMs * rate).toLong())
}

/** The measured time between the start command and the first rendered audio of the incoming track: the median of the last five. */
class StartLatencyTracker(
    private val initialMs: Long = DEFAULT_MS,
) {
    private val samples = ArrayDeque<Long>()

    fun record(latencyMs: Long) {
        if (latencyMs !in 0L..MAX_PLAUSIBLE_MS) return
        samples.addLast(latencyMs)
        while (samples.size > WINDOW) samples.removeFirst()
    }

    /** The estimate, or [initialMs] before anything was measured. */
    fun estimateMs(): Long {
        if (samples.isEmpty()) return initialMs
        val sorted = samples.sorted()
        return sorted[sorted.size / 2]
    }

    companion object {
        const val DEFAULT_MS = 80L
        const val WINDOW = 5
        const val MAX_PLAUSIBLE_MS = 600L
    }
}

/**
 * The phase lock of one matched mix. [baseRate] is the matched incoming rate. Every call to [update] gets the clock, the mix
 * progress and the latest phase error ([BeatPhase.errorMs]) and returns the rate the incoming track should be heard at:
 * [baseRate] mostly, a 3% nudge of it (faster or slower) when the median of five errors leaves the deadband. The result is
 * kept within [minRate]..[maxRate] (0.9 and 1.1: never more than 10% off the user's own speed). The loop is closed on the measurement itself: nothing assumes how far a nudge moved the phase.
 */
class PhaseLock(
    private val baseRate: Float,
    private val minRate: Float = MIN_RATE,
    private val maxRate: Float = MAX_RATE,
    /** How long the applied rate takes to follow a nudge (the engine slews it): the settle waits for that too. */
    private val rampMs: Long = 0L,
) {
    private val window = DoubleArray(SAMPLES)
    private var filled = 0
    private var nudgeRate = baseRate
    private var nudgeUntilMs = Long.MIN_VALUE
    private var settleUntilMs = Long.MIN_VALUE

    /** The last median error in ms (what the log shows), null before the first five samples. */
    var lastMedianMs: Double? = null
        private set

    /** How many nudges have been started. */
    var nudges: Int = 0
        private set

    /** True while a nudge is running. */
    fun nudging(nowMs: Long): Boolean = nowMs < nudgeUntilMs

    fun update(
        nowMs: Long,
        progress: Float,
        errorMs: Double?,
    ): Float {
        if (progress >= ACTIVE_UNTIL_PROGRESS) {
            filled = 0
            return baseRate
        }
        if (nowMs < nudgeUntilMs) return nudgeRate
        if (nowMs < settleUntilMs) {
            filled = 0
            return baseRate
        }
        if (errorMs == null || errorMs.isNaN()) return baseRate
        window[filled++] = errorMs
        if (filled < SAMPLES) return baseRate
        filled = 0
        val median = window.sorted()[SAMPLES / 2]
        lastMedianMs = median
        if (abs(median) <= DEADBAND_MS) return baseRate
        // Positive error: the incoming beat is early, slow it; negative: it is late, speed it up.
        val wanted = baseRate * (1f + if (median > 0.0) -NUDGE else NUDGE)
        val rate = wanted.coerceIn(minRate, maxRate)
        val fraction = abs(rate - baseRate) / baseRate
        if (fraction <= 0f) return baseRate // clamped to nothing (the base is at the limit): no room to move the phase this way
        val durationMs = min(max((abs(median) / fraction).toLong(), MIN_NUDGE_MS), MAX_NUDGE_MS)
        nudgeRate = rate
        nudgeUntilMs = nowMs + durationMs
        settleUntilMs = nudgeUntilMs + SETTLE_MS + rampMs
        nudges++
        return rate
    }

    companion object {
        const val SAMPLES = 5
        const val DEADBAND_MS = 8.0
        const val NUDGE = 0.03f
        const val MIN_NUDGE_MS = 1L
        const val MAX_NUDGE_MS = 1_500L
        const val SETTLE_MS = 400L
        const val ACTIVE_UNTIL_PROGRESS = 0.9f

        /** The matched rate of a mix is never more than 10% away from the user's own speed, either way. */
        const val MIN_RATE = 0.9f
        const val MAX_RATE = 1.1f

        /** After the mix the rate eases back to 1.0 by this much every [EASE_INTERVAL_MS]. */
        const val EASE_STEP = 0.005f
        const val EASE_INTERVAL_MS = 100L
    }
}

/** Slew limiting of the incoming rate, so it never changes by more than [PhaseLock.EASE_STEP] per tick (no click, no wobble). */
object RateSlew {
    /** One step from [current] toward [target]. */
    fun step(
        current: Float,
        target: Float,
        maxStep: Float = PhaseLock.EASE_STEP,
    ): Float =
        when {
            target > current + maxStep -> current + maxStep
            target < current - maxStep -> current - maxStep
            else -> target
        }
}

/**
 * Decides whether a periodic tick is due. The first call is always due (no sentinel arithmetic: a "last time" of
 * `Long.MIN_VALUE` would overflow in `now - last`), later calls are due once [intervalMs] has passed since the last due one.
 */
class TickGate(
    private val intervalMs: Long,
) {
    private var lastMs = 0L
    private var started = false

    fun due(nowMs: Long): Boolean {
        if (started && nowMs - lastMs < intervalMs) return false
        started = true
        lastMs = nowMs
        return true
    }
}

/**
 * The whole loop of one matched mix, with time passed in: every [PhaseLock.EASE_INTERVAL_MS] it measures the beat error of the
 * two playing positions, asks the [PhaseLock] for a rate, and moves the applied rate toward it by at most
 * [PhaseLock.EASE_STEP] per tick ([RateSlew], so a nudge is a ramp, never a step). The engine only feeds it positions and
 * applies [Tick.rate]; the statistics for the `match done` log line are kept here.
 */
class PhaseLockLoop(
    val baseRate: Float,
    private val outBeatsMs: IntArray,
    private val incBeatsMs: IntArray,
    private val periodMs: Double,
) {
    private val gate = TickGate(PhaseLock.EASE_INTERVAL_MS)
    private val lock = PhaseLock(baseRate, rampMs = RAMP_MS)

    /** The rate applied to the incoming track now. */
    var rate: Float = baseRate
        private set

    var samples: Int = 0
        private set
    var withinTwentyMs: Int = 0
        private set
    var maxAbsErrorMs: Double = 0.0
        private set
    val nudges: Int get() = lock.nudges

    class Tick(
        val errorMs: Double?,
        val rate: Float,
        val rateChanged: Boolean,
        val nudgeStarted: Boolean,
        val medianMs: Double?,
    )

    /** The beat offset right now (positive: the incoming beat is early), or null without a grid around the positions. */
    fun errorNow(
        outPositionMs: Long,
        incPositionMs: Long,
    ): Double? = BeatPhase.errorMs(outBeatsMs, outPositionMs, incBeatsMs, incPositionMs, baseRate, periodMs)

    /** One frame: null when no tick is due, else what was measured and the rate to apply. */
    fun tick(
        nowMs: Long,
        progress: Float,
        outPositionMs: Long,
        incPositionMs: Long,
    ): Tick? {
        if (!gate.due(nowMs)) return null
        val error = errorNow(outPositionMs, incPositionMs)
        if (error != null) {
            samples++
            if (abs(error) <= WITHIN_MS) withinTwentyMs++
            maxAbsErrorMs = max(maxAbsErrorMs, abs(error))
        }
        val nudgesBefore = lock.nudges
        val target = lock.update(nowMs, progress, error)
        val next = RateSlew.step(rate, target)
        val changed = next != rate
        rate = next
        return Tick(error, rate, changed, lock.nudges != nudgesBefore, lock.lastMedianMs)
    }

    /** The `match done` statistics. */
    fun summary(): String {
        val share = if (samples > 0) "${round(100.0 * withinTwentyMs / samples).toInt()}%" else "n/a"
        return "samples=$samples within20ms=$share maxAbsMs=${tenth(maxAbsErrorMs)} nudges=$nudges rate=$rate"
    }

    companion object {
        /** A nudge of [PhaseLock.NUDGE] takes this long to be reached (and again to be left) at [PhaseLock.EASE_STEP] per tick. */
        const val RAMP_MS = 600L
        const val WITHIN_MS = 20.0

        fun tenth(value: Double): Double = round(value * 10.0) / 10.0
    }
}
