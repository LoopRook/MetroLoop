package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.ClickFixture
import com.metrolist.shared.playback.automix.Fixtures
import com.metrolist.shared.playback.automix.FloatArrayPcmSource
import com.metrolist.shared.playback.automix.Signals
import com.metrolist.shared.playback.automix.TrackAnalysis
import com.metrolist.shared.playback.automix.TrackAnalyzer
import kotlinx.coroutines.test.runTest
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BeatTrackingTest {
    private suspend fun analyse(fixture: ClickFixture): TrackAnalysis =
        TrackAnalyzer().analyze(
            "fixture",
            FloatArrayPcmSource(fixture.samples, fixture.sampleRate),
            fixture.samples.size * 1000L / fixture.sampleRate,
        )

    private fun beatsSec(analysis: TrackAnalysis): DoubleArray =
        DoubleArray(analysis.beatTimesMs().size) {
            analysis.beatTimesMs()[it] /
                1000.0
        }

    private fun downbeatsSec(analysis: TrackAnalysis): DoubleArray =
        DoubleArray(analysis.downbeatTimesMs().size) {
            analysis.downbeatTimesMs()[it] /
                1000.0
        }

    @Test
    fun clickTracksGiveTheRightTempoBeatsAndDownbeats() =
        runTest {
            for (bpm in doubleArrayOf(120.0, 128.0, 87.0)) {
                val fixture = Fixtures.clickTrack(bpm, seconds = 90.0)
                val analysis = analyse(fixture)
                val beats = beatsSec(analysis)
                val f = Fixtures.fMeasure(beats, fixture.beatTimesSec)
                val mae = Fixtures.meanAbsoluteError(beats, fixture.beatTimesSec) * 1000
                val downbeatF = Fixtures.fMeasure(downbeatsSec(analysis), fixture.downbeatTimesSec)
                println(
                    "automix-metric: click $bpm BPM -> bpm=${analysis.bpm} (error ${abs(analysis.bpm - bpm)}), F=$f, MAE=$mae ms, " +
                        "beatConfidence=${analysis.beatConfidence}, downbeatPhase=${analysis.downbeatPhase}, downbeatF=$downbeatF, downbeatConfidence=${analysis.downbeatConfidence}",
                )
                assertTrue(abs(analysis.bpm - bpm) <= 0.5, "bpm ${analysis.bpm} for $bpm")
                assertTrue(f >= 0.95, "F-measure $f for $bpm BPM")
                assertTrue(mae <= 15.0, "mean absolute error $mae ms for $bpm BPM")
                assertTrue(downbeatF >= 0.95, "downbeat F-measure $downbeatF for $bpm BPM")
                assertTrue(analysis.beatConfidence >= 0.8f, "confidence ${analysis.beatConfidence}")
            }
        }

    @Test
    fun eightySevenIsNotReportedAs174() =
        runTest {
            val analysis = analyse(Fixtures.clickTrack(87.0, seconds = 60.0))
            assertTrue(analysis.bpm in 86.5f..87.5f, "bpm ${analysis.bpm}")
        }

    @Test
    fun barPhaseFollowsWhichBeatCarriesTheAccent() =
        runTest {
            for (firstClick in 0..3) {
                val fixture = Fixtures.clickTrack(124.0, seconds = 60.0, firstClickBeatInBar = firstClick)
                val analysis = analyse(fixture)
                val downbeatF = Fixtures.fMeasure(downbeatsSec(analysis), fixture.downbeatTimesSec)
                println(
                    "automix-metric: accent first on beat index $firstClick of the bar -> downbeatPhase=${analysis.downbeatPhase}, downbeat F=$downbeatF",
                )
                assertTrue(downbeatF >= 0.95, "downbeats wrong for first click at bar beat $firstClick (F $downbeatF)")
            }
        }

    @Test
    fun sourceAt44100GoesThroughTheResamplerWithoutLosingAccuracy() =
        runTest {
            val fixture = Fixtures.clickTrack(128.0, seconds = 60.0, sampleRate = 44_100)
            val analysis = analyse(fixture)
            val f = Fixtures.fMeasure(beatsSec(analysis), fixture.beatTimesSec)
            val mae = Fixtures.meanAbsoluteError(beatsSec(analysis), fixture.beatTimesSec) * 1000
            println("automix-metric: 44.1 kHz click 128 BPM -> bpm=${analysis.bpm}, F=$f, MAE=$mae ms")
            assertTrue(abs(analysis.bpm - 128f) <= 0.5)
            assertTrue(f >= 0.95 && mae <= 15.0)
        }

    @Test
    fun whiteNoiseHasNoBeatsWorthTrusting() =
        runTest {
            val noise = Signals.noise(22_050, 90.0)
            val analysis = TrackAnalyzer().analyze("noise", FloatArrayPcmSource(noise, 22_050), 90_000L)
            println(
                "automix-metric: white noise -> bpm=${analysis.bpm}, beatConfidence=${analysis.beatConfidence}, downbeatConfidence=${analysis.downbeatConfidence}",
            )
            assertTrue(analysis.beatConfidence < 0.2f, "noise confidence ${analysis.beatConfidence}")
        }

    @Test
    fun aTempoRampIsNotTrustedAsASteadyGrid() =
        runTest {
            val steady = analyse(Fixtures.clickTrack(120.0, seconds = 90.0))
            val ramp = analyse(Fixtures.clickTrack(100.0, seconds = 90.0, rampToBpm = 140.0))
            println(
                "automix-metric: tempo ramp 100->140 BPM -> bpm=${ramp.bpm}, beatConfidence=${ramp.beatConfidence} (steady click: ${steady.beatConfidence})",
            )
            assertTrue(ramp.beatConfidence < 0.5f, "ramp confidence ${ramp.beatConfidence}")
            assertTrue(ramp.beatConfidence < steady.beatConfidence)
        }

    @Test
    fun silenceAndVeryShortAudioGiveNoTempoInsteadOfFailing() =
        runTest {
            val silent = TrackAnalyzer().analyze("silent", FloatArrayPcmSource(FloatArray(22_050 * 30), 22_050), 30_000L)
            assertEquals(0f, silent.bpm)
            assertNull(silent.beats)
            val short = TrackAnalyzer().analyze("short", FloatArrayPcmSource(Signals.noise(22_050, 2.0), 22_050), 2_000L)
            assertEquals(0f, short.bpm)
            val empty = TrackAnalyzer().analyze("empty", FloatArrayPcmSource(FloatArray(0), 22_050), 0L)
            assertEquals(0f, empty.bpm)
        }

    @Test
    fun beatsAreAscendingAndTheGridReproducesThem() =
        runTest {
            val analysis = analyse(Fixtures.clickTrack(120.0, seconds = 60.0))
            val times = analysis.beatTimesMs()
            for (i in 1 until times.size) assertTrue(times[i] > times[i - 1])
            assertTrue(analysis.hasBeatGrid)
        }

    @Test
    fun clicksUnderBroadbandNoiseAreStillTracked() =
        runTest {
            val fixture = Fixtures.clickTrack(124.0, seconds = 90.0)
            val noise = Signals.noise(fixture.sampleRate, 90.0, amplitude = 0.05)
            val mixed = FloatArray(fixture.samples.size) { fixture.samples[it] + noise[it] }
            val analysis = analyse(ClickFixture(mixed, fixture.sampleRate, fixture.beatTimesSec, fixture.downbeatTimesSec, fixture.bpm))
            val f = Fixtures.fMeasure(beatsSec(analysis), fixture.beatTimesSec)
            val mae = Fixtures.meanAbsoluteError(beatsSec(analysis), fixture.beatTimesSec) * 1000
            val snr = Signals.db(Signals.rms(fixture.samples) / Signals.rms(noise))
            println(
                "automix-metric: 124 BPM clicks + white noise (SNR %.1f dB over the whole track) -> bpm=${analysis.bpm}, ".format(snr) +
                    "F=$f, MAE=$mae ms, beatConfidence=${analysis.beatConfidence}",
            )
            assertTrue(abs(analysis.bpm - 124f) <= 0.5, "bpm ${analysis.bpm}")
            assertTrue(f >= 0.9, "F-measure $f")
        }

    @Test
    fun everySourceRateGivesTheSameAccuracy() =
        runTest {
            for (rate in intArrayOf(16_000, 32_000, 44_100, 48_000, 96_000)) {
                val fixture = Fixtures.clickTrack(124.0, seconds = 60.0, sampleRate = rate)
                val analysis = analyse(fixture)
                val beats = beatsSec(analysis)
                val f = Fixtures.fMeasure(beats, fixture.beatTimesSec)
                val mae = Fixtures.meanAbsoluteError(beats, fixture.beatTimesSec) * 1000
                val downbeatF = Fixtures.fMeasure(downbeatsSec(analysis), fixture.downbeatTimesSec)
                println(
                    "automix-metric: source $rate Hz click 124 BPM -> bpm=${analysis.bpm}, F=$f, MAE=$mae ms, downbeatF=$downbeatF, beatConfidence=${analysis.beatConfidence}",
                )
                assertTrue(abs(analysis.bpm - 124f) <= 0.5, "bpm ${analysis.bpm} at $rate Hz")
                assertTrue(f >= 0.95 && mae <= 15.0, "F $f MAE $mae at $rate Hz")
                assertTrue(downbeatF >= 0.95, "downbeat F $downbeatF at $rate Hz")
            }
        }
}
