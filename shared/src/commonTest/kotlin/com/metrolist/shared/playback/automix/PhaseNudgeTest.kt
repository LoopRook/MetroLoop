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
        gain: Float = 0.1f,
        blendMs: Long = 8_000,
        trusted: Boolean = true,
        up: Float = 0.08f,
        down: Float = 0.08f,
    ) = NudgePolicy.decide(offset, progress, gain, blendMs, trusted, up, down)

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
        assertTrue(NudgePolicy.windowOpen(0.249f, 0.1f))
        assertFalse(NudgePolicy.windowOpen(0.25f, 0.1f))
        assertEquals(NudgePolicy.REASON_LATE, skipReason(decide(80.0, progress = 0.26f)))
    }

    @Test
    fun theWindowClosesBeforeTheIncomingGainPassesMinusTwelveDecibels() {
        // -12 dB is 0.251; the hold is 0.2 (-14 dB), so a held incoming track never closes it by itself.
        assertTrue(NudgePolicy.HOLD_GAIN < NudgePolicy.GAIN_LIMIT)
        assertEquals(-12.0, 20 * kotlin.math.log10(NudgePolicy.GAIN_LIMIT.toDouble()), 0.05)
        assertTrue(NudgePolicy.windowOpen(0.1f, 0.25f))
        assertFalse(NudgePolicy.windowOpen(0.1f, 0.251f))
        assertEquals(NudgePolicy.REASON_LATE, skipReason(decide(80.0, gain = 0.3f)))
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

    @Test
    fun twoPlayersOnTheSameKindOfSourceAreComparable() {
        assertTrue(MeasurementSource.trusted(MeasurementSource.TIMESTAMP, MeasurementSource.TIMESTAMP))
        assertTrue(MeasurementSource.trusted(MeasurementSource.FALLBACK, MeasurementSource.FALLBACK))
    }

    @Test
    fun aTimestampAgainstAFallbackIsNotComparable() {
        assertFalse(MeasurementSource.trusted(MeasurementSource.TIMESTAMP, MeasurementSource.FALLBACK))
        assertFalse(MeasurementSource.trusted(MeasurementSource.FALLBACK, MeasurementSource.TIMESTAMP))
        assertFalse(MeasurementSource.trusted(MeasurementSource.TIMESTAMP, MeasurementSource.PAUSED))
    }

    @Test
    fun aPlayerThatCannotSayWhereItsPositionComesFromIsTrustedAsBefore() {
        assertTrue(MeasurementSource.trusted(MeasurementSource.UNKNOWN, MeasurementSource.TIMESTAMP))
        assertTrue(MeasurementSource.trusted(MeasurementSource.UNKNOWN, MeasurementSource.UNKNOWN))
    }

    // ---- the gain cap -------------------------------------------------------------------------------------------------------------

    @Test
    fun theCapHoldsTheIncomingGainAndLeavesTheOutgoingCurveAlone() {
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
        var t = 0L
        val start = 5_000_000L
        var aborted = false
        val applied = ArrayList<Pair<Float, Float>>()
        while (t <= blendMs) {
            val progress = (t.toFloat() / blendMs).coerceAtMost(1f)
            val now = start + t
            val cap = loop.incomingCap(now)
            caps += t to cap
            val gain = minOf(GainCurve.EQUAL_POWER.incoming(progress), cap)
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
            val tick = loop.tick(now, progress, outPos.toLong(), (incPos + bias + noise(t)).toLong(), gain, trusted(t))
            if (tick != null) {
                tick.errorMs?.let { errors += t to it }
                rates += t to tick.incomingRate
            }
            generateSequence { loop.takeNudgeLog() }.forEach { logs += it }
            if (endedAt == null && !loop.nudgeOpen) endedAt = t
            // A rate change is heard only once the audio already in the output buffer has played: about 150 ms (3 frames) late.
            applied += loop.outgoingRate to loop.incomingRate
            val (outRate, incRate) = applied[maxOf(0, applied.size - 1 - RATE_DELAY_FRAMES)]
            outPos += 50.0 * outRate
            incPos += 50.0 * incRate
            t += 50
        }
        return Run(loop, errors, rates, caps, logs, endedAt)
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
    fun theIncomingGainStaysAtMinusFourteenDecibelsUntilTheNudgeIsOver() {
        val run = simulate(startErrorMs = -80.0, blendMs = 6_000)
        val ended = assertNotNull(run.nudgeEndedAtMs)
        for ((t, cap) in run.caps) if (t < ended) assertEquals(NudgePolicy.HOLD_GAIN, cap, 1e-6f, "cap at $t")
        // And it is released smoothly: never more than the release slope per second afterwards.
        val after = run.caps.filter { it.first >= ended }
        for ((a, b) in after.zipWithNext()) {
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
    fun anUntrustedSourceBlocksTheNudgeAndTheCapHoldsUntilTheDeadline() {
        val run = simulate(startErrorMs = -100.0, blendMs = 10_000, trusted = { false })
        val ended = assertNotNull(run.nudgeEndedAtMs)
        assertEquals(NudgePolicy.REASON_LATE, run.loop.nudgeResult)
        assertTrue(ended in 2_450L..2_600L, "ended at $ended")
        assertEquals(0L, run.loop.nudgeDurationMs)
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

    private fun assertEquals(
        expected: Int,
        actual: Int,
        tolerance: Int,
    ) = assertTrue(abs(expected - actual) <= tolerance, "expected $expected got $actual")

    @Test
    fun theDriftFactorIsOneOnSteadyTracks() {
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0)
        assertEquals(1f, loop.driftFactor(100_000L, 50_000L), 1e-6f)
    }

    @Test
    fun anIncomingTrackThatSlowsDownIsSpedUpByItsDrift() {
        // The incoming grid's beats grow from 500 to 510 ms for its last 100 beats (2% slower there): it must play 2% faster to keep up.
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 510 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
        assertEquals(1f, loop.driftFactor(50_000L, 50_000L), 0.003f)
        assertEquals(1.02f, loop.driftFactor(50_000L, 175_500L), 0.003f)
    }

    @Test
    fun theDriftFactorIsHeldToThreePercent() {
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 600 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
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
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0)
        assertEquals(1f, loop.driftFactor(50_000L, 77_000L), 0.003f)
    }

    @Test
    fun withoutSmoothedGridsThereIsNoDriftFactor() {
        val incoming = IntArray(400) { if (it < 300) it * 500 else 300 * 500 + (it - 300) * 510 }
        val loop = PhaseLockLoop(1f, grid(120.0), incoming, 500.0, smoothGrids = false)
        assertEquals(1f, loop.driftFactor(50_000L, 175_500L), 1e-6f)
    }
}
