/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Decoder half of Automix analysis (task A5).
 */

package com.metrolist.android.playback.automix

import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import com.metrolist.shared.playback.SeekableMediaSource
import java.io.IOException
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Streams one audio track through the platform decoder (aac in m4a, mp3, and opus when libopus is missing) as mono float PCM at the
 * decoder's native rate, the form [com.metrolist.shared.playback.automix.TrackAnalyzer] reads.
 *
 * Nothing is resampled here. Memory stays at one decoder output buffer plus a few kilobytes: input is fed
 * only when the decoder asks for it, and output is converted block by block as [read] consumes it.
 * `read` blocks on the codec, so call it from a background thread. A source is single-use.
 *
 * [abort] may be called from any thread. It closes the underlying data source so that a read blocked on
 * the network fails promptly; the owner must still call [close] from the reading thread.
 */
internal class MediaCodecPcmSource private constructor(
    private val extractor: MediaExtractor,
    private val codec: MediaCodec,
    private val dataSource: AutoCloseable?,
    /** Duration the container reports, or 0 when it does not say. */
    override val containerDurationMs: Long,
    override val mime: String,
) : AnalysisPcmSource {
    private val codecName: String = codec.name
    private val info = MediaCodec.BufferInfo()

    /** The decoder's own channel count; the source always delivers mono ([MonoPcmSource.channels] stays 1). */
    private var codecChannels = 1
    private var float = false
    private var inputDone = false
    private var outputDone = false
    private var closed = false

    @Volatile
    private var aborted = false

    private var pending = FloatArray(INITIAL_PENDING)
    private var pendingPos = 0
    private var pendingEnd = 0
    private var shorts = ShortArray(0)
    private var codecRate = 0
    private var resamplePos = 0.0
    private var resamplePrev = 0f
    private var resampled = FloatArray(0)

    override var sampleRate: Int = 0
        private set

    /** Wall time spent inside the codec and extractor (everything except the caller's own work), in nanoseconds. */
    override var decodeNanos: Long = 0L
        private set

    /** The part of [decodeNanos] spent before the first sample was available. */
    override var primeNanos: Long = 0L
        private set

    private var feedNanos = 0L
    private var dequeueNanos = 0L
    private var convertNanos = 0L
    private var inputs = 0
    private var outputs = 0
    private var idle = 0

    /** Where the decode time went, for the log: codec name, access units, and the split between feeding, waiting and converting. */
    override fun stats(): String =
        "codec=$codecName inputs=$inputs outputs=$outputs idle=$idle feedMs=${feedNanos / 1_000_000} " +
            "dequeueMs=${dequeueNanos / 1_000_000} convertMs=${convertNanos / 1_000_000}"

    /** PCM frames delivered so far, at the native rate. */
    override var framesRead: Long = 0L
        private set

    /** Decodes until the output format is known, because HE-AAC and similar can differ from the container's header. */
    private fun prime() {
        val start = System.nanoTime()
        try {
            while (sampleRate == 0) {
                if (!pump()) throw IOException("Decoder produced no audio")
            }
        } finally {
            primeNanos = System.nanoTime() - start
            decodeNanos += primeNanos
        }
    }

    override fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int {
        if (length <= 0) return 0
        val start = System.nanoTime()
        try {
            // Fill the whole request: the analyser's per-call work is small but not free, and codec buffers hold one frame.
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

    /** Feeds the codec and converts one output buffer into [pending]. Returns false once the stream has ended and drained. */
    private fun pump(): Boolean {
        if (aborted) throw IOException("Analysis source aborted")
        pendingPos = 0
        pendingEnd = 0
        var idleRounds = 0
        while (pendingEnd == 0) {
            if (outputDone) return false
            // Keep every input buffer full: one frame per round trip would leave the codec idle between binder calls.
            val fed = System.nanoTime()
            while (!inputDone && feed()) {
                // queued one access unit; try the next
            }
            val fedEnd = System.nanoTime()
            feedNanos += fedEnd - fed
            val index = codec.dequeueOutputBuffer(info, DEQUEUE_TIMEOUT_US)
            dequeueNanos += System.nanoTime() - fedEnd
            when {
                index >= 0 -> {
                    val convertStart = System.nanoTime()
                    outputs++
                    try {
                        if (info.size > 0) convert(index)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    } finally {
                        codec.releaseOutputBuffer(index, false)
                    }
                    convertNanos += System.nanoTime() - convertStart
                    idleRounds = 0
                }

                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    readOutputFormat(codec.outputFormat)
                }

                index == INFO_OUTPUT_BUFFERS_CHANGED -> {
                    // Only meaningful for the deprecated buffer arrays; counted as idle so a codec that repeats it cannot spin forever.
                    if (++idleRounds > MAX_IDLE_ROUNDS) throw IOException("Decoder stalled")
                }

                index == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (aborted) throw IOException("Analysis source aborted")
                    // A healthy codec answers well inside this; a stuck one must not hang the worker.
                    idle++
                    if (++idleRounds > MAX_IDLE_ROUNDS) throw IOException("Decoder stalled")
                }
            }
        }
        return true
    }

    /** Queues one access unit if the codec has a free input buffer. Returns false when it has none or the input has ended. */
    private fun feed(): Boolean {
        val index = codec.dequeueInputBuffer(0L)
        if (index < 0) return false
        val input = checkNotNull(codec.getInputBuffer(index))
        val size = extractor.readSampleData(input, 0)
        if (size < 0) {
            codec.queueInputBuffer(index, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
            return false
        }
        codec.queueInputBuffer(index, 0, size, extractor.sampleTime.coerceAtLeast(0L), 0)
        extractor.advance()
        inputs++
        return true
    }

    private fun readOutputFormat(format: MediaFormat) {
        val rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val count = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        // The rate the analyser was told stays; a codec that changes rate later (some HE-AAC streams) is resampled to it.
        if (sampleRate == 0) sampleRate = rate
        codecRate = rate
        codecChannels = count.coerceAtLeast(1)
        val encoding = if (format.containsKey(KEY_PCM_ENCODING)) format.getInteger(KEY_PCM_ENCODING) else ENCODING_PCM_16BIT
        float = encoding == ENCODING_PCM_FLOAT
        if (!float && encoding != ENCODING_PCM_16BIT) throw IOException("Unsupported PCM encoding $encoding")
    }

    private fun convert(index: Int) {
        // Some codecs deliver data before announcing a format; the input format is then the best information.
        if (sampleRate == 0) readOutputFormat(codec.outputFormat)
        val out = checkNotNull(codec.getOutputBuffer(index))
        out.position(info.offset)
        out.limit(info.offset + info.size)
        out.order(ByteOrder.nativeOrder())
        val frames = info.size / ((if (float) 4 else 2) * codecChannels)
        if (frames <= 0) return
        if (pending.size < frames) pending = FloatArray(frames)
        val samples = frames * codecChannels
        if (float) {
            val floats = out.asFloatBuffer()
            for (frame in 0 until frames) {
                var sum = 0f
                for (c in 0 until codecChannels) sum += floats.get()
                pending[frame] = sum / codecChannels
            }
        } else {
            if (shorts.size < samples) shorts = ShortArray(samples)
            out.asShortBuffer().get(shorts, 0, samples)
            val scale = 1f / (32768f * codecChannels)
            if (codecChannels == 1) {
                for (frame in 0 until frames) pending[frame] = shorts[frame] * scale
            } else if (codecChannels == 2) {
                for (frame in 0 until frames) pending[frame] = (shorts[2 * frame] + shorts[2 * frame + 1]) * scale
            } else {
                var at = 0
                for (frame in 0 until frames) {
                    var sum = 0
                    for (c in 0 until codecChannels) sum += shorts[at++]
                    pending[frame] = sum * scale
                }
            }
        }
        if (codecRate != sampleRate) {
            resampleToNativeRate(frames)
        } else {
            pendingEnd = frames
        }
    }

    /**
     * Linear-interpolating conversion of the first [frames] samples of [pending] from [codecRate] to [sampleRate], for a codec
     * whose output rate changed mid-stream. Keeps its phase between blocks so there is no seam.
     */
    private fun resampleToNativeRate(frames: Int) {
        val step = codecRate.toDouble() / sampleRate
        val capacity = (frames / step).toInt() + 2
        if (resampled.size < capacity) resampled = FloatArray(capacity)
        var position = resamplePos
        var produced = 0
        while (true) {
            val i = floor(position).toInt()
            if (i + 1 >= frames) break
            val frac = (position - i).toFloat()
            val a = if (i < 0) resamplePrev else pending[i]
            resampled[produced++] = a + (pending[i + 1] - a) * frac
            position += step
        }
        resamplePos = position - frames
        resamplePrev = pending[frames - 1]
        if (pending.size < produced) pending = FloatArray(produced)
        resampled.copyInto(pending, 0, 0, produced)
        pendingEnd = produced
    }

    /** Safe from any thread: makes a read that is blocked on the data source fail, and later reads throw. */
    override fun abort() {
        aborted = true
        runCatching { dataSource?.close() }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { codec.stop() }
        runCatching { codec.release() }
        runCatching { extractor.release() }
        runCatching { dataSource?.close() }
    }

    companion object {
        private const val DEQUEUE_TIMEOUT_US = 5_000L
        private const val MAX_IDLE_ROUNDS = 3_000
        private const val INITIAL_PENDING = 8_192
        private const val KEY_PCM_ENCODING = "pcm-encoding"
        private const val ENCODING_PCM_16BIT = 2
        private const val ENCODING_PCM_FLOAT = 4
        private const val INFO_OUTPUT_BUFFERS_CHANGED = -3

        /** Wraps [extractor] (already positioned on [format]'s track) in a platform decoder. Releases everything on failure. */
        fun create(
            extractor: MediaExtractor,
            format: MediaFormat,
            mime: String,
            dataSource: AutoCloseable?,
            durationMs: Long,
        ): MediaCodecPcmSource {
            var codec: MediaCodec? = null
            try {
                val created = MediaCodec.createDecoderByType(mime)
                codec = created
                created.configure(format, null, null, 0)
                created.start()
                return MediaCodecPcmSource(extractor, created, dataSource, durationMs, mime).also { source ->
                    try {
                        source.prime()
                    } catch (e: Throwable) {
                        source.close()
                        throw e
                    }
                }
            } catch (e: Throwable) {
                if (codec != null) {
                    runCatching { codec.release() }
                }
                runCatching { extractor.release() }
                runCatching { dataSource?.close() }
                throw e
            }
        }
    }
}

/** A [MediaDataSource] over the byte source that playback itself uses, so network access, ranges and headers behave identically. */
class ExtractorMediaDataSource(
    private val source: SeekableMediaSource,
    private val size: Long,
) : MediaDataSource() {
    @Volatile
    private var closed = false

    override fun readAt(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        size: Int,
    ): Int {
        if (closed) throw IOException("Closed")
        if (size == 0) return 0
        if (position >= this.size) return -1
        return source.readAtMediaPosition(position, buffer, offset, size)
    }

    override fun getSize(): Long = size

    override fun close() {
        if (closed) return
        closed = true
        source.close()
    }
}
