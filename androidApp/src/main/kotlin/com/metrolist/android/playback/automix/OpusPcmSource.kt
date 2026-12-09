/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. In-process Opus decoding for Automix analysis (task A5).
 */

package com.metrolist.android.playback.automix

import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.media3.common.C
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.decoder.SimpleDecoderOutputBuffer
import androidx.media3.decoder.opus.OpusDecoder
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.LockSupport

/**
 * Opus (ogg or webm) through the vendored libopus decoder, which decodes in this process. The platform decoder needs a
 * service round trip for every 20 ms frame, which made a 4-minute track take 12 to 19 s on a Pixel 7 Pro.
 *
 * The container is still read by `MediaExtractor`. Output is float PCM at 48 kHz, downmixed to mono. Pre-skip and
 * end padding are applied by the decoder. A source is single-use and `read` blocks, like [MediaCodecPcmSource].
 */
internal class OpusPcmSource private constructor(
    private val extractor: MediaExtractor,
    private val decoder: OpusDecoder,
    private val dataSource: AutoCloseable?,
    override val containerDurationMs: Long,
) : AnalysisPcmSource {
    private val codecName: String = decoder.name
    private val sample = ByteBuffer.allocateDirect(MAX_PACKET)
    private var inputDone = false
    private var outputDone = false
    private var closed = false

    @Volatile
    private var aborted = false

    private var pending = FloatArray(INITIAL_PENDING)
    private var pendingPos = 0
    private var pendingEnd = 0
    private var inputs = 0
    private var outputs = 0
    private var idle = 0

    override val mime: String = MediaFormat.MIMETYPE_AUDIO_OPUS
    override val sampleRate: Int = SAMPLE_RATE
    override var decodeNanos: Long = 0L
        private set
    override var primeNanos: Long = 0L
        private set
    override var framesRead: Long = 0L
        private set

    override fun stats(): String = "codec=$codecName inputs=$inputs outputs=$outputs idle=$idle"

    override fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length <= 0) return 0
        val start = System.nanoTime()
        try {
            var filled = 0
            while (filled < length) {
                if (pendingPos == pendingEnd && !pump()) break
                val n = minOf(length - filled, pendingEnd - pendingPos)
                pending.copyInto(buffer, offset + filled, pendingPos, pendingPos + n)
                pendingPos += n
                filled += n
            }
            framesRead += filled
            return if (filled == 0) -1 else filled
        } finally {
            decodeNanos += System.nanoTime() - start
        }
    }

    /** Feeds the decoder and converts one output buffer into [pending]. Returns false once the stream has ended and drained. */
    private fun pump(): Boolean {
        pendingPos = 0
        pendingEnd = 0
        var waited = 0
        while (pendingEnd == 0) {
            if (aborted) throw IOException("Analysis source aborted")
            if (outputDone) return false
            while (!inputDone && feed()) {
                // queued one packet; try the next
            }
            val output = decoder.dequeueOutputBuffer()
            if (output != null) {
                waited = 0
                outputs++
                try {
                    if (output.isEndOfStream) outputDone = true
                    if (!output.shouldBeSkipped) convert(output)
                } finally {
                    output.release()
                }
            } else {
                idle++
                // The decoder thread answers in microseconds; a stall this long means it died.
                if (++waited > MAX_IDLE_ROUNDS) throw IOException("Opus decoder stalled")
                LockSupport.parkNanos(IDLE_PARK_NANOS)
            }
        }
        return true
    }

    /** Queues one packet if the decoder has a free input buffer. Returns false when it has none or the input has ended. */
    private fun feed(): Boolean {
        val input: DecoderInputBuffer = decoder.dequeueInputBuffer() ?: return false
        sample.clear()
        val size = extractor.readSampleData(sample, 0)
        if (size < 0) {
            input.clear()
            input.addFlag(C.BUFFER_FLAG_END_OF_STREAM)
            decoder.queueInputBuffer(input)
            inputDone = true
            return false
        }
        input.clear()
        input.timeUs = extractor.sampleTime.coerceAtLeast(0L)
        input.ensureSpaceForWrite(size)
        val target = checkNotNull(input.data)
        sample.position(0)
        sample.limit(size)
        target.put(sample)
        input.flip()
        decoder.queueInputBuffer(input)
        extractor.advance()
        inputs++
        return true
    }

    private fun convert(output: SimpleDecoderOutputBuffer) {
        val data = output.data ?: return
        data.order(ByteOrder.nativeOrder())
        val channels = decoder.channelCount
        val frames = data.remaining() / (4 * channels)
        if (frames <= 0) return
        if (pending.size < frames) pending = FloatArray(frames)
        val floats = data.asFloatBuffer()
        if (channels == 1) {
            floats.get(pending, 0, frames)
        } else if (channels == 2) {
            for (frame in 0 until frames) pending[frame] = (floats.get() + floats.get()) * 0.5f
        } else {
            val scale = 1f / channels
            for (frame in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) sum += floats.get()
                pending[frame] = sum * scale
            }
        }
        pendingEnd = frames
    }

    override fun abort() {
        aborted = true
        runCatching { dataSource?.close() }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { decoder.release() }
        runCatching { extractor.release() }
        runCatching { dataSource?.close() }
    }

    companion object {
        private const val SAMPLE_RATE = 48_000
        private const val NUM_BUFFERS = 4
        private const val INPUT_SIZE = 5_760
        private const val MAX_PACKET = 64 * 1024
        private const val INITIAL_PENDING = 4_096
        private const val IDLE_PARK_NANOS = 100_000L
        private const val MAX_IDLE_ROUNDS = 200_000

        /** Starts libopus from the track's codec data. Releases everything on failure. */
        fun create(
            extractor: MediaExtractor,
            format: MediaFormat,
            dataSource: AutoCloseable?,
            durationMs: Long,
        ): OpusPcmSource {
            var decoder: OpusDecoder? = null
            try {
                val header = format.bytes("csd-0") ?: throw IOException("Opus track without a header")
                val delay = format.bytes("csd-1")
                val preRoll = format.bytes("csd-2")
                // Media3 takes the header alone, or the header plus codec delay and seek pre-roll as 8-byte values.
                val initData = if (delay?.size == 8 && preRoll?.size == 8) listOf(header, delay, preRoll) else listOf(header)
                val created = OpusDecoder(NUM_BUFFERS, NUM_BUFFERS, INPUT_SIZE, initData, null, true)
                decoder = created
                return OpusPcmSource(extractor, created, dataSource, durationMs).also { it.prime() }
            } catch (e: Throwable) {
                runCatching { decoder?.release() }
                runCatching { extractor.release() }
                runCatching { dataSource?.close() }
                throw e
            }
        }

        private fun MediaFormat.bytes(key: String): ByteArray? {
            val buffer = getByteBuffer(key) ?: return null
            return ByteArray(buffer.remaining()).also { buffer.duplicate().get(it) }
        }
    }

    /** Decodes until the first samples exist, so a broken stream fails when opened rather than half way through. */
    private fun prime() {
        val start = System.nanoTime()
        try {
            if (!pump()) throw IOException("Decoder produced no audio")
        } finally {
            primeNanos = System.nanoTime() - start
            decodeNanos += primeNanos
        }
    }
}
