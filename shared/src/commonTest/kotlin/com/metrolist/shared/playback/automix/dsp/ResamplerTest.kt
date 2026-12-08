package com.metrolist.shared.playback.automix.dsp

import com.metrolist.shared.playback.automix.Signals
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ResamplerTest {
    private fun convert(
        x: FloatArray,
        inRate: Int,
        outRate: Int,
        chunk: Int = 4096,
    ): FloatArray {
        val resampler = Resampler(inRate, outRate)
        val out = FloatArray(resampler.maxOutputLength(x.size) + resampler.maxFinishLength)
        var written = 0
        var pos = 0
        while (pos < x.size) {
            val n = minOf(chunk, x.size - pos)
            written += resampler.process(x, pos, n, out, written)
            pos += n
        }
        written += resampler.finish(out, written)
        return out.copyOf(written)
    }

    private fun gainDb(
        hz: Double,
        inRate: Int,
        outRate: Int,
    ): Double {
        val x = Signals.sine(inRate, 3.0, hz)
        val y = convert(x, inRate, outRate)
        val margin = outRate / 10
        return Signals.db(Signals.rms(y, margin, y.size - margin) / Signals.rms(x, inRate / 10, x.size - inRate / 10))
    }

    @Test
    fun from44100keepsOneKilohertzAndRejectsFifteenKilohertz() {
        val pass = gainDb(1_000.0, 44_100, 22_050)
        val edge = gainDb(8_000.0, 44_100, 22_050)
        val stop = gainDb(15_000.0, 44_100, 22_050)
        println("automix-metric: 44100->22050 gain at 1 kHz = $pass dB, at 8 kHz = $edge dB, at 15 kHz = $stop dB")
        assertTrue(abs(pass) <= 0.1, "1 kHz gain $pass dB")
        assertTrue(stop < -60.0, "15 kHz gain $stop dB")
    }

    @Test
    fun from48000UsesTheSamePassAndStopBands() {
        val pass = gainDb(1_000.0, 48_000, 22_050)
        val stop = gainDb(15_000.0, 48_000, 22_050)
        println("automix-metric: 48000->22050 gain at 1 kHz = $pass dB, at 15 kHz = $stop dB")
        assertTrue(abs(pass) <= 0.1, "1 kHz gain $pass dB")
        assertTrue(stop < -60.0, "15 kHz gain $stop dB")
    }

    @Test
    fun otherRatesWork() {
        for (rate in intArrayOf(8_000, 16_000, 32_000, 96_000)) {
            val pass = gainDb(1_000.0, rate, 22_050)
            assertTrue(abs(pass) <= 0.1, "$rate -> 22050 gain at 1 kHz $pass dB")
        }
    }

    @Test
    fun outputLengthAndTimingFollowTheRatio() {
        val impulse = FloatArray(44_100).also { it[20_000] = 1f }
        val y = convert(impulse, 44_100, 22_050)
        assertEquals(22_050, y.size)
        assertEquals(10_000, y.indices.maxByOrNull { y[it] })
        val odd = convert(FloatArray(48_000).also { it[24_000] = 1f }, 48_000, 22_050)
        assertEquals(22_050, odd.size)
        // 24000 / 48000 s = 11025 samples at the new rate; the peak may sit one sample off the exact instant.
        assertTrue(abs(odd.indices.maxByOrNull { odd[it] }!! - 11_025) <= 1)
    }

    @Test
    fun blockSizeDoesNotChangeTheOutput() {
        val x = Signals.noise(44_100, 1.5)
        val whole = convert(x, 44_100, 22_050, x.size)
        for (chunk in intArrayOf(1, 100, 4097, 20_000)) {
            assertContentEquals(whole, convert(x, 44_100, 22_050, chunk), "chunk $chunk")
        }
    }

    @Test
    fun dcPassesWithUnityGain() {
        val x = FloatArray(10_000) { 0.25f }
        val y = convert(x, 44_100, 22_050)
        assertEquals(0.25f, y[y.size / 2], 1e-4f)
    }
}
