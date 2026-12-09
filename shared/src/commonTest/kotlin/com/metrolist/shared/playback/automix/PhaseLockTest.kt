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

    // ---- the lock --------------------------------------------------------------------------------------------------------------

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
    fun nothingHappensBeforeFiveSamples() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 4, 50.0)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.nudges)
        assertNull(lock.lastMedianMs)
    }

    @Test
    fun anErrorInsideTheDeadbandIsLeftAlone() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 10, 7.9)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.nudges)
        assertEquals(7.9, lock.lastMedianMs!!, 0.001)
    }

    @Test
    fun aLateIncomingBeatIsNudgedFasterByThreePercent() {
        // Negative error: the incoming beat comes late, so the incoming track speeds up (3% above its base rate).
        val lock = PhaseLock(1.02f)
        val (rate, _) = feed(lock, 0, 5, -30.0)
        assertEquals(1.02f * 1.03f, rate, 0.0005f)
        assertEquals(1, lock.nudges)
    }

    @Test
    fun anEarlyIncomingBeatIsNudgedSlowerByThreePercent() {
        // Positive error: the incoming beat comes early, so the incoming track slows down (3% below its base rate).
        val atOne = PhaseLock(1.0f)
        assertEquals(0.97f, feed(atOne, 0, 5, 40.0).first, 0.0005f)
        assertEquals(1, atOne.nudges)
        val matched = PhaseLock(1.08f)
        assertEquals(1.08f * 0.97f, feed(matched, 0, 5, 40.0).first, 0.0005f)
        val slowed = PhaseLock(0.95f)
        assertEquals(0.95f * 0.97f, feed(slowed, 0, 5, 40.0).first, 0.0005f)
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
        // Base 1.1: a late beat wants faster, but 1.1 is the cap, so no nudge; an early beat can still slow down.
        val fast = PhaseLock(1.1f)
        assertEquals(1.1f, feed(fast, 0, 5, -40.0).first)
        assertEquals(0, fast.nudges)
        assertEquals(1.1f * 0.97f, feed(PhaseLock(1.1f), 0, 5, 40.0).first, 0.0005f)
        // Base 0.9: the mirror image.
        val slow = PhaseLock(0.9f)
        assertEquals(0.9f, feed(slow, 0, 5, 40.0).first)
        assertEquals(0, slow.nudges)
        assertEquals(0.9f * 1.03f, feed(PhaseLock(0.9f), 0, 5, -40.0).first, 0.0005f)
    }

    @Test
    fun aNudgeLastsLongEnoughToCloseTheErrorAndThenSettles() {
        val lock = PhaseLock(1.0f)
        var t = 0L
        var rate = 0f
        repeat(5) {
            rate = lock.update(t, 0.3f, -60.0) // 60 ms late
            t += 100
        }
        assertTrue(rate > 1.0f)
        assertTrue(lock.nudging(t - 100 + 1))
        // 60 ms at 3% takes 2 s, capped at 1.5 s: the nudge is over after that.
        assertEquals(1.0f, lock.update(t - 100 + 1_501, 0.3f, -60.0))
        // And the next five samples are collected only after the 400 ms settle.
        val after = t - 100 + 1_501
        assertEquals(1.0f, lock.update(after + 100, 0.3f, -60.0))
        assertEquals(1, lock.nudges)
    }

    @Test
    fun aShortNudgeIsProportionalToTheError() {
        val lock = PhaseLock(1.0f)
        feed(lock, 0, 5, -12.0) // the fifth sample is at 400 ms; 12 ms at 3% is a 400 ms nudge
        assertTrue(lock.nudging(799))
        assertTrue(!lock.nudging(801))
    }

    @Test
    fun theMedianIgnoresASingleWildSample() {
        val lock = PhaseLock(1.0f)
        var t = 0L
        for (e in listOf(2.0, 3.0, 900.0, 1.0, 2.0)) {
            lock.update(t, 0.2f, e)
            t += 100
        }
        assertEquals(0, lock.nudges)
        assertEquals(2.0, lock.lastMedianMs!!, 0.001)
    }

    @Test
    fun theLockStopsAtNinetyPercentProgress() {
        val lock = PhaseLock(1.05f)
        val (rate, _) = feed(lock, 0, 20, -80.0, progress = 0.9f)
        assertEquals(1.05f, rate)
        assertEquals(0, lock.nudges)
        // Just below it is still active.
        val active = PhaseLock(1.05f)
        feed(active, 0, 5, -80.0, progress = 0.89f)
        assertEquals(1, active.nudges)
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
    fun theLockClosesAnErrorInASimulatedMix() {
        // The incoming beat starts 45 ms late and the lock gets to act on every tenth of a second for 20 s.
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

    // ---- easing back ------------------------------------------------------------------------------------------------------------

    @Test
    fun theRateEasesBackByHalfAPercentPerStepFromEitherSide() {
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
            assertTrue(steps in 20..21, "from $from steps $steps") // 0.10 / 0.005 at 100 ms each: about two seconds, never a jump
        }
    }

    @Test
    fun theSlewLimitsRisesToo() {
        assertEquals(1.005f, RateSlew.step(1.0f, 1.1f), 1e-6f)
        assertEquals(1.0f, RateSlew.step(1.003f, 1.0f))
    }

    @Test
    fun theEaseConstantsAreTheOwnersNumbers() {
        assertEquals(0.005f, PhaseLock.EASE_STEP)
        assertEquals(100L, PhaseLock.EASE_INTERVAL_MS)
        assertEquals(8.0, PhaseLock.DEADBAND_MS)
        assertEquals(0.03f, PhaseLock.NUDGE)
        assertEquals(5, PhaseLock.SAMPLES)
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
