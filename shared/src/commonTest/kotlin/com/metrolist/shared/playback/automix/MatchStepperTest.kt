package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B4 fix round (review M7): the engine's frame step of a matched mix ([MatchStepper]) against a fake player pair. The fake moves
 * both positions with the rates the step sent (heard 150 ms late, as the output buffer plays out), can pause the incoming player
 * and can report any position sources, so the paths the policy tests cannot reach run here: a pause across the burst, a
 * route mismatch, late frames, the source reads and the rate band the player clamps to.
 */
class MatchStepperTest {
    private class FakePlayers(
        var outPos: Double,
        var incPos: Double,
        var sources: PositionSources,
    ) : MatchPlayer {
        var incRate = 1f
        var outRate = 1f
        var incomingPaused = false
        val sentIncoming = ArrayList<Float>()
        var sourceReads = 0
        var base = 1f
        private val applied = ArrayList<Pair<Float, Float>>()

        override val outgoingPositionMs: Long get() = outPos.toLong()
        override val incomingPositionMs: Long get() = incPos.toLong()

        override fun positionSources(): PositionSources {
            sourceReads++
            return if (incomingPaused) sources.copy(incoming = MeasurementSource.PAUSED) else sources
        }

        override fun setIncomingRate(rate: Float) {
            sentIncoming += rate
            incRate = rate
        }

        override fun setOutgoingRate(rate: Float) {
            outRate = rate
        }

        /** Plays [ms] of audio; a rate is heard [delayMs] after it was set. */
        fun advance(
            ms: Long,
            delayMs: Long = 150,
        ) {
            applied += outRate to incRate
            val lag = (delayMs / ms).toInt()
            val (o, i) = applied.getOrElse(applied.size - 1 - lag) { 1f to base }
            outPos += ms * o
            if (!incomingPaused) incPos += ms * i
        }
    }

    private val timestamp = PositionSources(MeasurementSource.TIMESTAMP, MeasurementSource.TIMESTAMP, 40, 42, 2, 2)

    private fun grid(bpm: Double) = IntArray((400 * bpm / 60.0).toInt()) { (it * 60_000.0 / bpm).toInt() }

    private class Result(
        val loop: PhaseLockLoop,
        val players: FakePlayers,
        val info: List<String>,
        val errors: List<Pair<Long, Double>>,
        val stepper: MatchStepper,
        /** The incoming rate the player had been told at each frame time. */
        val told: List<Pair<Long, Float>>,
    )

    private fun run(
        startErrorMs: Double,
        blendMs: Long = 10_000,
        baseRate: Float = 1f,
        frameMs: Long = 50,
        sources: PositionSources = timestamp,
        pauseAt: LongRange? = null,
    ): Result {
        val bpm = 120.0
        val incBpm = bpm / baseRate
        val outBeats = grid(bpm)
        val incBeats = grid(incBpm)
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
        val players = FakePlayers(outBeats[200].toDouble(), incBeats[100] + startErrorMs * baseRate, sources)
        players.incRate = baseRate
        players.base = baseRate
        val info = ArrayList<String>()
        val stepper = MatchStepper(loop, players, info = { info += it })
        val errors = ArrayList<Pair<Long, Double>>()
        val told = ArrayList<Pair<Long, Float>>()
        var t = 0L
        while (t <= blendMs) {
            players.incomingPaused = pauseAt != null && t in pauseAt
            val progress = (t.toFloat() / blendMs).coerceAtMost(1f)
            val now = 7_000_000L + t
            val cap = loop.incomingCap(now, progress)
            stepper.step(now, progress, minOf(GainCurve.EQUAL_POWER.incoming(progress), cap))
            told += t to players.incRate
            loop.errorNow(players.outgoingPositionMs, players.incomingPositionMs)?.let { errors += t to it }
            players.advance(frameMs)
            t += frameMs
        }
        return Result(loop, players, info, errors, stepper, told)
    }

    @Test
    fun theRatesSentStayInsideThePlayersOwnClamp() {
        // A pair at the top of the band (1.08) and a late beat (speed up): the burst has 2% of room, and nothing the step sends
        // is ever outside 0.9..1.1, so the player's clamp never changes what the log says.
        for (start in listOf(-120.0, 120.0)) {
            val r = run(startErrorMs = start, baseRate = 1.08f)
            assertTrue(r.players.sentIncoming.all { it in 0.9f..1.1f }, "sent ${r.players.sentIncoming.filter { it !in 0.9f..1.1f }}")
        }
    }

    @Test
    fun aPauseAcrossTheBurstEndsItAndTheRateGoesBack() {
        val r = run(startErrorMs = -90.0, pauseAt = 900L..1_600L)
        assertEquals(NudgePolicy.REASON_LOST, r.loop.nudgeResult)
        assertTrue(
            r.info.any { it.startsWith("nudge=burst") && "result=lost-measurement" in it && "measurable=false" in it },
            r.info.toString(),
        )
        // Second review (L9): within 300 ms of the pause starting, not just by the end of the mix, the player has been told the
        // base rate again.
        val back = r.told.first { it.first >= 900L + 300L }.second
        assertTrue(abs(back - 1f) < 0.005f, "rate told 300 ms into the pause: $back")
    }

    @Test
    fun aMixOnUntrustedSourcesNeverCalibratesTheStartLatency() {
        // Second review (M9): two output routes, a late beat. The slow lock settles on those samples, but the next mix's pre-roll
        // must not learn their unknown bias: the estimate stays at its prior. The same mix on trusted sources moves it.
        fun calibrated(sources: PositionSources): Pair<Long, Boolean> {
            val r = run(startErrorMs = -60.0, sources = sources)
            val tracker = StartLatencyTracker(initialMs = 150L)
            val prior = tracker.estimateMs()
            var taken = false
            r.stepper.takeCalibrationError()?.let {
                taken = true
                tracker.calibrate(prior, it, 1f, preRollClamped = false)
            }
            assertTrue(r.stepper.takeCalibrationError() == null, "taken once")
            return tracker.estimateMs() - prior to taken
        }
        val (untrustedMove, untrustedTaken) = calibrated(timestamp.copy(incomingRouteType = 8))
        assertEquals(0L, untrustedMove)
        assertTrue(!untrustedTaken)
        val (trustedMove, trustedTaken) = calibrated(timestamp)
        assertTrue(trustedTaken && trustedMove != 0L, "trusted mix moved the estimate by $trustedMove")
    }

    @Test
    fun theNudgeLineSaysWhetherTheLatencyGateRan() {
        // Second review (L13): with a latency unknown the route and source tests still run, the latency test does not.
        assertTrue(run(startErrorMs = -90.0).info.all { "latencyGate=on" in it })
        val unknown = run(startErrorMs = -90.0, sources = timestamp.copy(incomingLatencyMs = null))
        assertTrue(unknown.info.isNotEmpty() && unknown.info.all { "latencyGate=off" in it }, unknown.info.toString())
    }

    @Test
    fun twoOutputRoutesTurnTheNudgeOffButTheSlowLockStillMovesTheRate() {
        val r = run(startErrorMs = -90.0, sources = timestamp.copy(incomingRouteType = 8))
        assertEquals(NudgePolicy.REASON_UNTRUSTED, r.loop.nudgeResult)
        assertTrue(r.info.any { it.startsWith("nudge=off") && "trusted=false" in it }, r.info.toString())
        assertTrue(r.players.sentIncoming.any { it > 1.005f }, "the slow lock sped the late beat up")
        assertTrue(r.errors.filter { it.first >= 7_000 }.all { abs(it.second) <= 20.0 }, "late errors ${r.errors.takeLast(4)}")
    }

    @Test
    fun lateFramesStillCloseTheBeat() {
        // Frames every 170 ms (a busy main thread): ticks come late and uneven, the nudge and the lock still close 80 ms.
        val r = run(startErrorMs = -80.0, frameMs = 170)
        assertTrue(
            r.errors
                .filter {
                    it.first in 4_000..9_000
                }.all { abs(it.second) <= 20.0 },
            "errors ${r.errors.filter { it.first >= 4_000 }.take(6)}",
        )
    }

    @Test
    fun theSourcesAreReadEveryTickDuringTheNudgeAndAboutOnceASecondAfter() {
        val r = run(startErrorMs = -80.0, blendMs = 20_000)
        // 20 s at 50 ms frames is 400 frames; the nudge is over within 2.5 s (at most 25 reads), the rest at 1 per second.
        assertTrue(r.players.sourceReads <= 25 + 20 + 2, "reads ${r.players.sourceReads}")
    }
}
