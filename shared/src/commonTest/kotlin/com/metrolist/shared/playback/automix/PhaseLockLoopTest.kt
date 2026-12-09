package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The whole lock loop of a matched mix against a fake clock and a simulated pair of players. This is what the first phase B
 * build lacked: the loop in the engine never ran (a `Long.MIN_VALUE` sentinel overflowed), and nothing exercised the loop.
 */
class PhaseLockLoopTest {
    private fun grid(
        bpm: Double,
        seconds: Int = 400,
    ) = IntArray((seconds * bpm / 60.0).toInt()) { (it * 60_000.0 / bpm).toInt() }

    private class Run(
        val loop: PhaseLockLoop,
        val errors: List<Pair<Long, Double>>,
        val rates: List<Float>,
        val finalError: Double?,
        val outgoingRates: List<Float> = emptyList(),
        val incomingRates: List<Float> = emptyList(),
    )

    /**
     * Plays [durationMs] of a mix with a 50 ms frame clock. The outgoing track runs at speed 1; the incoming one at the loop's
     * rate times [mismatch] (the incoming track's real tempo against the analysed one: 1.005 is half a percent fast).
     * [startErrorMs] is the beat offset at the start (positive: the incoming beat is early).
     */
    private fun simulate(
        outBpm: Double = 120.0,
        incBpm: Double = 120.0,
        baseRate: Float = 1f,
        startErrorMs: Double = 0.0,
        mismatch: Double = 1.0,
        durationMs: Long = 20_000,
        startAt: Long = 5_000_000L,
        outgoingTarget: Float = 1f,
        outgoingRampMs: Long = 0L,
        outgoingStart: Float = 1f,
    ): Run {
        val outBeats = grid(outBpm)
        val incBeats = grid(incBpm)
        val loop = PhaseLockLoop(baseRate, outBeats, incBeats, 60_000.0 / outBpm, outgoingTarget, outgoingRampMs, outgoingStart)
        var outPos = outBeats[200].toDouble()
        var incPos = incBeats[100] + startErrorMs * baseRate
        val errors = ArrayList<Pair<Long, Double>>()
        val rates = ArrayList<Float>()
        val outgoingRates = ArrayList<Float>()
        val incomingRates = ArrayList<Float>()
        var t = 0L
        while (t <= durationMs) {
            val progress = (t.toFloat() / durationMs).coerceAtMost(1f)
            val tick = loop.tick(startAt + t, progress, outPos.toLong(), incPos.toLong())
            if (tick != null) {
                tick.errorMs?.let { errors += t to it }
                rates += tick.rate
                outgoingRates += tick.outgoingRate
                incomingRates += tick.incomingRate
            }
            // Both tracks play at the speed the loop last asked for (media ms per clock ms).
            outPos += 50.0 * loop.outgoingRate
            incPos += 50.0 * loop.incomingRate * mismatch
            t += 50
        }
        return Run(loop, errors, rates, loop.errorNow(outPos.toLong(), incPos.toLong()), outgoingRates, incomingRates)
    }

    // ---- the tick gate (the H1 overflow) -------------------------------------------------------------------------------------

    @Test
    fun theFirstTickIsDueWhateverTheClockReads() {
        for (start in listOf(0L, 1L, 5_000_000L, Long.MAX_VALUE / 2)) {
            assertTrue(TickGate(100).due(start), "start $start")
        }
    }

    @Test
    fun laterTicksAreDueOnlyOnceTheIntervalHasPassed() {
        val gate = TickGate(100)
        assertTrue(gate.due(5_000_000))
        assertFalse(gate.due(5_000_050))
        assertFalse(gate.due(5_000_099))
        assertTrue(gate.due(5_000_100))
        assertFalse(gate.due(5_000_150))
        assertTrue(gate.due(5_000_300))
    }

    // ---- the loop produces samples ---------------------------------------------------------------------------------------------

    @Test
    fun aMixWithARealisticClockProducesSamplesAndLogsThem() {
        val run = simulate(startErrorMs = -30.0, durationMs = 8_000)
        // A tick every 100 ms for 8 s.
        assertTrue(run.loop.samples in 75..82, "samples ${run.loop.samples}")
        assertFalse(run.loop.summary().startsWith("samples=0"), run.loop.summary())
        assertTrue(run.loop.summary().startsWith("samples=${run.loop.samples} within20ms="), run.loop.summary())
        assertTrue(run.loop.withinTwentyMs > 0)
    }

    @Test
    fun withoutAnyTickTheSummaryReportsNoSamples() {
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0)
        assertEquals("samples=0 within20ms=n/a maxAbsMs=0.0 corrections=0 rate=1.0 outgoingRate=1.0", loop.summary())
    }

    @Test
    fun theLoopTicksOnTheGateNotOnEveryFrame() {
        val loop = PhaseLockLoop(1f, grid(120.0), grid(120.0), 500.0)
        val outPos = grid(120.0)[200].toLong()
        val incPos = grid(120.0)[100].toLong()
        assertNotNull(loop.tick(5_000_000, 0.1f, outPos, incPos))
        assertEquals(null, loop.tick(5_000_050, 0.1f, outPos + 50, incPos + 50))
        assertNotNull(loop.tick(5_000_100, 0.1f, outPos + 100, incPos + 100))
    }

    // ---- the loop closes the error, both ways --------------------------------------------------------------------------------

    @Test
    fun aLateStartIsClosedBySpeedingUp() {
        val run = simulate(startErrorMs = -45.0)
        assertTrue(run.rates.any { it > 1f }, "never sped up")
        assertTrue(abs(run.finalError!!) <= 12.0, "final ${run.finalError}")
        assertTrue(run.loop.corrections >= 1)
    }

    @Test
    fun anEarlyStartIsClosedBySlowingDown() {
        val run = simulate(startErrorMs = 45.0)
        assertTrue(run.rates.any { it < 1f }, "never slowed down")
        assertTrue(abs(run.finalError!!) <= 12.0, "final ${run.finalError}")
    }

    @Test
    fun aMatchedRateAboveOneIsLockedTheSameWay() {
        val run = simulate(outBpm = 128.0, incBpm = 120.0, baseRate = 128f / 120f, startErrorMs = -60.0)
        assertTrue(abs(run.finalError!!) <= 12.0, "final ${run.finalError}")
        assertTrue(run.rates.all { it in 0.9f..1.1f })
    }

    @Test
    fun anIncomingTrackThatIsHalfAPercentFastInsideTheNeutralBandStaysLocked() {
        // Rate 1.0 against a track whose real tempo is 0.5% faster: 5 ms of drift per second. The lock can slow the track, so
        // after the first seconds the error stays inside a band of about 30 ms over a 40 s blend (without the lock it would drift
        // 200 ms, and the one-way lock of the first build could not slow the track down at all).
        val run = simulate(mismatch = 1.005, durationMs = 40_000)
        val late = run.errors.filter { it.first >= 3_000 }.map { abs(it.second) }
        assertTrue(late.isNotEmpty())
        assertTrue(late.max() <= 35.0, "max error after 3 s: ${late.max()}")
        assertTrue(run.rates.any { it < 1f })
    }

    @Test
    fun theSameHoldsForAnIncomingTrackThatIsHalfAPercentSlow() {
        val run = simulate(mismatch = 0.995, durationMs = 40_000)
        val late = run.errors.filter { it.first >= 3_000 }.map { abs(it.second) }
        assertTrue(late.max() <= 35.0, "max error after 3 s: ${late.max()}")
        assertTrue(run.rates.any { it > 1f })
    }

    @Test
    fun anOctaveFoldedPairWithACoarseIncomingGridIsLockedToTheCoarseBeat() {
        // Outgoing 145, incoming read as 72.5 (every second outgoing beat). The error is measured against the outgoing beat
        // period, so the lock converges, but only to "an incoming beat on an outgoing beat": it cannot tell which one.
        val run = simulate(outBpm = 145.0, incBpm = 72.5, startErrorMs = -50.0)
        assertTrue(abs(run.finalError!!) <= 12.0, "final ${run.finalError}")
    }

    // ---- no click: every change of the rate is a small step ----------------------------------------------------------------

    @Test
    fun theAppliedRateNeverMovesByMoreThanOneEaseStepPerTick() {
        for (start in listOf(-120.0, -45.0, 45.0, 120.0)) {
            val run = simulate(startErrorMs = start)
            var previous = 1f
            for (r in run.rates) {
                assertTrue(abs(r - previous) <= PhaseLock.EASE_STEP + 1e-6f, "start $start step ${r - previous}")
                previous = r
            }
        }
    }

    @Test
    fun aCorrectionIsARampNotAStep() {
        val run = simulate(startErrorMs = -90.0)
        // 3% is 6 steps of 0.005: the rate takes several ticks to reach it.
        val firstAbove = run.rates.indexOfFirst { it > 1.0f }
        val peak = run.rates.max()
        assertTrue(peak > 1.01f, "peak $peak")
        assertTrue(run.rates.subList(firstAbove, run.rates.size).count { it > 1.0f && it < peak } >= 2)
    }

    @Test
    fun theLoopLeavesTheRateAloneInTheLastTenthOfTheMix() {
        val run = simulate(startErrorMs = -90.0, durationMs = 10_000)
        // After progress 0.9 the lock hands back the base rate; the slew returns to it step by step.
        assertEquals(1f, run.loop.rate, 0.0001f)
    }

    // ---- B2: meet in the middle and the proportional lock ----------------------------------------------------------------------

    @Test
    fun theMismatchLoopsStayCloserNowThatTheCorrectionIsProportional() {
        // The first build's fixed nudges held a half-percent mismatch within 35 ms. A proportional correction settles at the
        // error whose correction equals the mismatch (0.5% x 2 s = 10 ms) plus the lag of the median.
        for (mismatch in listOf(1.005, 0.995)) {
            val run = simulate(mismatch = mismatch, durationMs = 40_000)
            // The lock works until progress 0.9 (36 s); the last tenth is left to drift (5 ms a second).
            val locked = run.errors.filter { it.first in 4_000..36_000 }.map { abs(it.second) }
            assertTrue(locked.max() <= 16.0, "mismatch $mismatch max error from 4 s to 36 s: ${locked.max()}")
            val all = run.errors.filter { it.first >= 4_000 }.map { abs(it.second) }
            assertTrue(all.max() <= 35.0, "mismatch $mismatch max error after 4 s: ${all.max()}")
        }
    }

    @Test
    fun theOutgoingTrackMovesToTheMeetingTempoOverTheRampAndNoFaster() {
        val run = simulate(outBpm = 128.0, incBpm = 120.0, baseRate = 128f / 120f, outgoingTarget = 0.968f, outgoingRampMs = 4_000)
        assertEquals(0.968f, run.loop.outgoingRate, 1e-4f)
        var previous = 1f
        var biggest = 0f
        for (r in run.outgoingRates) {
            assertTrue(r <= previous + 1e-6f, "outgoing speed must only fall")
            biggest = maxOf(biggest, previous - r)
            previous = r
        }
        // 3.2% over 4 s at 100 ms ticks: at most 1.57 x 0.0008 per tick, far below one slew step.
        assertTrue(biggest <= 0.0021f, "biggest step $biggest")
        assertTrue(biggest < PhaseLock.EASE_STEP / 2)
    }

    @Test
    fun theIncomingTrackKeepsTheTempoOfTheOutgoingOneWhileBothMove() {
        // 128 BPM into 120: rate 1.0667, outgoing 0.9682, incoming heard at 1.0328 once both have moved.
        val run =
            simulate(
                outBpm = 128.0,
                incBpm = 120.0,
                baseRate = 128f / 120f,
                outgoingTarget = 0.9682f,
                outgoingRampMs = 4_000,
                startErrorMs = 0.0,
                durationMs = 20_000,
            )
        assertEquals(1.0328f, run.loop.incomingRate, 0.004f)
        val worst = run.errors.map { abs(it.second) }.max()
        assertTrue(worst <= 20.0, "worst error while both move: $worst")
        assertTrue(abs(run.finalError!!) <= 12.0, "final ${run.finalError}")
        // Every rate the engine would apply stays inside 0.9..1.1.
        assertTrue(run.incomingRates.all { it in 0.9f..1.1f } && run.outgoingRates.all { it in 0.9f..1.1f })
    }

    @Test
    fun aMatchStartedDuringTheEaseBackTakesTheOutgoingSpeedFromWhereItIs() {
        val run = simulate(outgoingTarget = 0.98f, outgoingRampMs = 4_000, outgoingStart = 1.03f, startErrorMs = 0.0)
        assertEquals(1.03f * 1f, run.loop.initialIncomingRate, 1e-6f)
        assertTrue(run.outgoingRates.first() in 0.98f..1.03f)
        assertTrue(run.outgoingRates.zipWithNext().all { (a, b) -> b <= a + 1e-6f })
        assertEquals(0.98f, run.loop.outgoingRate, 1e-4f)
    }

    @Test
    fun theErrorIsConvertedWithTheCurrentRateNotTheBaseRate() {
        // Eight ticks of a 90 ms late incoming beat inside the lock window: the loop moves off its base rate.
        val outBeats = grid(120.0)
        val incBeats = grid(120.0)
        val loop = PhaseLockLoop(1f, outBeats, incBeats, 500.0)
        var outPos = outBeats[200].toLong()
        var incPos = incBeats[100].toLong() - 90
        repeat(12) { i ->
            loop.tick(5_000_000L + i * 100L, 0.3f, outPos, incPos)
            outPos += 100
            incPos += 100
        }
        assertTrue(loop.rate != 1f, "rate ${loop.rate}")
        val out = outBeats[200].toLong() + 400
        val inc = incBeats[100].toLong() + 1_000 + 170
        assertEquals(
            BeatPhase.errorMs(outBeats, out, incBeats, inc, loop.rate, 500.0),
            loop.errorNow(out, inc),
        )
    }

    @Test
    fun withoutASplitTheOutgoingTrackIsLeftAlone() {
        val run = simulate(baseRate = 1.04f, incBpm = 120.0, outBpm = 125.0)
        assertTrue(run.outgoingRates.all { it == 1f })
        assertEquals(1f, run.loop.outgoingRate)
        assertEquals(run.loop.rate, run.loop.incomingRate, 1e-6f)
    }
}
