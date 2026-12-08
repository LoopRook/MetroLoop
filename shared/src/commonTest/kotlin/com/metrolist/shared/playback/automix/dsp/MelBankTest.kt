package com.metrolist.shared.playback.automix.dsp

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MelBankTest {
    @Test
    fun scaleMatchesSlaneyReferencePoints() {
        // Slaney: linear below 1 kHz at 200/3 Hz per mel, so 1 kHz = mel 15; 6.4 kHz = mel 42 (27 log steps of 6.4x).
        assertEquals(15.0, MelBank.hzToMel(1000.0), 1e-9)
        assertEquals(42.0, MelBank.hzToMel(6400.0), 1e-9)
        assertEquals(6400.0, MelBank.melToHz(42.0), 1e-6)
        assertEquals(333.333333, MelBank.melToHz(5.0), 1e-5)
    }

    @Test
    fun centresAscendAndFollowTheMelScale() {
        val bank = MelBank(22_050, 2048, bands = 64)
        for (i in 1 until bank.bands) assertTrue(bank.centerHz[i] > bank.centerHz[i - 1])
        assertTrue(bank.centerHz[0] > 0.0 && bank.centerHz.last() < 11_025.0)
    }

    @Test
    fun unnormalisedTrianglesSumToOneBetweenTheOuterCentres() {
        val bank = MelBank(22_050, 2048, bands = 64, slaneyNorm = false)
        val bins = 1025
        for (k in 0 until bins) {
            val power = FloatArray(bins).also { it[k] = 1f }
            val out = FloatArray(bank.bands)
            bank.apply(power, out)
            val f = k * 22_050.0 / 2048
            if (f > bank.centerHz.first() && f < bank.centerHz.last()) {
                assertEquals(1f, out.sum(), 1e-4f, "bin $k at $f Hz")
            }
        }
    }

    @Test
    fun toneExcitesTheBandsAroundItsFrequency() {
        val bank = MelBank(22_050, 2048, bands = 64)
        val bin = (440.0 / 22_050 * 2048).toInt()
        val power = FloatArray(1025).also { it[bin] = 1f }
        val out = FloatArray(64)
        bank.apply(power, out)
        val loudest = out.indices.maxByOrNull { out[it] }!!
        assertTrue(abs(bank.centerHz[loudest] - 440.0) < 40.0, "loudest band at ${bank.centerHz[loudest]} Hz")
    }

    @Test
    fun slaneyNormalisationKeepsAFlatSpectrumFlat() {
        val bank = MelBank(22_050, 2048, bands = 64)
        val out = FloatArray(64)
        bank.apply(FloatArray(1025) { 1f }, out)
        // Area normalisation: band value = bins covered * (2 / width in Hz) * bin spacing = about 2 / 10.77 * 10.77 / ... ; all equal.
        val mid = out.slice(8 until 56)
        assertTrue(mid.max() / mid.min() < 1.2, "flat input should give a near-flat mel spectrum: ${mid.min()} .. ${mid.max()}")
    }
}
