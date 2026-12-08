package com.metrolist.shared.playback.automix

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/** The energy-shaped track and its ground truth, all in seconds. */
internal class StructureFixture(
    val samples: FloatArray,
    val sampleRate: Int,
    val introEndSec: Double,
    val outroStartSec: Double,
    val contentEndSec: Double,
    val barSec: Double,
)

internal object StructureFixtures {
    /**
     * 16 quiet bars, 32 loud bars, 16 quiet bars, then 3 s of digital silence, at 120 BPM (2 s per bar), the first
     * beat at 0.23 s. Clicks and a sustained three-note pad both follow the section level.
     */
    fun energyShaped(sampleRate: Int = 22_050): StructureFixture {
        val offset = 0.23
        val barSec = 2.0
        val musicSeconds = 64 * barSec
        val clicks = Fixtures.clickTrack(120.0, seconds = offset + musicSeconds, sampleRate = sampleRate, offsetSec = offset)
        val musicEnd = ((offset + musicSeconds) * sampleRate).toInt()
        val out = FloatArray(musicEnd + 3 * sampleRate)
        for (i in 0 until musicEnd) {
            val t = i.toDouble() / sampleRate
            val bar = ((t - offset) / barSec).toInt()
            val loud = bar in 16..47
            val clickGain = if (loud) 1.0 else 0.3
            val padGain = if (loud) 0.20 else 0.04
            var pad = 0.0
            if (t >= offset) {
                for (f in doubleArrayOf(220.0, 277.18, 329.63)) pad += sin(2.0 * PI * f * t)
            }
            val click = if (i < clicks.samples.size) clicks.samples[i].toDouble() else 0.0
            out[i] = (click * clickGain + padGain * pad / 3.0).toFloat()
        }
        return StructureFixture(out, sampleRate, offset + 16 * barSec, offset + 48 * barSec, offset + musicSeconds, barSec)
    }

    private fun hz(midi: Int): Double = 440.0 * 2.0.pow((midi - 69) / 12.0)

    /** A looping chord progression: each chord is a list of MIDI notes sounded with five harmonics for [chordSeconds]. */
    fun progression(
        chords: List<IntArray>,
        seconds: Double,
        chordSeconds: Double = 1.5,
        sampleRate: Int = 22_050,
    ): FloatArray {
        val out = FloatArray((seconds * sampleRate).toInt())
        val chordLength = (chordSeconds * sampleRate).toInt()
        val fade = (0.03 * sampleRate).toInt()
        for (i in out.indices) {
            val chord = chords[(i / chordLength) % chords.size]
            val position = i % chordLength
            val envelope = minOf(1.0, position.toDouble() / fade, (chordLength - position).toDouble() / fade)
            var v = 0.0
            for (note in chord) {
                val f = hz(note)
                for (h in 1..5) v += sin(2.0 * PI * f * h * i / sampleRate) / h
            }
            out[i] = (0.12 * envelope * v).toFloat()
        }
        return out
    }

    /** A minor: Am, Dm, E, Am. */
    val aMinor = listOf(intArrayOf(57, 60, 64), intArrayOf(62, 65, 69), intArrayOf(52, 56, 59), intArrayOf(57, 60, 64))

    /** E-flat major: Eb, Ab, Bb, Eb. */
    val eFlatMajor = listOf(intArrayOf(63, 67, 70), intArrayOf(56, 60, 63), intArrayOf(58, 62, 65), intArrayOf(63, 67, 70))
}
