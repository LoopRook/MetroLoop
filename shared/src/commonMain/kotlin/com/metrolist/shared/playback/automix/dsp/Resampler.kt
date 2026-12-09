/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Rational-ratio polyphase FIR resampler (Crochiere and Rabiner,
 * "Multirate Digital Signal Processing", 1983). The low-pass is a windowed sinc with a Kaiser window, designed
 * with Kaiser's order and beta formulas (Kaiser, 1974; Oppenheim and Schafer, "Discrete-Time Signal Processing").
 * Written from those references; no third-party source is copied.
 */

package com.metrolist.shared.playback.automix.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming sample-rate converter for mono float audio. The filter passes everything up to 80% of the lower of the
 * two Nyquist frequencies within a fraction of a dB and attenuates everything from the lower Nyquist upwards by
 * at least [stopbandDb], so content above the new Nyquist does not fold back into the band.
 *
 * With [halfband] the transition band is centred on the lower Nyquist (80% to 120% of it) instead of ending there.
 * For a 2:1 ratio that makes the prototype a half-band filter, half of whose taps are exactly zero and are skipped,
 * which is about four times cheaper. The price is that content between 100% and 120% of the new Nyquist is only
 * partly attenuated and folds into the top 20% of the band, which the analysis does not use.
 *
 * Usage: call [process] for each input block, then [finish] once. The caller supplies output arrays at least
 * [maxOutputLength] (or [maxFinishLength]) long. Output sample `n` is aligned in time with input position
 * `n * inRate / outRate`: the filter is zero-phase, so there is no delay to compensate. Nothing is allocated
 * after construction.
 */
class Resampler(
    val inRate: Int,
    val outRate: Int,
    stopbandDb: Double = 72.0,
    halfband: Boolean = false,
) {
    private val up: Int
    private val down: Int

    // Per output phase: the non-zero taps and the input offsets (relative to the output's base sample) they apply to.
    private val taps: Array<FloatArray>
    private val tapOffsets: Array<IntArray>
    private val lookBack: Int
    private val lookAhead: Int

    private var buffer = FloatArray(CHUNK + 1024)
    private var bufferStart = 0L
    private var bufferLength = 0
    private var inputCount = 0L
    private var nextOutput = 0L

    init {
        require(inRate > 0 && outRate > 0) { "rates must be positive" }
        val g = gcd(inRate, outRate)
        up = outRate / g
        down = inRate / g

        // Design the prototype at the common (up-sampled) rate.
        val highRate = inRate.toDouble() * up
        val limit = minOf(inRate, outRate) / 2.0
        val passEdge = limit * PASS_FRACTION
        val stopEdge = if (halfband) limit * (2.0 - PASS_FRACTION) else limit
        val cutoff = (passEdge + stopEdge) / 2.0
        val transition = (stopEdge - passEdge) / highRate * 2.0 * PI
        val order = ceil((stopbandDb - 7.95) / (2.285 * transition)).toInt()
        val halfLength = (order + 1) / 2
        val beta = kaiserBeta(stopbandDb)
        val bessel0Beta = bessel0(beta)
        val normalisedCutoff = 2.0 * cutoff / highRate
        val prototype =
            DoubleArray(2 * halfLength + 1) { i ->
                val j = i - halfLength
                val x = j.toDouble() / halfLength
                val window = bessel0(beta * sqrt(maxOf(0.0, 1.0 - x * x))) / bessel0Beta
                sinc(normalisedCutoff * j) * normalisedCutoff * window
            }

        val rLow = IntArray(up)
        var minR = 0
        var maxR = 0
        val rHigh = IntArray(up)
        for (p in 0 until up) {
            rLow[p] = ceilDiv(p - halfLength, up)
            rHigh[p] = floorDiv(p + halfLength, up)
            minR = minOf(minR, rLow[p])
            maxR = maxOf(maxR, rHigh[p])
        }
        val kept = Array(up) { p -> keptTaps(prototype, halfLength, up, p, rLow[p], rHigh[p]) }
        taps = Array(up) { p -> kept[p].first }
        tapOffsets = Array(up) { p -> kept[p].second }
        lookBack = -minR
        lookAhead = maxR
        resetState()
    }

    /** Upper bound on the samples [process] writes for [inputLength] input samples. */
    fun maxOutputLength(inputLength: Int): Int = (inputLength.toLong() * up / down).toInt() + 2

    /** Upper bound on the samples [finish] writes. */
    val maxFinishLength: Int get() = (lookAhead.toLong() * up / down).toInt() + 3

    /** Converts `input[offset until offset + length]`; returns the number of samples written to [output]. */
    fun process(
        input: FloatArray,
        offset: Int,
        length: Int,
        output: FloatArray,
        outOffset: Int,
    ): Int {
        var written = 0
        var pos = offset
        var remaining = length
        while (remaining > 0) {
            val n = minOf(remaining, CHUNK)
            ensureCapacity(bufferLength + n)
            input.copyInto(buffer, bufferLength, pos, pos + n)
            bufferLength += n
            inputCount += n
            pos += n
            remaining -= n
            written += produce(output, outOffset + written, flushing = false)
        }
        return written
    }

    /** Emits the samples that were waiting for look-ahead. Call once after the last [process]. */
    fun finish(
        output: FloatArray,
        outOffset: Int,
    ): Int {
        ensureCapacity(bufferLength + lookAhead + 1)
        buffer.fill(0f, bufferLength, bufferLength + lookAhead + 1)
        bufferLength += lookAhead + 1
        return produce(output, outOffset, flushing = true)
    }

    /** Forgets the signal so the instance can convert another one. */
    fun reset() = resetState()

    private fun resetState() {
        // Samples before the start of the signal are zero.
        ensureCapacity(lookBack + CHUNK)
        buffer.fill(0f, 0, lookBack)
        bufferLength = lookBack
        bufferStart = -lookBack.toLong()
        inputCount = 0L
        nextOutput = 0L
    }

    private fun produce(
        output: FloatArray,
        outOffset: Int,
        flushing: Boolean,
    ): Int {
        var written = 0
        val bufferEnd = bufferStart + bufferLength
        val total = inputCount * up
        while (true) {
            val position = nextOutput * down
            if (flushing && position >= total) break
            val base = position / up
            val phase = (position - base * up).toInt()
            if (!flushing && base + lookAhead >= bufferEnd) break
            val c = taps[phase]
            val offsets = tapOffsets[phase]
            val index = (base - bufferStart).toInt()
            var acc = 0f
            for (k in c.indices) acc += c[k] * buffer[index + offsets[k]]
            output[outOffset + written++] = acc
            nextOutput++
        }
        // Drop what the next output no longer needs.
        val keepFrom = nextOutput * down / up - lookBack
        val drop = (keepFrom - bufferStart).toInt()
        if (drop > 0) {
            buffer.copyInto(buffer, 0, drop, bufferLength)
            bufferLength -= drop
            bufferStart += drop
        }
        return written
    }

    private fun ensureCapacity(needed: Int) {
        if (needed > buffer.size) buffer = buffer.copyOf(maxOf(needed, buffer.size * 2))
    }

    private companion object {
        const val CHUNK = 8192
        const val PASS_FRACTION = 0.8
        const val ZERO_TAP = 1e-9

        /** The taps of one output phase, normalised to unit DC gain, with the (numerically) zero ones left out. */
        fun keptTaps(
            prototype: DoubleArray,
            halfLength: Int,
            up: Int,
            phase: Int,
            rLow: Int,
            rHigh: Int,
        ): Pair<FloatArray, IntArray> {
            val count = rHigh - rLow + 1
            val c = DoubleArray(count) { prototype[halfLength + phase - (rLow + it) * up] }
            var largest = 0.0
            for (v in c) largest = maxOf(largest, abs(v))
            val keep = (0 until count).filter { abs(c[it]) > ZERO_TAP * largest }
            val sum = keep.sumOf { c[it] }
            return Pair(FloatArray(keep.size) { (c[keep[it]] / sum).toFloat() }, IntArray(keep.size) { rLow + keep[it] })
        }

        fun gcd(
            a: Int,
            b: Int,
        ): Int = if (b == 0) a else gcd(b, a % b)

        fun floorDiv(
            a: Int,
            b: Int,
        ): Int = floor(a.toDouble() / b).toInt()

        fun ceilDiv(
            a: Int,
            b: Int,
        ): Int = ceil(a.toDouble() / b).toInt()

        fun sinc(x: Double): Double = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)

        fun kaiserBeta(attenuationDb: Double): Double =
            when {
                attenuationDb > 50.0 -> 0.1102 * (attenuationDb - 8.7)
                attenuationDb >= 21.0 -> 0.5842 * (attenuationDb - 21.0).pow(0.4) + 0.07886 * (attenuationDb - 21.0)
                else -> 0.0
            }

        /** Modified Bessel function of the first kind, order 0, by its power series. */
        fun bessel0(x: Double): Double {
            var sum = 1.0
            var term = 1.0
            val q = x * x / 4.0
            var k = 1
            while (term > 1e-12 * sum) {
                term *= q / (k.toDouble() * k)
                sum += term
                k++
            }
            return sum
        }
    }
}
