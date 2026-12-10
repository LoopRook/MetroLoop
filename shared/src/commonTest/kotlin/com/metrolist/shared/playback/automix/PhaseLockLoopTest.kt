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
        horizonMs: Double = PhaseLock.HORIZON_MS,
        reportBias: (Long) -> Double = { 0.0 },
    ): Run {
        val outBeats = grid(outBpm)
        val incBeats = grid(incBpm)
        val loop = PhaseLockLoop(baseRate, outBeats, incBeats, 60_000.0 / outBpm, outgoingTarget, outgoingRampMs, outgoingStart, horizonMs)
        var outPos = outBeats[200].toDouble()
        var incPos = incBeats[100] + startErrorMs * baseRate
        val errors = ArrayList<Pair<Long, Double>>()
        val rates = ArrayList<Float>()
        val outgoingRates = ArrayList<Float>()
        val incomingRates = ArrayList<Float>()
        var t = 0L
        while (t <= durationMs) {
            val progress = (t.toFloat() / durationMs).coerceAtMost(1f)
            // The incoming player's reported position may be off for a while after it starts (reportBias, by time).
            val tick = loop.tick(startAt + t, progress, outPos.toLong(), (incPos + reportBias(t)).toLong())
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
        assertEquals(
            "samples=0 within20ms=n/a maxAbsMs=0.0 corrections=0 rate=1.0 outgoingRate=1.0 allSamples=0 within20msAll=n/a " +
                "within20msRawAll=n/a settledMs=n/a " +
                "nudge=off nudgeMeasuredMs=n/a nudgeResidualMs=n/a nudgeBurstMs=0 audibleSamples=0 within20msAudible=n/a " +
                "within20msRawAudible=n/a",
            loop.summary(),
        )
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

    // ---- B3: the position of a fresh player cannot be trusted -------------------------------------------------------------------

    /** What the B2 test saw: a position that is +40 ms off at the start, then -165 ms 200 ms later, and settled after 300 ms. */
    private fun freshPlayerBias(t: Long): Double =
        when {
            t < 100 -> 165.0
            t < 400 -> 165.0 * (400 - t) / 300.0
            else -> 0.0
        }

    @Test
    fun theFirstMomentsOfAFreshPlayerAreIgnored() {
        // The beats are exactly together; only the reported position is wrong at first. Nothing may react to it.
        val run = simulate(startErrorMs = 0.0, durationMs = 6_000, reportBias = ::freshPlayerBias)
        assertEquals(0, run.loop.corrections, "a bogus start moved the rate")
        assertTrue(run.rates.all { it == 1f }, "rates ${run.rates.take(10)}")
        // Ticks inside the settle time are not counted as samples.
        val settlingTicks = run.errors.count { it.first < PhaseLockLoop.SETTLE_MS }
        assertTrue(settlingTicks in 4..9, "settling ticks $settlingTicks")
        assertEquals(run.errors.size - settlingTicks, run.loop.samples)
        assertTrue(run.loop.withinTwentyMs == run.loop.samples, run.loop.summary())
    }

    @Test
    fun theTickSaysWhenItIsSettling() {
        val outBeats = grid(120.0)
        val incBeats = grid(120.0)
        val loop = PhaseLockLoop(1f, outBeats, incBeats, 500.0)
        val outPos = outBeats[200].toLong()
        val incPos = incBeats[100].toLong()
        val early = loop.tick(5_000_000L, 0.0f, outPos, incPos)
        assertNotNull(early)
        assertTrue(early.settling)
        assertNotNull(loop.tick(5_000_300L, 0.1f, outPos + 300, incPos + 300)).let { assertTrue(it.settling) }
        assertFalse(assertNotNull(loop.tick(5_000_400L, 0.1f, outPos + 400, incPos + 400)).settling)
    }

    @Test
    fun theSettledErrorIsTheFirstMedianAfterTheSettleTimeAndBeforeAnyCorrection() {
        // A late incoming beat (-120 ms) behind a fresh player's bogus first reading.
        val run = simulate(startErrorMs = -120.0, durationMs = 8_000, reportBias = ::freshPlayerBias)
        val settled = assertNotNull(run.loop.settledErrorMs)
        assertTrue(abs(settled + 120.0) < 6.0, "settled $settled")
        // And it stays the first one while the lock closes the error.
        assertEquals(settled, run.loop.settledErrorMs)
        assertTrue(abs(run.finalError!!) < 40.0, "final ${run.finalError}")
    }

    @Test
    fun noSettledErrorBeforeThreeSettledSamples() {
        val outBeats = grid(120.0)
        val incBeats = grid(120.0)
        val loop = PhaseLockLoop(1f, outBeats, incBeats, 500.0)
        var outPos = outBeats[200].toLong()
        var incPos = incBeats[100].toLong() - 60
        // 400 ms settling plus two samples: not yet.
        for (i in 0..5) {
            loop.tick(5_000_000L + i * 100L, 0.1f, outPos, incPos)
            outPos += 100
            incPos += 100
        }
        assertEquals(null, loop.settledErrorMs)
        loop.tick(5_000_600L, 0.1f, outPos, incPos)
        assertNotNull(loop.settledErrorMs)
    }

    @Test
    fun aShortBlendWithAModestStartErrorCloses() {
        // 4.8 s at about 97 BPM, a 50 ms late start, the B2 test's trouble case: it must hold the beats inside 20 ms for the last
        // third of the blend.
        val run =
            simulate(
                outBpm = 97.0,
                incBpm = 97.0,
                startErrorMs = -50.0,
                durationMs = 4_800,
                horizonMs = PhaseLock.horizonFor(4_800),
                reportBias = ::freshPlayerBias,
            )
        val tail = run.errors.filter { it.first >= 3_200 }
        assertTrue(tail.isNotEmpty())
        assertTrue(tail.all { abs(it.second) <= 20.0 }, "tail $tail")
    }

    @Test
    fun theShortHorizonClosesFasterThanTheLongOne() {
        val short = simulate(startErrorMs = -60.0, durationMs = 6_000, horizonMs = PhaseLock.horizonFor(4_800))
        val long = simulate(startErrorMs = -60.0, durationMs = 6_000, horizonMs = PhaseLock.HORIZON_MS)

        fun firstWithin(run: Run) = run.errors.firstOrNull { it.first > 1_000 && abs(it.second) <= 20.0 }?.first ?: Long.MAX_VALUE
        assertTrue(firstWithin(short) <= firstWithin(long), "short ${firstWithin(short)} long ${firstWithin(long)}")
    }

    @Test
    fun thePreRollLeavesExactlyTheLatencyItGotWrong() {
        // The measurement chain end to end: pre-roll (preRolledCueMs) -> the incoming player starts after the real latency ->
        // the phase error (errorMs). The error is how much the latency was misjudged: the pre-roll used [used], the real one was
        // [truth]; positive when the pre-roll went too far (the incoming beat is early). This is the B2 test's constant 40-124 ms.
        val outBeats = grid(120.0)
        for (rate in listOf(0.943f, 1.0f, 1.048f)) {
            // The incoming track is analysed at 120 / rate BPM, so that played at [rate] it beats at 120.
            val incBeats = grid(120.0 / rate)
            for ((used, truth) in listOf(120L to 120L, 120L to 250L, 180L to 100L, 60L to 60L)) {
                val plannedStart = outBeats[200].toLong()
                val cue = incBeats[100].toLong()
                val outAtPreRoll = plannedStart + 130
                val hold = BeatPhase.preRolledCueMs(cue, plannedStart, outAtPreRoll, used, rate)
                // The incoming audio begins [truth] after the command, from the held position; the outgoing track moved on meanwhile.
                val out = outAtPreRoll + truth
                val error = BeatPhase.errorMs(outBeats, out, incBeats, hold, rate, 500.0)
                assertNotNull(error)
                assertEquals((used - truth).toDouble(), error, 2.5, "rate $rate used $used truth $truth")
                // And calibrating from that error recovers the real latency.
                assertEquals(
                    truth.toDouble(),
                    BeatPhase.calibratedLatencyMs(used, error).toDouble(),
                    2.5,
                    "rate $rate used $used truth $truth",
                )
            }
        }
    }

    // ---- B3 review: headroom at the tempo extremes, and the summary counts every sample -----------------------------------------------

    @Test
    fun aPairAtTheTenPercentLimitStillCorrectsALateStart() {
        // Incoming 10% slower (base rate 1.10), the outgoing track moving to 0.9535. A late incoming beat asks for a faster rate:
        // the heard rate may not leave 0.9..1.1, but the relative rate can rise as the outgoing track slows down.
        val run =
            simulate(
                outBpm = 120.0,
                incBpm = 120.0 / 1.10,
                baseRate = 1.10f,
                startErrorMs = -40.0,
                durationMs = 9_000,
                outgoingTarget = 0.9535f,
                outgoingRampMs = 2_400,
            )
        assertTrue(run.rates.max() > 1.105f, "the lock never moved off the base: max ${run.rates.max()}")
        assertTrue(run.incomingRates.all { it <= 1.1f + 1e-4f }, "heard ${run.incomingRates.max()}")
        assertTrue(run.incomingRates.all { it >= 0.9f - 1e-4f })
        assertTrue(abs(run.finalError!!) < 40.0, "final ${run.finalError}")
    }

    @Test
    fun aPairAtTheOtherLimitStillCorrectsAnEarlyStart() {
        val run =
            simulate(
                outBpm = 120.0,
                incBpm = 120.0 / 0.90,
                baseRate = 0.90f,
                startErrorMs = 40.0,
                durationMs = 9_000,
                outgoingTarget = 1.0541f,
                outgoingRampMs = 2_400,
            )
        assertTrue(run.rates.min() < 0.895f, "the lock never moved off the base: min ${run.rates.min()}")
        assertTrue(run.incomingRates.all { it >= 0.9f - 1e-4f }, "heard ${run.incomingRates.min()}")
        assertTrue(run.incomingRates.all { it <= 1.1f + 1e-4f })
    }

    @Test
    fun theSummaryCountsTheSettlingSamplesInTheAllFigure() {
        val run = simulate(startErrorMs = 0.0, durationMs = 6_000, reportBias = ::freshPlayerBias)
        // The settled share is perfect, the all-sample share is lower by exactly the bogus first ticks.
        assertEquals(100, 100 * run.loop.withinTwentyMs / run.loop.samples)
        assertTrue(run.loop.allSamples > run.loop.samples)
        assertTrue(run.loop.allWithinTwentyMs < run.loop.allSamples)
        assertTrue(run.loop.summary().contains("within20msAll="), run.loop.summary())
        assertTrue(run.loop.summary().contains("settledMs="), run.loop.summary())
    }
}
