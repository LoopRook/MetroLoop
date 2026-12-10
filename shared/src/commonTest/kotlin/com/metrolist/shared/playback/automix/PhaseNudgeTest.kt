package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Automix B4: the nudge decision (thresholds, gain window, trust) and the nudge inside the loop (fake clock, simulated players). */
class PhaseNudgeTest {
    private companion object {
        const val RATE_DELAY_FRAMES = 3
    }

    private fun burst(d: NudgePolicy.Decision) = d as NudgePolicy.Decision.Burst

    private fun skipReason(d: NudgePolicy.Decision) = (d as NudgePolicy.Decision.Skip).reason

    private fun decide(
        offset: Double,
        progress: Float = 0.08f,
        blendMs: Long = 8_000,
        trusted: Boolean = true,
        up: Float = 0.08f,
        down: Float = 0.08f,
    ) = NudgePolicy.decide(offset, progress, blendMs, trusted, up, down)

    // ---- the decision -------------------------------------------------------------------------------------------------------------

    @Test
    fun aTinyOffsetNeedsNoNudge() {
        for (offset in listOf(
            0.0,
            3.0,
            -3.0,
            14.9,
            -14.9,
        )) {
            assertEquals(NudgePolicy.REASON_TINY, skipReason(decide(offset)), "offset $offset")
        }
    }

    @Test
    fun theThresholdIsFifteenMillisecondsEitherWay() {
        assertEquals(-1, burst(decide(15.0)).direction)
        assertEquals(1, burst(decide(-15.0)).direction)
        assertEquals(NudgePolicy.REASON_TINY, skipReason(decide(14.99)))
    }

    @Test
    fun anEarlyBeatSlowsTheIncomingTrackAndALateOneSpeedsItUp() {
        assertEquals(-1, burst(decide(80.0)).direction)
        assertEquals(1, burst(decide(-80.0)).direction)
    }

    @Test
    fun theBurstLengthIsTheOffsetOverTheMaximumRatePlusTheRamps() {
        // 80 ms at 8%: 1000 ms flat plus 200 ms of ramp (an upper bound: the release at the end closes the last part faster).
        assertEquals(1_200L, burst(decide(80.0)).expectedMs)
        assertEquals(false, burst(decide(80.0)).partial)
    }

    @Test
    fun aBurstIsNeverLongerThanOneAndAHalfSeconds() {
        assertEquals(NudgePolicy.MAX_BURST_MS, burst(decide(300.0, blendMs = 30_000)).expectedMs)
        assertTrue(burst(decide(300.0, blendMs = 30_000)).partial)
    }

    @Test
    fun aShortBlendMakesALargeOffsetPartialInsteadOfSkippingIt() {
        // 5 s blend: the deadline (25%) is 1.25 s away at progress 0; a 100 ms offset needs 1450 ms.
        assertTrue(burst(decide(100.0, progress = 0.0f, blendMs = 5_000)).partial)
        assertFalse(burst(decide(60.0, progress = 0.0f, blendMs = 12_000)).partial)
    }

    // ---- the command law ----------------------------------------------------------------------------------------------------------

    @Test
    fun theCommandIsAFullPushForALargeOffsetAndOppositeForOppositeSigns() {
        assertEquals(-NudgePolicy.MAX_RATE, NudgePolicy.command(100.0, 0f), 1e-6f)
        assertEquals(NudgePolicy.MAX_RATE, NudgePolicy.command(-100.0, 0f), 1e-6f)
    }

    @Test
    fun theCommandReleasesSmoothlyAsTheOffsetCloses() {
        var last = NudgePolicy.MAX_RATE
        for (offset in listOf(60.0, 40.0, 30.0, 25.0, 20.0, 15.0, 12.0)) {
            val speed = abs(NudgePolicy.command(offset, 0f))
            assertTrue(speed <= last + 1e-6f, "offset $offset speed $speed after $last")
            last = speed
        }
        assertTrue(last < NudgePolicy.MAX_RATE * 0.8f)
    }

    @Test
    fun theCommandIsZeroInsideTheDoneBandAndCountsWhatTheBurstAlreadyClosed() {
        assertEquals(0f, NudgePolicy.command(NudgePolicy.DONE_WITHIN_MS, 0f))
        assertEquals(0f, NudgePolicy.command(-9.0, 0f))
        // 30 ms measured while pushing 8% for the lag of the median (200 ms): about 16 ms are already gone, so the push is gentler.
        assertTrue(abs(NudgePolicy.command(30.0, -0.08f)) < abs(NudgePolicy.command(30.0, 0f)))
        // And with the beat already closed in that time the nudge is over.
        assertEquals(0f, NudgePolicy.command(24.0, -0.08f))
    }

    @Test
    fun theCommandNeverAsksForMoreThanTheBurstBound() {
        for (offset in listOf(-500.0, -90.0, -11.0, 11.0, 90.0, 500.0)) {
            assertTrue(abs(NudgePolicy.command(offset, 0f)) <= NudgePolicy.MAX_RATE + 1e-6f)
        }
    }

    // ---- the gain window ----------------------------------------------------------------------------------------------------------

    @Test
    fun theWindowClosesAtAQuarterOfTheBlend() {
        assertTrue(NudgePolicy.windowOpen(0.249f))
        assertFalse(NudgePolicy.windowOpen(0.25f))
        assertEquals(NudgePolicy.REASON_LATE, skipReason(decide(80.0, progress = 0.26f)))
    }

    @Test
    fun theHoldsKeepANudgeUnderMinusTwelveDecibels() {
        // Review L2: the engine passes the held gain, so the -12 dB rule is the hold itself: -18 dB on the ramp, -14 dB after.
        assertEquals(-12.0, 20 * kotlin.math.log10(NudgePolicy.GAIN_LIMIT.toDouble()), 0.05)
        assertEquals(-14.0, 20 * kotlin.math.log10(NudgePolicy.HOLD_GAIN.toDouble()), 0.1)
        assertEquals(-18.0, 20 * kotlin.math.log10(NudgePolicy.RAMP_HOLD_GAIN.toDouble()), 0.1)
        assertTrue(NudgePolicy.RAMP_HOLD_GAIN < NudgePolicy.HOLD_GAIN && NudgePolicy.HOLD_GAIN < NudgePolicy.GAIN_LIMIT)
    }

    @Test
    fun anUntrustedMeasurementNeverSteersANudge() {
        assertEquals(NudgePolicy.REASON_UNTRUSTED, skipReason(decide(80.0, trusted = false)))
    }

    @Test
    fun noRoomToMoveTheNeededWayMeansNoBurstButRoomTheOtherWayDoesNotMatter() {
        // The incoming rate is at the 1.10 limit: it cannot speed up, it can slow down.
        assertEquals(NudgePolicy.REASON_NO_ROOM, skipReason(decide(-80.0, up = 0.0f)))
        assertEquals(-1, burst(decide(80.0, up = 0.0f)).direction)
        // Some room is a smaller burst, not a refusal.
        assertEquals(-1, burst(decide(80.0, down = 0.03f)).direction)
        assertTrue(burst(decide(80.0, down = 0.03f)).expectedMs > burst(decide(80.0)).expectedMs)
    }

    // ---- the measurement source ---------------------------------------------------------------------------------------------------

    private fun sources(
        out: String = MeasurementSource.TIMESTAMP,
        inc: String = MeasurementSource.TIMESTAMP,
        outRoute: Int? = 2,
        incRoute: Int? = 2,
        outLatency: Int? = 40,
        incLatency: Int? = 40,
    ) = PositionSources(out, inc, outLatency, incLatency, outRoute, incRoute)

    @Test
    fun twoTimestampsOnTheSameOutputAreComparable() {
        assertTrue(MeasurementSource.trusted(sources()))
        assertTrue(MeasurementSource.trusted(sources(outLatency = 40, incLatency = 55)))
        // Neither route known (the diagnostics are unavailable): both players are this app's, on the same output.
        assertTrue(MeasurementSource.trusted(sources(outRoute = null, incRoute = null, outLatency = null, incLatency = null)))
        // One latency unknown is no evidence of two paths.
        assertTrue(MeasurementSource.trusted(sources(incLatency = null)))
    }

    @Test
    fun anythingButTwoTimestampsIsNotComparable() {
        // Review M2: the fallback and unknown sources carry an unknown bias each, even two of the same kind.
        for ((o, i) in listOf(
            MeasurementSource.TIMESTAMP to MeasurementSource.FALLBACK,
            MeasurementSource.FALLBACK to MeasurementSource.FALLBACK,
            MeasurementSource.UNKNOWN to MeasurementSource.UNKNOWN,
            MeasurementSource.UNKNOWN to MeasurementSource.TIMESTAMP,
            MeasurementSource.TIMESTAMP to MeasurementSource.PAUSED,
        )) {
            assertFalse(MeasurementSource.trusted(sources(o, i)), "$o/$i")
        }
    }

    @Test
    fun twoRoutesOrTwoLatenciesAreNotOneOutput() {
        assertFalse(MeasurementSource.trusted(sources(outRoute = 2, incRoute = 8)))
        assertFalse(MeasurementSource.trusted(sources(outRoute = 2, incRoute = null)))
        assertFalse(MeasurementSource.trusted(sources(outLatency = 40, incLatency = 120)))
        assertFalse(MeasurementSource.trusted(sources(outLatency = 40, incLatency = 56)))
    }

    @Test
    fun onlyAPausedPlayerMakesThePositionsUnmeasurable() {
        assertTrue(MeasurementSource.measurable(sources(MeasurementSource.FALLBACK, MeasurementSource.UNKNOWN)))
        assertFalse(MeasurementSource.measurable(sources(inc = MeasurementSource.PAUSED)))
        assertFalse(MeasurementSource.measurable(sources(out = MeasurementSource.PAUSED)))
    }

    // ---- the gain cap -------------------------------------------------------------------------------------------------------------

    @Test
    fun theCapHoldsTheIncomingGainAndTheTrimLiftsTheOutgoingALittle() {
        val timing = MixTiming("a", "b", 0L, 8_000L, 0L, GainCurve.EQUAL_POWER, "x")
        val free = timing.gainsAt(0.2f)
        val held = timing.gainsAt(0.2f, incomingCap = NudgePolicy.HOLD_GAIN)
        assertTrue(free.incoming > NudgePolicy.HOLD_GAIN)
        // The cap is applied before the pair's headroom trim, which can only lower it.
        assertTrue(held.incoming <= NudgePolicy.HOLD_GAIN && held.incoming >= NudgePolicy.HOLD_GAIN * 0.85f, "held ${held.incoming}")
        // The outgoing curve is the plan's; the trim on it is lighter because the pair is quieter.
        assertTrue(held.outgoing >= free.outgoing && held.outgoing <= GainCurve.EQUAL_POWER.outgoing(0.2f))
        // A cap above the curve changes nothing.
        assertEquals(timing.gainsAt(0.05f).incoming, timing.gainsAt(0.05f, incomingCap = NudgePolicy.HOLD_GAIN).incoming, 1e-6f)
        assertEquals(timing.gainsAt(0.5f), timing.gainsAt(0.5f, incomingCap = 1f))
    }

    // ---- the nudge inside the loop ------------------------------------------------------------------------------------------------

    private fun grid(
        bpm: Double,
        seconds: Int = 400,
    ) = IntArray((seconds * bpm / 60.0).toInt()) { (it * 60_000.0 / bpm).toInt() }

    private class Run(
        val loop: PhaseLockLoop,
        val errors: List<Pair<Long, Double>>,
        val heardRates: List<Pair<Long, Float>>,
        val caps: List<Pair<Long, Float>>,
        val logs: List<String>,
        val nudgeEndedAtMs: Long?,
        val burstStartedAtMs: Long? = null,
    )

    /** One mix with a nudge: 50 ms frames, the outgoing at speed 1, the incoming at the loop's rate, a fresh-player bias at the start. */
    private fun simulate(
        startErrorMs: Double,
        blendMs: Long = 8_000L,
        bpm: Double = 120.0,
        baseRate: Float = 1f,
        trusted: (Long) -> Boolean = { true },
        skipAtMs: Long? = null,
        noise: (Long) -> Double = { 0.0 },
        measurable: (Long) -> Boolean = { true },
    ): Run {
        val outBeats = grid(bpm)
        val incBeats = grid(bpm)
        val loop =
            PhaseLockLoop(
                baseRate,
                outBeats,
                incBeats,
                60_000.0 / bpm,
                horizonMs = PhaseLock.horizonFor(blendMs),
                nudgeEnabled = true,
                blendMs = blendMs,
            )
        var outPos = outBeats[200].toDouble()
        var incPos = incBeats[100] + startErrorMs * baseRate
        val errors = ArrayList<Pair<Long, Double>>()
        val rates = ArrayList<Pair<Long, Float>>()
        val caps = ArrayList<Pair<Long, Float>>()
        val logs = ArrayList<String>()
        var endedAt: Long? = null
        var startedAt: Long? = null
        var t = 0L
        val start = 5_000_000L
        var aborted = false
        val applied = ArrayList<Pair<Float, Float>>()
        while (t <= blendMs) {
            val progress = (t.toFloat() / blendMs).coerceAtMost(1f)
            val now = start + t
            val cap = loop.incomingCap(now)
            caps += t to cap
            val bias =
                when {
                    t < 100 -> 165.0
                    t < 400 -> 165.0 * (400 - t) / 300.0
                    else -> 0.0
                }
            if (skipAtMs != null && t >= skipAtMs && !aborted) {
                aborted = true
                loop.abortNudge(now)
            }
            val tick = loop.tick(now, progress, outPos.toLong(), (incPos + bias + noise(t)).toLong(), trusted(t), measurable(t))
            if (tick != null) {
                tick.errorMs?.let { errors += t to it }
                rates += t to tick.incomingRate
            }
            generateSequence { loop.takeNudgeLog() }.forEach {
                if (it.startsWith("nudge=start") && startedAt == null) startedAt = t
                logs += it
            }
            if (endedAt == null && !loop.nudgeOpen) endedAt = t
            // A rate change is heard only once the audio already in the output buffer has played: about 150 ms (3 frames) late.
            applied += loop.outgoingRate to loop.incomingRate
            val (outRate, incRate) = applied[maxOf(0, applied.size - 1 - RATE_DELAY_FRAMES)]
            outPos += 50.0 * outRate
            // A paused (buffering) incoming player does not move while the outgoing one plays on.
            if (measurable(t)) incPos += 50.0 * incRate
            t += 50
        }
        return Run(loop, errors, rates, caps, logs, endedAt, startedAt)
    }

    @Test
    fun aLateStartOfEightyMillisecondsIsClosedByTheNudgeWithinTheWindow() {
        val run = simulate(startErrorMs = -80.0, blendMs = 10_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertTrue(ended <= 0.25 * 10_000, "nudge ended at $ended ms")
        val after = run.errors.filter { it.first in ended..ended + 1_000 }
        assertTrue(after.all { abs(it.second) <= 20.0 }, "errors after the nudge $after")
        assertTrue(run.loop.nudgeMeasuredMs!! < -50.0, "measured ${run.loop.nudgeMeasuredMs}")
    }

    @Test
    fun anEarlyStartIsClosedTheSameWayFromTheOtherSide() {
        val run = simulate(startErrorMs = 90.0, blendMs = 10_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertTrue(ended <= 2_500, "nudge ended at $ended ms")
        val after = run.errors.filter { it.first in ended..ended + 1_000 }
        assertTrue(after.all { abs(it.second) <= 20.0 }, "errors after the nudge $after")
    }

    @Test
    fun theBurstStaysInsideEightPercentAndUnderOneAndAHalfSeconds() {
        val run = simulate(startErrorMs = -110.0, blendMs = 12_000)
        val peak = run.heardRates.maxOf { abs(it.second - 1f) }
        assertTrue(peak <= NudgePolicy.MAX_RATE + 1e-4f, "peak $peak")
        assertTrue(run.loop.nudgeDurationMs <= NudgePolicy.MAX_BURST_MS + 100, "burst ${run.loop.nudgeDurationMs} ms")
    }

    @Test
    fun theIncomingGainIsHeldAtMinusEighteenOnTheRampAndMinusFourteenUntilTheNudgeIsOver() {
        val run = simulate(startErrorMs = -80.0, blendMs = 6_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        val started = assertNotNull(run.burstStartedAtMs)
        for ((t, cap) in run.caps) {
            if (t < ended) assertTrue(cap <= NudgePolicy.HOLD_GAIN + 1e-6f, "cap $cap at $t")
            // Review M6: up to the burst and through its ramp, -18 dB.
            if (t <= started + NudgePolicy.RAMP_HOLD_MS - 50) assertEquals(NudgePolicy.RAMP_HOLD_GAIN, cap, 1e-6f, "cap at $t")
        }
        // And it never jumps up: at most the release slope per frame.
        for ((a, b) in run.caps.zipWithNext()) {
            assertTrue(b.second - a.second <= NudgePolicy.RELEASE_PER_SECOND * 0.05f + 1e-4f, "release step ${a.first}")
        }
        assertEquals(1f, run.caps.last().second, 1e-6f)
    }

    @Test
    fun theNudgeEndsByAQuarterOfTheBlendWhateverTheError() {
        // A 6 s blend and a 140 ms offset cannot close in time: the nudge ends at the deadline, partial, and the slow lock goes on.
        val run = simulate(startErrorMs = -140.0, blendMs = 6_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertTrue(ended <= 0.25 * 6_000 + 100, "ended at $ended")
        assertTrue(
            run.loop.nudgeResult == NudgePolicy.REASON_DEADLINE || run.loop.nudgeResult == NudgePolicy.REASON_SETTLED,
            run.loop.nudgeResult,
        )
        assertTrue(run.loop.incomingCap(0L + 5_000_000L + 6_000) == 1f)
    }

    @Test
    fun aTinyOffsetMakesNoNudgeAndNoBurstRate() {
        val run = simulate(startErrorMs = -6.0)
        assertEquals(NudgePolicy.REASON_TINY, run.loop.nudgeResult)
        assertEquals(0L, run.loop.nudgeDurationMs)
        assertTrue(run.heardRates.all { abs(it.second - 1f) < 0.01f }, "no burst: ${run.heardRates.maxOf { abs(it.second - 1f) }}")
        assertTrue(run.logs.any { it.startsWith("nudge=none") && "result=tiny" in it }, run.logs.toString())
    }

    @Test
    fun aSkipDuringTheNudgeStopsTheBurstAndTheRateGoesBackToTheBase() {
        val run = simulate(startErrorMs = -100.0, blendMs = 10_000, skipAtMs = 1_000)
        assertEquals(NudgePolicy.REASON_SKIP, run.loop.nudgeResult)
        assertTrue(run.loop.nudgeDurationMs in 1L..1_000L, "burst ${run.loop.nudgeDurationMs}")
        // The rate is back at 1 within half a second of the skip, never left at the burst rate.
        val later = run.heardRates.filter { it.first >= 1_600 }
        assertTrue(later.all { abs(it.second - 1f) < 1e-4f }, "rates after the skip ${later.take(5)}")
        assertFalse(run.loop.unwinding)
    }

    @Test
    fun aSkipBeforeTheFirstMedianNeverStartsABurst() {
        val run = simulate(startErrorMs = -100.0, blendMs = 10_000, skipAtMs = 200)
        assertEquals(NudgePolicy.REASON_SKIP, run.loop.nudgeResult)
        assertEquals(0L, run.loop.nudgeDurationMs)
        // Nothing moved the rate before the slow lock could have acted: the first 500 ms stay at the base.
        assertTrue(run.heardRates.filter { it.first <= 500 }.all { abs(it.second - 1f) < 1e-4f })
    }

    @Test
    fun anUntrustedSourceDropsTheNudgeAndItsHoldAndTheSlowLockStillCorrects() {
        // Review H2: no silent mix. The nudge is off from the first settled sample, the hold goes, the B3 lock and the
        // calibration run on the positions anyway.
        val run = simulate(startErrorMs = -100.0, blendMs = 10_000, trusted = { false })
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertEquals(NudgePolicy.REASON_UNTRUSTED, run.loop.nudgeResult)
        assertTrue(ended <= 500L, "ended at $ended")
        assertEquals(0L, run.loop.nudgeDurationMs)
        assertTrue(run.logs.any { it.startsWith("nudge=off") && "result=untrusted-source" in it }, run.logs.toString())
        assertTrue(run.caps.filter { it.first >= 2_500 }.all { it.second == 1f }, "the hold is released")
        assertTrue(run.loop.corrections >= 1, "the slow lock corrected")
        // Second review (M9): the settled error is kept for the log, but this mix does not calibrate the start latency.
        assertNotNull(run.loop.settledErrorMs, "the settled error is still measured")
        assertNull(run.loop.calibrationErrorMs, "an untrusted mix never calibrates")
        assertTrue(run.errors.filter { it.first >= 6_000 }.all { abs(it.second) <= 20.0 }, "late errors ${run.errors.takeLast(5)}")
    }

    @Test
    fun noMeasurementInTimeReleasesTheHoldInsteadOfWaitingForTheDeadline() {
        // A player that stays paused from the settle on: nothing to measure; the nudge gives up after its window, not at 25%.
        val run = simulate(startErrorMs = -60.0, blendMs = 16_000, measurable = { it !in 400L..2_000L })
        assertEquals(NudgePolicy.REASON_NO_MEASUREMENT, run.loop.nudgeResult)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertTrue(ended <= 400L + NudgePolicy.MEASURE_WINDOW_MS + 100L, "ended at $ended")
    }

    @Test
    fun aBurstWhoseMeasurementIsLostStopsAtOnceAndNeverReportsSettled() {
        // Review H1: steer to -80 ms, then the incoming player pauses (buffering) from 900 ms.
        val run = simulate(startErrorMs = -80.0, blendMs = 10_000, measurable = { it < 900L })
        assertEquals(NudgePolicy.REASON_LOST, run.loop.nudgeResult)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertTrue(ended in 900L..1_000L, "ended at $ended")
        assertNull(run.loop.nudgeResidualMs, "no residual from a stale median")
        assertTrue(run.logs.none { "result=settled" in it }, run.logs.toString())
        // The rate is back at the base within 300 ms of the loss.
        val back = run.heardRates.filter { it.first >= ended + 300 }
        assertTrue(back.isNotEmpty() && abs(back.first().second - 1f) < 0.005f, "rate ${back.firstOrNull()}")
    }

    @Test
    fun aBurstWhoseSourceTurnsUntrustedStopsAtOnce() {
        val run = simulate(startErrorMs = -80.0, blendMs = 10_000, trusted = { it < 900L })
        assertEquals(NudgePolicy.REASON_UNTRUSTED, run.loop.nudgeResult)
        assertTrue(assertNotNull(run.nudgeEndedAtMs) in 900L..1_000L)
        assertNull(run.loop.nudgeResidualMs)
    }

    @Test
    fun aSingleBadSampleCannotStartABurstTheWrongWay() {
        // Review M1: the beat is 40 ms late (speed up); the second settled sample reads +120 ms. A burst starts on two medians that
        // agree, and it goes the right way and closes.
        val run = simulate(startErrorMs = -40.0, blendMs = 10_000, noise = { if (it == 500L) 160.0 else 0.0 })
        assertTrue(run.logs.any { it.startsWith("nudge=start") && "direction=1" in it }, run.logs.toString())
        assertTrue(run.logs.none { "direction=-1" in it }, run.logs.toString())
        assertEquals(NudgePolicy.REASON_SETTLED, run.loop.nudgeResult)
    }

    @Test
    fun anOutlierOnABeatThatIsAlreadyTogetherStartsNothing() {
        val run = simulate(startErrorMs = 0.0, blendMs = 10_000, noise = { if (it == 500L || it == 700L) 120.0 else 0.0 })
        assertEquals(0L, run.loop.nudgeDurationMs)
        assertEquals(NudgePolicy.REASON_TINY, run.loop.nudgeResult)
    }

    @Test
    fun afterABurstTheWayBackIsFastButTheSlowLockIsNot() {
        // Review M5: a 6 s blend and 140 ms: the burst runs into the deadline with a large residual. The rate goes back to the base
        // at the nudge's step, then any new correction moves at the slow lock's 0.3% a tick, and the hold stays on until the rate
        // is back within 1%.
        val run = simulate(startErrorMs = -140.0, blendMs = 6_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        val after = run.heardRates.filter { it.first > ended }
        val unwound = after.first { abs(it.second - 1f) <= 0.005f }.first
        for ((a, b) in after.filter { it.first > unwound }.zipWithNext()) {
            assertTrue(abs(b.second - a.second) <= PhaseLock.EASE_STEP + 1e-4f, "step at ${a.first}: ${a.second} -> ${b.second}")
        }
        // The hold covers the unwind and the output buffer after it; a later slow-lock correction is the B3 lock's, not held.
        for ((t, cap) in run.caps.filter { it.first in ended + 1..unwound + NudgePolicy.HEARD_LAG_MS }) {
            val heard = run.heardRates.lastOrNull { it.first <= t - 150 }?.second ?: continue
            if (abs(heard - 1f) > NudgePolicy.RELEASE_WITHIN) {
                assertTrue(cap <= NudgePolicy.HOLD_GAIN + 1e-6f, "cap $cap at $t with rate $heard")
            }
        }
    }

    @Test
    fun theBurstPeakIsTheBurstsOwnSize() {
        val run = simulate(startErrorMs = -110.0, blendMs = 12_000)
        val line = run.logs.first { it.startsWith("nudge=burst") }
        val peak = Regex("peakPct=([0-9.]+)").find(line)!!.groupValues[1].toDouble()
        assertTrue(peak <= NudgePolicy.MAX_RATE * 100 + 0.1, line)
    }

    @Test
    fun theNudgeKeepsTheSettledErrorForTheLatencyCalibration() {
        val run = simulate(startErrorMs = -70.0, blendMs = 10_000)
        val settled = assertNotNull(run.loop.settledErrorMs)
        assertEquals(-70.0, settled, 12.0)
    }

    @Test
    fun withTheNudgeOffTheLoopIsTheB3Loop() {
        val outBeats = grid(120.0)
        val incBeats = grid(120.0)
        val loop = PhaseLockLoop(1f, outBeats, incBeats, 500.0)
        assertEquals(1f, loop.incomingCap(0L))
        assertNull(loop.nudgeResult)
        assertTrue(loop.summary().contains("nudge=off"), loop.summary())
    }

    @Test
    fun theSummaryCarriesTheNudgeAndTheAudiblePart() {
        val run = simulate(startErrorMs = -70.0, blendMs = 10_000)
        val summary = run.loop.summary()
        for (key in listOf("within20msAll=", "nudge=", "nudgeMeasuredMs=", "nudgeResidualMs=", "nudgeBurstMs=", "within20msAudible=")) {
            assertTrue(key in summary, "$key in $summary")
        }
        assertTrue(run.loop.audibleSamples in 1 until run.loop.allSamples)
    }

    @Test
    fun theNudgeStartLineSaysWhatItMeasured() {
        val run = simulate(startErrorMs = -80.0, blendMs = 10_000)
        assertTrue(run.logs.any { it.startsWith("nudge=start method=rate measuredMs=") }, run.logs.toString())
        assertTrue(run.logs.any { it.startsWith("nudge=burst method=rate result=") && "residualMs=" in it }, run.logs.toString())
    }

    @Test
    fun theSlowLockTakesOverAfterTheNudgeAndKeepsTheBeatsClose() {
        // A drifting incoming track (0.3% fast) after the nudge is still held by the slow lock.
        val run = simulate(startErrorMs = -90.0, blendMs = 20_000)
        val late = run.errors.filter { it.first in 8_000..17_000 }
        assertTrue(late.isNotEmpty())
        assertTrue(late.all { abs(it.second) <= 20.0 }, "late errors max ${late.maxOf { abs(it.second) }}")
    }

    // ---- better measurement: the grids without tracker jitter, and the tempo drift taken up front ------------------------------------

    @Test
    fun aSmoothedGridKeepsAnEvenGridAsItIs() {
        val even = grid(120.0, seconds = 60)
        val smooth = BeatPhase.smoothedGrid(even)
        for (i in even.indices) assertTrue(abs(smooth[i] - even[i]) <= 1, "beat $i: ${even[i]} -> ${smooth[i]}")
    }

    @Test
    fun aSmoothedGridTakesOutTheBeatToBeatJitter() {
        // +-15 ms of alternating jitter, the size the B2 grids show from beat to beat.
        val jittered = IntArray(200) { it * 500 + if (it % 2 == 0) 15 else -15 }
        val smooth = BeatPhase.smoothedGrid(jittered)
        val steps = (20 until 180).map { abs((smooth[it + 1] - smooth[it]) - 500) }
        assertTrue(steps.max() <= 4, "steps off by up to ${steps.max()} ms")
    }

    @Test
    fun aSmoothedGridFollowsATempoChange() {
        // 500 ms beats, then 520 ms: the fit keeps the change (it only rounds the corner over a few beats).
        val times = IntArray(100) { if (it < 50) it * 500 else 50 * 500 + (it - 50) * 520 }
        val smooth = BeatPhase.smoothedGrid(times)
        assertEquals(500, smooth[20] - smooth[19], 1)
        assertEquals(520, smooth[80] - smooth[79], 1)
    }

    @Test
    fun aSmoothedGridDoesNotBendARealTempoStep() {
        // Review M3: a 4% and a 10% step. A straight line through the corner would be 22 and 56 ms off; the raw beats stay there.
        for (next in listOf(520, 550)) {
            val times = IntArray(100) { if (it < 50) it * 500 else 50 * 500 + (it - 50) * next }
            val smooth = BeatPhase.smoothedGrid(times)
            for (i in times.indices) assertTrue(abs(smooth[i] - times[i]) <= 10, "step to $next, beat $i: ${times[i]} -> ${smooth[i]}")
        }
    }

    @Test
    fun aSmoothedGridPutsOneMisplacedBeatBackOnTheLine() {
        // A tracker jump like the real fixture's (steps 562, 734, 466): one beat 130 ms late is not a tempo change.
        val times = IntArray(100) { it * 500 + if (it == 50) 130 else 0 }
        val smooth = BeatPhase.smoothedGrid(times)
        assertTrue(abs(smooth[50] - 25_000) <= 20, "misplaced beat -> ${smooth[50]}")
        for (i in 40..60) assertTrue(abs(smooth[i] - i * 500) <= 20, "beat $i -> ${smooth[i]}")
    }

    @Test
    fun theDriftFactorStaysOneOnASteadyTrackWithTrackerJitter() {
        // Review M4: a steady audio clock and grids with the jitter of a real onset tracker (about 12 ms, now and then 40).
        val random = kotlin.random.Random(7)

        fun jittered() =
            IntArray(600) {
                val j = (random.nextDouble() + random.nextDouble() + random.nextDouble() - 1.5) * 20.0
                it * 500 + (if (random.nextInt(25) == 0) j * 3 else j).toInt()
            }
        val loop = PhaseLockLoop(1f, jittered(), jittered(), 500.0, driftEnabled = true)
        var off = 0
        var worst = 0f
        var n = 0
        for (k in 20 until 580) {
            for (phase in listOf(0, 170, 330)) {
                val f = loop.driftFactor(k * 500L + phase, k * 500L + phase)
                n++
                if (f != 1f) off++
                worst = maxOf(worst, abs(f - 1f))
            }
        }
        assertTrue(off * 20 <= n, "drift used at $off of $n positions")
        assertTrue(worst <= 0.01f, "worst drift $worst")
    }

    @Test
    fun aTrustedMixCalibratesFromItsSettledError() {
        val run = simulate(startErrorMs = -70.0, blendMs = 10_000)
        assertEquals(run.loop.settledErrorMs!!, run.loop.calibrationErrorMs!!, 1e-9)
    }

    @Test
    fun theCapDoesNotJumpUpAfterAPause() {
        // Second review (L8): a burst ends, then the frames stop for 5 s (a pause). The first frame after it lifts the cap by at
        // most one frame's share of the 0.6/s release, not by 0.6 x 5 s.
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0, nudgeEnabled = true, blendMs = 10_000)
        val start = 5_000_000L
        var out = 100 * 500L
        var inc = 50 * 500L - 100L
        var t = 0L
        var cap = 0f
        // Run until the burst is over and the cap has started to rise towards the curve.
        while ((loop.nudgeOpen || cap <= NudgePolicy.HOLD_GAIN + 0.01f) && t < 6_000) {
            cap = loop.incomingCap(start + t, t / 10_000f)
            loop.tick(start + t, t / 10_000f, out, inc)
            out += 50
            inc += (50 * loop.incomingRate).toLong()
            t += 50
        }
        assertTrue(loop.nudgeDurationMs > 0L && cap < 0.5f, "burst ${loop.nudgeDurationMs} ms, cap $cap at $t")
        val before = loop.incomingCap(start + t, t / 10_000f)
        val after = loop.incomingCap(start + t + 5_000, (t + 5_000) / 10_000f)
        assertTrue(after - before <= NudgePolicy.RELEASE_PER_SECOND * 0.1f + 1e-4f, "cap $before -> $after across the pause")
    }

    @Test
    fun aMixThatStartsPastTheWindowIsNotHeldQuiet() {
        // Second review (L15): a short late fade whose first frame is already at 30%: no nudge, no -18 dB hold.
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0, nudgeEnabled = true, blendMs = 1_500)
        assertEquals(1f, loop.incomingCap(5_000_000L, 0.3f), 1e-6f)
        loop.tick(5_000_000L, 0.3f, 50_000L, 25_000L)
        assertEquals(1f, loop.incomingCap(5_000_050L, 0.33f), 1e-6f)
        assertEquals(NudgePolicy.REASON_LATE, loop.nudgeResult)
    }

    @Test
    fun aSampleNextToADoubledBeatSteersNothing() {
        // Second review (L12): an extra beat 200 ms after beat 150. Positions between 150 and 151 read against it, a big error.
        // The positions are held in that beat (a stand-in for the many mixes that pass a doubled beat) for 3 s.
        val incoming = (0 until 400).flatMap { if (it == 150) listOf(it * 500, it * 500 + 200) else listOf(it * 500) }.toIntArray()
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
        for (i in 0 until 30) {
            val within = 40L + (i % 4) * 100L
            loop.tick(5_000_000L + i * 100L, 0.3f, 100 * 500L + within, 150 * 500L + within)
        }
        assertEquals(0, loop.corrections)
    }

    @Test
    fun aSampleInAGapOfTheGridSteersNothing() {
        // Review L6: beats 150-157 missing. Positions in the gap read against a beat half a beat away; the lock must not act on them.
        val incoming = (0 until 400).filter { it !in 150..157 }.map { it * 500 }.toIntArray()
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
        var inc = 150 * 500L + 230
        var out = 100 * 500L
        for (i in 0 until 30) {
            loop.tick(5_000_000L + i * 100L, 0.3f, out, inc)
            out += 100
            inc += 100
        }
        assertEquals(0, loop.corrections)
    }

    private fun assertEquals(
        expected: Int,
        actual: Int,
        tolerance: Int,
    ) = assertTrue(abs(expected - actual) <= tolerance, "expected $expected got $actual")

    @Test
    fun theDriftFactorIsOneOnSteadyTracks() {
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0, driftEnabled = true)
        assertEquals(1f, loop.driftFactor(100_000L, 50_000L), 1e-6f)
    }

    @Test
    fun anIncomingTrackThatSlowsDownIsSpedUpByItsDrift() {
        // The incoming grid's beats grow from 500 to 510 ms for its last 100 beats (2% slower there): it must play 2% faster to keep up.
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 510 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0, driftEnabled = true)
        assertEquals(1f, loop.driftFactor(50_000L, 50_000L), 0.003f)
        assertEquals(1.02f, loop.driftFactor(50_000L, 175_500L), 0.003f)
    }

    @Test
    fun theDriftFactorIsHeldToThreePercent() {
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 600 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0, driftEnabled = true)
        assertEquals(1f + PhaseLockLoop.MAX_DRIFT, loop.driftFactor(50_000L, 180_000L), 1e-6f)
    }

    @Test
    fun aGapInTheGridDoesNotBendTheSmoothedBeatsBesideIt() {
        val incoming = (0 until 400).filter { it !in 150..157 }.map { it * 500 }.toIntArray()
        val smooth = BeatPhase.smoothedGrid(incoming)
        for (i in incoming.indices) assertTrue(abs(smooth[i] - incoming[i]) <= 1, "beat $i: ${incoming[i]} -> ${smooth[i]}")
    }

    @Test
    fun aGapInTheGridIsNotReadAsASlowTempo() {
        // Eight beats missing (a break the tracker found no beat in): the median step around it is still 500 ms.
        val incoming = (0 until 400).filter { it !in 150..157 }.map { it * 500 }.toIntArray()
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0, driftEnabled = true)
        assertEquals(1f, loop.driftFactor(50_000L, 77_000L), 0.003f)
    }

    @Test
    fun withoutSmoothedGridsThereIsNoDriftFactor() {
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 510 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0, smoothGrids = false, driftEnabled = true)
        assertEquals(1f, loop.driftFactor(50_000L, 175_500L), 1e-6f)
    }

    @Test
    fun theDriftFeedForwardIsOffUnlessAskedFor() {
        // Review M4: scored against human annotations it added nothing, so the engine's loop runs without it.
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 510 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
        assertEquals(1f, loop.driftFactor(50_000L, 175_500L), 1e-6f)
    }
}
