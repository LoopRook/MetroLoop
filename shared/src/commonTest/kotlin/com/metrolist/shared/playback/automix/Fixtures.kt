package com.metrolist.shared.playback.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin

/** A synthetic track with the ground truth it was built from. */
internal class ClickFixture(
    val samples: FloatArray,
    val sampleRate: Int,
    val beatTimesSec: DoubleArray,
    val downbeatTimesSec: DoubleArray,
    /** Nominal tempo; for a ramp, the starting tempo. */
    val bpm: Double,
)

/**
 * Deterministic test audio, generated in code: nothing is committed as a binary file. Every click starts on an exact
 * sample, and the ground truth is that sample's time.
 */
internal object Fixtures {
    private const val TWO_PI = 2.0 * PI

    /**
     * Click track. Each beat is a 1.5 kHz burst; the first beat of every bar adds a louder, lower (90 Hz) thump, so
     * the bar structure is audible the way a kick drum marks it. [firstClickBeatInBar] says which beat of the bar the
     * first click is (0 = the bar's first beat), to test bar phases other than zero. [rampToBpm] makes the tempo move
     * linearly from [bpm] to it over the track. [skipBeats] are indices of beats whose click is left out (a dropped beat):
     * the tempo goes on, and the beat is not part of the ground truth. [beatsPerBar] is 4 unless a waltz (3) is wanted.
     * [extraClicksSec] are times of additional clicks between the beats (a tracker may take one for a beat); they are
     * not part of the ground truth.
     */
    fun clickTrack(
        bpm: Double,
        seconds: Double,
        sampleRate: Int = 22_050,
        offsetSec: Double = 0.23,
        firstClickBeatInBar: Int = 0,
        rampToBpm: Double? = null,
        skipBeats: Set<Int> = emptySet(),
        beatsPerBar: Int = 4,
        extraClicksSec: List<Double> = emptyList(),
    ): ClickFixture {
        val samples = FloatArray((seconds * sampleRate).toInt())
        val beats = ArrayList<Double>()
        val downbeats = ArrayList<Double>()
        var t = offsetSec
        var beatInBar = firstClickBeatInBar
        var index = 0
        while (t < seconds - 0.2) {
            val start = (t * sampleRate).roundToInt()
            val exact = start.toDouble() / sampleRate
            val accent = beatInBar == 0
            if (index !in skipBeats) {
                addClick(samples, start, sampleRate, accent)
                beats += exact
                if (accent) downbeats += exact
            }
            val current = if (rampToBpm == null) bpm else bpm + (rampToBpm - bpm) * (t / seconds)
            t += 60.0 / current
            beatInBar = (beatInBar + 1) % beatsPerBar
            index++
        }
        for (extra in extraClicksSec) addClick(samples, (extra * sampleRate).roundToInt(), sampleRate, accent = false)
        return ClickFixture(samples, sampleRate, beats.toDoubleArray(), downbeats.toDoubleArray(), bpm)
    }

    private fun addClick(
        out: FloatArray,
        start: Int,
        sampleRate: Int,
        accent: Boolean,
    ) {
        val high = (0.040 * sampleRate).toInt()
        for (n in 0 until high) {
            if (start + n >= out.size) break
            out[start + n] += (0.5 * sin(TWO_PI * 1500.0 * n / sampleRate) * exp(-n / (0.006 * sampleRate))).toFloat()
        }
        if (accent) {
            val low = (0.150 * sampleRate).toInt()
            for (n in 0 until low) {
                if (start + n >= out.size) break
                out[start + n] += (0.45 * sin(TWO_PI * 90.0 * n / sampleRate) * exp(-n / (0.030 * sampleRate))).toFloat()
            }
        }
    }

    /** Standard beat-tracking F-measure: a detection within [toleranceSec] of an unmatched reference beat is a hit. */
    fun fMeasure(
        detected: DoubleArray,
        reference: DoubleArray,
        toleranceSec: Double = 0.070,
    ): Double {
        val matched = matches(detected, reference, toleranceSec)
        if (matched.isEmpty()) return 0.0
        val precision = matched.size.toDouble() / detected.size
        val recall = matched.size.toDouble() / reference.size
        return 2 * precision * recall / (precision + recall)
    }

    /** Mean absolute timing error of the matched beats, in seconds. */
    fun meanAbsoluteError(
        detected: DoubleArray,
        reference: DoubleArray,
        toleranceSec: Double = 0.070,
    ): Double = matches(detected, reference, toleranceSec).average()

    private fun matches(
        detected: DoubleArray,
        reference: DoubleArray,
        tolerance: Double,
    ): List<Double> {
        val used = BooleanArray(reference.size)
        val errors = ArrayList<Double>()
        for (d in detected) {
            var best = -1
            var bestError = tolerance
            for (i in reference.indices) {
                val e = abs(d - reference[i])
                if (!used[i] && e <= bestError) {
                    best = i
                    bestError = e
                }
            }
            if (best >= 0) {
                used[best] = true
                errors += bestError
            }
        }
        return errors
    }
}
