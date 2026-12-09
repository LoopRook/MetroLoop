package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Phase B3: the pure maths of the beat lock (the Android side only measures and applies). */
class PhaseLockTest {
    private fun beats(
        bpm: Double,
        count: Int,
        first: Int = 0,
    ) = IntArray(count) { (first + it * 60_000.0 / bpm).toInt() }

    // ---- BeatPhase.errorMs ---------------------------------------------------------------------------------------------------

    @Test
    fun beatsThatCoincideHaveNoError() {
        val g = beats(120.0, 400)
        assertEquals(0.0, assertNotNull(BeatPhase.errorMs(g, 10_000, g, 20_000, 1f, 500.0)), 1.0)
    }

    @Test
    fun anIncomingBeatThatIsEarlyIsAPositiveError() {
        val g = beats(120.0, 400)
        // Outgoing exactly on a beat, incoming 30 ms after its beat (it passed the beat 30 ms ago): later than... positive distance.
        val e = assertNotNull(BeatPhase.errorMs(g, 10_000, g, 20_030, 1f, 500.0))
        assertEquals(30.0, e, 1.0)
        val before = assertNotNull(BeatPhase.errorMs(g, 10_000, g, 19_970, 1f, 500.0))
        assertEquals(-30.0, before, 1.0)
    }

    @Test
    fun theErrorWrapsToHalfABeatEitherWay() {
        val g = beats(120.0, 400)
        // 240 ms after a beat is 240; 300 ms is 300 before the next beat... both within +-250 once wrapped.
        assertEquals(-200.0, assertNotNull(BeatPhase.errorMs(g, 10_000, g, 20_300, 1f, 500.0)), 1.0)
        for (offset in -240..240 step 20) {
            val e = assertNotNull(BeatPhase.errorMs(g, 10_000, g, 20_000L + offset, 1f, 500.0))
            assertTrue(abs(e) <= 250.0)
            assertEquals(offset.toDouble(), e, 1.0)
        }
    }

    @Test
    fun theIncomingDistanceIsMeasuredOnTheOutgoingClock() {
        val out = beats(120.0, 400)
        val inc = beats(110.0, 400)
        // Incoming plays 120/110 faster; a media distance of 60 ms from its beat is 60 / rate ms of outgoing time.
        val rate = 120f / 110f
        val e = assertNotNull(BeatPhase.errorMs(out, 10_000, inc, inc[40] + 60L, rate, 500.0))
        assertEquals(60.0 / rate, e, 1.0)
    }

    @Test
    fun anOctaveApartGridIsComparedAgainstTheOutgoingBeatPeriod() {
        val out = beats(145.0, 600)
        val inc = beats(72.5, 300)
        // Incoming beat exactly on a coarse beat, outgoing on a fine beat: no error either way.
        assertEquals(0.0, assertNotNull(BeatPhase.errorMs(out, out[20].toLong(), inc, inc[10].toLong(), 1f, 60_000.0 / 145.0)), 2.0)
        // Outgoing on the fine beat in between: the coarse incoming grid still reads zero against the outgoing period.
        assertEquals(0.0, assertNotNull(BeatPhase.errorMs(out, out[21].toLong(), inc, inc[10].toLong(), 1f, 60_000.0 / 145.0)), 2.0)
    }

    @Test
    fun noGridAroundAPositionMeansNoMeasurement() {
        val g = beats(120.0, 100)
        assertNull(BeatPhase.errorMs(g, 500_000, g, 10_000, 1f, 500.0))
        assertNull(BeatPhase.errorMs(g, 10_000, g, 500_000, 1f, 500.0))
        assertNull(BeatPhase.errorMs(IntArray(1), 0, g, 10_000, 1f, 500.0))
        assertNull(BeatPhase.errorMs(g, 10_000, g, 10_000, 0f, 500.0))
        assertNull(BeatPhase.errorMs(g, 10_000, g, 10_000, 1f, 0.0))
    }

    // ---- pre-roll --------------------------------------------------------------------------------------------------------------

    @Test
    fun theCueIsPreRolledByTheMeasuredStartLatencyAndNothingElse() {
        // 100 ms latency, rate 1.0: 100 ms further on. No bias either way.
        assertEquals(5_100L, BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, 100, 1f))
        // The incoming plays 1.05x as fast: it would have covered 1.05x as much media time; 0.95x covers less.
        assertEquals(5_000L + (100 * 1.05f).toLong(), BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, 100, 1.05f))
        assertEquals(5_000L + (100 * 0.95f).toLong(), BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, 100, 0.95f))
        // The outgoing track already ran 30 ms past the planned start when the command was given.
        assertEquals(5_130L, BeatPhase.preRolledCueMs(5_000, 100_000, 100_030, 100, 1f))
        // The user's own speed: the latency passes at 1.5x on the outgoing clock.
        assertEquals(5_000L + 150, BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, 100, 1f, userSpeed = 1.5f))
    }

    @Test
    fun thePreRollNeverMovesTheCueBackwards() {
        assertEquals(5_000L, BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, 0, 1f))
        assertEquals(5_000L, BeatPhase.preRolledCueMs(5_000, 100_000, 99_000, 0, 1.1f))
    }

    @Test
    fun theStartLatencyIsTheMedianOfTheLastFive() {
        val t = StartLatencyTracker()
        assertEquals(StartLatencyTracker.DEFAULT_MS, t.estimateMs())
        for (v in listOf(90L, 200L, 100L, 95L, 105L)) t.record(v)
        assertEquals(100L, t.estimateMs())
        t.record(110L) // the oldest (90) leaves: 200, 100, 95, 105, 110
        assertEquals(105L, t.estimateMs())
        t.record(-5L)
        t.record(9_000L) // implausible values are ignored
        assertEquals(105L, t.estimateMs())
    }

    // ---- B3: calibrating the start latency from the settled error --------------------------------------------------------

    @Test
    fun anEarlyBeatShrinksTheStartLatencyALateBeatGrowsIt() {
        // The B2 test: the pre-roll assumed 120 ms and the settled beat was 124 ms late, so 244 ms would have been right.
        assertEquals(244L, BeatPhase.calibratedLatencyMs(120, -124.0))
        // An early beat (the pre-roll went too far) shortens it.
        assertEquals(70L, BeatPhase.calibratedLatencyMs(120, 50.0))
        assertEquals(0L, BeatPhase.calibratedLatencyMs(40, 90.0))
    }

    @Test
    fun theCalibrationConvertsMediaMillisecondsToClockMillisecondsWithTheUserSpeed() {
        // At 1.25x the outgoing track moves 125 media ms in 100 clock ms, so a 125 ms error is 100 ms of latency.
        assertEquals(200L, BeatPhase.calibratedLatencyMs(100, -125.0, userSpeed = 1.25f))
    }

    @Test
    fun aCalibratedLatencyPutsTheBeatOnTheBeatAtTheNextStart() {
        // Model: the incoming beat really starts after 250 ms. With the pre-roll set from a 120 ms estimate the settled error is
        // -130 ms (late). Calibrating from it gives 250, and a pre-roll with 250 leaves nothing.
        val trueLatency = 250L
        val used = 120L
        val settled = -(trueLatency - used).toDouble()
        val next = BeatPhase.calibratedLatencyMs(used, settled)
        assertEquals(trueLatency, next)
        val cue = BeatPhase.preRolledCueMs(5_000, 100_000, 100_000, next, 1f)
        // Played for trueLatency of clock time the incoming track reaches cue + 0; the outgoing track is trueLatency past start.
        assertEquals(5_000 + trueLatency, cue)
    }

    @Test
    fun theHorizonOfAShortBlendIsShorter() {
        assertEquals(1_000.0, PhaseLock.horizonFor(3_000))
        assertEquals(1_200.0, PhaseLock.horizonFor(4_800))
        assertEquals(2_000.0, PhaseLock.horizonFor(8_000))
        assertEquals(1_700.0, PhaseLock.horizonFor(6_800))
        assertEquals(2_000.0, PhaseLock.horizonFor(30_000))
        assertEquals(1_000.0, PhaseLock.horizonFor(0))
    }

    // ---- B3 review: the calibration must not ratchet and must not jump ----------------------------------------------------------

    @Test
    fun aClampedPreRollNeverCalibrates() {
        val t = StartLatencyTracker()
        assertEquals(null, t.calibrate(180, -400.0, 1f, preRollClamped = true))
        assertEquals(StartLatencyTracker.DEFAULT_MS, t.estimateMs())
    }

    @Test
    fun aMixThatIsClampedEveryTimeDoesNotGrowTheEstimate() {
        // The B3 review's H1: the held cue sits on the planner's limit, so the incoming starts late by the whole pre-roll and the
        // settled error is that shortfall. Without the guard each mix adds it and the next one is cut again, up to the 800 ms cap.
        val t = StartLatencyTracker()
        val cue = 20_000L
        val limit = cue // the planner's cue is the limit: no room to pre-roll at all
        repeat(8) {
            val used = t.estimateMs()
            val unclamped = BeatPhase.preRolledCueMs(cue, 100_000, 102_000, used, 1f)
            val hold = BeatPhase.preRolledCueMs(cue, 100_000, 102_000, used, 1f, limitMs = limit)
            val clamped = hold < unclamped
            assertTrue(clamped, "the pre-roll should be cut here")
            // The shortfall (what the cut left out) shows up as a late beat.
            t.calibrate(used, -(unclamped - hold).toDouble(), 1f, clamped)
        }
        assertEquals(StartLatencyTracker.DEFAULT_MS, t.estimateMs())
    }

    @Test
    fun oneMixMovesTheEstimateByAtMostEightyMilliseconds() {
        val t = StartLatencyTracker()
        // The settled error says 600 ms: the estimate takes the bounded step, not the jump.
        val c = t.calibrate(180, -420.0, 1f, preRollClamped = false)!!
        assertEquals(600L, c.inferredMs)
        assertEquals(180L + StartLatencyTracker.MAX_STEP_MS, c.recordedMs)
        assertEquals(260L, t.estimateMs())
        // And downward the same, never below zero.
        val d = StartLatencyTracker(100)
        assertEquals(20L, d.calibrate(100, 500.0, 1f, false)!!.recordedMs)
        assertEquals(0L, StartLatencyTracker(40).calibrate(40, 500.0, 1f, false)!!.recordedMs)
    }

    @Test
    fun aVaryingLatencyIsATrackedPriorNotAChase() {
        // The B2 log implied 246, 168, 94 ms for three mixes in a row; one wild mix (500 ms) in the middle must not drag the next
        // pre-rolls far.
        val t = StartLatencyTracker()
        for (truth in listOf(246L, 168L, 94L, 500L, 150L, 170L, 160L)) {
            val used = t.estimateMs()
            t.calibrate(used, (used - truth).toDouble(), 1f, false)
        }
        // The median of the last five bounded samples sits in the normal band, not near the 500 ms outlier.
        assertTrue(t.estimateMs() in 120L..260L, "estimate ${t.estimateMs()}")
    }

    // ---- the lock --------------------------------------------------------------------------------------------------------------

    @Test
    fun aSingleSampleOnTheOtherSideDoesNotReverseARunningCorrection() {
        val lock = PhaseLock(1.0f)
        val (running, t1) = feed(lock, 0, 5, -50.0) // late beat: speeding up
        assertTrue(running > 1.02f, "running $running")
        // One early sample (+50): the median of five is still late, so nothing changes anyway.
        val (afterOne, t2) = feed(lock, t1, 1, 50.0)
        assertEquals(running, afterOne, 0.0005f)
        // Three early samples make the median early: the first such median is held, the second reverses.
        val (first, t3) = feed(lock, t2, 2, 50.0)
        assertTrue(first > 1.0f, "held at $first")
        val (second, _) = feed(lock, t3, 1, 50.0)
        assertTrue(second < 1.0f, "reversed to $second")
    }

    @Test
    fun theWindowGrowsToFiveSamplesAndTheMedianUsesWhatThereIs() {
        val lock = PhaseLock(1.0f)
        feed(lock, 0, 3, -40.0)
        assertEquals(-40.0, lock.lastMedianMs!!, 0.001)
        assertEquals(-40.0, lock.firstMedianMs!!, 0.001)
        // Two outliers among five do not move the median.
        val l2 = PhaseLock(1.0f)
        for (e in listOf(-30.0, 400.0, -32.0, -31.0, -500.0)) l2.update(0, 0.3f, e)
        assertEquals(-31.0, l2.lastMedianMs!!, 0.001)
    }

    /** Feeds [n] equal samples 100 ms apart starting at [from]; returns the last rate and the clock after. */
    private fun feed(
        lock: PhaseLock,
        from: Long,
        n: Int,
        error: Double,
        progress: Float = 0.3f,
    ): Pair<Float, Long> {
        var t = from
        var rate = 0f
        repeat(n) {
            rate = lock.update(t, progress, error)
            t += 100
        }
        return rate to t
    }

    @Test
    fun nothingHappensBeforeThreeSamples() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 2, 50.0)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.corrections)
        assertNull(lock.lastMedianMs)
    }

    @Test
    fun anErrorInsideTheDeadbandIsLeftAlone() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 10, 7.9)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.corrections)
        assertEquals(7.9, lock.lastMedianMs!!, 0.001)
    }

    @Test
    fun aLateIncomingBeatIsSpedUpInProportionToTheError() {
        // Negative error: the incoming beat comes late, so the incoming track speeds up. The correction is the speed change that
        // would close the error in two seconds: 30 ms is 1.5%, 12 ms is 0.6%.
        assertEquals(1.02f * 1.015f, feed(PhaseLock(1.02f), 0, 5, -30.0).first, 0.0005f)
        assertEquals(1.0f * 1.006f, feed(PhaseLock(1.0f), 0, 5, -12.0).first, 0.0005f)
        val lock = PhaseLock(1.02f)
        feed(lock, 0, 5, -30.0)
        assertEquals(1, lock.corrections)
    }

    @Test
    fun anEarlyIncomingBeatIsSlowedDownInProportionToTheError() {
        assertEquals(1f * 0.98f, feed(PhaseLock(1.0f), 0, 5, 40.0).first, 0.0005f)
        assertEquals(1.08f * 0.99f, feed(PhaseLock(1.08f), 0, 5, 20.0).first, 0.0005f)
        assertEquals(0.95f * 0.99f, feed(PhaseLock(0.95f), 0, 5, 20.0).first, 0.0005f)
    }

    @Test
    fun theCorrectionIsBoundedAtFivePercent() {
        assertEquals(1.03f, feed(PhaseLock(1.0f), 0, 5, -60.0).first, 0.0005f)
        assertEquals(1.05f, feed(PhaseLock(1.0f), 0, 5, -100.0).first, 0.0005f)
        assertEquals(1.05f, feed(PhaseLock(1.0f), 0, 5, -900.0).first, 0.0005f)
        assertEquals(0.95f, feed(PhaseLock(1.0f), 0, 5, 900.0).first, 0.0005f)
        // A bigger error never asks for more than a smaller one that already hits the bound.
        val small = feed(PhaseLock(1.0f), 0, 5, 99.0).first
        val big = feed(PhaseLock(1.0f), 0, 5, 59_000.0).first
        assertTrue(big <= small && big >= 0.9499f)
    }

    @Test
    fun theCorrectionGrowsWithTheErrorUpToTheBound() {
        var previous = 1.0f
        for (error in listOf(-9.0, -15.0, -25.0, -40.0, -55.0)) {
            val rate = feed(PhaseLock(1.0f), 0, 5, error).first
            assertTrue(rate > previous, "error $error rate $rate previous $previous")
            previous = rate
        }
    }

    @Test
    fun theRateNeverLeavesPointNineToOnePointOne() {
        for (base in listOf(0.9f, 0.92f, 1.0f, 1.05f, 1.09f, 1.1f)) {
            for (error in listOf(-500.0, -100.0, -9.0, 9.0, 100.0, 500.0)) {
                val lock = PhaseLock(base)
                var t = 0L
                repeat(60) {
                    val r = lock.update(t, 0.5f, error)
                    assertTrue(r >= 0.9f && r <= 1.1f, "base $base error $error rate $r")
                    t += 100
                }
            }
        }
    }

    @Test
    fun atTheEdgeOfTheWindowThereIsNoRoomToMoveFurtherOut() {
        // Base 1.1: a late beat wants faster, but 1.1 is the cap, so no correction; an early beat can still slow down.
        val fast = PhaseLock(1.1f)
        assertEquals(1.1f, feed(fast, 0, 5, -40.0).first)
        assertEquals(0, fast.corrections)
        assertEquals(1.1f * 0.98f, feed(PhaseLock(1.1f), 0, 5, 40.0).first, 0.0005f)
        // Base 0.9: the mirror image.
        val slow = PhaseLock(0.9f)
        assertEquals(0.9f, feed(slow, 0, 5, 40.0).first)
        assertEquals(0, slow.corrections)
        assertEquals(0.9f * 1.02f, feed(PhaseLock(0.9f), 0, 5, -40.0).first, 0.0005f)
    }

    @Test
    fun theCorrectionFollowsTheNewestSamplesAndReleasesWhenTheErrorIsGone() {
        val lock = PhaseLock(1.0f)
        val (during, t) = feed(lock, 0, 5, -60.0)
        assertTrue(during > 1.0f)
        // The window slides: after three clean samples the median is clean again and the rate is back at the base.
        val (after, _) = feed(lock, t, 3, 0.0)
        assertEquals(1.0f, after)
        assertEquals(1, lock.corrections)
    }

    @Test
    fun aSecondErrorAfterTheFirstIsClosedIsASecondCorrection() {
        val lock = PhaseLock(1.0f)
        var (_, t) = feed(lock, 0, 5, -30.0)
        t = feed(lock, t, 5, 0.0).second
        feed(lock, t, 5, 30.0)
        assertEquals(2, lock.corrections)
    }

    @Test
    fun theMedianIgnoresASingleWildSample() {
        val lock = PhaseLock(1.0f)
        var t = 0L
        for (e in listOf(2.0, 3.0, 900.0, 1.0, 2.0)) {
            lock.update(t, 0.2f, e)
            t += 100
        }
        assertEquals(0, lock.corrections)
        assertEquals(2.0, lock.lastMedianMs!!, 0.001)
    }

    @Test
    fun theLockStopsAtNinetyPercentProgress() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 20, -80.0, progress = 0.9f)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.corrections)
        // Just below it is still active.
        val active = PhaseLock(1.05f)
        feed(active, 0, 5, -80.0, progress = 0.89f)
        assertEquals(1, active.corrections)
    }

    @Test
    fun aMissingMeasurementDoesNotMoveTheRate() {
        val lock = PhaseLock(1.04f)
        var t = 0L
        repeat(30) {
            assertEquals(1.04f, lock.update(t, 0.4f, null))
            t += 100
        }
        assertEquals(1.04f, lock.update(t, 0.4f, Double.NaN))
    }

    @Test
    fun aMissingMeasurementKeepsTheCorrectionThatWasRunning() {
        val lock = PhaseLock(1.0f)
        val (running, t) = feed(lock, 0, 5, -40.0)
        assertTrue(running > 1.0f)
        assertEquals(running, lock.update(t, 0.4f, null), 1e-6f)
    }

    @Test
    fun theLockClosesAnErrorInASimulatedMix() {
        // The incoming beat starts off by up to 120 ms and the lock gets to act on every tenth of a second for 20 s.
        for (start in listOf(-45.0, 45.0, -120.0, 120.0)) {
            val lock = PhaseLock(1.0f)
            var error = start
            var t = 0L
            repeat(200) {
                val rate = lock.update(t, (t / 20_000.0).toFloat(), error)
                // Closing speed: each 100 ms at rate r moves the phase by (r - base) * 100 ms (a faster incoming beat is later).
                error += (rate - 1.0f) * 100.0
                t += 100
            }
            assertTrue(abs(error) <= PhaseLock.DEADBAND_MS + 3.0, "start $start error $error")
        }
    }

    @Test
    fun aProportionalCorrectionApproachesTheErrorSmoothlyInsteadOfOvershooting() {
        // 40 ms early at 100 ms ticks: the correction shrinks with the error, so the error never crosses zero by more than the deadband.
        val lock = PhaseLock(1.0f)
        var error = 40.0
        var t = 0L
        var lowest = error
        repeat(200) {
            val rate = lock.update(t, 0.5f, error)
            error += (rate - 1.0f) * 100.0
            lowest = minOf(lowest, error)
            t += 100
        }
        assertTrue(lowest >= -PhaseLock.DEADBAND_MS, "overshoot to $lowest")
        // A fixed 3% nudge of the first build crossed zero by up to the whole nudge; this stays inside the deadband.
    }

    // ---- easing back ------------------------------------------------------------------------------------------------------------

    @Test
    fun theRateEasesBackByAThirdOfAPercentPerStepFromEitherSide() {
        for (from in listOf(1.1f, 0.9f)) {
            var rate = from
            var steps = 0
            while (rate != 1f) {
                val next = RateSlew.step(rate, 1f)
                assertTrue(abs(rate - next) <= PhaseLock.EASE_STEP + 1e-6f, "step ${rate - next}")
                // Moves toward 1 and never overshoots it.
                assertTrue(if (from > 1f) next >= 1f && next < rate else next <= 1f && next > rate)
                rate = next
                steps++
            }
            assertTrue(steps in 33..34, "from $from steps $steps") // 0.10 / 0.003 at 100 ms each: about three seconds, never a jump
        }
    }

    @Test
    fun theSlewLimitsRisesToo() {
        assertEquals(1.003f, RateSlew.step(1.0f, 1.1f), 1e-6f)
        assertEquals(1.0f, RateSlew.step(1.002f, 1.0f))
    }

    // ---- the slow ease (B2) --------------------------------------------------------------------------------------------------------

    @Test
    fun theCosineCurveStartsAndEndsFlatAndIsMonotone() {
        assertEquals(0f, RateEase.smooth(0f))
        assertEquals(1f, RateEase.smooth(1f))
        assertEquals(0.5f, RateEase.smooth(0.5f), 1e-6f)
        var previous = 0f
        for (i in 1..100) {
            val v = RateEase.smooth(i / 100f)
            assertTrue(v >= previous)
            previous = v
        }
        assertEquals(0f, RateEase.smooth(-3f))
        assertEquals(1f, RateEase.smooth(3f))
    }

    @Test
    fun theReturnToNormalSpeedTakesEightBarsHeldToTenToTwentySeconds() {
        assertEquals(16_000L, RateEase.backMs(500.0, 1f)) // 120 BPM: 8 bars is 16 s
        assertEquals(20_000L, RateEase.backMs(666.7, 1f)) // 90 BPM: 21 s, held to 20
        assertEquals(10_000L, RateEase.backMs(272.7, 1f)) // 220 BPM: 8.7 s, held to 10
        assertEquals(RateEase.BACK_MIN_MS, RateEase.backMs(0.0, 1f))
        // A faster song plays its bars quicker on the clock.
        assertTrue(RateEase.backMs(500.0, 1.05f) < RateEase.backMs(500.0, 0.95f))
    }

    @Test
    fun theReturnIsFarGentlerThanTheOldFivePercentASecond() {
        // The first build eased back at 0.005 per 100 ms (5% a second). Over 16 s a 5% distance moves at most 0.0008 per tick.
        for (from in listOf(1.05f, 0.95f, 1.1f, 0.9f)) {
            val duration = 16_000L
            var previous = from
            var elapsed = 0L
            var biggest = 0f
            while (elapsed < duration) {
                elapsed += 100
                val rate = RateEase.rateAt(from, 1f, elapsed, duration)
                biggest = maxOf(biggest, abs(rate - previous))
                // Monotone toward 1, never past it.
                assertTrue(if (from > 1f) rate <= previous && rate >= 1f else rate >= previous && rate <= 1f)
                previous = rate
            }
            assertEquals(1f, previous, 1e-6f)
            assertTrue(biggest <= abs(from - 1f) * 1.6f * 100f / duration + 1e-6f, "from $from biggest $biggest")
            assertTrue(biggest * 5 < PhaseLock.EASE_STEP * 2, "from $from biggest $biggest")
        }
    }

    @Test
    fun theReturnTakesEightBarsOfWallClockTimeAtTheUsersSpeed() {
        // 120 BPM at 0.8x: 8 bars last 20 s on the clock (the clamp used to hide that the old formula said 16 s).
        assertEquals(20_000L, RateEase.backMs(500.0, 1f, 0.8f))
        assertEquals(12_800L, RateEase.backMs(500.0, 1f, 1.25f))
        assertEquals(RateEase.backMs(500.0, 1f), RateEase.backMs(500.0, 1f, 1f))
        assertEquals(RateEase.BACK_MIN_MS, RateEase.backMs(500.0, 1f, 0f))
    }

    @Test
    fun theOutgoingTrackReachesTheMeetingTempoOverHalfTheBlendHeldToTwoToSixSeconds() {
        assertEquals(2_000L, RateEase.outgoingRampMs(3_000))
        assertEquals(4_000L, RateEase.outgoingRampMs(8_000))
        assertEquals(6_000L, RateEase.outgoingRampMs(30_000))
    }

    @Test
    fun theEaseConstantsAreTheOwnersNumbers() {
        assertEquals(0.003f, PhaseLock.EASE_STEP)
        assertEquals(100L, PhaseLock.EASE_INTERVAL_MS)
        assertEquals(8.0, PhaseLock.DEADBAND_MS)
        assertEquals(0.05f, PhaseLock.MAX_CORRECTION)
        assertEquals(2_000.0, PhaseLock.HORIZON_MS)
        assertEquals(1_000.0, PhaseLock.MIN_HORIZON_MS)
        assertEquals(5, PhaseLock.SAMPLES)
        assertEquals(3, PhaseLock.MIN_SAMPLES)
        assertEquals(2, PhaseLock.REVERSAL_VOTES)
        assertEquals(80L, StartLatencyTracker.MAX_STEP_MS)
        assertEquals(400L, PhaseLockLoop.SETTLE_MS)
        assertEquals(0.9f, PhaseLock.ACTIVE_UNTIL_PROGRESS)
        assertEquals(0.9f, PhaseLock.MIN_RATE)
        assertEquals(1.1f, PhaseLock.MAX_RATE)
    }

    @Test
    fun thePreRolledCueIsClampedToTheLimitButNeverPulledBackBelowThePlansCue() {
        // A late start (outgoing 2 s past the planned start) would add 2 s: held to the limit.
        assertEquals(6_000L, BeatPhase.preRolledCueMs(5_000, 100_000, 102_000, 100, 1f, limitMs = 6_000))
        assertEquals(5_000L, BeatPhase.preRolledCueMs(5_000, 100_000, 102_000, 100, 1f, limitMs = 4_000))
        assertEquals(7_100L, BeatPhase.preRolledCueMs(5_000, 100_000, 102_000, 100, 1f))
    }

    @Test
    fun theCueLimitFollowsThePlannersLimitAndLeavesRoomForTheBlend() {
        val inc = matchAnalysis("n", 507_000, bpm = 120f)
        // 25% of the track is 126 s, but the absolute limit is 45 s past the audible start (200 ms).
        assertEquals(45_200L, BeatPhase.cueLimitMs(inc, fadeMs = 8_000, rate = 1f))
        // A short incoming track: 25% is 7.5 s, and the music left after the cue must still cover the blend (at the rate).
        val short = matchAnalysis("s", 30_000, bpm = 120f)
        assertEquals(7_500L, BeatPhase.cueLimitMs(short, fadeMs = 8_000, rate = 1f))
        assertEquals(30_000L - 27_500L, BeatPhase.cueLimitMs(short, fadeMs = 25_000, rate = 1.1f))
    }
}
