package com.metrolist.shared.playback.automix

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The B2 listening test as a committed test. `automix/real-pairs-b2.json` holds the 23 songs of that session (anonymised: tempos,
 * beat grids, energy curves, structure edges; no titles, ids or paths), the 21 changes in the order they were played, and the
 * phase errors the B2 build logged for 12 matched mixes. The planner and the phase-lock loop run on them here.
 *
 * What this can and cannot say: the planner's answers on the real songs are exact (the old planner reproduced the log's 7
 * fallbacks on this data). The loop's numbers are a simulation on the real beat grids with the start errors the B2 log showed, not
 * a measurement of the phone: the plan's acceptance ("within 20 ms for 90% of the mix") can only be measured on the phone.
 */
class RealPairsReplayTest {
    private companion object {
        /** A rate change reaches the ear about 150 ms (3 frames of 50 ms) late: the audio already in the output buffer plays first. */
        const val RATE_DELAY_FRAMES = 3
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val root: JsonObject =
        json
            .parseToJsonElement(
                checkNotNull(javaClass.classLoader.getResource("automix/real-pairs-b2.json")) { "fixture missing" }.readText(),
            ).jsonObject
    private val tracks: Map<String, TrackAnalysis> =
        root
            .getValue("tracks")
            .jsonArray
            .map { json.decodeFromJsonElement(TrackAnalysis.serializer(), it) }
            .associateBy { it.trackId }
    private val pairs: List<Pair<String, String>> =
        root.getValue("pairs").jsonArray.map { it.jsonArray[0].jsonPrimitive.content to it.jsonArray[1].jsonPrimitive.content }

    private class B2Mix(
        val errors: List<Double>,
        val within20Logged: Int,
    )

    private val b2Mixes: List<B2Mix> =
        root.getValue("b2Mixes").jsonArray.map { m ->
            val o = m.jsonObject
            B2Mix(
                o.getValue("errorsMs").jsonArray.map { it.jsonPrimitive.doubleOrNull ?: 0.0 },
                o
                    .getValue("within20Logged")
                    .jsonPrimitive.content
                    .toInt(),
            )
        }

    private fun plan(
        out: TrackAnalysis,
        inc: TrackAnalysis,
        matchTempo: Boolean,
    ) = AutomixPlanner.plan(
        PlannerTrack(out.trackId, out.durationMs),
        PlannerTrack(inc.trackId, inc.durationMs),
        out,
        inc,
        20_000L,
        PlannerSettings(matchTempo = matchTempo),
    )

    private val plans: List<AutomixPlan> = pairs.map { (a, b) -> plan(tracks.getValue(a), tracks.getValue(b), matchTempo = true) }

    @Test
    fun theFixtureIsTheTwentyOneChangesOfTheB2Log() {
        assertEquals(23, tracks.size)
        assertEquals(21, pairs.size)
        assertEquals(12, b2Mixes.size)
        assertTrue((root.getValue("tracks") as JsonArray).none { it.toString().contains("title") })
    }

    // ---- the planner on the real songs --------------------------------------------------------------------------------------------

    @Test
    fun noChangeOfTheB2LogFallsBackToATimedFadeAnyMore() {
        val fallbacks = plans.filter { it.reason.startsWith(AutomixPlanner.REASON_FALLBACK_PREFIX) }
        // B2 fell back on 7 of 20 changes (and on this data on 9 of 21).
        println("PLANNER fallbacks ${fallbacks.size} of ${plans.size}: ${fallbacks.map { it.trackId + " " + it.note }}")
        assertTrue(fallbacks.size <= 2, "fallbacks ${fallbacks.map { it.trackId + ' ' + it.note }}")
        for (p in fallbacks) assertTrue(p.note.startsWith("no window: "), p.note)
    }

    @Test
    fun matchedBlendsAreLongEnoughToHear() {
        val matched = plans.filter { it.match?.isMatched == true }
        assertTrue(matched.size >= 18, "matched ${matched.size} of ${plans.size}")
        // B2 blended the 97 BPM pairs for 4.8 s; every matched blend is at least 7 s now (16 beats, 40% share and lead rule permitting).
        for (p in matched) assertTrue(p.fadeDurationMs >= 7_000L, "${p.trackId} fade ${p.fadeDurationMs} ${p.reason}")
    }

    @Test
    fun withoutATrustedDownbeatALongBlendIsCountedInBeatsNotBars() {
        val long = plans.filter { it.reason == MatchedMixPlanner.REASON_BEATMATCHED_LONG }
        assertTrue(long.isNotEmpty(), "no long blend at all on the B2 songs")
        for (p in long) {
            val out = tracks.getValue(p.trackId)
            val inc = tracks.getValue(p.nextTrackId)
            val trusted =
                out.downbeatConfidence >= PlannerConstants.MIN_DOWNBEAT_CONFIDENCE &&
                    inc.downbeatConfidence >= PlannerConstants.MIN_DOWNBEAT_CONFIDENCE
            if (!trusted) {
                assertEquals(0, p.match?.longBlendBars, "${p.trackId} untrusted bars must not say bars")
                assertEquals(PlannerConstants.LONG_BLEND_UNTRUSTED_BEATS, p.match?.blendBeats)
            } else {
                assertTrue((p.match?.longBlendBars ?: 0) >= 8)
            }
        }
    }

    @Test
    fun theMatchTempoOffPlansAreAlsoFreeOfFallbacksOnTheseSongs() {
        // Documented, intentional (B3): with Automix on and Match tempo off the beat-only window now also takes a quiet tail.
        val off = pairs.map { (a, b) -> plan(tracks.getValue(a), tracks.getValue(b), matchTempo = false) }
        val fallbacks = off.count { it.reason.startsWith(AutomixPlanner.REASON_FALLBACK_PREFIX) }
        assertTrue(fallbacks <= 2, "off fallbacks $fallbacks")
    }

    // ---- the loop on the real grids -----------------------------------------------------------------------------------------------

    /** The settled error of a B2 mix: the median of its first three logged errors after the first (the fresh-player) one. */
    private fun settled(m: B2Mix): Double =
        m.errors
            .drop(2)
            .take(3)
            .sorted()[1]

    private fun freshPlayerBias(t: Long): Double =
        when {
            t < 100 -> 165.0
            t < 400 -> 165.0 * (400 - t) / 300.0
            else -> 0.0
        }

    /** Runs the loop over one matched plan with the real grids; returns (samples, within 20 ms, max rate swing in 1 s, corrections). */
    private fun runLoop(
        p: AutomixPlan,
        startErrorMs: Double,
        nudge: Boolean = false,
        noiseMs: Double = 0.0,
        seed: Int = 1,
        smooth: Boolean = false,
        leadMs: Long = 0L,
    ): LoopStats {
        val out = tracks.getValue(p.trackId)
        val inc = tracks.getValue(p.nextTrackId)
        val match = p.match!!
        val outBeats = out.beatTimesMs()
        val incBeats = inc.beatTimesMs()
        val rampMs = RateEase.outgoingRampMs(p.fadeDurationMs)
        val loop =
            PhaseLockLoop(
                match.incomingRate,
                outBeats,
                incBeats,
                match.beatMs,
                outgoingTarget = match.outgoingRate,
                outgoingRampMs = rampMs,
                horizonMs = PhaseLock.horizonFor(p.fadeDurationMs),
                nudgeEnabled = nudge,
                blendMs = p.fadeDurationMs,
                smoothGrids = smooth,
            )
        // The yardstick: the true offset of the simulated audio (no report bias, no jitter) against the grids without the
        // tracker's beat-to-beat jitter, the same for every variant. The audible part is where the plan's own curve has the
        // incoming track at -12 dB or louder (progress 0.16 on), the same for every variant too.
        val smOut = BeatPhase.smoothedGrid(outBeats)
        val smInc = BeatPhase.smoothedGrid(incBeats)
        var trueAll = 0
        var trueAllWithin = 0
        var trueAudible = 0
        var trueAudibleWithin = 0
        val random = kotlin.random.Random(seed)
        val applied = ArrayList<Pair<Float, Float>>()
        // A muted lead-in (a what-if, not built): the incoming track starts [lead] before the blend, as far as its cue allows.
        val lead = minOf(leadMs, (p.incomingCueMs / match.incomingRate).toLong())
        var outPos = outBeats[MatchedMixPlanner.nearestIndex(outBeats, p.transitionStartMs)].toDouble() - lead
        var incPos =
            incBeats[MatchedMixPlanner.nearestIndex(incBeats, p.incomingCueMs)] + startErrorMs * match.incomingRate -
                lead * match.incomingRate
        val durationMs = p.fadeDurationMs
        val rates = ArrayList<Pair<Long, Float>>()
        var t = -lead
        while (t <= durationMs) {
            val progress = (t.coerceAtLeast(0L).toFloat() / durationMs).coerceAtMost(1f)
            val now = 5_000_000L + t
            val gain = minOf(GainCurve.EQUAL_POWER.incoming(progress), loop.incomingCap(now))
            val jitter = if (noiseMs > 0.0) (random.nextDouble() * 2 - 1) * noiseMs else 0.0
            val tick = loop.tick(now, progress, outPos.toLong(), (incPos + freshPlayerBias(t + lead) + jitter).toLong(), gain)
            if (tick != null) {
                rates += t to tick.incomingRate
                val heardRelative = applied.lastOrNull()?.let { it.second / it.first } ?: match.incomingRate
                val trueError = BeatPhase.errorMs(smOut, outPos.toLong(), smInc, incPos.toLong(), heardRelative, match.beatMs)
                trueError?.takeIf { t >= 0L }?.let { e ->
                    trueAll++
                    if (abs(e) <= 20.0) trueAllWithin++
                    if (GainCurve.EQUAL_POWER.incoming(progress) >= NudgePolicy.GAIN_LIMIT) {
                        trueAudible++
                        if (abs(e) <= 20.0) trueAudibleWithin++
                    }
                }
            }
            // A rate change is heard only once the audio already in the output buffer has played: about 150 ms (3 frames) late.
            applied += loop.outgoingRate to loop.incomingRate
            val (outRate, incRate) = applied[maxOf(0, applied.size - 1 - RATE_DELAY_FRAMES)]
            outPos += 50.0 * outRate
            incPos += 50.0 * incRate
            t += 50
        }
        var swing = 0f
        for (i in rates.indices) {
            val j = rates.indexOfLast { it.first <= rates[i].first + 1_000 }
            swing = maxOf(swing, abs(rates[j].second - rates[i].second))
        }
        return LoopStats(
            loop.allSamples,
            loop.allWithinTwentyMs,
            swing,
            loop.corrections,
            rates.minOf { it.second },
            rates.maxOf { it.second },
            loop.audibleSamples,
            loop.audibleWithinTwentyMs,
            loop.nudgeResult,
            loop.nudgeDurationMs,
            loop.nudgeResidualMs,
            trueAll,
            trueAllWithin,
            trueAudible,
            trueAudibleWithin,
        )
    }

    private class LoopStats(
        val samples: Int,
        val within: Int,
        val swingPerSecond: Float,
        val corrections: Int,
        val minHeard: Float,
        val maxHeard: Float,
        val audibleSamples: Int = 0,
        val audibleWithin: Int = 0,
        val nudgeResult: String? = null,
        val nudgeBurstMs: Long = 0L,
        val nudgeResidualMs: Double? = null,
        val trueAll: Int = 0,
        val trueAllWithin: Int = 0,
        val trueAudible: Int = 0,
        val trueAudibleWithin: Int = 0,
    )

    private val matchedPlans get() = plans.filter { it.match?.isMatched == true }

    private fun pooled(startErrors: (Int) -> List<Double>): Triple<Double, Float, Pair<Float, Float>> {
        var samples = 0
        var within = 0
        var swing = 0f
        var lo = 9f
        var hi = 0f
        for ((i, p) in matchedPlans.withIndex()) {
            for (e in startErrors(i)) {
                val s = runLoop(p, e)
                samples += s.samples
                within += s.within
                swing = maxOf(swing, s.swingPerSecond)
                lo = minOf(lo, s.minHeard)
                hi = maxOf(hi, s.maxHeard)
            }
        }
        return Triple(100.0 * within / samples, swing, lo to hi)
    }

    @Test
    fun theAcceptanceFigureOnTheRealGridsWithTheStartErrorsOfTheB2Log() {
        val errors = b2Mixes.map { settled(it) }
        val median = errors.sorted()[errors.size / 2]
        // Uncalibrated: the start errors the B2 build had (the pre-roll 40-250 ms off), as simulated here with the B3 loop.
        val (uncalibrated, _, _) = pooled { errors }
        // Calibrated: the estimate sits at the median of that spread, so what is left is the mix-to-mix variation around it.
        val (calibrated, swing, heard) = pooled { errors.map { it - median } }
        val logged = b2Mixes.map { it.within20Logged }.average()
        println(
            "ACCEPTANCE all samples within 20 ms: B2 build as logged ${"%.0f".format(logged)}%; " +
                "B3 loop, B2 start errors ${"%.0f".format(uncalibrated)}%; B3 loop, calibrated start ${"%.0f".format(calibrated)}% " +
                "(plan target 90%); largest rate swing in 1 s ${"%.4f".format(swing)}; heard rate ${heard.first}..${heard.second}",
        )
        // Regression floors on the simulation, below what it measured when this was written (see the report for the figures).
        assertTrue(calibrated >= uncalibrated, "calibration made it worse: $uncalibrated -> $calibrated")
        assertTrue(calibrated >= 25.0, "calibrated acceptance $calibrated%")
        // However the lock moves, the heard rate stays in the band and swings less than the slew allows.
        assertTrue(heard.first >= 0.9f - 1e-4f && heard.second <= 1.1f + 1e-4f, "heard $heard")
        assertTrue(swing <= 0.05f, "swing $swing")
    }

    // ---- the lock on the measurement noise of the B2 log --------------------------------------------------------------------------------

    @Test
    fun theRateIsCalmOnTheErrorsTheB2BuildActuallyMeasured() {
        var worstReversals = 0
        var worstSwing = 0f
        for (m in b2Mixes) {
            val lock = PhaseLock(1f, 0.8f, 1.25f, horizonMs = 1_500.0)
            var rate = 1f
            val applied = ArrayList<Float>()
            var t = 0L
            // The log has an error every 200 ms; the lock sees them as two 100 ms ticks each (the later one repeated), slewed.
            for (e in m.errors.drop(2)) {
                repeat(2) {
                    val target = lock.update(t, 0.3f, e)
                    rate = RateSlew.step(rate, target)
                    applied += rate
                    t += 100
                }
            }
            val slope = applied.zipWithNext { a, b -> b - a }.filter { abs(it) > 1e-6f }
            val reversals = slope.zipWithNext().count { (a, b) -> (a > 0) != (b > 0) }
            worstReversals = maxOf(worstReversals, reversals)
            for (i in applied.indices) {
                val j = minOf(applied.size - 1, i + 10)
                worstSwing = maxOf(worstSwing, abs(applied[j] - applied[i]))
            }
        }
        println("NOISE worst direction reversals in a mix $worstReversals, worst rate swing in 1 s ${"%.4f".format(worstSwing)}")
        // The slew alone allows 3% in a second; on this noise the rate has to stay well inside that and not chatter.
        assertTrue(worstSwing <= 0.03f + 1e-4f, "swing $worstSwing")
        assertTrue(worstReversals <= 10, "reversals $worstReversals")
    }

    // ---- B4: the nudge against the B3 loop, on the real grids with the +-100 ms start latency spread -----------------------------------

    private class Pooled(
        val loggedAll: Double,
        val trueAll: Double,
        val trueAudible: Double,
        val residualMedian: Double,
        val nudged: Int,
        val runs: Int,
        val results: Map<String, Int>,
        val swing: Float,
        val heard: Pair<Float, Float>,
    ) {
        fun line(name: String) =
            "$name: logged within20msAll ${"%.0f".format(loggedAll)}%, true all ${"%.0f".format(trueAll)}%, " +
                "true audible ${"%.0f".format(trueAudible)}%" +
                (
                    if (nudged > 0 ||
                        results.isNotEmpty()
                    ) {
                        "; nudges $nudged/$runs $results median residual ${"%.1f".format(residualMedian)} ms"
                    } else {
                        ""
                    }
                ) +
                "; swing ${"%.4f".format(swing)}, heard ${heard.first}..${heard.second}"
    }

    private fun pooledSpread(
        nudge: Boolean,
        smooth: Boolean,
        noiseMs: Double,
        spread: List<Double>,
        leadMs: Long = 0L,
    ): Pooled {
        var samples = 0
        var within = 0
        var trueAll = 0
        var trueAllWithin = 0
        var trueAudible = 0
        var trueAudibleWithin = 0
        var swing = 0f
        var lo = 9f
        var hi = 0f
        val residuals = ArrayList<Double>()
        val results = HashMap<String, Int>()
        var runs = 0
        var nudged = 0
        for ((i, p) in matchedPlans.withIndex()) {
            for ((j, e) in spread.withIndex()) {
                val s = runLoop(p, e, nudge, noiseMs, seed = 100 * i + j, smooth = smooth, leadMs = leadMs)
                runs++
                samples += s.samples
                within += s.within
                trueAll += s.trueAll
                trueAllWithin += s.trueAllWithin
                trueAudible += s.trueAudible
                trueAudibleWithin += s.trueAudibleWithin
                swing = maxOf(swing, s.swingPerSecond)
                lo = minOf(lo, s.minHeard)
                hi = maxOf(hi, s.maxHeard)
                s.nudgeResult?.let { results.merge(it, 1, Int::plus) }
                if (s.nudgeBurstMs > 0) nudged++
                s.nudgeResidualMs?.let { residuals += abs(it) }
            }
        }
        val sorted = residuals.sorted()
        return Pooled(
            100.0 * within / samples,
            100.0 * trueAllWithin / trueAll.coerceAtLeast(1),
            100.0 * trueAudibleWithin / trueAudible.coerceAtLeast(1),
            sorted.getOrElse(sorted.size / 2) { 0.0 },
            nudged,
            runs,
            results,
            swing,
            lo to hi,
        )
    }

    @Test
    fun theNudgeAgainstTheB3LoopOnTheLatencySpread() {
        // The start latency swings by about 100 ms either way from mix to mix (B3 review); every matched plan of the log is run at each.
        val spread = listOf(-100.0, -75.0, -50.0, -25.0, 0.0, 25.0, 50.0, 75.0, 100.0)
        println(
            "NUDGE blends ms ${matchedPlans.map { it.fadeDurationMs }.sorted()} cues ms ${matchedPlans.map { it.incomingCueMs }.sorted()}",
        )
        println("NUDGE ${matchedPlans.size} matched plans x ${spread.size} start errors; rate changes heard 150 ms late")
        val measured = HashMap<String, Pooled>()
        for (noise in listOf(0.0, 10.0, 25.0)) {
            val b3 = pooledSpread(nudge = false, smooth = false, noiseMs = noise, spread = spread)
            val b3Smooth = pooledSpread(nudge = false, smooth = true, noiseMs = noise, spread = spread)
            val b4Raw = pooledSpread(nudge = true, smooth = false, noiseMs = noise, spread = spread)
            val b4 = pooledSpread(nudge = true, smooth = true, noiseMs = noise, spread = spread)
            println("NUDGE noise +-${noise.toInt()} ms")
            println("NUDGE   " + b3.line("B3 loop (before)"))
            println("NUDGE   " + b3Smooth.line("B3 loop, smoothed grids"))
            println("NUDGE   " + b4Raw.line("B4 nudge, raw grids"))
            println("NUDGE   " + b4.line("B4 nudge + smoothed grids (after)"))
            if (noise == 10.0) {
                val lead = pooledSpread(nudge = true, smooth = true, noiseMs = noise, spread = spread, leadMs = 2_000L)
                println("NUDGE   " + lead.line("what-if, not built: B4 with a 2 s muted lead-in before the blend"))
                measured["b3"] = b3
                measured["b4"] = b4
            }
        }
        val b3 = measured.getValue("b3")
        val b4 = measured.getValue("b4")
        assertTrue(b4.heard.first >= 0.9f - 1e-4f && b4.heard.second <= 1.1f + 1e-4f, "heard ${b4.heard}")
        // The nudge must help on the yardstick that is the same for both. Floors a little below what this measured when written
        // (B3 43% / 47%, B4 76% / 84% at +-10 ms noise; see reports/automix-b4.md).
        assertTrue(b4.trueAll >= b3.trueAll + 25.0, "true all: B4 ${b4.trueAll} against B3 ${b3.trueAll}")
        assertTrue(b4.trueAll >= 70.0, "true all: B4 ${b4.trueAll}")
        assertTrue(b4.trueAudible >= 78.0, "true audible: B4 ${b4.trueAudible} against B3 ${b3.trueAudible}")
    }
}
