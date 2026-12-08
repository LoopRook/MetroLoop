/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Fixed analysis geometry, following the front end described in the
 * librosa documentation (22,050 Hz, 2048-point frames, 512-sample hop; ISC licence; https://librosa.org).
 */

package com.metrolist.shared.playback.automix.analysis

/** Geometry shared by every analysis stage. Changing any value changes results: bump `ANALYZER_VERSION`. */
internal object AnalysisParams {
    const val SAMPLE_RATE = 22_050
    const val FRAME_SIZE = 2048
    const val HOP = 512
    const val MEL_BANDS = 64

    /** Frames per second of the onset envelope. */
    const val FRAME_RATE = SAMPLE_RATE.toDouble() / HOP

    /** Upper edge of the "low band" used for kick and bass detection. */
    const val LOW_BAND_HZ = 150.0

    /** Samples per block of the fine attack envelope. */
    const val ATTACK_BLOCK = 64
}

/** A float array that grows by doubling; the analysis stages append one value per frame without reallocating. */
internal class GrowableFloats(
    initialCapacity: Int,
) {
    var data = FloatArray(maxOf(16, initialCapacity))
        private set
    var size = 0
        private set

    fun add(value: Float) {
        if (size == data.size) data = data.copyOf(data.size * 2)
        data[size++] = value
    }

    operator fun get(index: Int): Float = data[index]
}
