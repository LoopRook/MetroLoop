/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Entry point of the analysis core. The pipeline (reduce the rate to 22,050 or 24,000 Hz,
 * STFT, log-mel flux, tempo, dynamic-programming beats, downbeats, energy, structure, key) follows the method
 * documented for librosa (ISC licence; https://librosa.org) and the papers cited in each stage. Written fresh;
 * no Obsidian code is involved (Obsidian's own "analysis" is a hash of the track id).
 */

package com.metrolist.shared.playback.automix

import com.metrolist.shared.playback.automix.analysis.AnalysisParams
import com.metrolist.shared.playback.automix.analysis.AttackEnvelope
import com.metrolist.shared.playback.automix.analysis.BeatTracker
import com.metrolist.shared.playback.automix.analysis.ChromaExtractor
import com.metrolist.shared.playback.automix.analysis.DownbeatPicker
import com.metrolist.shared.playback.automix.analysis.EnergyCurves
import com.metrolist.shared.playback.automix.analysis.FineEnergy
import com.metrolist.shared.playback.automix.analysis.FrameWeights
import com.metrolist.shared.playback.automix.analysis.KeyDetector
import com.metrolist.shared.playback.automix.analysis.MixCandidates
import com.metrolist.shared.playback.automix.analysis.OnsetEnvelope
import com.metrolist.shared.playback.automix.analysis.Structure
import com.metrolist.shared.playback.automix.analysis.TempoEstimator
import com.metrolist.shared.playback.automix.dsp.PowerFrameSink
import com.metrolist.shared.playback.automix.dsp.Resampler
import com.metrolist.shared.playback.automix.dsp.StftProcessor
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.roundToInt

/**
 * Decoded audio for the analyser: mono float samples in -1..1 at [sampleRate]. A decoder (MediaCodec on Android,
 * FFmpeg on desktop) downmixes and implements this; the analyser resamples as needed. A source is read once, from the
 * start to the end: hand each analysis its own.
 */
interface MonoPcmSource {
    val sampleRate: Int

    /**
     * Channels in the samples [read] returns. The analyser accepts mono only: interleaved stereo would be analysed as
     * mono at twice the rate, with every time halved. Override it only to say so, and downmix first.
     */
    val channels: Int get() = 1

    /** Reads up to [length] samples into [buffer] at [offset]. Returns the count (at least 1), or -1 at the end. May block. */
    fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int
}

/**
 * [MonoPcmSource] over samples already in memory. It can be read once: a read after the end has been reported throws,
 * because a second analysis of a spent source would see no audio and produce an empty result.
 */
class FloatArrayPcmSource(
    private val samples: FloatArray,
    override val sampleRate: Int,
) : MonoPcmSource {
    private var position = 0
    private var endReported = false

    override fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int {
        check(!endReported) { "This PCM source was already read to its end; a source can be used for one analysis only" }
        if (position >= samples.size) {
            endReported = true
            return -1
        }
        val n = minOf(length, samples.size - position)
        samples.copyInto(buffer, offset, position, position + n)
        position += n
        return n
    }
}

/**
 * Analyses one track. The audio is streamed in blocks: only the onset envelopes, a coarse attack envelope and a
 * few per-frame features are kept (about 2 MB for a 4-minute track), never the full PCM. Cancellable: the
 * coroutine is checked between blocks, and a cancelled analysis leaves nothing behind.
 */
class TrackAnalyzer {
    /**
     * Reads [pcm] to its end and returns the analysis. [durationMs] is the duration the player reports; it is
     * stored for cache invalidation. Pass 0 to use the measured length.
     *
     * The result says whether the whole track was read: [TrackAnalysis.decodedDurationMs] is the decoded length and
     * [TrackAnalysis.complete] is false when nothing was decoded or the decode ended more than 5 s before
     * [durationMs]. Such an analysis is returned (so the caller can log it) but [AnalysisStore] will not keep it.
     * Non-finite samples (NaN, infinity) are treated as silence.
     *
     * @throws IllegalArgumentException when the source's sample rate is not positive
     * @throws IllegalStateException when the source has more than one channel, or has already been read to its end
     */
    suspend fun analyze(
        trackId: String,
        pcm: MonoPcmSource,
        durationMs: Long,
    ): TrackAnalysis {
        require(pcm.sampleRate > 0) { "The PCM source reports a sample rate of ${pcm.sampleRate} Hz" }
        check(pcm.channels == 1) { "The analyser takes mono audio; the source has ${pcm.channels} channels" }
        val expectedSeconds = capacityHintSeconds(durationMs)
        val front = FrontEnd(pcm.sampleRate, expectedSeconds)
        val block = FloatArray(READ_BLOCK)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = pcm.read(block, 0, block.size)
            if (n <= 0) break
            for (i in 0 until n) if (!block[i].isFinite()) block[i] = 0f
            front.push(block, n)
        }
        front.finish()
        currentCoroutineContext().ensureActive()
        val measuredMs = front.samples * 1000L / front.sampleRate
        val reportedMs = if (durationMs > 0) durationMs else measuredMs
        return interpret(trackId, reportedMs, measuredMs, front)
    }

    private suspend fun interpret(
        trackId: String,
        durationMs: Long,
        measuredMs: Long,
        front: FrontEnd,
    ): TrackAnalysis {
        val onset = front.onset
        val frames = onset.frameCount
        val complete = measuredMs > 0L && measuredMs >= durationMs - TrackAnalysis.DEFAULT_TOLERANCE_MS
        var analysis = TrackAnalysis(trackId = trackId, durationMs = durationMs, decodedDurationMs = measuredMs, complete = complete)
        currentCoroutineContext().ensureActive()

        // Loud frames count more than quiet ones when the tempo and the beats are looked for.
        val weights = FrameWeights.compute(onset.frameMeanSquare, frames, front.frameRate)
        val flux = weighted(onset.flux, frames, weights)
        val lowFlux = weighted(onset.lowFlux, frames, weights)

        // Tempo, beats and bars.
        var beatTimes = DoubleArray(0)
        val tempo = TempoEstimator.estimate(onset.flux, frames, front.frameRate, weights)
        currentCoroutineContext().ensureActive()
        if (tempo != null) {
            val trackedFrames = BeatTracker.trackFrames(flux, frames, tempo.bpm, front.frameRate)
            val trackedTimes =
                if (trackedFrames.isEmpty()) {
                    DoubleArray(0)
                } else {
                    BeatTracker.refine(trackedFrames, front.attack.energy, front.attack.blockCount, sampleRate = front.sampleRate)
                }
            // The tracker bridges silence with beats it invented; drop them, so that no beat or bar starts in a gap.
            val keptFrames = ArrayList<Int>()
            val keptTimes = ArrayList<Double>()
            for (i in trackedFrames.indices) {
                val weight = weights?.get(trackedFrames[i].coerceIn(0, frames - 1)) ?: 1f
                if (weight >= FrameWeights.SILENT) {
                    keptFrames += trackedFrames[i]
                    keptTimes += trackedTimes[i]
                }
            }
            val beatFrames = keptFrames.toIntArray()
            val times = keptTimes.toDoubleArray()
            if (beatFrames.size >= MIN_BEATS) {
                val track = BeatTracker.describe(times, beatFrames, flux, frames, lowFlux)
                // A steady grid gives a far better tempo than the 23 ms-resolution envelope can: use the fitted interval.
                val bpm = if (track.stability >= STEADY && track.intervalSec > 0.0) 60.0 / track.intervalSec else tempo.bpm
                // The bar phase is voted on the place of each beat on the grid, not on its index, so a beat the tracker missed
                // does not split the vote. The places are taken from the times as stored (milliseconds), the way
                // downbeatTimesMs() will see them.
                val timesMs = IntArray(times.size) { (times[it] * 1000.0).roundToInt() }
                val ordinals = BeatTracker.ordinals(DoubleArray(timesMs.size) { timesMs[it] / 1000.0 })
                val downbeats =
                    DownbeatPicker.pick(
                        times,
                        lowFlux,
                        frames,
                        front.frameRate,
                        front.chroma.noveltyAtBeats(times, front.frameRate),
                        flux,
                        ordinals,
                    )
                beatTimes = times
                analysis =
                    analysis.copy(
                        bpm = bpm.toFloat(),
                        beatConfidence = BeatTracker.confidence(track, tempo.periodicity),
                        confidenceParts = BeatTracker.parts(track, tempo.periodicity, downbeats.confidence),
                        beats = BeatGrid.fromTimes(timesMs),
                        downbeatPhase = downbeats.phase,
                        downbeatConfidence = downbeats.confidence,
                    )
            }
        }
        currentCoroutineContext().ensureActive()

        // Energy and structure.
        val fineCount = front.energy.blockCount
        val fineRms = EnergyCurves.rms(front.energy.meanSquare, fineCount)
        val lowBlocks = EnergyCurves.lowBandPerBlock(onset.lowMeanSquare, frames, fineCount, front.energy.blockSamples)
        val measuredSec = front.samples.toDouble() / front.sampleRate
        val downbeatsMs = analysis.downbeatTimesMs()
        // The bar length comes from the beats whenever they are a regular grid: beats that hold a steady tempo and bars that
        // are all the same length. Which beat opens the bar is a separate matter: when no beat of the bar clearly stands
        // out (a kick on every beat, 3/4 time) the phase is a guess, and only the things that depend on it (bar-line snapping,
        // candidate scores, phrase starts) are discounted, as the planner does with downbeatConfidence. The bars are never
        // replaced by an assumed two seconds when the beats say better.
        val regularGrid = beatTimes.isNotEmpty() && analysis.beatConfidence >= TRUSTED_GRID && barsAreEven(downbeatsMs)
        val phaseTrusted = regularGrid && analysis.downbeatConfidence >= TRUSTED_DOWNBEAT
        val bars = if (regularGrid) DoubleArray(downbeatsMs.size) { downbeatsMs[it] / 1000.0 } else DoubleArray(0)
        val structure = Structure.analyse(fineRms, fineCount, bars, measuredSec, phaseTrusted)
        val candidates = MixCandidates.build(structure)
        analysis =
            analysis.copy(
                audibleStartMs = structure.audibleStartMs,
                contentEndMs = structure.contentEndMs,
                introEndMs = structure.introEndMs,
                outroStartMs = structure.outroStartMs,
                phraseBoundariesMs = structure.phraseBoundariesMs,
                mixInCandidates = candidates.mixIn,
                mixOutCandidates = candidates.mixOut,
                energyCurve = if (fineCount > 0) EnergyCurves.curve(front.energy.meanSquare, fineCount) else null,
                lowEnergyCurve = if (fineCount > 0) EnergyCurves.curve(lowBlocks, fineCount) else null,
            )

        // Key.
        KeyDetector.detect(front.chroma.total())?.let { analysis = analysis.copy(key = it.key, keyConfidence = it.confidence) }
        return analysis
    }

    /**
     * Streams PCM through the rate-reduction stages and the STFT into the per-frame feature collectors. The stages halve
     * the rate with half-band filters until it is at most [AnalysisParams.MAX_ANALYSIS_RATE]; the rare rate that cannot be
     * halved evenly goes through one polyphase conversion to 22,050 Hz.
     */
    private class FrontEnd(
        sourceRate: Int,
        expectedSeconds: Double,
    ) {
        private val stages = ArrayList<Resampler>()
        private val buffers = ArrayList<FloatArray>()

        /** Rate the analysis runs at. */
        val sampleRate: Int
        val frameRate: Double
        val onset: OnsetEnvelope
        val attack: AttackEnvelope
        val energy: FineEnergy
        val chroma: ChromaExtractor
        private val stft: StftProcessor

        var samples = 0L
            private set

        init {
            var rate = sourceRate
            var capacity = READ_BLOCK
            while (rate > AnalysisParams.MAX_ANALYSIS_RATE) {
                // Halve while the result stays at or above 22,050 Hz; a rate that would fall below it (32 kHz) is converted
                // to 22,050 Hz in one step instead, so that no source loses the band up to 11 kHz.
                val half = rate / 2
                val stage =
                    if (rate % 2 == 0 && half >= AnalysisParams.NOMINAL_RATE) {
                        Resampler(rate, half, halfband = true)
                    } else {
                        Resampler(rate, AnalysisParams.NOMINAL_RATE)
                    }
                capacity = maxOf(stage.maxOutputLength(capacity), stage.maxFinishLength)
                stages += stage
                buffers += FloatArray(capacity)
                rate = stage.outRate
            }
            sampleRate = rate
            frameRate = AnalysisParams.frameRate(rate)
            val expectedFrames = (expectedSeconds * frameRate).toInt() + 8
            onset = OnsetEnvelope(expectedFrames, rate)
            attack = AttackEnvelope((expectedSeconds * rate).toInt() + 8)
            energy = FineEnergy(expectedSeconds, rate)
            chroma = ChromaExtractor(expectedFrames, rate)
            stft =
                StftProcessor(
                    AnalysisParams.FRAME_SIZE,
                    AnalysisParams.HOP,
                    PowerFrameSink { index, power ->
                        onset.onFrame(index, power)
                        chroma.onFrame(index, power)
                    },
                )
        }

        fun push(
            block: FloatArray,
            length: Int,
        ) = feed(0, block, length)

        fun finish() {
            for (stage in stages.indices) {
                val n = stages[stage].finish(buffers[stage], 0)
                feed(stage + 1, buffers[stage], n)
            }
            stft.finish()
            energy.finish()
        }

        private fun feed(
            stage: Int,
            data: FloatArray,
            length: Int,
        ) {
            if (stage == stages.size) {
                consume(data, length)
            } else {
                feed(stage + 1, buffers[stage], stages[stage].process(data, 0, length, buffers[stage], 0))
            }
        }

        private fun consume(
            data: FloatArray,
            length: Int,
        ) {
            if (length <= 0) return
            samples += length
            attack.push(data, 0, length)
            energy.push(data, 0, length)
            stft.push(data, 0, length)
        }
    }

    internal companion object {
        const val READ_BLOCK = 8192
        const val DEFAULT_EXPECTED_SECONDS = 240.0

        // Buffers are sized from the reported duration, but never for more than this: a corrupt or absurd duration must
        // not allocate hundreds of megabytes before one sample is read. The buffers grow if the track really is longer.
        const val MAX_CAPACITY_HINT_SECONDS = 30.0 * 60.0
        const val MIN_BEATS = 8

        /** Seconds of audio to size the buffers for. */
        fun capacityHintSeconds(durationMs: Long): Double =
            if (durationMs > 0) minOf(durationMs / 1000.0, MAX_CAPACITY_HINT_SECONDS) else DEFAULT_EXPECTED_SECONDS

        private fun weighted(
            values: FloatArray,
            count: Int,
            weights: FloatArray?,
        ): FloatArray = FloatArray(count) { if (weights == null) values[it] else values[it] * weights[it] }

        /** True when the bars are all about the same length: the middle half of the bar lengths is within 5% of the median. */
        private fun barsAreEven(downbeatsMs: IntArray): Boolean {
            if (downbeatsMs.size < 4) return false
            val gaps = IntArray(downbeatsMs.size - 1) { downbeatsMs[it + 1] - downbeatsMs[it] }.also { it.sort() }
            val median = gaps[gaps.size / 2].toDouble()
            if (median <= 0.0) return false
            val spread = (gaps[gaps.size * 3 / 4] - gaps[gaps.size / 4]) / median
            return spread <= MAX_BAR_SPREAD
        }

        // Share of beats within 15% of a beat of the fitted grid above which the grid interval is trusted over the envelope estimate.
        const val STEADY = 0.8

        // Beat confidence from which the beat grid defines the bars used for structure; below it two-second bars are assumed.
        const val TRUSTED_GRID = 0.15

        // Downbeat confidence from which the bar phase (which beat opens a bar) is believed.
        const val TRUSTED_DOWNBEAT = 0.2

        // Largest spread (inter-quartile range over median) of the bar lengths of an even grid.
        const val MAX_BAR_SPREAD = 0.05
    }
}
