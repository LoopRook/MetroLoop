package com.metrolist.shared.playback.automix.dsp

import com.metrolist.shared.playback.automix.Signals
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class StftTest {
    private fun run(
        x: FloatArray,
        chunk: Int,
        frameSize: Int = 2048,
        hop: Int = 512,
    ): List<FloatArray> {
        val frames = ArrayList<FloatArray>()
        val stft = StftProcessor(frameSize, hop) { _, power -> frames += power.copyOf() }
        var pos = 0
        while (pos < x.size) {
            val n = minOf(chunk, x.size - pos)
            stft.push(x, pos, n)
            pos += n
        }
        stft.finish()
        return frames
    }

    @Test
    fun frameCountIsOnePlusLengthOverHop() {
        for (length in intArrayOf(0, 1, 511, 512, 1000, 22_050, 44_100)) {
            val frames = run(FloatArray(length), 4096)
            assertEquals(1 + length / 512, frames.size, "length $length")
        }
    }

    @Test
    fun framesAreCentredOnTheirTime() {
        // An impulse at sample 5120 = frame 10 * hop. The frame centred on it has the most energy.
        val x = FloatArray(10_000).also { it[5120] = 1f }
        val frames = run(x, 1000)
        val energy = frames.map { f -> f.sum() }
        assertEquals(10, energy.indices.maxByOrNull { energy[it] })
    }

    @Test
    fun toneShowsUpInTheRightBin() {
        val sampleRate = 22_050
        val x = Signals.sine(sampleRate, 1.0, 1_000.0)
        val frames = run(x, 777)
        val middle = frames[frames.size / 2]
        val peak = middle.indices.maxByOrNull { middle[it] }!!
        assertEquals(1_000.0 / sampleRate * 2048, peak.toDouble(), 1.0)
    }

    @Test
    fun chunkSizeDoesNotChangeTheFrames() {
        val x = Signals.noise(22_050, 2.0)
        val whole = run(x, x.size)
        for (chunk in intArrayOf(1, 7, 512, 3333)) {
            val parts = run(x, chunk)
            assertEquals(whole.size, parts.size)
            for (i in whole.indices) assertContentEquals(whole[i], parts[i], "chunk $chunk frame $i")
        }
    }
}
