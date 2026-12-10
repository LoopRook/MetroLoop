/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix phase B4: the nudge. B3 tried to predict how late the incoming track starts and
 * left the rest to a slow lock; the start latency varies by about 100 ms from mix to mix, so no prediction is good enough and the
 * slow lock (5% at most, 3% a second) needs seconds to close what is left. A DJ does not predict: starts the record, listens, and
 * nudges the pitch fader until the beats sit together, all while the new record is still quiet. This file is that rule, pure and
 * tested with a fake clock: when to nudge, how hard, how long, and how loud the incoming track may be while it happens. The
 * loop that uses it is [PhaseLockLoop]. The idea of a quiet corrective burst is the DJ practice the phase lock already follows
 * (plans/piece3-automix.md section 1.4); the numbers and the code are original.
 *
 * Why a rate burst and not a seek (the decision the owner asked to be argued, see reports/automix-b4.md):
 *  - A seek restarts the incoming player's output: the audio sink is flushed, the AudioTrack timestamp has to become valid again
 *    and the decoder refills. That is the same mechanism whose latency swings by +-100 ms between mixes, so after a seek the
 *    track lands off by roughly the error the seek was meant to remove, needs its own 400 ms settle before it can be measured
 *    again, and on a network stream may even re-open the source. A seek is an open-loop move with a noisy landing.
 *  - A rate burst is closed-loop: it is measured while it works (the same settled positions the slow lock uses), moves the beat
 *    by a known fraction of time, and can be stopped the moment the error is gone. Sonic keeps the pitch, and the burst runs with the
 *    incoming track held at -18 dB (ramp) and -14 dB (flat part) under a loud outgoing track, where an 8% tempo push for about a
 *    second is expected to be masked. That is unverified by ear: it is a question on the owner's listening checklist.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs

/** The nudge rules. All thresholds are here so the decision tests and the loop agree. */
object NudgePolicy {
    /** An offset this small is not worth a nudge: the slow lock's deadband and the 20 ms the plan asks for already cover it. */
    const val MIN_OFFSET_MS = 15.0

    /** The nudge stops when the (brought up to date) offset is this small, inside what the slow lock then keeps. */
    const val DONE_WITHIN_MS = 10.0

    /** The burst moves the incoming rate by at most this fraction either way (a DJ's pitch fader: plus or minus 8%). */
    const val MAX_RATE = 0.08f

    /** A burst closes the offset in about this long; with [MAX_RATE] saturating, a 100 ms offset takes 1.25 s. */
    const val HORIZON_MS = 700.0

    /** The most the rate may change per 100 ms tick during a nudge (the slow lock's 0.3% would make the ramp alone take 2.7 s). */
    const val STEP = 0.04f

    /**
     * How old the median offset is when it is used: the median of three samples 100 ms apart, the position report and the
     * player's response to a rate change. The offset a burst has already closed since is added back ([command]).
     */
    const val LAG_MS = 200.0

    /** The braking the command assumes, in rate fraction per second squared: half of what [STEP] allows, so the slew can follow it. */
    const val BRAKE = 0.1

    /**
     * The rate change to ask for: [offsetMs] is the median offset (positive: the incoming beat is early) and [appliedFraction]
     * the rate change the burst has now (the incoming rate over its base, minus 1). The offset is first brought up to date by
     * what the burst closed since the median was taken; then the command is the speed from which the rate can still be brought
     * back to the base before the offset is gone, `sqrt(2 * BRAKE * offset)`, saturated at [MAX_RATE]. That is a full push
     * while the offset is large and a smooth release as it closes, with no exponential tail and no overshoot. Zero inside
     * [DONE_WITHIN_MS].
     */
    fun command(
        offsetMs: Double,
        appliedFraction: Float,
    ): Float {
        val now = offsetMs + appliedFraction * LAG_MS
        if (abs(now) <= DONE_WITHIN_MS) return 0f
        val speed =
            kotlin.math
                .sqrt(2.0 * BRAKE * (abs(now) - DONE_WITHIN_MS * 0.5) / 1000.0)
                .toFloat()
                .coerceAtMost(MAX_RATE)
        return if (now > 0.0) -speed else speed
    }

    /** The burst never runs longer than this (the owner's bound: under 1.5 s of burst). */
    const val MAX_BURST_MS = 1_500L

    /** The median window of the nudge: three samples, so it reacts and stops after 100-200 ms instead of 300-400. */
    const val SAMPLES = 3

    /**
     * While the nudge is open the incoming gain is held at or below this: 0.2 is -14 dB, under -12 dB. The hold is what keeps a
     * nudge below -12 dB (the engine passes the capped gain), so the deadline is the only end condition the window needs.
     */
    const val HOLD_GAIN = 0.2f

    /** -12 dB (0.251): the level a nudge must stay under; [HOLD_GAIN] is below it. */
    const val GAIN_LIMIT = 0.251f

    /**
     * Fix round (review M6): while the incoming track waits for its measurement and for the first [RAMP_HOLD_MS] of a burst (the
     * 4%-per-tick ramp to the burst rate, the fastest tempo change of the mix) it is held lower still: 0.126 is -18 dB.
     */
    const val RAMP_HOLD_GAIN = 0.126f
    const val RAMP_HOLD_MS = 250L

    /**
     * Fix round: after a burst the hold stays on this long past the moment the commanded rate is back within [RELEASE_WITHIN],
     * because the output buffer still plays the old rate for about 150 ms.
     */
    const val HEARD_LAG_MS = 250L

    /** The nudge must be over by this fraction of the blend (25%). */
    const val DEADLINE_PROGRESS = 0.25f

    /** When the nudge is over the held gain returns to the planned curve at this much per second (about 2 s for the full range). */
    const val RELEASE_PER_SECOND = 0.6f

    /** Fix round (review M5): after a burst the hold stays on until the rate is back within this fraction of the base. */
    const val RELEASE_WITHIN = 0.01f

    /**
     * Fix round (review M1): a burst starts only when this many consecutive medians (one tick apart) ask for it in the same
     * direction, so a single bad sample among the first three cannot start one the wrong way.
     */
    const val CONFIRM_MEDIANS = 2

    /**
     * Fix round (review H2): how long after the settle the nudge waits for its confirmed measurement. Three samples and one
     * confirmation take 400 ms; when there is still none (the sources disagree, a player stalls, there is no grid around the
     * positions) the nudge is dropped and the hold released, so the mix runs on the slow lock instead of waiting at -14 dB.
     */
    const val MEASURE_WINDOW_MS = 800L

    /** True while a correction is still allowed: before the deadline (the hold keeps the incoming track under -12 dB until then). */
    fun windowOpen(progress: Float): Boolean = progress < DEADLINE_PROGRESS

    /** Why a nudge was not made, or how it ended. These strings go into the log. */
    const val REASON_SETTLED = "settled"
    const val REASON_DEADLINE = "deadline"
    const val REASON_TINY = "tiny"
    const val REASON_SKIP = "skip"
    const val REASON_UNTRUSTED = "untrusted-source"
    const val REASON_LATE = "window-closed"
    const val REASON_NO_ROOM = "no-rate-room"

    /** Fix round (review H1): the measurement went stale or untrusted while the burst ran; it stopped without a verdict. */
    const val REASON_LOST = "lost-measurement"

    /** Fix round (review H2): no confirmed measurement within [MEASURE_WINDOW_MS] of the settle; the slow lock runs alone. */
    const val REASON_NO_MEASUREMENT = "no-measurement"

    /** What to do about a measured offset. */
    sealed class Decision {
        /** No nudge; [reason] says why. */
        data class Skip(
            val reason: String,
        ) : Decision()

        /**
         * Nudge. [direction] is -1 when the incoming track has to slow down (its beat is early: positive offset) and +1 when it has
         * to speed up. [expectedMs] is how long the burst should take at [MAX_RATE], [partial] is true when that is more than the
         * burst or the window allows (it closes what it can and the slow lock takes the rest).
         */
        data class Burst(
            val direction: Int,
            val expectedMs: Long,
            val partial: Boolean,
        ) : Decision()
    }

    /**
     * The decision for a measured [offsetMs] (positive: the incoming beat is early), at fade [progress]. [trusted] is false
     * when the two players' positions cannot be compared (see [MeasurementSource.trusted]). [rateRoomUp] and [rateRoomDown]
     * are how far the incoming rate may still move either way inside the 0.9..1.1 band (fractions of the current rate); a burst
     * that cannot move the way it needs to is not started. [blendMs] is the length of the blend: the burst must fit between
     * now and the deadline.
     */
    fun decide(
        offsetMs: Double,
        progress: Float,
        blendMs: Long,
        trusted: Boolean = true,
        rateRoomUp: Float = MAX_RATE,
        rateRoomDown: Float = MAX_RATE,
    ): Decision {
        if (!trusted) return Decision.Skip(REASON_UNTRUSTED)
        if (abs(offsetMs) < MIN_OFFSET_MS) return Decision.Skip(REASON_TINY)
        if (!windowOpen(progress)) return Decision.Skip(REASON_LATE)
        // Positive offset: the incoming beat is early, so it slows down (room below); negative: speeds up (room above).
        val direction = if (offsetMs > 0.0) -1 else 1
        val room = minOf(MAX_RATE, if (direction < 0) rateRoomDown else rateRoomUp)
        if (room < MIN_USEFUL_RATE) return Decision.Skip(REASON_NO_ROOM)
        // The trapezoid's two ramps add about one ramp time to the flat part; what the window leaves is the time before the deadline.
        val rampMs = kotlin.math.round(room / STEP * TICK_MS).toLong()
        val needMs = kotlin.math.round(abs(offsetMs) / room).toLong() + rampMs
        val leftMs = ((DEADLINE_PROGRESS - progress).coerceAtLeast(0f) * blendMs).toLong()
        return Decision.Burst(direction, needMs.coerceAtMost(MAX_BURST_MS), partial = needMs > minOf(MAX_BURST_MS, leftMs))
    }

    /** Below this the burst is too small to close anything in a blend (a 1% push moves 10 ms a second). */
    const val MIN_USEFUL_RATE = 0.02f
    private const val TICK_MS = 100L
}

/**
 * Where each player's reported position comes from now ([MeasurementSource]), the output latency the platform reports for each
 * (ms, null when it cannot say) and the type of the output device each is routed to (null when unknown).
 */
data class PositionSources(
    val outgoing: String = MeasurementSource.UNKNOWN,
    val incoming: String = MeasurementSource.UNKNOWN,
    val outgoingLatencyMs: Int? = null,
    val incomingLatencyMs: Int? = null,
    val outgoingRouteType: Int? = null,
    val incomingRouteType: Int? = null,
)

/**
 * Whether the two players' reported positions can be compared. Each player reports from one of a few sources (the audio
 * timestamp, the playhead fallback, nothing while paused). Two audio timestamps on the same output share its latency, which
 * cancels in the offset; anything else leaves an unknown bias of tens of ms in it.
 */
object MeasurementSource {
    const val TIMESTAMP = "timestamp"
    const val FALLBACK = "fallback"
    const val PAUSED = "paused"
    const val UNKNOWN = "unknown"

    /** Fix round (review M2): two reported output latencies further apart than this are not one output path. */
    const val MAX_LATENCY_GAP_MS = 15

    /**
     * True when a nudge may act on the offset of these positions (review M2): both come from the audio timestamp, both
     * players go to the same type of device (or neither route is known: both players are this app's, on the same audio
     * attributes), and the two reported latencies, when both are known, are within [MAX_LATENCY_GAP_MS]. The fallback and
     * unknown sources do not cancel and are not trusted.
     */
    fun trusted(s: PositionSources): Boolean {
        if (s.outgoing != TIMESTAMP || s.incoming != TIMESTAMP) return false
        if ((s.outgoingRouteType == null) != (s.incomingRouteType == null)) return false
        if (s.outgoingRouteType != null && s.outgoingRouteType != s.incomingRouteType) return false
        val a = s.outgoingLatencyMs
        val b = s.incomingLatencyMs
        return a == null || b == null || abs(a - b) <= MAX_LATENCY_GAP_MS
    }

    /**
     * True when the positions move at all (review H2): neither player is paused (a buffering stream). The slow lock uses such
     * samples whatever their source, as B3 did, so a mix the nudge cannot trust still gets its slow correction.
     */
    fun measurable(s: PositionSources): Boolean = s.outgoing != PAUSED && s.incoming != PAUSED
}
