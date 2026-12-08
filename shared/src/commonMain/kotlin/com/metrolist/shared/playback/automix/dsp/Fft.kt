/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Radix-2 decimation-in-time FFT with the standard "real input through a
 * half-length complex FFT" packing (Cooley and Tukey, 1965; Sorensen et al., "Real-valued fast Fourier transform
 * algorithms", 1987). Written from those published algorithms; no third-party source is copied.
 */

package com.metrolist.shared.playback.automix.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal fun isPowerOfTwo(n: Int): Boolean = n > 0 && (n and (n - 1)) == 0

/**
 * In-place complex FFT of a power-of-two [size]. Twiddles and the bit-reversal table are computed once in double
 * precision and stored as float; the butterflies run in float with no allocation. Not thread safe only in that it
 * is stateless apart from its tables: concurrent calls on different arrays are fine.
 */
class ComplexFft(
    val size: Int,
) {
    private val cosTable: FloatArray
    private val sinTable: FloatArray
    private val bitReverse: IntArray

    init {
        require(isPowerOfTwo(size) && size >= 2) { "size must be a power of two >= 2, was $size" }
        val half = size / 2
        cosTable = FloatArray(half) { cos(2.0 * PI * it / size).toFloat() }
        sinTable = FloatArray(half) { sin(2.0 * PI * it / size).toFloat() }
        val bits = 31 - size.countLeadingZeroBits()
        bitReverse = IntArray(size)
        for (i in 1 until size) bitReverse[i] = (bitReverse[i shr 1] shr 1) or ((i and 1) shl (bits - 1))
    }

    /** Forward transform, `X[k] = sum x[n] e^(-2 pi i n k / size)`, in place. */
    fun forward(
        re: FloatArray,
        im: FloatArray,
    ) {
        val n = size
        for (i in 0 until n) {
            val j = bitReverse[i]
            if (j > i) {
                val tr = re[i]
                re[i] = re[j]
                re[j] = tr
                val ti = im[i]
                im[i] = im[j]
                im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val step = n / len
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + halfLen) {
                    val wr = cosTable[k]
                    val wi = -sinTable[k]
                    val m = j + halfLen
                    val xr = re[m] * wr - im[m] * wi
                    val xi = re[m] * wi + im[m] * wr
                    re[m] = re[j] - xr
                    im[m] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
                start += len
            }
            len = len shl 1
        }
    }
}

/**
 * FFT of real input of power-of-two [size] (at least 4). Produces the `size / 2 + 1` non-redundant bins. Keeps
 * scratch buffers, so one instance must not be used by two threads at once.
 */
class RealFft(
    val size: Int,
) {
    private val half = size / 2
    private val complex: ComplexFft
    private val re: FloatArray
    private val im: FloatArray
    private val twiddleRe: FloatArray
    private val twiddleIm: FloatArray

    init {
        require(isPowerOfTwo(size) && size >= 4) { "size must be a power of two >= 4, was $size" }
        complex = ComplexFft(half)
        re = FloatArray(half)
        im = FloatArray(half)
        twiddleRe = FloatArray(half + 1) { cos(2.0 * PI * it / size).toFloat() }
        twiddleIm = FloatArray(half + 1) { -sin(2.0 * PI * it / size).toFloat() }
    }

    /** Number of output bins, `size / 2 + 1`. */
    val bins: Int get() = half + 1

    /** Transforms `input[0 until size]` into [outRe] and [outIm], each at least [bins] long. */
    fun forward(
        input: FloatArray,
        outRe: FloatArray,
        outIm: FloatArray,
    ) {
        pack(input)
        complex.forward(re, im)
        for (k in 0..half) {
            val a = if (k == half) 0 else k
            val b = if (k == 0) 0 else half - k
            val zr = re[a]
            val zi = im[a]
            val cr = re[b]
            val ci = -im[b]
            // E = (Z[k] + conj(Z[M-k])) / 2, O = (Z[k] - conj(Z[M-k])) / (2i), X = E + W^k O.
            val er = (zr + cr) * 0.5f
            val ei = (zi + ci) * 0.5f
            val oddRe = (zi - ci) * 0.5f
            val oddIm = -(zr - cr) * 0.5f
            val wr = twiddleRe[k]
            val wi = twiddleIm[k]
            outRe[k] = er + oddRe * wr - oddIm * wi
            outIm[k] = ei + oddRe * wi + oddIm * wr
        }
    }

    /** Power spectrum `|X[k]|^2` of `input[0 until size]` into [out] (at least [bins] long). */
    fun power(
        input: FloatArray,
        out: FloatArray,
    ) {
        pack(input)
        complex.forward(re, im)
        for (k in 0..half) {
            val a = if (k == half) 0 else k
            val b = if (k == 0) 0 else half - k
            val zr = re[a]
            val zi = im[a]
            val cr = re[b]
            val ci = -im[b]
            val er = (zr + cr) * 0.5f
            val ei = (zi + ci) * 0.5f
            val oddRe = (zi - ci) * 0.5f
            val oddIm = -(zr - cr) * 0.5f
            val wr = twiddleRe[k]
            val wi = twiddleIm[k]
            val xr = er + oddRe * wr - oddIm * wi
            val xi = ei + oddRe * wi + oddIm * wr
            out[k] = xr * xr + xi * xi
        }
    }

    private fun pack(input: FloatArray) {
        for (i in 0 until half) {
            re[i] = input[2 * i]
            im[i] = input[2 * i + 1]
        }
    }
}
