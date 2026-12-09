/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Fixed analysis geometry, following the front end described in the
 * librosa documentation (22,050 Hz, 2048-point frames, 512-sample hop; ISC licence; https://librosa.org).
 */

package com.metrolist.shared.playback.automix.analysis

/**
 * Geometry shared by every analysis stage. Changing any value changes results: bump `ANALYZER_VERSION`.
 *
 * The analysis runs at 22,050 Hz for the common 44.1 kHz sources, as the plan says. Other rates are only halved
 * (by cheap half-band stages) until they are at most [MAX_ANALYSIS_RATE]: 48 kHz opus becomes 24 kHz, not 22,050 Hz,
 * which saves the expensive 147/320 polyphase conversion. Every stage therefore takes its sample rate as a
 * parameter; frames are 512 samples apart at any rate, so a frame lasts 21 to 23 ms.
 */
internal object AnalysisParams {
    const val NOMINAL_RATE = 22_050
    const val MAX_ANALYSIS_RATE = 24_000
    const val FRAME_SIZE = 2048
    const val HOP = 512
    const val MEL_BANDS = 64

    /** Frames per second of the onset envelope at [sampleRate]. */
    fun frameRate(sampleRate: Int): Double = sampleRate.toDouble() / HOP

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
