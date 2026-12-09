package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.ClickFixture
import com.metrolist.shared.playback.automix.Fixtures
import com.metrolist.shared.playback.automix.FloatArrayPcmSource
import com.metrolist.shared.playback.automix.RealisticFixtures
import com.metrolist.shared.playback.automix.SceneFixture
import com.metrolist.shared.playback.automix.Signals
import com.metrolist.shared.playback.automix.TrackAnalysis
import com.metrolist.shared.playback.automix.TrackAnalyzer
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.math.round
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Fixes of review round 1 for the beat, tempo, downbeat and source handling: each test fails on the code it replaced. */
class RobustnessTest {
    private suspend fun analyse(
        samples: FloatArray,
        sampleRate: Int,
        durationMs: Long = samples.size * 1000L / sampleRate,
    ): TrackAnalysis = TrackAnalyzer().analyze("fixture", FloatArrayPcmSource(samples, sampleRate), durationMs)

    private suspend fun analyse(scene: SceneFixture): TrackAnalysis = analyse(scene.samples, scene.sampleRate)

    private suspend fun analyse(fixture: ClickFixture): TrackAnalysis = analyse(fixture.samples, fixture.sampleRate)

    private fun beatsSec(analysis: TrackAnalysis) = DoubleArray(analysis.beatTimesMs().size) { analysis.beatTimesMs()[it] / 1000.0 }

    private fun downbeatsSec(analysis: TrackAnalysis): DoubleArray {
        val ms = analysis.downbeatTimesMs()
        return DoubleArray(ms.size) { ms[it] / 1000.0 }
    }

    // The beat tracker's own description of a list of beat times, with no envelope behind it (contrast is 0).
    private fun describe(times: DoubleArray): BeatTrack {
        val rate = AnalysisParams.frameRate(22_050)
        val frames = IntArray(times.size) { (times[it] * rate).toInt() }
        return BeatTracker.describe(times, frames, FloatArray(frames.last() + 8), frames.last() + 8)
    }

    private fun grid(
        beats: Int,
        interval: Double = 0.5,
    ) = DoubleArray(beats) { 0.23 + it * interval }

    // ---- H1: one missed beat must not shift every later ordinal --------------------------------------------------

    @Test
    fun beatsSnappedToFramesDoNotDriftTheOrdinalsOnALongTrack() {
        // Beats found on the 23 ms frame grid: 124 BPM is 20.9 frames per beat, so the gaps are 21 or 20 frames and
        // their median (21) is 0.5% too long. The ordinals must not follow that bias (the 4-minute benchmark did).
        val rate = AnalysisParams.frameRate(22_050)
        for (bpm in listOf(124.0, 127.0, 133.0, 101.0)) {
            val beat = 60.0 / bpm
            val times = DoubleArray((600.0 / beat).toInt()) { round(it * beat * rate) / rate }
            val track = describe(times)
            println("automix-metric: frame-snapped grid at $bpm BPM over ${times.size} beats -> stability=${track.stability}")
            assertTrue(track.stability >= 0.97, "$bpm BPM stability ${track.stability}")
        }
    }

    @Test
    fun aMissedBeatDoesNotLowerTheGridStability() {
        val times = grid(240).filterIndexed { i, _ -> i != 120 }.toDoubleArray()
        val track = describe(times)
        println("automix-metric: grid with one beat missing -> stability=${track.stability}, interval=${track.intervalSec}")
        assertTrue(track.stability >= 0.98, "stability ${track.stability}")
        assertEquals(0.5, track.intervalSec, 0.001)
    }

    @Test
    fun severalMissedBeatsAndAnExtraBeatStillGiveAStableGrid() {
        val missing = setOf(40, 41, 90, 150, 151, 152)
        val base = grid(240).filterIndexed { i, _ -> i !in missing }
        val withExtra = (base + (60.1)).sorted().toDoubleArray()
        val track = describe(withExtra)
        println("automix-metric: grid with 6 missed beats and one extra -> stability=${track.stability}")
        assertTrue(track.stability >= 0.95, "stability ${track.stability}")
    }

    @Test
    fun aMildDriftIsStableAndARealTempoChangeIsNot() {
        fun ramp(
            from: Double,
            to: Double,
            seconds: Double,
        ): DoubleArray {
            val out = ArrayList<Double>()
            var t = 0.23
            while (t < seconds) {
                out += t
                t += 60.0 / (from + (to - from) * t / seconds)
            }
            return out.toDoubleArray()
        }
        val mild = describe(ramp(120.0, 120.6, 180.0))
        val big = describe(ramp(100.0, 140.0, 90.0))
        println("automix-metric: stability of a 0.5% drift = ${mild.stability}, of a 100->140 BPM ramp = ${big.stability}")
        assertTrue(mild.stability >= 0.9, "mild drift stability ${mild.stability}")
        assertTrue(big.stability < 0.5, "ramp stability ${big.stability}")
    }

    @Test
    fun aDroppedBeatAndADriftInTheAudioKeepTheGridTrusted() =
        runTest {
            val fixture = Fixtures.clickTrack(120.0, seconds = 180.0, rampToBpm = 120.6, skipBeats = setOf(120))
            val analysis = analyse(fixture)
            val f = Fixtures.fMeasure(beatsSec(analysis), fixture.beatTimesSec)
            val mae = Fixtures.meanAbsoluteError(beatsSec(analysis), fixture.beatTimesSec) * 1000
            println(
                "automix-metric: dropped beat + 0.5% drift -> bpm=${analysis.bpm}, F=$f, MAE=$mae ms, " +
                    "beatConfidence=${analysis.beatConfidence}, parts=${analysis.confidenceParts}",
            )
            assertTrue(abs(analysis.bpm - 120.3f) <= 0.5f, "bpm ${analysis.bpm}")
            assertTrue(f >= 0.95, "F-measure $f")
            assertTrue(analysis.beatConfidence >= 0.7f, "confidence ${analysis.beatConfidence}")
        }

    @Test
    fun aDriftAloneStillGetsItsRealBarsForTheStructure() =
        runTest {
            val fixture = Fixtures.clickTrack(120.0, seconds = 180.0, rampToBpm = 120.6)
            val analysis = analyse(fixture)
            val f = Fixtures.fMeasure(beatsSec(analysis), fixture.beatTimesSec)
            println(
                "automix-metric: 0.5% drift -> F=$f, beatConfidence=${analysis.beatConfidence}, " +
                    "phrases=${analysis.phraseBoundariesMs.take(4)}",
            )
            assertTrue(f >= 0.9, "F-measure $f")
            assertTrue(analysis.phraseBoundariesMs.size >= 5)
            val phrase = analysis.phraseBoundariesMs.zipWithNext { a, b -> (b - a) / 1000.0 }.average()
            assertTrue(abs(phrase - 16.0) <= 0.8, "phrase length $phrase s")
        }

    // ---- M9: the confidence breakdown ---------------------------------------------------------------------------

    @Test
    fun theConfidencePartsExplainTheBeatConfidence() =
        runTest {
            val analysis = analyse(Fixtures.clickTrack(120.0, seconds = 90.0))
            val parts = analysis.confidenceParts
            println("automix-metric: confidence parts of a click track = $parts, beatConfidence=${analysis.beatConfidence}")
            assertEquals(minOf(parts.tempo, parts.alignment, parts.stability), analysis.beatConfidence)
            assertEquals(analysis.downbeatConfidence, parts.downbeat)
            assertTrue(parts.tempo > 0.9f && parts.alignment > 0.9f && parts.stability > 0.9f)
        }

    // ---- M4/M9: dance music ---------------------------------------------------------------------------------------

    @Test
    fun aDanceTrackWithOffbeatHatsIsTrustedAndItsBarsStartAtTheCrash() =
        runTest {
            val scene = RealisticFixtures.edm()
            val analysis = analyse(scene)
            val f = Fixtures.fMeasure(beatsSec(analysis), scene.beatTimesSec)
            val downbeatF = Fixtures.fMeasure(downbeatsSec(analysis), scene.downbeatTimesSec)
            println(
                "automix-metric: EDM kick+offbeat hats+crash -> bpm=${analysis.bpm}, F=$f, beatConfidence=${analysis.beatConfidence}, " +
                    "parts=${analysis.confidenceParts}, downbeatF=$downbeatF, downbeatConfidence=${analysis.downbeatConfidence}",
            )
            assertTrue(abs(analysis.bpm - 128f) <= 0.5f, "bpm ${analysis.bpm}")
            assertTrue(f >= 0.9, "F-measure $f")
            assertTrue(analysis.beatConfidence >= 0.55f, "confidence ${analysis.beatConfidence}")
            assertTrue(downbeatF >= 0.9, "downbeat F-measure $downbeatF")
        }

    @Test
    fun aKickOnEveryBeatAloneLeavesTheBarPhaseUnknown() =
        runTest {
            // The same dance track without the crash: nothing marks the first beat of a bar.
            val scene = RealisticFixtures.edm(withCrash = false)
            val analysis = analyse(scene)
            println("automix-metric: EDM without a crash -> downbeatConfidence=${analysis.downbeatConfidence}")
            assertTrue(analysis.downbeatConfidence < 0.2f, "downbeat confidence ${analysis.downbeatConfidence}")
            assertTrue(abs(analysis.bpm - 128f) <= 0.5f)
        }

    @Test
    fun aWaltzDoesNotPassForFourFour() =
        runTest {
            val fixture = Fixtures.clickTrack(120.0, seconds = 90.0, beatsPerBar = 3)
            val analysis = analyse(fixture)
            println(
                "automix-metric: 3/4 waltz -> bpm=${analysis.bpm}, downbeatConfidence=${analysis.downbeatConfidence}, " +
                    "beatConfidence=${analysis.beatConfidence}",
            )
            assertTrue(abs(analysis.bpm - 120f) <= 0.5f)
            assertTrue(analysis.downbeatConfidence < 0.25f, "downbeat confidence ${analysis.downbeatConfidence}")
        }

    // ---- M5: a quiet intro must not set the tempo ----------------------------------------------------------------

    @Test
    fun aLongQuietIntroAtAnotherTempoDoesNotSetTheTempo() =
        runTest {
            val scene = RealisticFixtures.quietIntroThenBody()
            val analysis = analyse(scene)
            val body = beatsSec(analysis).filter { it >= 40.5 }.toDoubleArray()
            val f = Fixtures.fMeasure(body, scene.beatTimesSec)
            println(
                "automix-metric: 40 s quiet intro at 90 BPM, body at 128 -> bpm=${analysis.bpm}, body beat F=$f, " +
                    "beatConfidence=${analysis.beatConfidence}",
            )
            assertTrue(abs(analysis.bpm - 128f) <= 0.5f, "bpm ${analysis.bpm}")
            assertTrue(f >= 0.9, "body beat F-measure $f")
        }

    // ---- M6: 87 against 174 -----------------------------------------------------------------------------------------

    @Test
    fun eightySevenBpmWithEighthNoteHatsIsNotReportedAs174() =
        runTest {
            val scene = RealisticFixtures.eightySevenWithHats()
            val analysis = analyse(scene)
            val f = Fixtures.fMeasure(beatsSec(analysis), scene.beatTimesSec)
            println("automix-metric: 87 BPM with eighth-note hats -> bpm=${analysis.bpm}, F=$f")
            assertTrue(abs(analysis.bpm - 87f) <= 0.5f, "bpm ${analysis.bpm}")
            assertTrue(f >= 0.9, "F-measure $f")
        }

    // ---- M2: every source rate keeps the band up to 8.8 kHz -----------------------------------------------------

    @Test
    fun aTickAbove8kHzIsHeardAtEverySourceRate() =
        runTest {
            for (rate in intArrayOf(32_000, 44_100, 48_000, 64_000, 128_000)) {
                val scene = RealisticFixtures.brightGroove(bpm = 120.0, seconds = 40.0, sampleRate = rate)
                val analysis = analyse(scene)
                val f = Fixtures.fMeasure(beatsSec(analysis), scene.beatTimesSec)
                println(
                    "automix-metric: 8.2/8.6 kHz tick at $rate Hz -> bpm=${analysis.bpm}, F=$f, " +
                        "beatConfidence=${analysis.beatConfidence}",
                )
                assertTrue(abs(analysis.bpm - 120f) <= 0.5f, "bpm ${analysis.bpm} at $rate Hz")
                assertTrue(f >= 0.9, "F-measure $f at $rate Hz")
            }
        }

    // ---- M7: NaN and infinity ----------------------------------------------------------------------------------------

    @Test
    fun nonFiniteSamplesAreTreatedAsSilence() =
        runTest {
            val clean = Fixtures.clickTrack(124.0, seconds = 60.0)
            val broken = clean.samples.copyOf()
            val zeroed = clean.samples.copyOf()
            for (i in 5_000 until broken.size step 7_919) {
                broken[i] =
                    when (i % 3) {
                        0 -> Float.NaN
                        1 -> Float.POSITIVE_INFINITY
                        else -> Float.NEGATIVE_INFINITY
                    }
                zeroed[i] = 0f
            }
            val withNan = analyse(broken, 22_050)
            val reference = analyse(zeroed, 22_050)
            println("automix-metric: NaN/Inf injected -> bpm=${withNan.bpm} (same as with zeros: ${withNan == reference})")
            assertEquals(reference, withNan)
            assertTrue(abs(withNan.bpm - 124f) <= 0.5f)
        }

    // ---- H2/H3/M11: what the analyser says about the source ----------------------------------------------------

    @Test
    fun aTruncatedDecodeIsMarkedIncomplete() =
        runTest {
            val fixture = Fixtures.clickTrack(120.0, seconds = 80.0)
            val analysis = analyse(fixture.samples, fixture.sampleRate, durationMs = 240_000L)
            println("automix-metric: 80 s decoded of 240 s -> complete=${analysis.complete}, decoded=${analysis.decodedDurationMs} ms")
            assertFalse(analysis.complete)
            assertTrue(analysis.isTruncated())
            assertEquals(240_000L, analysis.durationMs)
            assertTrue(abs(analysis.decodedDurationMs - 80_000L) <= 5)
        }

    @Test
    fun aFullDecodeIsCompleteEvenWithTrailingPaddingOrASlightlyWrongDuration() =
        runTest {
            val fixture = Fixtures.clickTrack(120.0, seconds = 60.0)
            assertTrue(analyse(fixture.samples, fixture.sampleRate, durationMs = 58_000L).complete)
            assertTrue(analyse(fixture.samples, fixture.sampleRate, durationMs = 63_000L).complete)
            assertTrue(analyse(fixture.samples, fixture.sampleRate, durationMs = 0L).complete)
        }

    @Test
    fun anEmptySourceGivesAnIncompleteAnalysis() =
        runTest {
            val analysis = analyse(FloatArray(0), 22_050, durationMs = 240_000L)
            assertFalse(analysis.complete)
            assertEquals(0L, analysis.decodedDurationMs)
            assertFalse(analysis.hasStructure)
        }

    @Test
    fun aSourceCannotBeReadAgainAfterItsEnd() =
        runTest {
            val samples = Signals.noise(22_050, 10.0)
            val source = FloatArrayPcmSource(samples, 22_050)
            TrackAnalyzer().analyze("first", source, 10_000L)
            assertFailsWith<IllegalStateException> { TrackAnalyzer().analyze("again", source, 10_000L) }
        }

    @Test
    fun aBadSourceIsRejected() =
        runTest {
            assertFailsWith<IllegalArgumentException> { TrackAnalyzer().analyze("zero", FloatArrayPcmSource(FloatArray(100), 0), 1_000L) }
            val stereo =
                object : com.metrolist.shared.playback.automix.MonoPcmSource {
                    override val sampleRate = 44_100
                    override val channels = 2

                    override fun read(
                        buffer: FloatArray,
                        offset: Int,
                        length: Int,
                    ) = -1
                }
            assertFailsWith<IllegalStateException> { TrackAnalyzer().analyze("stereo", stereo, 1_000L) }
        }

    @Test
    fun anAbsurdDurationDoesNotSizeTheBuffers() =
        runTest {
            assertEquals(1_800.0, TrackAnalyzer.capacityHintSeconds(36_000_000L))
            assertEquals(1_800.0, TrackAnalyzer.capacityHintSeconds(Long.MAX_VALUE))
            assertEquals(240.0, TrackAnalyzer.capacityHintSeconds(0L))
            assertEquals(240.0, TrackAnalyzer.capacityHintSeconds(-5L))
            assertEquals(90.0, TrackAnalyzer.capacityHintSeconds(90_000L))
            val analysis = analyse(Signals.noise(22_050, 8.0), 22_050, durationMs = Long.MAX_VALUE / 4)
            assertFalse(analysis.complete)
        }

    @Test
    fun theDownbeatsOfTheTrackCoverEveryFourthBeat() =
        runTest {
            val analysis = analyse(Fixtures.clickTrack(120.0, seconds = 60.0))
            val beats = analysis.beatTimesMs()
            val downbeats = analysis.downbeatTimesMs()
            assertContentEquals(
                IntArray(downbeats.size) { beats[analysis.downbeatPhase + 4 * it] },
                downbeats,
            )
        }
}
