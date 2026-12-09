/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Root-mean-square level curves: the textbook definition of signal RMS over
 * short blocks. The curve schema (a level every 0.5 s, plus a low-band level) follows the structure recorded from
 * Obsidian Music v3.5.1; there the values are synthesised, here they are measured. No Obsidian code is used.
 */

package com.metrolist.shared.playback.automix.analysis

import com.metrolist.shared.playback.automix.EnergyCurve
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Streams the analysis-rate signal into mean-square levels of 100 ms blocks (2,205 samples at 22,050 Hz). The
 * structure analysis works on these; the stored 0.5 s curves are five blocks each.
 */
internal class FineEnergy(
    expectedSeconds: Double,
    sampleRate: Int,
) {
    /** Samples per 100 ms block. */
    val blockSamples: Int = (sampleRate / 10.0).roundToInt()

    private val meanSquares = GrowableFloats((expectedSeconds * 10).toInt() + 8)
    private var sum = 0.0
    private var inBlock = 0

    val blockCount: Int get() = meanSquares.size
    val meanSquare: FloatArray get() = meanSquares.data

    fun push(
        samples: FloatArray,
        offset: Int,
        length: Int,
    ) {
        var acc = sum
        var n = inBlock
        for (i in offset until offset + length) {
            val v = samples[i].toDouble()
            acc += v * v
            if (++n == blockSamples) {
                meanSquares.add((acc / blockSamples).toFloat())
                acc = 0.0
                n = 0
            }
        }
        sum = acc
        inBlock = n
    }

    /** Closes the last partial block, averaging over the samples it actually has. */
    fun finish() {
        if (inBlock > 0) {
            meanSquares.add((sum / inBlock).toFloat())
            sum = 0.0
            inBlock = 0
        }
    }
}

internal object EnergyCurves {
    const val FINE_MS = 100
    const val CURVE_MS = 500
    private const val FINE_PER_CURVE = CURVE_MS / FINE_MS

    /** Mean-square of the sub-150 Hz band per 100 ms block, from per-frame values (frame `f` is centred on `f * hop` samples). */
    fun lowBandPerBlock(
        lowMeanSquare: FloatArray,
        frames: Int,
        blocks: Int,
        blockSamples: Int,
    ): FloatArray {
        val sums = FloatArray(blocks)
        val counts = IntArray(blocks)
        for (f in 0 until frames) {
            val block = (f.toLong() * AnalysisParams.HOP / blockSamples).toInt()
            if (block < blocks) {
                sums[block] += lowMeanSquare[f]
                counts[block]++
            }
        }
        return FloatArray(blocks) { if (counts[it] > 0) sums[it] / counts[it] else 0f }
    }

    /** RMS of each block, from mean-squares. */
    fun rms(
        meanSquare: FloatArray,
        count: Int,
    ): FloatArray = FloatArray(count) { sqrt(meanSquare[it]) }

    /** The stored 0.5 s curve: RMS over each group of five 100 ms blocks. */
    fun curve(
        meanSquare: FloatArray,
        count: Int,
    ): EnergyCurve {
        val n = (count + FINE_PER_CURVE - 1) / FINE_PER_CURVE
        val values =
            FloatArray(n) { i ->
                val from = i * FINE_PER_CURVE
                val to = minOf(count, from + FINE_PER_CURVE)
                var acc = 0f
                for (j in from until to) acc += meanSquare[j]
                sqrt(acc / (to - from))
            }
        return EnergyCurve.fromRms(CURVE_MS, values)
    }
}
