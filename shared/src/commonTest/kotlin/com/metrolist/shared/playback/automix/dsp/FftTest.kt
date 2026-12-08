package com.metrolist.shared.playback.automix.dsp

import com.metrolist.shared.playback.automix.Signals
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FftTest {
    private fun naiveDft(x: FloatArray): Pair<DoubleArray, DoubleArray> {
        val n = x.size
        val re = DoubleArray(n / 2 + 1)
        val im = DoubleArray(n / 2 + 1)
        for (k in 0..n / 2) {
            var sr = 0.0
            var si = 0.0
            for (t in 0 until n) {
                val a = -2.0 * PI * ((k.toLong() * t) % n) / n
                sr += x[t] * cos(a)
                si += x[t] * sin(a)
            }
            re[k] = sr
            im[k] = si
        }
        return re to im
    }

    @Test
    fun realFftMatchesNaiveDftWithin1e4() {
        var worst = 0.0
        for (size in intArrayOf(4, 8, 64, 256, 1024, 2048)) {
            val x = Signals.noise(size, 1.0, amplitude = 1.0, seed = 12345L + size)
            val (er, ei) = naiveDft(x)
            val fft = RealFft(size)
            val re = FloatArray(fft.bins)
            val im = FloatArray(fft.bins)
            fft.forward(x, re, im)
            val power = FloatArray(fft.bins)
            fft.power(x, power)
            var sizeWorst = 0.0
            for (k in 0 until fft.bins) {
                sizeWorst = maxOf(sizeWorst, abs(re[k] - er[k]), abs(im[k] - ei[k]))
                val expectedPower = er[k] * er[k] + ei[k] * ei[k]
                assertTrue(abs(power[k] - expectedPower) <= 1e-4 * maxOf(1.0, expectedPower), "power bin $k of $size")
            }
            println("automix-metric: RealFft size=$size max |error| vs naive DFT = $sizeWorst")
            worst = maxOf(worst, sizeWorst)
        }
        assertTrue(worst < 1e-4, "worst error $worst")
    }

    @Test
    fun complexFftMatchesNaiveDft() {
        val size = 256
        val xr = Signals.noise(size, 1.0, amplitude = 1.0, seed = 7L)
        val xi = Signals.noise(size, 1.0, amplitude = 1.0, seed = 99L)
        val re = xr.copyOf()
        val im = xi.copyOf()
        ComplexFft(size).forward(re, im)
        var worst = 0.0
        for (k in 0 until size) {
            var sr = 0.0
            var si = 0.0
            for (t in 0 until size) {
                val a = -2.0 * PI * ((k.toLong() * t) % size) / size
                sr += xr[t] * cos(a) - xi[t] * sin(a)
                si += xr[t] * sin(a) + xi[t] * cos(a)
            }
            worst = maxOf(worst, abs(re[k] - sr), abs(im[k] - si))
        }
        println("automix-metric: ComplexFft size=$size max |error| vs naive DFT = $worst")
        assertTrue(worst < 1e-4)
    }

    @Test
    fun sineLandsInItsBinAndParsevalHolds() {
        val size = 2048
        val bin = 100
        val x = FloatArray(size) { cos(2.0 * PI * bin * it / size).toFloat() }
        val fft = RealFft(size)
        val power = FloatArray(fft.bins)
        fft.power(x, power)
        val peak = power.indices.maxByOrNull { power[it] }
        assertEquals(bin, peak)
        // A real signal has power in both halves of the spectrum; only the lower half is returned.
        var spectrum = power[0].toDouble() + power[size / 2]
        for (k in 1 until size / 2) spectrum += 2.0 * power[k]
        var timeEnergy = 0.0
        for (v in x) timeEnergy += v.toDouble() * v
        assertEquals(timeEnergy, spectrum / size, 1e-2)
    }

    @Test
    fun impulseHasAFlatSpectrum() {
        val size = 512
        val x = FloatArray(size).also { it[0] = 1f }
        val fft = RealFft(size)
        val power = FloatArray(fft.bins)
        fft.power(x, power)
        for (p in power) assertEquals(1f, p, 1e-5f)
    }
}
