/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix phase B3: keeping the beats of a tempo-matched mix together. The sampling
 * (a median of a few phase samples, an 8 ms deadband, active until progress 0.9) follows the loop recorded from Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009), plans/piece3-automix.md section 1.4 ("Phase lock"). B2 tuning departs from it where
 * Obsidian's rule was crude: the correction is proportional to the error (bounded, slewed) instead of a fixed 3% nudge with a
 * settle. The listening test of B2 departs further (B3): a freshly started player reports a wrong position for its first moments,
 * so those samples are ignored ([PhaseLockLoop.SETTLE_MS]); the first settled error calibrates the start latency of the next
 * mix ([BeatPhase.calibratedLatencyMs]); and short blends get a shorter correction horizon ([PhaseLock.horizonFor]). The code is
 * original and pure: time is passed in, so every rule runs in the JVM tests. The Android side only measures the two playback
 * positions, calls this, and applies the rates it returns.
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
     * it should speed up. (Both are possible: the lock corrects either way around the matched rate.) Null when either position has no beat grid around it.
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
     * The beat grid with the tracker's beat-to-beat jitter taken out: every beat is replaced by the value at its index of the
     * straight line fitted (least squares) through its [halfWindow] neighbours on each side. B4 found that the stored grids of the
     * B2 session move by a median of 17 ms from one beat to the next against their own local tempo (an onset tracker's frame and
     * onset noise; the steadiest electronic tracks show it too), so a phase error measured against the raw grids moves by about
     * 25 ms from beat to beat even when the audio does not move at all: no lock can hold "within 20 ms" against that. A
     * nine-beat fit keeps every tempo change slower than about two bars and removes the jitter.
     */
    fun smoothedGrid(
        beatsMs: IntArray,
        halfWindow: Int = SMOOTH_HALF_WINDOW,
    ): IntArray {
        if (beatsMs.size < 3 || halfWindow <= 0) return beatsMs.copyOf()
        // A gap (a stretch where the tracker found no beat) or a doubled beat breaks the grid into segments; the fit never
        // reaches across one, so it does not bend the beats on either side of it.
        val steps = IntArray(beatsMs.size - 1) { beatsMs[it + 1] - beatsMs[it] }
        val typical = steps.sorted()[steps.size / 2]
        val segment = IntArray(beatsMs.size)
        // Second review (L12): an extra beat makes two steps that together are about one beat (200 + 300 at 500 ms), where one
        // misplaced beat makes two that together are two (630 + 370) and is put back on the line by the fit. The grid is cut
        // on both sides of an extra beat, so the beats around it keep their raw places.
        val extraBeat = { k: Int -> k >= 1 && k < steps.size && steps[k - 1] + steps[k] < typical * 3 / 2 }
        for (i in 1 until beatsMs.size) {
            val step = steps[i - 1]
            val cut = step > typical * 3 / 2 || step < typical / 2 || extraBeat(i) || extraBeat(i - 1)
            segment[i] = segment[i - 1] + if (cut) 1 else 0
        }
        val changeNear = tempoChanges(beatsMs, segment, halfWindow)
        return IntArray(beatsMs.size) { i ->
            // Fix round (review M3): a straight line bends a real tempo change (22 ms at a 4% step), so the raw beats stay there.
            if (changeNear[i]) return@IntArray beatsMs[i]
            var from = maxOf(0, i - halfWindow)
            var to = minOf(beatsMs.size - 1, i + halfWindow)
            while (segment[from] != segment[i]) from++
            while (segment[to] != segment[i]) to--
            if (to - from < 2) return@IntArray beatsMs[i]
            val n = to - from + 1
            var sk = 0.0
            var st = 0.0
            for (k in from..to) {
                sk += k
                st += beatsMs[k]
            }
            val mk = sk / n
            val mt = st / n
            var num = 0.0
            var den = 0.0
            for (k in from..to) {
                num += (k - mk) * (beatsMs[k] - mt)
                den += (k - mk) * (k - mk)
            }
            val slope = if (den > 0.0) num / den else 0.0
            round(mt + slope * (i - mk)).toInt()
        }
    }

    /** Beats on each side of the fit in [smoothedGrid]. */
    const val SMOOTH_HALF_WINDOW = 4

    /**
     * Fix round (review M3): left and right local tempi further apart than this mark a tempo change ([tempoChanges]). The first
     * version used four-beat slopes and 2.5%; against the trackers' 17 ms jitter that flagged a quarter of all beats on both the
     * B2 grids and the annotated set and took most of the smoothing away. Eight-beat slopes halve the noise, and 3% flags 7 to
     * 12% of beats while still catching a 4% step.
     */
    const val TEMPO_CHANGE = 0.03

    /**
     * Which beats have a tempo change within [halfWindow] of them, where a straight-line fit would bend it. The local tempo on
     * each side of beat `i` is the median of the eight-beat slopes `(b[k+8] - b[k]) / 8` for the five slopes that end at or
     * before `i` and the five that start at or after it: a median, so one beat the tracker misplaced (it moves two of the five
     * slopes) is not a change, while a real step moves all of them. A side that reaches across a gap does not count.
     */
    internal fun tempoChanges(
        beatsMs: IntArray,
        segment: IntArray,
        halfWindow: Int,
    ): BooleanArray {
        val n = beatsMs.size
        val near = BooleanArray(n)
        val reach = CHANGE_SPAN + CHANGE_SLOPES - 1
        for (i in reach until n - reach) {
            if (segment[i - reach] != segment[i] || segment[i + reach] != segment[i]) continue
            val left = DoubleArray(CHANGE_SLOPES) { slope(beatsMs, i - reach + it) }.sorted()
            val right = DoubleArray(CHANGE_SLOPES) { slope(beatsMs, i + it) }.sorted()
            val l = left[left.size / 2]
            val r = right[right.size / 2]
            if (l > 0.0 && abs(r / l - 1.0) > TEMPO_CHANGE) {
                for (j in maxOf(0, i - halfWindow)..minOf(n - 1, i + halfWindow)) near[j] = true
            }
        }
        return near
    }

    private fun slope(
        beatsMs: IntArray,
        from: Int,
    ): Double = (beatsMs[from + CHANGE_SPAN] - beatsMs[from]) / CHANGE_SPAN.toDouble()

    private const val CHANGE_SPAN = 8
    private const val CHANGE_SLOPES = 5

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
     * The start latency that would have put the incoming beat exactly on the outgoing one. The pre-roll assumed [usedLatencyMs];
     * the first settled phase error ([settledErrorMs], in ms of the outgoing track's media time, which is [userSpeed] times the
     * clock) says how far that was off. An early incoming beat (positive error) means the cue was pre-rolled too far: the
     * latency was overestimated, so the next one is smaller. A late beat (negative error) means it was underestimated, so the
     * next one is larger. Never below 0.
     */
    fun calibratedLatencyMs(
        usedLatencyMs: Long,
        settledErrorMs: Double,
        userSpeed: Float = 1f,
    ): Long = round(usedLatencyMs - settledErrorMs / userSpeed.coerceAtLeast(0.1f)).toLong().coerceAtLeast(0L)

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

/**
 * The start latency the pre-roll has to cover: the time from the start command until the incoming beat really sounds where the
 * plan put it. B2 measured the time to the first "playing" report, which turned out to be the wrong event (the player reports
 * a position before it renders, and corrects it after), so B3 calibrates it from the first settled phase error of each matched
 * mix instead ([BeatPhase.calibratedLatencyMs]). The estimate is the median of the last five.
 */
class StartLatencyTracker(
    private val initialMs: Long = DEFAULT_MS,
) {
    private val samples = ArrayDeque<Long>()

    fun record(latencyMs: Long) {
        if (latencyMs !in 0L..MAX_PLAUSIBLE_MS) return
        samples.addLast(latencyMs)
        while (samples.size > WINDOW) samples.removeFirst()
    }

    /** What [calibrate] took from one mix: the latency its settled error implies, and what went into the estimate. */
    class Calibration(
        val inferredMs: Long,
        val recordedMs: Long,
    )

    /**
     * Learns from one matched mix: the latency its first settled error implies ([BeatPhase.calibratedLatencyMs]) goes into the
     * estimate, bounded to [MAX_STEP_MS] either side of the current estimate (the latency varies from mix to mix, so a single
     * mix is a nudge to a prior, never a jump). Null, and nothing recorded, when [preRollClamped]: the held cue was cut at the
     * planner's limit, so the settled error is the cut (the whole shortfall), not the latency, and recording it would feed its
     * own shortfall back into the next pre-roll (the B3 review's ratchet). The lock still works on that mix; only the
     * calibration skips it.
     */
    fun calibrate(
        usedMs: Long,
        settledErrorMs: Double,
        userSpeed: Float,
        preRollClamped: Boolean,
    ): Calibration? {
        if (preRollClamped) return null
        val inferred = BeatPhase.calibratedLatencyMs(usedMs, settledErrorMs, userSpeed)
        val now = estimateMs()
        val recorded = inferred.coerceIn(now - MAX_STEP_MS, now + MAX_STEP_MS).coerceAtLeast(0L)
        record(recorded)
        return Calibration(inferred, recorded)
    }

    /** The estimate, or [initialMs] before anything was measured. */
    fun estimateMs(): Long {
        if (samples.isEmpty()) return initialMs
        val sorted = samples.sorted()
        return sorted[sorted.size / 2]
    }

    companion object {
        /** Before anything was measured: the first B2 listening test settled at 150-250 ms on the owner's phone. */
        const val DEFAULT_MS = 180L
        const val WINDOW = 5
        const val MAX_PLAUSIBLE_MS = 800L

        /** One mix moves the estimate by at most this much (the B2 log implied 94, 168 and 246 ms for three mixes in a row). */
        const val MAX_STEP_MS = 80L
    }
}

/**
 * The phase lock of one matched mix. [baseRate] is the matched incoming rate (relative to the outgoing track). Every call to
 * [update] gets the clock, the mix progress and the latest phase error ([BeatPhase.errorMs]) and returns the rate the incoming
 * track should be heard at: [baseRate] while the median of the last [SAMPLES] errors is inside the deadband, else [baseRate]
 * moved in proportion to that median: the speed change that would close the error in [horizonMs], at most [MAX_CORRECTION] (5%)
 * either way. The result is kept within [minRate]..[maxRate] (0.9 and 1.1). The caller slews it (see [RateSlew]), so the
 * applied rate moves in small steps. The loop is closed on the measurement itself: nothing assumes how far a correction moved
 * the phase, and the median window slides, so a correction is always judged by the newest samples.
 */
class PhaseLock(
    private val baseRate: Float,
    private val minRate: Float = MIN_RATE,
    private val maxRate: Float = MAX_RATE,
    private val horizonMs: Double = HORIZON_MS,
    /** The most a correction moves the rate either way (B4: the nudge phase uses a wider bound than the slow lock). */
    private val maxCorrection: Float = MAX_CORRECTION,
    /** The median window ([SAMPLES] for the slow lock; the nudge uses a shorter one, so it reacts and stops sooner). */
    private val samples: Int = SAMPLES,
) {
    private val minSamples = minOf(MIN_SAMPLES, samples)
    private val window = DoubleArray(samples)
    private var filled = 0
    private var next = 0
    private var correcting = false
    private var heldWanted = 0f
    private var reversalVotes = 0

    /** The last median error in ms (what the log shows), null before the first [MIN_SAMPLES] samples. */
    var lastMedianMs: Double? = null
        private set

    /** The first median ever taken: the error before any correction acted (null until [MIN_SAMPLES] samples came in). */
    var firstMedianMs: Double? = null
        private set

    /** How many times a correction has started (the error left the deadband). */
    var corrections: Int = 0
        private set

    /** The correction asked for now, as a fraction of [baseRate] (0 inside the deadband). */
    var correction: Float = 0f
        private set

    @Suppress("UNUSED_PARAMETER")
    fun update(
        nowMs: Long,
        progress: Float,
        errorMs: Double?,
    ): Float {
        if (progress >= ACTIVE_UNTIL_PROGRESS) {
            reset()
            return baseRate
        }
        if (errorMs == null || errorMs.isNaN()) return rateFor(correction)
        window[next] = errorMs
        next = (next + 1) % samples
        if (filled < samples) filled++
        if (filled < minSamples) return baseRate
        // The median of what there is (3 samples at first, up to 5): reacts after 300 ms but is smoother as the window fills.
        val median = window.copyOf(filled).sorted()[filled / 2]
        lastMedianMs = median
        if (firstMedianMs == null) firstMedianMs = median
        // Positive error: the incoming beat is early, slow it; negative: it is late, speed it up.
        val asked = if (abs(median) <= DEADBAND_MS) 0f else (-median / horizonMs).toFloat().coerceIn(-maxCorrection, maxCorrection)
        // A noisy measurement must not swing the rate back and forth: reversing a correction takes two medians in a row on the
        // other side (the B2 log's errors jump by 40-50 ms between neighbouring ticks). Starting one or ending one is immediate.
        val reversing = heldWanted != 0f && asked != 0f && (asked > 0f) != (heldWanted > 0f)
        reversalVotes = if (reversing) reversalVotes + 1 else 0
        val wanted = if (reversing && reversalVotes < REVERSAL_VOTES) heldWanted else asked
        heldWanted = wanted
        val rate = (baseRate * (1f + wanted)).coerceIn(minRate, maxRate)
        // Clamped to nothing (the base is at the limit): no room to move the phase this way.
        correction = if (rate == baseRate) 0f else (rate - baseRate) / baseRate
        val now = correction != 0f
        if (now && !correcting) corrections++
        correcting = now
        return rate
    }

    private fun rateFor(fraction: Float): Float = (baseRate * (1f + fraction)).coerceIn(minRate, maxRate)

    private fun reset() {
        heldWanted = 0f
        reversalVotes = 0
        filled = 0
        next = 0
        correction = 0f
        correcting = false
    }

    companion object {
        /** The correction horizon for a blend of [blendMs]: a quarter of it, between [MIN_HORIZON_MS] and [HORIZON_MS]. */
        fun horizonFor(blendMs: Long): Double = (blendMs / 4.0).coerceIn(MIN_HORIZON_MS, HORIZON_MS)

        /** The median window: up to this many samples, but the lock acts from [MIN_SAMPLES]. */
        const val SAMPLES = 5
        const val MIN_SAMPLES = 3

        /** Medians in a row on the other side of a running correction before it reverses. */
        const val REVERSAL_VOTES = 2
        const val DEADBAND_MS = 8.0

        /** The correction closes an error in about this long: a 40 ms error asks for 2%, 100 ms or more for the 5% bound. */
        const val HORIZON_MS = 2_000.0

        /** A short blend has no time for the long horizon: a quarter of the blend, but at least a second (see [horizonFor]). */
        const val MIN_HORIZON_MS = 1_000.0

        /** The most the correction moves the rate either way (B3: 5%, up from 3%, so a 100 ms error closes inside a short blend). */
        const val MAX_CORRECTION = 0.05f
        const val ACTIVE_UNTIL_PROGRESS = 0.9f

        /** The matched rate of a mix is never more than 10% away from the user's own speed, either way. */
        const val MIN_RATE = 0.9f
        const val MAX_RATE = 1.1f

        /** The rate moves by at most this much every [EASE_INTERVAL_MS] (3% a second; B2 had 5%, which can wobble audibly). */
        const val EASE_STEP = 0.003f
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
 * The slow rate changes of B2: the return to normal speed after a matched mix, and the outgoing track's move toward the meeting
 * tempo during the blend. Both follow a smooth (cosine) curve, so there is no kink at either end, and both are far gentler than
 * [PhaseLock.EASE_STEP] per tick (the first build eased back at 5% a second, faster than DJs move a pitch fader).
 */
object RateEase {
    /** The return to normal speed takes 8 bars of the playing song, held to 10-20 s (DJ practice: slow, in inaudible steps). */
    const val BACK_BARS = 8
    const val BACK_MIN_MS = 10_000L
    const val BACK_MAX_MS = 20_000L

    /** The outgoing track reaches the meeting tempo over half the blend, held to 2-6 s. */
    const val OUTGOING_RAMP_MIN_MS = 2_000L
    const val OUTGOING_RAMP_MAX_MS = 6_000L

    /** 0..1 through a raised-cosine curve (slope 0 at both ends, at most 1.57 times the straight line in the middle). */
    fun smooth(fraction: Float): Float {
        val f = fraction.coerceIn(0f, 1f)
        return (0.5 - 0.5 * kotlin.math.cos(kotlin.math.PI * f)).toFloat()
    }

    /** The rate [elapsedMs] into a change of [durationMs] from [from] to [to]. */
    fun rateAt(
        from: Float,
        to: Float,
        elapsedMs: Long,
        durationMs: Long,
    ): Float {
        if (durationMs <= 0L) return to
        return from + (to - from) * smooth(elapsedMs.toFloat() / durationMs)
    }

    /** How long the return to 1.0 takes for a song of beat period [beatMs] (media ms) playing at [rate] and the user's [userSpeed]. */
    fun backMs(
        beatMs: Double,
        rate: Float,
        userSpeed: Float = 1f,
    ): Long {
        if (beatMs <= 0.0 || rate <= 0f || userSpeed <= 0f) return BACK_MIN_MS
        // On the clock a bar lasts its media length divided by everything that speeds the song up: the rate and the user's speed.
        return kotlin.math
            .round(BACK_BARS * 4 * beatMs / (rate * userSpeed))
            .toLong()
            .coerceIn(BACK_MIN_MS, BACK_MAX_MS)
    }

    fun outgoingRampMs(fadeMs: Long): Long = (fadeMs / 2).coerceIn(OUTGOING_RAMP_MIN_MS, OUTGOING_RAMP_MAX_MS)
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
 * [PhaseLock.EASE_STEP] per tick ([RateSlew], so a correction is a ramp, never a step). With the B2 split the outgoing track
 * also moves, from [outgoingStart] to [outgoingTarget] over [outgoingRampMs]; the incoming track is heard at its (locked)
 * relative rate times the outgoing speed, so the pair keeps one tempo while both move. The engine only feeds it positions and
 * applies [Tick.incomingRate] and [Tick.outgoingRate]; the statistics for the `match done` log line are kept here.
 *
 * B4 fix round: a burst stops the moment its measurement is gone (H1); a mix whose positions the nudge cannot trust drops the
 * nudge and its hold at once and runs on the slow lock, which takes every sample of moving players as B3 did (H2); the
 * statistics are kept on the raw grids as well as on the smoothed ones the loop steers by (H3); a burst needs two medians that
 * agree (M1); the drift feed-forward needs two beats that agree and is off unless asked for (M4); after a burst only the way
 * back to the base is fast (M5).
 */
class PhaseLockLoop(
    val baseRate: Float,
    outBeatsMs: IntArray,
    incBeatsMs: IntArray,
    private val periodMs: Double,
    private val outgoingTarget: Float = 1f,
    private val outgoingRampMs: Long = 0L,
    private val outgoingStart: Float = 1f,
    horizonMs: Double = PhaseLock.HORIZON_MS,
    /** B4: start with a nudge (see [NudgePolicy]): a fast, measured correction while the incoming track is held quiet. */
    private val nudgeEnabled: Boolean = false,
    /** The planned blend length, for the nudge decision (how much of it the deadline leaves). */
    private val blendMs: Long = 0L,
    /** B4: measure against the grids with the tracker's beat-to-beat jitter taken out ([BeatPhase.smoothedGrid]). */
    private val smoothGrids: Boolean = true,
    /**
     * B4 fix round (review M4): the drift feed-forward, off by default. Scored against the ground-truth beats of 30 generated AAM songs
     * (`AnnotatedPairsReplayTest`) it adds nothing (36% within 20 ms without it, 35% with it); its gain on the smoothed
     * yardstick is the loop agreeing with its own grid. Kept behind this switch so the replays can still measure it.
     */
    private val driftEnabled: Boolean = false,
) {
    private val rawOutBeatsMs = outBeatsMs
    private val rawIncBeatsMs = incBeatsMs
    private val outBeatsMs = if (smoothGrids) BeatPhase.smoothedGrid(outBeatsMs) else outBeatsMs
    private val incBeatsMs = if (smoothGrids) BeatPhase.smoothedGrid(incBeatsMs) else incBeatsMs
    private val outMeanMs = meanInterval(this.outBeatsMs)
    private val incMeanMs = meanInterval(this.incBeatsMs)

    /**
     * B4: how far the two tracks' local tempi have drifted from their average ratio (the one the matched rate is built on) at
     * these positions, as a factor on the rate (1 when they have not, or without smoothed grids). Live and older recordings
     * move their tempo by a percent or more over a minute; a lock that only corrects the offset follows such a drift with a
     * lag of drift x horizon. Held to [MAX_DRIFT] either way.
     *
     * Fix round (review M4): the local tempo is the median step over [DRIFT_SPAN] beats each side, and a drift is only used when
     * it is more than [DRIFT_MIN] here and one beat earlier, the same way; then the smaller of the two is used. A grid that
     * wobbles around a steady tempo (the tracker's jitter) therefore gives 1, not a tempo wobble of the incoming track.
     */
    fun driftFactor(
        outPositionMs: Long,
        incPositionMs: Long,
    ): Float {
        if (!smoothGrids || !driftEnabled || outMeanMs <= 0.0 || incMeanMs <= 0.0) return 1f
        val now = localDrift(outPositionMs, incPositionMs) ?: return 1f
        val before = localDrift(outPositionMs - outMeanMs.toLong(), incPositionMs - incMeanMs.toLong()) ?: return 1f
        val a = now - 1.0
        val b = before - 1.0
        if (abs(a) <= DRIFT_MIN || abs(b) <= DRIFT_MIN || (a > 0.0) != (b > 0.0)) return 1f
        val d = if (abs(a) < abs(b)) a else b
        return (1.0 + d).toFloat().coerceIn(1f - MAX_DRIFT, 1f + MAX_DRIFT)
    }

    private fun localDrift(
        outPositionMs: Long,
        incPositionMs: Long,
    ): Double? {
        val o = localInterval(outBeatsMs, outPositionMs) ?: return null
        val i = localInterval(incBeatsMs, incPositionMs) ?: return null
        return (i / incMeanMs) / (o / outMeanMs)
    }

    private fun localInterval(
        beats: IntArray,
        positionMs: Long,
    ): Double? {
        if (beats.size < 2 || positionMs < beats.first() || positionMs > beats.last()) return null
        val j = MatchedMixPlanner.nearestIndex(beats, positionMs)
        val from = maxOf(0, j - DRIFT_SPAN)
        val to = minOf(beats.size - 1, j + DRIFT_SPAN)
        if (to <= from) return null
        // The median step around here, so a gap where the tracker found no beat does not read as a slow tempo.
        val steps = IntArray(to - from) { beats[from + it + 1] - beats[from + it] }.sorted()
        return steps[steps.size / 2].toDouble()
    }

    private val gate = TickGate(PhaseLock.EASE_INTERVAL_MS)
    private val nudgeLock =
        PhaseLock(baseRate, RELATIVE_MIN, RELATIVE_MAX, NudgePolicy.HORIZON_MS, NudgePolicy.MAX_RATE, NudgePolicy.SAMPLES)
    private var nudgeState = if (nudgeEnabled) NudgeState.WAITING else NudgeState.DONE
    private var nudgeAborted = false
    private var nudgeStartedAtMs = 0L
    private var nudgeEndedAtMs = 0L
    private var nudgePeak = 0f
    private var pendingDirection = 0
    private var pendingVotes = 0
    private val nudgeLog = ArrayDeque<String>()

    /** After a burst ended (not by a skip) the rate is still on its way back to the base, at the nudge's step (review M5). */
    private var unwindingBurst = false

    /** The rate relative to where it rests (the base times the drift), minus 1, at the last tick. */
    private var lastRelative = 0f
    private var cap = if (nudgeEnabled) NudgePolicy.RAMP_HOLD_GAIN else 1f
    private var capAtMs: Long? = null

    private var lateStart = false

    /** When the commanded rate came back within [NudgePolicy.RELEASE_WITHIN] after a burst, null before that. */
    private var backAtMs: Long? = null

    private enum class NudgeState { WAITING, ACTIVE, DONE }

    /** How the nudge ended or why it did not happen (a [NudgePolicy] reason), null while it is still open or when it is off. */
    var nudgeResult: String? = null
        private set

    /** The median the nudge decided on, in ms (positive: the incoming beat was early). */
    var nudgeMeasuredMs: Double? = null
        private set

    /**
     * The median offset when the nudge ended: what was left after it. Null when the nudge ended without a fresh measurement
     * (fix round, review H1): a stale median is never reported as what was left.
     */
    var nudgeResidualMs: Double? = null
        private set

    /** How long the burst ran, in ms (0 when none). */
    var nudgeDurationMs: Long = 0L
        private set

    /** True while the incoming track is held quiet for the nudge (see [incomingCap]). */
    val nudgeOpen: Boolean get() = nudgeState != NudgeState.DONE

    /** True after a skip stopped a running nudge and the rate is still on its way back to the base. */
    val unwinding: Boolean get() = nudgeAborted && rate != baseRate

    /** Lines for the log (`nudge=...`), oldest first; each is returned once. */
    fun takeNudgeLog(): String? = nudgeLog.removeFirstOrNull()

    // The lock works on the rate relative to the outgoing track with room either side of the base (a pair at the 10% limit has
    // none inside 0.9..1.1); what is heard (relative x outgoing speed) is held to 0.9..1.1 below.
    private val lock = PhaseLock(baseRate, RELATIVE_MIN, RELATIVE_MAX, horizonMs)
    private var startedAtMs = 0L
    private var started = false

    /** The locked rate of the incoming track relative to the outgoing one now. */
    var rate: Float = baseRate
        private set

    /** The speed of the outgoing track now (relative to the user's own speed). */
    var outgoingRate: Float = outgoingStart
        private set

    /** What the incoming track is heard at now (relative to the user's own speed): the locked rate times the outgoing speed. */
    val incomingRate: Float get() = rate * outgoingRate

    /** The incoming rate before the first tick: the whole tempo change on top of where the outgoing track is. */
    val initialIncomingRate: Float get() = baseRate * outgoingStart

    var samples: Int = 0
        private set
    var withinTwentyMs: Int = 0
        private set
    var maxAbsErrorMs: Double = 0.0
        private set

    /** Every sample, the settling ones too (the plan's acceptance, "within 20 ms for 90% of the mix", counts them all). */
    var allSamples: Int = 0
        private set
    var allWithinTwentyMs: Int = 0
        private set
    val corrections: Int get() = lock.corrections

    /**
     * Fix round (review H3): the same samples scored against the raw grids, not the smoothed ones the loop steers by. The
     * smoothed figure measures the loop against its own model; this one keeps the tracker's beat placement as the yardstick.
     */
    var allRawSamples: Int = 0
        private set
    var allRawWithinTwentyMs: Int = 0
        private set
    var audibleRawSamples: Int = 0
        private set
    var audibleRawWithinTwentyMs: Int = 0
        private set

    /**
     * The phase error of the mix once the incoming player's position had settled and before any correction acted (the median of
     * the first settled samples), or null until then. Positive: the incoming beat started early. The engine turns it into the
     * next mix's start latency ([BeatPhase.calibratedLatencyMs]). Without a trusted nudge measurement it comes from the slow lock.
     */
    val settledErrorMs: Double? get() = nudgeLock.firstMedianMs ?: lock.firstMedianMs

    /**
     * Second review (M9): what the engine may calibrate the start latency from. [settledErrorMs], unless it is the slow lock's
     * and a sample of positions the nudge could not trust went into it: such a sample carries an unknown source bias (a
     * fallback clock, two output paths), which the calibration would take for a start-latency error and hand to the next mix.
     */
    val calibrationErrorMs: Double?
        get() = nudgeLock.firstMedianMs ?: lock.firstMedianMs.takeUnless { untrustedInFirstMedian }

    /** True once an untrusted sample was fed to the slow lock before its first median (see [calibrationErrorMs]). */
    private var untrustedInFirstMedian = false

    /** The samples counted after the nudge was over (or from the settle on when there is none): the audible part of the blend. */
    var audibleSamples: Int = 0
        private set
    var audibleWithinTwentyMs: Int = 0
        private set

    /**
     * The incoming gain the planned curve may not exceed now. Without a nudge always 1. With one: [NudgePolicy.RAMP_HOLD_GAIN]
     * (-18 dB) while the nudge waits for its measurement and through the first [NudgePolicy.RAMP_HOLD_MS] of a burst,
     * [NudgePolicy.HOLD_GAIN] (-14 dB) for the rest of the burst and, after it, until the rate is back within
     * [NudgePolicy.RELEASE_WITHIN] of its base; then 1. It rises at most [NudgePolicy.RELEASE_PER_SECOND] and never jumps up.
     */
    fun incomingCap(
        nowMs: Long,
        progress: Float = 0f,
    ): Float {
        if (!nudgeEnabled) return 1f
        if (!started && capAtMs == null && !NudgePolicy.windowOpen(progress)) {
            // Second review (L15): a mix that starts past the nudge's window (a short late fade) has no nudge to hold for; its
            // first tick ends the nudge as `window-closed`.
            lateStart = true
            cap = 1f
        }
        val target =
            when (nudgeState) {
                NudgeState.WAITING -> {
                    if (lateStart) 1f else NudgePolicy.RAMP_HOLD_GAIN
                }

                NudgeState.ACTIVE -> {
                    if (nowMs - nudgeStartedAtMs < NudgePolicy.RAMP_HOLD_MS) NudgePolicy.RAMP_HOLD_GAIN else NudgePolicy.HOLD_GAIN
                }

                NudgeState.DONE -> {
                    if ((unwindingBurst || unwinding) && abs(lastRelative) > NudgePolicy.RELEASE_WITHIN) {
                        backAtMs = null
                        NudgePolicy.HOLD_GAIN
                    } else if (nudgeDurationMs > 0L) {
                        // The rate just set is heard only once the output buffer has played out: hold on for that long too.
                        val back = backAtMs ?: nowMs.also { backAtMs = it }
                        if (nowMs - back < NudgePolicy.HEARD_LAG_MS) NudgePolicy.HOLD_GAIN else 1f
                    } else {
                        1f
                    }
                }
            }
        val last = capAtMs
        // Second review (L8): frames stop during a pause or a stall; the first one after it must not lift the cap by 0.6 x the
        // whole gap in one step, so one frame counts for at most [CAP_FRAME_MAX_MS].
        val elapsed = if (last == null) 0L else (nowMs - last).coerceIn(0L, CAP_FRAME_MAX_MS)
        cap = if (target <= cap) target else minOf(target, cap + NudgePolicy.RELEASE_PER_SECOND * elapsed / 1000f)
        capAtMs = nowMs
        return cap
    }

    /** A skip during the blend: a running burst stops now and the rate goes back to the base (the ramp of a skip is not a nudge). */
    fun abortNudge(nowMs: Long) {
        if (nudgeState == NudgeState.ACTIVE) nudgeAborted = true
        if (nudgeState != NudgeState.DONE) finishNudge(nowMs, NudgePolicy.REASON_SKIP, fresh = false)
    }

    private fun finishNudge(
        nowMs: Long,
        reason: String,
        fresh: Boolean,
    ) {
        val ran = nudgeState == NudgeState.ACTIVE
        nudgeState = NudgeState.DONE
        nudgeEndedAtMs = nowMs
        nudgeResult = reason
        nudgeResidualMs = if (fresh) nudgeLock.lastMedianMs else null
        nudgeDurationMs = if (ran) nowMs - nudgeStartedAtMs else 0L
        if (ran && !nudgeAborted) unwindingBurst = true
        val kind =
            when {
                ran -> "burst"
                reason == NudgePolicy.REASON_UNTRUSTED || reason == NudgePolicy.REASON_NO_MEASUREMENT -> "off"
                else -> "none"
            }
        nudgeLog +=
            "nudge=$kind method=rate result=$reason measuredMs=${nudgeMeasuredMs?.let { tenth(it) } ?: "n/a"} " +
            "residualMs=${nudgeResidualMs?.let { tenth(it) } ?: "n/a"} burstMs=$nudgeDurationMs peakPct=${tenth(nudgePeak * 100.0)}"
    }

    /**
     * One tick of the nudge phase: the target rate (relative, before the slew). [sample] is this tick's offset when the nudge may
     * use it (settled, moving and trusted), else null. Moves the state on a confirmed median and at the end.
     */
    private fun nudgeTarget(
        nowMs: Long,
        progress: Float,
        sample: Double?,
        settling: Boolean,
    ): Float {
        val active = nudgeState == NudgeState.ACTIVE
        if (sample != null) nudgeLock.update(nowMs, progress, sample)
        if (!NudgePolicy.windowOpen(progress)) {
            // Out of time: whatever is left is the slow lock's.
            finishNudge(nowMs, if (active) NudgePolicy.REASON_DEADLINE else NudgePolicy.REASON_LATE, fresh = active && sample != null)
            return baseRate
        }
        if (active && sample == null) {
            // Review H1: the measurement is gone (a stalled player, a source that changed); a burst never pushes on an old median.
            finishNudge(nowMs, NudgePolicy.REASON_LOST, fresh = false)
            return baseRate
        }
        if (!active && !settling && nowMs - startedAtMs - PhaseLockLoop.SETTLE_MS >= NudgePolicy.MEASURE_WINDOW_MS) {
            // Review H2: no confirmed measurement in time. The hold is released and the slow lock runs alone.
            finishNudge(nowMs, NudgePolicy.REASON_NO_MEASUREMENT, fresh = false)
            return baseRate
        }
        if (sample == null) {
            // Second review (L7): two medians count as agreeing only on consecutive measured ticks.
            pendingVotes = 0
            return baseRate
        }
        val median = nudgeLock.lastMedianMs ?: return baseRate
        if (!active) {
            val heard = rate * outgoingRate
            val decision =
                NudgePolicy.decide(
                    median,
                    progress,
                    blendMs,
                    rateRoomUp = PhaseLock.MAX_RATE / heard - 1f,
                    rateRoomDown = 1f - PhaseLock.MIN_RATE / heard,
                )
            when (decision) {
                is NudgePolicy.Decision.Skip -> {
                    nudgeMeasuredMs = median
                    finishNudge(nowMs, decision.reason, fresh = true)
                    return baseRate
                }

                is NudgePolicy.Decision.Burst -> {
                    // Review M1: one median can be off by a third of a bad sample; the burst starts on the second that agrees.
                    if (decision.direction == pendingDirection) pendingVotes++ else pendingVotes = 1
                    pendingDirection = decision.direction
                    if (pendingVotes < NudgePolicy.CONFIRM_MEDIANS) return baseRate
                    nudgeMeasuredMs = median
                    nudgeState = NudgeState.ACTIVE
                    nudgeStartedAtMs = nowMs
                    nudgeLog +=
                        "nudge=start method=rate measuredMs=${tenth(median)} direction=${decision.direction} " +
                        "expectedMs=${decision.expectedMs} partial=${decision.partial}"
                }
            }
        }
        val command = NudgePolicy.command(median, lastRelative)
        // Over when nothing is left to ask for and this tick's measurement agrees; a command of 0 on a median that is still out
        // (the burst it predicts has not reached the ear yet) only holds the rate for a tick.
        if (command == 0f && abs(median) <= NudgePolicy.DONE_WITHIN_MS) {
            finishNudge(nowMs, NudgePolicy.REASON_SETTLED, fresh = true)
            return baseRate
        }
        if (nowMs - nudgeStartedAtMs >= NudgePolicy.MAX_BURST_MS) {
            finishNudge(nowMs, NudgePolicy.REASON_DEADLINE, fresh = true)
            return baseRate
        }
        return baseRate * (1f + command)
    }

    class Tick(
        val errorMs: Double?,
        /** The locked relative rate (what [PhaseLock] asked for after the slew). */
        val rate: Float,
        val incomingRate: Float,
        val outgoingRate: Float,
        val incomingChanged: Boolean,
        val outgoingChanged: Boolean,
        val correctionStarted: Boolean,
        val medianMs: Double?,
        /** True while the position of the incoming player cannot be trusted yet (its first [SETTLE_MS]): no sample was used. */
        val settling: Boolean = false,
        /** The error against the raw grids (fix round, review H3); equal to [errorMs] without smoothing. */
        val rawErrorMs: Double? = null,
    )

    /** The beat offset right now (positive: the incoming beat is early), or null without a grid around the positions. */
    fun errorNow(
        outPositionMs: Long,
        incPositionMs: Long,
    ): Double? = BeatPhase.errorMs(outBeatsMs, outPositionMs, incBeatsMs, incPositionMs, rate, periodMs)

    /**
     * Review L6: true when a position sits in a gap of its grid (the two beats around it more than 1.5 typical beats apart) or,
     * since the second review (L12), next to a doubled beat (less than 0.75 apart).
     * There the nearest stored beat is half a beat away and the error wraps, so such a sample steers nothing.
     */
    private fun inGap(
        beats: IntArray,
        positionMs: Long,
        typicalMs: Double,
    ): Boolean {
        if (beats.size < 2 || typicalMs <= 0.0) return false
        val j = MatchedMixPlanner.nearestIndex(beats, positionMs)
        val lo = if (positionMs >= beats[j]) j else j - 1
        val hi = lo + 1
        if (lo < 0 || hi >= beats.size) return false
        // Second review (L12): around a doubled beat (a step under three quarters of the typical one; one placed midway makes two
        // half steps) the error is read against the wrong beat, as in a gap.
        val step = beats[hi] - beats[lo]
        return step > GAP_FACTOR * typicalMs || step < DOUBLED_FACTOR * typicalMs
    }

    /**
     * One frame: null when no tick is due, else what was measured and the rates to apply. [trusted] says whether the nudge may
     * act on the two positions ([MeasurementSource.trusted]); [measurable] whether they move at all
     * ([MeasurementSource.measurable]): the slow lock takes every measurable sample, trusted or not, as B3 did.
     */
    fun tick(
        nowMs: Long,
        progress: Float,
        outPositionMs: Long,
        incPositionMs: Long,
        trusted: Boolean = true,
        measurable: Boolean = true,
    ): Tick? {
        if (!gate.due(nowMs)) return null
        if (!started) {
            started = true
            startedAtMs = nowMs
        }
        val error = errorNow(outPositionMs, incPositionMs)
        val rawError =
            if (smoothGrids) BeatPhase.errorMs(rawOutBeatsMs, outPositionMs, rawIncBeatsMs, incPositionMs, rate, periodMs) else error
        // A player that has just started reports a position that is off by up to a few hundred ms for its first moments (the
        // B2 test showed +40 ms at the start and -124 ms 200 ms later, for a beat that had not moved). Neither the lock nor the
        // statistics use those samples.
        val settling = nowMs - startedAtMs < SETTLE_MS
        if (error != null) {
            allSamples++
            if (abs(error) <= WITHIN_MS) allWithinTwentyMs++
        }
        if (rawError != null) {
            allRawSamples++
            if (abs(rawError) <= WITHIN_MS) allRawWithinTwentyMs++
        }
        if (!settling && nudgeState == NudgeState.DONE) {
            if (error != null) {
                audibleSamples++
                if (abs(error) <= WITHIN_MS) audibleWithinTwentyMs++
            }
            if (rawError != null) {
                audibleRawSamples++
                if (abs(rawError) <= WITHIN_MS) audibleRawWithinTwentyMs++
            }
        }
        if (error != null && !settling) {
            samples++
            if (abs(error) <= WITHIN_MS) withinTwentyMs++
            maxAbsErrorMs = max(maxAbsErrorMs, abs(error))
        }
        val gap = inGap(outBeatsMs, outPositionMs, outMeanMs) || inGap(incBeatsMs, incPositionMs, incMeanMs)
        // The slow lock: every settled sample of two moving players (B3 had no source test at all). The nudge: trusted ones only.
        val lockSample = if (settling || !measurable || gap) null else error
        val nudgeSample = if (trusted) lockSample else null
        if (lockSample != null && !trusted && lock.firstMedianMs == null) untrustedInFirstMedian = true
        if (nudgeState != NudgeState.DONE && lockSample != null && !trusted) {
            // Review H2: positions the nudge cannot compare. Drop the nudge and its hold for this mix; the slow lock goes on.
            finishNudge(nowMs, NudgePolicy.REASON_UNTRUSTED, fresh = false)
        }
        val correctionsBefore = lock.corrections
        val drift = driftFactor(outPositionMs, incPositionMs)
        val target =
            when {
                nudgeAborted -> {
                    baseRate
                }

                nudgeState != NudgeState.DONE -> {
                    nudgeTarget(nowMs, progress, nudgeSample, settling)
                }

                unwindingBurst -> {
                    // Review M5: the way back from a burst is fast, a new correction is not: the lock is fed but waits.
                    lock.update(nowMs, progress, lockSample)
                    baseRate
                }

                else -> {
                    lock.update(nowMs, progress, lockSample)
                }
            } * drift
        val incomingBefore = incomingRate
        val outgoingBefore = outgoingRate
        outgoingRate = RateEase.rateAt(outgoingStart, outgoingTarget, nowMs - startedAtMs, outgoingRampMs)
        // The slewed rate, held so that the heard incoming rate stays inside 0.9..1.1 of the user's speed whatever the lock asked.
        // A burst and the way back from it move in steps of up to 4%; every other change is the slow 0.3%.
        val fast = nudgeState == NudgeState.ACTIVE || nudgeAborted || unwindingBurst
        val step = if (fast) NudgePolicy.STEP else PhaseLock.EASE_STEP
        rate = RateSlew.step(rate, target, step).coerceIn(PhaseLock.MIN_RATE / outgoingRate, PhaseLock.MAX_RATE / outgoingRate)
        lastRelative = rate / (baseRate * drift) - 1f
        if (unwindingBurst && abs(lastRelative) <= UNWOUND) unwindingBurst = false
        // Review L3: the burst's own size, without the drift factor.
        if (nudgeState == NudgeState.ACTIVE) nudgePeak = max(nudgePeak, abs(lastRelative))
        return Tick(
            error,
            rate,
            incomingRate,
            outgoingRate,
            incomingRate != incomingBefore,
            outgoingRate != outgoingBefore,
            lock.corrections != correctionsBefore,
            lock.lastMedianMs ?: nudgeLock.lastMedianMs,
            settling,
            rawError,
        )
    }

    private fun percent(
        within: Int,
        of: Int,
    ): String = if (of > 0) "${round(100.0 * within / of).toInt()}%" else "n/a"

    /** The `match done` statistics. */
    fun summary(): String =
        "samples=$samples within20ms=${percent(withinTwentyMs, samples)} maxAbsMs=${tenth(maxAbsErrorMs)} corrections=$corrections " +
            "rate=${tenth4(incomingRate.toDouble())} outgoingRate=${tenth4(outgoingRate.toDouble())} " +
            "allSamples=$allSamples within20msAll=${percent(allWithinTwentyMs, allSamples)} " +
            "within20msRawAll=${percent(allRawWithinTwentyMs, allRawSamples)} settledMs=${settledErrorMs?.let { tenth(it) } ?: "n/a"} " +
            "nudge=${nudgeResult ?: if (nudgeEnabled) "open" else "off"} nudgeMeasuredMs=${nudgeMeasuredMs?.let { tenth(it) } ?: "n/a"} " +
            "nudgeResidualMs=${nudgeResidualMs?.let { tenth(it) } ?: "n/a"} nudgeBurstMs=$nudgeDurationMs " +
            "audibleSamples=$audibleSamples within20msAudible=${percent(audibleWithinTwentyMs, audibleSamples)} " +
            "within20msRawAudible=${percent(audibleRawWithinTwentyMs, audibleRawSamples)}"

    companion object {
        const val WITHIN_MS = 20.0

        /** The lock's own bounds on the relative rate; the heard rate is held to [PhaseLock.MIN_RATE]..[PhaseLock.MAX_RATE]. */
        const val RELATIVE_MIN = 0.8f
        const val RELATIVE_MAX = 1.25f

        /** The first part of a mix in which the incoming player's reported position is not used (see [tick]). */
        const val SETTLE_MS = 400L

        /** The drift factor is held to this either way (see [driftFactor]). */
        const val MAX_DRIFT = 0.03f

        /** A drift smaller than this (here or one beat earlier) is the grid's wobble, not the music's: no feed-forward. */
        const val DRIFT_MIN = 0.005

        /** Beats on each side over which the local beat interval is taken (fix round: 8, up from 4, for a steadier median). */
        const val DRIFT_SPAN = 8

        /** Two beats further apart than this many typical beats are a gap in the grid (see [inGap]). */
        const val GAP_FACTOR = 1.5

        /** Second review (L12): a step shorter than this many typical beats is a doubled beat (see inGap). */
        const val DOUBLED_FACTOR = 0.75

        /** Second review (L8): the most one frame may count for in the cap's rise (a frame is 50 ms; a pause stops them). */
        const val CAP_FRAME_MAX_MS = 100L

        /** The way back from a burst is over (and the slow slew takes over) when the rate is this close to its base. */
        private const val UNWOUND = 0.005f

        /** The typical beat interval of a grid: the median of its steps (a gap where the tracker found no beat does not count). */
        private fun meanInterval(beats: IntArray): Double {
            if (beats.size < 2) return 0.0
            val steps = IntArray(beats.size - 1) { beats[it + 1] - beats[it] }.sorted()
            return steps[steps.size / 2].toDouble()
        }

        fun tenth(value: Double): Double = round(value * 10.0) / 10.0

        private fun tenth4(value: Double): Double = round(value * 10_000.0) / 10_000.0
    }
}
