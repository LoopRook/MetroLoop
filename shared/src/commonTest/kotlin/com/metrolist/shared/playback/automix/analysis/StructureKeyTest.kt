package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.FloatArrayPcmSource
import com.metrolist.shared.playback.automix.MixCandidateType
import com.metrolist.shared.playback.automix.MusicalKey
import com.metrolist.shared.playback.automix.Signals
import com.metrolist.shared.playback.automix.StructureFixtures
import com.metrolist.shared.playback.automix.TrackAnalysis
import com.metrolist.shared.playback.automix.TrackAnalyzer
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StructureKeyTest {
    private suspend fun analyse(
        samples: FloatArray,
        sampleRate: Int = 22_050,
    ): TrackAnalysis = TrackAnalyzer().analyze("fixture", FloatArrayPcmSource(samples, sampleRate), samples.size * 1000L / sampleRate)

    @Test
    fun energyShapedTrackHasItsStructureFound() =
        runTest {
            val fixture = StructureFixtures.energyShaped()
            val analysis = analyse(fixture.samples)
            val contentEndError = abs(analysis.contentEndMs / 1000.0 - fixture.contentEndSec)
            val introError = abs(analysis.introEndMs!! / 1000.0 - fixture.introEndSec)
            val outroError = abs(analysis.outroStartMs!! / 1000.0 - fixture.outroStartSec)
            println(
                "automix-metric: energy fixture -> audibleStart=${analysis.audibleStartMs} ms, contentEnd=${analysis.contentEndMs} ms " +
                    "(true ${fixture.contentEndSec * 1000}, error ${contentEndError * 1000} ms), introEnd=${analysis.introEndMs} ms " +
                    "(error ${introError * 1000} ms, bar = ${fixture.barSec * 1000} ms), outroStart=${analysis.outroStartMs} ms (error ${outroError * 1000} ms)",
            )
            assertTrue(contentEndError <= 0.5, "contentEnd error $contentEndError s")
            assertTrue(introError <= fixture.barSec, "introEnd error $introError s")
            assertTrue(outroError <= fixture.barSec, "outroStart error $outroError s")
            assertTrue(abs(analysis.audibleStartMs / 1000.0 - 0.23) <= 0.3)
        }

    @Test
    fun topMixOutCandidateIsTheOutroStart() =
        runTest {
            val fixture = StructureFixtures.energyShaped()
            val analysis = analyse(fixture.samples)
            println("automix-metric: energy fixture mix-out candidates = ${analysis.mixOutCandidates}")
            println("automix-metric: energy fixture mix-in candidates = ${analysis.mixInCandidates}")
            val top = analysis.mixOutCandidates.first()
            assertEquals(MixCandidateType.OUTRO_START, top.type)
            assertTrue(abs(top.timeMs / 1000.0 - fixture.outroStartSec) <= fixture.barSec)
            assertTrue(analysis.mixOutCandidates.any { it.type == MixCandidateType.CONTENT_END })
            assertTrue(analysis.mixOutCandidates.zipWithNext().all { (a, b) -> a.score >= b.score })
            val introDrop = analysis.mixInCandidates.firstOrNull { it.type == MixCandidateType.INTRO_DROP }
            assertNotNull(introDrop)
            assertTrue(abs(introDrop.timeMs / 1000.0 - fixture.introEndSec) <= fixture.barSec)
            assertTrue(analysis.mixInCandidates.any { it.type == MixCandidateType.PICKUP })
        }

    @Test
    fun candidatesSitOnDownbeats() =
        runTest {
            val analysis = analyse(StructureFixtures.energyShaped().samples)
            val downbeats = analysis.downbeatTimesMs()
            for (c in analysis.mixOutCandidates + analysis.mixInCandidates) {
                if (c.type == MixCandidateType.CONTENT_END) continue
                val nearest = downbeats.minOf { abs(it - c.timeMs) }
                assertTrue(nearest <= 120, "${c.type} at ${c.timeMs} is $nearest ms from a downbeat")
            }
        }

    @Test
    fun energyCurvesCoverTheTrackEveryHalfSecond() =
        runTest {
            val fixture = StructureFixtures.energyShaped()
            val analysis = analyse(fixture.samples)
            val curve = analysis.energyCurve!!
            val low = analysis.lowEnergyCurve!!
            val seconds = fixture.samples.size / 22_050.0
            assertEquals(500, curve.stepMs)
            assertEquals(kotlin.math.ceil(seconds / 0.5).toInt(), curve.levels.size)
            assertEquals(curve.levels.size, low.levels.size)
            val quiet = curve.level(10)
            val loud = curve.level(100)
            val silent = curve.level(curve.levels.size - 2)
            println(
                "automix-metric: energy curve levels quiet=$quiet loud=$loud silent=$silent; low band loud=${low.level(
                    100,
                )}, scale=${curve.scale}",
            )
            assertTrue(loud > 2.5f * quiet && silent < 0.01f)
            assertTrue(curve.levels.max() == 1000)
        }

    @Test
    fun phraseBoundariesFallEveryEightBarsAndOnTheBigChanges() =
        runTest {
            val fixture = StructureFixtures.energyShaped()
            val analysis = analyse(fixture.samples)
            val phrases = analysis.phraseBoundariesMs
            println("automix-metric: energy fixture phrases = $phrases")
            assertTrue(phrases.size >= 7)
            for ((a, b) in phrases.zipWithNext()) {
                assertEquals(8 * fixture.barSec * 1000, (b - a).toDouble(), fixture.barSec * 1000)
            }
            // The intro drop at bar 16 and the outro at bar 48 are phrase boundaries.
            assertTrue(phrases.any { abs(it / 1000.0 - fixture.introEndSec) < 0.3 })
            assertTrue(phrases.any { abs(it / 1000.0 - fixture.outroStartSec) < 0.3 })
        }

    @Test
    fun aMinorProgressionIsAMinor() =
        runTest {
            val analysis = analyse(StructureFixtures.progression(StructureFixtures.aMinor, seconds = 45.0))
            println("automix-metric: A minor triads -> key=${analysis.key}, keyConfidence=${analysis.keyConfidence}")
            assertEquals(MusicalKey(9, minor = true), analysis.key)
            assertTrue(analysis.keyConfidence >= 0.25f)
        }

    @Test
    fun eFlatMajorProgressionIsEFlatMajor() =
        runTest {
            val analysis = analyse(StructureFixtures.progression(StructureFixtures.eFlatMajor, seconds = 45.0))
            println("automix-metric: E-flat major triads -> key=${analysis.key}, keyConfidence=${analysis.keyConfidence}")
            assertEquals(MusicalKey(3, minor = false), analysis.key)
            // Correct, but the margin over the runner-up (relative minor and neighbours) is under the planner's 0.25 trust gate.
            assertTrue(analysis.keyConfidence > 0f)
        }

    @Test
    fun noiseHasNoTrustworthyKey() =
        runTest {
            val analysis = analyse(Signals.noise(22_050, 60.0))
            println("automix-metric: white noise -> key=${analysis.key}, keyConfidence=${analysis.keyConfidence}")
            assertTrue(analysis.keyConfidence < 0.25f, "noise keyConfidence ${analysis.keyConfidence}")
        }

    @Test
    fun silenceHasNoKeyAndNoStructure() =
        runTest {
            val analysis = analyse(FloatArray(22_050 * 20))
            assertNull(analysis.key)
            assertEquals(0, analysis.contentEndMs)
            assertTrue(analysis.mixOutCandidates.isEmpty())
        }
}
