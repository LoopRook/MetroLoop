package com.metrolist.shared.playback.automix

import kotlin.math.abs

/**
 * B4 fix round (review H3): the replay of one matched mix through [PhaseLockLoop], shared by the replay tests. The simulated
 * players move in 50 ms frames with the loop's rates heard 150 ms late, a fresh-player position bias at the start and optional
 * position noise. Every tick is scored on up to three yardsticks, each the true offset of the simulated audio against:
 *  - `smoothed`: the smoothed grids (what the B4 loop steers by: for that variant this is the loop's own model),
 *  - `raw`: the analyser's raw grids (what B3 steered by),
 *  - `truth`: the annotated beats, when the fixture has them: the one yardstick independent of every grid.
 */
internal object LoopReplay {
    const val RATE_DELAY_FRAMES = 3

    class Variant(
        val name: String,
        val nudge: Boolean,
        val smooth: Boolean,
        val drift: Boolean = false,
        /**
         * Second review (M8): not a loop but a ceiling. At every scored tick the incoming position is put exactly where this
         * yardstick's grid ("smoothed" or "raw") says the beats meet, so the steering error is zero; what the other yardsticks
         * still see is the grids' own placement error.
         */
        val oracle: String? = null,
    )

    val B3 = Variant("B3 loop (raw grids)", nudge = false, smooth = false)
    val B3_SMOOTH = Variant("B3 loop, smoothed grids", nudge = false, smooth = true)
    val B4 = Variant("B4 nudge, smoothed grids (after, as the engine runs it)", nudge = true, smooth = true)
    val B4_DRIFT = Variant("B4 nudge + drift feed-forward (off in the engine)", nudge = true, smooth = true, drift = true)
    val ALL = listOf(B3, B3_SMOOTH, B4, B4_DRIFT)
    val PERFECT_SMOOTHED =
        Variant("ceiling: a perfect loop steering by the smoothed grids", nudge = false, smooth = true, oracle = "smoothed")
    val PERFECT_RAW = Variant("ceiling: a perfect loop steering by the raw grids", nudge = false, smooth = false, oracle = "raw")
    val CEILINGS = listOf(PERFECT_SMOOTHED, PERFECT_RAW)

    /** Samples and hits on one yardstick: all ticks of the blend, and the audible ones (the plan's curve at -12 dB or more). */
    class Score {
        var all = 0
        var allWithin = 0
        var audible = 0
        var audibleWithin = 0

        fun add(o: Score) {
            all += o.all
            allWithin += o.allWithin
            audible += o.audible
            audibleWithin += o.audibleWithin
        }

        val allPct: Double get() = 100.0 * allWithin / all.coerceAtLeast(1)
        val audiblePct: Double get() = 100.0 * audibleWithin / audible.coerceAtLeast(1)
    }

    class Stats(
        val loggedAll: Int,
        val loggedAllWithin: Int,
        val loggedRawAll: Int,
        val loggedRawAllWithin: Int,
        val swingPerSecond: Float,
        val minHeard: Float,
        val maxHeard: Float,
        val nudgeResult: String?,
        val nudgeBurstMs: Long,
        val nudgeResidualMs: Double?,
        val scores: Map<String, Score>,
    )

    private fun freshPlayerBias(t: Long): Double =
        when {
            t < 100 -> 165.0
            t < 400 -> 165.0 * (400 - t) / 300.0
            else -> 0.0
        }

    fun run(
        p: AutomixPlan,
        outBeats: IntArray,
        incBeats: IntArray,
        startErrorMs: Double,
        variant: Variant,
        noiseMs: Double = 0.0,
        seed: Int = 1,
        leadMs: Long = 0L,
        truthOut: IntArray? = null,
        truthInc: IntArray? = null,
        truthPeriodMs: Double = 0.0,
    ): Stats {
        val match = p.match!!
        val loop =
            PhaseLockLoop(
                match.incomingRate,
                outBeats,
                incBeats,
                match.beatMs,
                outgoingTarget = match.outgoingRate,
                outgoingRampMs = RateEase.outgoingRampMs(p.fadeDurationMs),
                horizonMs = PhaseLock.horizonFor(p.fadeDurationMs),
                nudgeEnabled = variant.nudge,
                blendMs = p.fadeDurationMs,
                smoothGrids = variant.smooth,
                driftEnabled = variant.drift,
            )
        val smOut = BeatPhase.smoothedGrid(outBeats)
        val smInc = BeatPhase.smoothedGrid(incBeats)
        val yardsticks =
            buildMap {
                put("smoothed", Triple(smOut, smInc, match.beatMs))
                put("raw", Triple(outBeats, incBeats, match.beatMs))
                if (truthOut != null && truthInc != null) put("truth", Triple(truthOut, truthInc, truthPeriodMs))
            }
        val scores = yardsticks.mapValues { Score() }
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
            loop.incomingCap(now, progress)
            val jitter = if (noiseMs > 0.0) (random.nextDouble() * 2 - 1) * noiseMs else 0.0
            val tick = loop.tick(now, progress, outPos.toLong(), (incPos + freshPlayerBias(t + lead) + jitter).toLong())
            if (tick != null) {
                rates += t to tick.incomingRate
                // Second review (L14): the rate the audio is sounding now, i.e. the one set RATE_DELAY_FRAMES frames ago.
                val heardRelative =
                    applied.getOrNull(applied.size - 1 - RATE_DELAY_FRAMES)?.let { it.second / it.first }
                        ?: applied.firstOrNull()?.let { it.second / it.first }
                        ?: match.incomingRate
                variant.oracle?.let { name ->
                    val g = yardsticks.getValue(name)
                    val e = BeatPhase.errorMs(g.first, outPos.toLong(), g.second, incPos.toLong(), heardRelative, g.third)
                    if (e != null) incPos -= e * heardRelative
                }
                if (t >= 0L) {
                    val audible = GainCurve.EQUAL_POWER.incoming(progress) >= NudgePolicy.GAIN_LIMIT
                    for ((name, g) in yardsticks) {
                        val e = BeatPhase.errorMs(g.first, outPos.toLong(), g.second, incPos.toLong(), heardRelative, g.third) ?: continue
                        val s = scores.getValue(name)
                        s.all++
                        if (abs(e) <= 20.0) s.allWithin++
                        if (audible) {
                            s.audible++
                            if (abs(e) <= 20.0) s.audibleWithin++
                        }
                    }
                }
            }
            // A rate change is heard only once the audio already in the output buffer has played: about 150 ms (3 frames) late.
            // The ceiling plays the matched rate and is put in place at each tick instead.
            applied += loop.outgoingRate to if (variant.oracle != null) loop.outgoingRate * match.incomingRate else loop.incomingRate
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
        return Stats(
            loop.allSamples,
            loop.allWithinTwentyMs,
            loop.allRawSamples,
            loop.allRawWithinTwentyMs,
            swing,
            rates.minOf { it.second },
            rates.maxOf { it.second },
            loop.nudgeResult,
            loop.nudgeDurationMs,
            loop.nudgeResidualMs,
            scores,
        )
    }

    /** Pooled over many runs. */
    class Pooled {
        val scores = HashMap<String, Score>()
        var logged = 0
        var loggedWithin = 0
        var loggedRaw = 0
        var loggedRawWithin = 0
        var swing = 0f
        var lo = 9f
        var hi = 0f
        var runs = 0
        var nudged = 0
        val results = HashMap<String, Int>()
        val residuals = ArrayList<Double>()

        fun add(s: Stats) {
            runs++
            logged += s.loggedAll
            loggedWithin += s.loggedAllWithin
            loggedRaw += s.loggedRawAll
            loggedRawWithin += s.loggedRawAllWithin
            swing = maxOf(swing, s.swingPerSecond)
            lo = minOf(lo, s.minHeard)
            hi = maxOf(hi, s.maxHeard)
            s.nudgeResult?.let { results.merge(it, 1, Int::plus) }
            if (s.nudgeBurstMs > 0) nudged++
            s.nudgeResidualMs?.let { residuals += abs(it) }
            for ((k, v) in s.scores) scores.getOrPut(k) { Score() }.add(v)
        }

        fun pct(name: String): Double = scores[name]?.allPct ?: Double.NaN

        fun audiblePct(name: String): Double = scores[name]?.audiblePct ?: Double.NaN

        fun line(name: String): String {
            val f = { x: Double -> "%.0f".format(x) }
            val sticks = scores.keys.sorted().joinToString("; ") { "$it ${f(pct(it))}% / audible ${f(audiblePct(it))}%" }
            val sorted = residuals.sorted()
            val nudge =
                if (results.isEmpty()) {
                    ""
                } else {
                    "; nudges $nudged/$runs $results median residual ${"%.1f".format(sorted.getOrElse(sorted.size / 2) { 0.0 })} ms"
                }
            return "$name: logged within20msAll ${f(100.0 * loggedWithin / logged.coerceAtLeast(1))}% " +
                "(raw ${f(100.0 * loggedRawWithin / loggedRaw.coerceAtLeast(1))}%); true on $sticks$nudge; " +
                "swing ${"%.4f".format(swing)}, heard $lo..$hi"
        }
    }
}
