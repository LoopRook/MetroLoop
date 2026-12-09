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
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * Baseline timing of the analysis core on the JVM for a synthetic 4-minute track (clicks, a chord pad and noise) at
 * 44.1 kHz and at 48 kHz, the two rates MediaCodec hands over for AAC/MP3 and for opus. It asserts only that the
 * analysis produced something: the numbers are for people. They are printed and written to
 * `build/automix-benchmark.txt`. JVM timings are a reference, not a prediction for ART on a phone.
 */
class AnalysisBenchmarkTest {
    private val seconds = 240

    private fun syntheticTrack(sampleRate: Int): FloatArray {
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

    private fun stageTimings(
        samples: FloatArray,
        sampleRate: Int,
        lines: MutableList<String>,
    ) {
        // What the analyser does: halve (half-band) while the result stays at 22,050 Hz or more and the rate is above 24 kHz,
        // else one polyphase conversion to 22,050 Hz (32 kHz).
        val analysisRate =
            when (sampleRate) {
                44_100 -> 22_050
                48_000 -> 24_000
                else -> AnalysisParams.NOMINAL_RATE
            }
        val halves = analysisRate * 2 == sampleRate
        val variants = ArrayList<Triple<Int, Boolean, String>>()
        if (halves) {
            variants += Triple(analysisRate, true, "half-band (used by the analyser)")
            variants += Triple(analysisRate, false, "polyphase, 72 dB (not used for 2:1)")
        } else {
            variants += Triple(analysisRate, false, "polyphase (used by the analyser)")
        }
        if (analysisRate != AnalysisParams.NOMINAL_RATE) {
            variants += Triple(AnalysisParams.NOMINAL_RATE, false, "polyphase to 22,050 Hz (the path before the perf pass)")
        }
        for ((outRate, halfband, label) in variants) {
            val resampler = Resampler(sampleRate, outRate, halfband = halfband)
            val out = FloatArray(resampler.maxOutputLength(samples.size) + resampler.maxFinishLength)

            fun run(): Int {
                resampler.reset()
                var written = 0
                var pos = 0
                while (pos < samples.size) {
                    val n = minOf(8192, samples.size - pos)
                    written += resampler.process(samples, pos, n, out, written)
                    pos += n
                }
                return written + resampler.finish(out, written)
            }
            run()
            lines += "  stage rate reduction $sampleRate->$outRate, $label: %.0f ms".format(millis { run() })
        }
        val resampler = Resampler(sampleRate, analysisRate, halfband = halves)
        val converted = FloatArray(resampler.maxOutputLength(samples.size) + resampler.maxFinishLength)
        var count = resampler.process(samples, 0, samples.size, converted, 0)
        count += resampler.finish(converted, count)

        fun stft(withOnset: Boolean) {
            val onset = OnsetEnvelope(count / AnalysisParams.HOP + 8, analysisRate)
            val sink = if (withOnset) PowerFrameSink { i, p -> onset.onFrame(i, p) } else PowerFrameSink { _, _ -> }
            val processor = StftProcessor(AnalysisParams.FRAME_SIZE, AnalysisParams.HOP, sink)
            processor.push(converted, 0, count)
            processor.finish()
        }
        stft(true)
        lines += "  stage STFT only: %.0f ms".format(millis { stft(false) })
        lines += "  stage STFT + mel/log flux: %.0f ms".format(millis { stft(true) })
    }

    @Test
    fun printAnalysisTimingForAFourMinuteTrack() {
        val lines = ArrayList<String>()
        val java = System.getProperty("java.version")
        val cores = Runtime.getRuntime().availableProcessors()
        lines += "automix benchmark: ${seconds}s mono synthetic, JVM $java, $cores cores"
        for (sampleRate in intArrayOf(44_100, 48_000, 32_000)) {
            val samples = syntheticTrack(sampleRate)
            lines += "source $sampleRate Hz:"
            stageTimings(samples, sampleRate, lines)

            // Whole pipeline, as A5 will call it.
            var last: TrackAnalysis? = null
            for (run in 1..3) {
                // A PCM source is consumed by one analysis, so each run gets its own.
                val source = FloatArrayPcmSource(samples, sampleRate)
                val ms = millis { last = runBlocking { TrackAnalyzer().analyze("benchmark", source, seconds * 1000L) } }
                assertTrue(last?.beatTimesMs()?.isNotEmpty() == true, "run $run found no beats: not a real analysis")
                lines += "  full analysis run $run${if (run == 1) " (cold JIT)" else ""}: %.0f ms".format(ms)
            }
            if (sampleRate == 44_100) {
                // The caller may not know the duration: the buffers then start at a default size and grow.
                val unknown = FloatArrayPcmSource(samples, sampleRate)
                val ms = millis { last = runBlocking { TrackAnalyzer().analyze("benchmark", unknown, 0L) } }
                lines += "  full analysis, durationMs = 0: %.0f ms".format(ms)
            }
            val result = last
            assertNotNull(result)
            val beats = result.beatTimesMs().size
            lines += "  result: bpm=${result.bpm}, beatConfidence=${result.beatConfidence}, beats=$beats, key=${result.key}"
            lines += "  confidence parts: ${result.confidenceParts}"
        }
        lines.forEach { println("automix-benchmark: $it") }
        File("build/automix-benchmark.txt").also { it.parentFile?.mkdirs() }.writeText(lines.joinToString("\n") + "\n")
    }
}
