/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Decode-ahead for Automix analysis (task A5).
 */

package com.metrolist.android.playback.automix

import android.os.Process
import com.metrolist.shared.playback.automix.MonoPcmSource
import java.io.IOException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Runs [delegate] on its own thread, a few blocks ahead of the reader, so decoding and analysis overlap and the wall
 * time is the slower of the two rather than their sum. Memory is bounded by [CAPACITY] blocks of [BLOCK] samples
 * (about 0.5 MB). The thread runs at [priority], as the analysis thread does.
 *
 * A failure in the decoder (including an abort) is rethrown from the next [read]. [close] stops the thread; the thread closes
 * the delegate itself.
 */
internal class PrefetchingPcmSource(
    private val delegate: AnalysisPcmSource,
    private val priority: Int,
) : MonoPcmSource,
    AutoCloseable {
    private class Block(
        val samples: FloatArray,
        val count: Int,
        val error: Throwable? = null,
    )

    private val queue = ArrayBlockingQueue<Block>(CAPACITY)
    private var current: Block? = null
    private var position = 0
    private var finished = false

    @Volatile
    private var stopped = false

    /** Time the reader spent waiting for the decoder, in nanoseconds. */
    var waitNanos: Long = 0L
        private set

    override val sampleRate: Int = delegate.sampleRate

    private val thread =
        Thread(
            {
                Process.setThreadPriority(priority)
                produce()
            },
            "automix-decode",
        ).apply {
            isDaemon = true
            start()
        }

    private fun produce() {
        try {
            while (!stopped) {
                val samples = FloatArray(BLOCK)
                val n = delegate.read(samples, 0, BLOCK)
                if (!put(Block(samples, maxOf(n, 0)))) return
                if (n < 0) return
            }
        } catch (e: Throwable) {
            put(Block(EMPTY, 0, e))
        } finally {
            // The thread that reads the codec is the one that releases it: a release from another thread while a native
            // call is still inside the codec or extractor is a use-after-release.
            runCatching { delegate.close() }
        }
    }

    private fun put(block: Block): Boolean {
        while (!stopped) {
            if (queue.offer(block, 50, TimeUnit.MILLISECONDS)) return true
        }
        return false
    }

    override fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length <= 0) return 0
        var filled = 0
        while (filled < length) {
            var block = current
            if (block == null || position >= block.count) {
                if (finished) break
                val start = System.nanoTime()
                block = queue.take()
                waitNanos += System.nanoTime() - start
                block.error?.let { throw IOException("Decoder failed", it) }
                if (block.count == 0) {
                    finished = true
                    break
                }
                current = block
                position = 0
            }
            val n = minOf(length - filled, block.count - position)
            block.samples.copyInto(buffer, offset + filled, position, position + n)
            position += n
            filled += n
        }
        return if (filled == 0) -1 else filled
    }

    /**
     * Stops the decode thread. Aborts the delegate so a blocked read fails, then waits a little; the decode thread itself
     * closes the delegate when it leaves its loop, so a stalled codec is released by its own thread, late, never by this one.
     */
    override fun close() {
        stopped = true
        runCatching { delegate.abort() }
        thread.interrupt()
        runCatching { thread.join(JOIN_MS) }
    }

    private companion object {
        const val BLOCK = 16_384
        const val CAPACITY = 8
        const val JOIN_MS = 2_000L
        val EMPTY = FloatArray(0)
    }
}
