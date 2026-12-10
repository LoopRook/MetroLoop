package com.metrolist.shared.playback.automix

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * B4 fix round (review H3): the loop scored against beats it never steers by. `automix/aam-annotated.json` holds 30 songs of the
 * AAM dataset (CC BY 4.0, see the file's `source` and `licence`) that the planner may match (beat confidence 0.55 or more): the
 * analysis MetroLoop's analyser made of each mix, and the dataset's own beat annotation. The planner plans every ordered pair,
 * the matched ones run through the loop steering by the analysed grids, and every tick is scored on the annotated beats (truth)
 * as well as on the grids. AAM is generated music: its beat times are exact and its tempo holds within each section (the
 * ceiling test prints how steady), so truth here tests the grids' placement and the loop, not live tempo drift. Live recordings
 * will score lower.
 */
class AnnotatedPairsReplayTest {
    private class Track(
        val analysis: TrackAnalysis,
        val truth: IntArray,
    ) {
        val truthPeriodMs: Double =
            truth
                .toList()
                .zipWithNext { a, b -> (b - a).toDouble() }
                .sorted()
                .let { it[it.size / 2] }

        /** The grid sits on the annotated beats (+-70 ms F-measure 0.8, or a double / half tempo grid that does). */
        val gridRight: Boolean by lazy {
            val est = analysis.beatTimesMs().filter { it >= 5_000 }
            val ref = truth.filter { it >= 5_000 }
            var hits = 0
            var j = 0
            for (r in ref) {
                while (j < est.size && est[j] < r - 70) j++
                if (j < est.size && est[j] <= r + 70) {
                    hits++
                    j++
                }
            }
            val p = hits.toDouble() / est.size.coerceAtLeast(1)
            val rc = hits.toDouble() / ref.size.coerceAtLeast(1)
            val f = if (p + rc > 0) 2 * p * rc / (p + rc) else 0.0
            val ratio = TempoMatcher.tempoBpm(analysis) * truthPeriodMs / 60_000.0
            f >= 0.8 || (abs(ratio - 2.0) < 0.08 && rc >= 0.8) || (abs(ratio - 0.5) < 0.04 && p >= 0.8)
        }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val tracks: Map<String, Track> =
        json
            .parseToJsonElement(
                checkNotNull(javaClass.classLoader.getResource("automix/aam-annotated.json")) { "fixture missing" }.readText(),
            ).jsonObject
            .getValue("tracks")
            .jsonArray
            .map { t ->
                val o = t.jsonObject
                Track(
                    json.decodeFromJsonElement(TrackAnalysis.serializer(), o.getValue("analysis")),
                    o
                        .getValue("truthBeatsMs")
                        .jsonArray
                        .map { it.jsonPrimitive.int }
                        .toIntArray(),
                )
            }.associateBy { it.analysis.trackId }

    private val matched: List<AutomixPlan> by lazy {
        tracks.values
            .flatMap { a ->
                tracks.values.filter { it !== a }.map { b ->
                    AutomixPlanner.plan(
                        PlannerTrack(a.analysis.trackId, a.analysis.durationMs),
                        PlannerTrack(b.analysis.trackId, b.analysis.durationMs),
                        a.analysis,
                        b.analysis,
                        0L,
                        PlannerSettings(dynamicAnalysis = true, matchTempo = true),
                    )
                }
            }.filter { it.match?.isMatched == true }
    }

    private fun pooled(
        plans: List<AutomixPlan>,
        variant: LoopReplay.Variant,
        spread: List<Double>,
        noiseMs: Double,
    ): LoopReplay.Pooled {
        val pooled = LoopReplay.Pooled()
        for ((i, p) in plans.withIndex()) {
            val out = tracks.getValue(p.trackId)
            val inc = tracks.getValue(p.nextTrackId)
            for ((j, e) in spread.withIndex()) {
                pooled.add(
                    LoopReplay.run(
                        p,
                        out.analysis.beatTimesMs(),
                        inc.analysis.beatTimesMs(),
                        e,
                        variant,
                        noiseMs,
                        seed = 1_000 * i + j,
                        truthOut = out.truth,
                        truthInc = inc.truth,
                        truthPeriodMs = out.truthPeriodMs,
                    ),
                )
            }
        }
        return pooled
    }

    /** Signed distance (ms) from each grid beat after 5 s to the nearest annotated beat, for beats within half a beat of one. */
    private fun offsets(
        grid: IntArray,
        truth: IntArray,
        periodMs: Double,
    ): List<Double> =
        grid.filter { it >= 5_000 }.mapNotNull { b ->
            val t = truth[MatchedMixPlanner.nearestIndex(truth, b.toLong())]
            (b - t).toDouble().takeIf { abs(it) < periodMs / 2 }
        }

    private fun median(xs: List<Double>): Double = xs.sorted().let { if (it.isEmpty()) 0.0 else it[it.size / 2] }

    @Test
    fun theAnalysersOwnPlacementIsTheCeiling() {
        // Second review (M8): how far the analyser's beats sit from the annotated ones on the grids the replay calls right. Two
        // tracks meet within 20 ms only where their two placement errors nearly cancel, whatever the loop does.
        val right = tracks.values.filter { it.gridRight }
        for ((name, pick) in listOf<Pair<String, (Track) -> IntArray>>(
            "raw" to { it.analysis.beatTimesMs() },
            "smoothed" to { BeatPhase.smoothedGrid(it.analysis.beatTimesMs()) },
        )) {
            val perTrack = right.map { offsets(pick(it), it.truth, it.truthPeriodMs) }
            val all = perTrack.flatten()
            val biased = perTrack.count { o -> o.isNotEmpty() && abs(o.average()) > 20.0 }
            println(
                "CEILING placement of the $name grids against the annotation, ${right.size} right grids: median |error| per beat " +
                    "${"%.1f".format(
                        median(all.map { abs(it) }),
                    )} ms, p90 ${"%.1f".format(all.map { abs(it) }.sorted()[all.size * 9 / 10])} ms; " +
                    "$biased of ${right.size} tracks with a mean offset over 20 ms; within 20 ms ${"%.0f".format(
                        100.0 * all.count { abs(it) <= 20.0 } / all.size,
                    )}% of beats",
            )
        }
        // AAM's tempo: the share of annotated beat intervals within 1% of the song's median interval. Generated music holds
        // one tempo; the rest are tempo changes between sections or gaps in the annotation, not drift.
        val steady =
            tracks.values.map { t ->
                val d = t.truth.toList().zipWithNext { a, b -> (b - a).toDouble() }
                val m = median(d)
                d.count { abs(it - m) <= 0.01 * m }.toDouble() / d.size
            }
        println(
            "CEILING annotated tempo: beat intervals within 1% of the song's median interval, median song " +
                "${"%.0f".format(100 * median(steady))}%, lowest ${"%.0f".format(100 * steady.min())}%; " +
                "${steady.count { it >= 0.95 }} of ${steady.size} songs at 95% or more",
        )
        assertTrue(right.isNotEmpty())
    }

    @Test
    fun theLoopAgainstTheAnnotatedBeats() {
        val spread = listOf(-100.0, -50.0, 0.0, 50.0, 100.0)
        val right = matched.filter { tracks.getValue(it.trackId).gridRight && tracks.getValue(it.nextTrackId).gridRight }
        println(
            "ANNOTATED ${tracks.size} AAM songs, ${tracks.values.count { it.gridRight }} with a grid on the annotated beats; " +
                "${matched.size} matched pairs, ${right.size} with both grids right; ${spread.size} start errors, +-10 ms noise",
        )
        val results = HashMap<String, LoopReplay.Pooled>()
        for ((label, plans) in listOf("all matched pairs" to matched, "pairs with both grids right" to right)) {
            println("ANNOTATED $label")
            for (v in LoopReplay.ALL + LoopReplay.CEILINGS) {
                val r = pooled(plans, v, spread, 10.0)
                println("ANNOTATED   " + r.line(v.name))
                if (label == "all matched pairs") results[v.name] = r
            }
        }
        val b3 = results.getValue(LoopReplay.B3.name)
        val b4 = results.getValue(LoopReplay.B4.name)
        assertTrue(matched.isNotEmpty())
        assertTrue(b4.hi <= 1.1f + 1e-4f && b4.lo >= 0.9f - 1e-4f, "heard ${b4.lo}..${b4.hi}")
        // Second review (M10): floors just under what the loop measured on the annotated beats (truth 36%, audible 39%,
        // B3 30%; raw yardstick 30%), so a loss of a few points fails here instead of passing quietly.
        assertTrue(b4.pct("truth") >= 34.0, "truth: B4 ${b4.pct("truth")}")
        assertTrue(b4.audiblePct("truth") >= 37.0, "audible truth: B4 ${b4.audiblePct("truth")}")
        assertTrue(b4.pct("truth") >= b3.pct("truth") + 4.0, "truth: B4 ${b4.pct("truth")} against B3 ${b3.pct("truth")}")
        assertTrue(b4.pct("raw") >= 28.0, "raw: B4 ${b4.pct("raw")}")
    }
}
