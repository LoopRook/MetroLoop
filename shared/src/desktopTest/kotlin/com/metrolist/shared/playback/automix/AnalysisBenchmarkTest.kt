package com.metrolist.shared.playback.automix

import com.metrolist.shared.playback.automix.analysis.AnalysisParams
import com.metrolist.shared.playback.automix.analysis.OnsetEnvelope
import com.metrolist.shared.playback.automix.dsp.PowerFrameSink
import com.metrolist.shared.playback.automix.dsp.Resampler
import com.metrolist.shared.playback.automix.dsp.StftProcessor
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.PI
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.time.TimeSource

/**
 * Baseline timing of the analysis core on the JVM for a synthetic 4-minute, 44.1 kHz track (clicks, a chord pad and
 * noise). It asserts only that the analysis produced something: the numbers are for people. They are printed and
 * written to `build/automix-benchmark.txt`. JVM timings are a reference, not a prediction for ART on a phone.
 */
class AnalysisBenchmarkTest {
    private val sampleRate = 44_100
    private val seconds = 240

    private fun syntheticTrack(): FloatArray {
        val clicks = Fixtures.clickTrack(124.0, seconds = seconds.toDouble(), sampleRate = sampleRate).samples
        val noise = Signals.noise(sampleRate, seconds.toDouble(), amplitude = 0.03)
        val pad = StructureFixtures.progression(StructureFixtures.aMinor, seconds.toDouble(), sampleRate = sampleRate)
        return FloatArray(clicks.size) {
            clicks[it] * 0.6f + noise[it] + pad[it] * 0.5f +
                0.02f * sin(2.0 * PI * 60.0 * it / sampleRate).toFloat()
        }
    }

    private fun millis(block: () -> Unit): Double {
        val start = TimeSource.Monotonic.markNow()
        block()
        return start.elapsedNow().inWholeMicroseconds / 1000.0
    }

    @Test
    fun printAnalysisTimingForAFourMinuteTrack() {
        val samples = syntheticTrack()
        val lines = ArrayList<String>()
        lines +=
            "automix benchmark: ${seconds}s mono @ $sampleRate Hz synthetic, JVM ${System.getProperty(
                "java.version",
            )}, ${Runtime.getRuntime().availableProcessors()} cores"

        // Stage timings, run alone (each after one warm-up pass of its own).
        val resampler = Resampler(sampleRate, AnalysisParams.SAMPLE_RATE)
        val converted = FloatArray(resampler.maxOutputLength(samples.size) + resampler.maxFinishLength)
        var convertedCount = 0

        fun resample() {
            resampler.reset()
            var written = 0
            var pos = 0
            while (pos < samples.size) {
                val n = minOf(8192, samples.size - pos)
                written += resampler.process(samples, pos, n, converted, written)
                pos += n
            }
            convertedCount = written + resampler.finish(converted, written)
        }
        resample()
        lines += "stage resample 44.1k->22.05k: %.0f ms".format(millis { resample() })

        fun stft(withOnset: Boolean) {
            val onset = OnsetEnvelope(convertedCount / AnalysisParams.HOP + 8)
            val sink = if (withOnset) PowerFrameSink { i, p -> onset.onFrame(i, p) } else PowerFrameSink { _, _ -> }
            val processor = StftProcessor(AnalysisParams.FRAME_SIZE, AnalysisParams.HOP, sink)
            processor.push(converted, 0, convertedCount)
            processor.finish()
        }
        stft(true)
        lines += "stage STFT only: %.0f ms".format(millis { stft(false) })
        lines += "stage STFT + mel/log flux: %.0f ms".format(millis { stft(true) })

        // Whole pipeline, as A5 will call it.
        val durationMs = seconds * 1000L
        val runs = ArrayList<Double>()
        var last: TrackAnalysis? = null
        for (run in 1..3) {
            val ms =
                millis {
                    last = runBlocking { TrackAnalyzer().analyze("benchmark", FloatArrayPcmSource(samples, sampleRate), durationMs) }
                }
            runs += ms
            lines += "full analysis run $run${if (run == 1) " (cold JIT)" else ""}: %.0f ms".format(ms)
        }
        val result = last
        assertNotNull(result)
        lines += "result: bpm=${result.bpm}, beatConfidence=${result.beatConfidence}, beats=${result.beatTimesMs().size}, key=${result.key}"
        lines.forEach { println("automix-benchmark: $it") }
        File("build/automix-benchmark.txt").also { it.parentFile?.mkdirs() }.writeText(lines.joinToString("\n") + "\n")
    }
}
