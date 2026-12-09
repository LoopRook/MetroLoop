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
 * FFmpeg on desktop) downmixes and implements this; the analyser resamples as needed.
 */
interface MonoPcmSource {
    val sampleRate: Int

    /** Reads up to [length] samples into [buffer] at [offset]. Returns the count (at least 1), or -1 at the end. May block. */
    fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int
}

/** [MonoPcmSource] over samples already in memory. */
class FloatArrayPcmSource(
    private val samples: FloatArray,
    override val sampleRate: Int,
) : MonoPcmSource {
    private var position = 0

    override fun read(
        buffer: FloatArray,
        offset: Int,
        length: Int,
    ): Int {
        if (position >= samples.size) return -1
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
     */
    suspend fun analyze(
        trackId: String,
        pcm: MonoPcmSource,
        durationMs: Long,
    ): TrackAnalysis {
        val expectedSeconds = if (durationMs > 0) durationMs / 1000.0 else DEFAULT_EXPECTED_SECONDS
        val front = FrontEnd(pcm.sampleRate, expectedSeconds)
        val block = FloatArray(READ_BLOCK)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = pcm.read(block, 0, block.size)
            if (n <= 0) break
            front.push(block, n)
        }
        front.finish()
        currentCoroutineContext().ensureActive()
        val measuredMs = front.samples * 1000L / front.sampleRate
        return interpret(trackId, if (durationMs > 0) durationMs else measuredMs, front)
    }

    private fun interpret(
        trackId: String,
        durationMs: Long,
        front: FrontEnd,
    ): TrackAnalysis {
        val onset = front.onset
        val frames = onset.frameCount
        var analysis = TrackAnalysis(trackId = trackId, durationMs = durationMs)

        // Tempo, beats and bars.
        var beatTimes = DoubleArray(0)
        val tempo = TempoEstimator.estimate(onset.flux, frames, front.frameRate)
        if (tempo != null) {
            val beatFrames = BeatTracker.trackFrames(onset.flux, frames, tempo.bpm, front.frameRate)
            if (beatFrames.size >= MIN_BEATS) {
                val times = BeatTracker.refine(beatFrames, front.attack.energy, front.attack.blockCount, sampleRate = front.sampleRate)
                val track = BeatTracker.describe(times, beatFrames, onset.flux, frames)
                val confidence = BeatTracker.confidence(track, tempo.periodicity)
                // A steady grid gives a far better tempo than the 23 ms-resolution envelope can: use the fitted interval.
                val bpm = if (track.stability >= STEADY && track.intervalSec > 0.0) 60.0 / track.intervalSec else tempo.bpm
                val downbeats =
                    DownbeatPicker.pick(
                        times,
                        onset.lowFlux,
                        frames,
                        front.frameRate,
                        front.chroma.noveltyAtBeats(times, front.frameRate),
                    )
                beatTimes = times
                analysis =
                    analysis.copy(
                        bpm = bpm.toFloat(),
                        beatConfidence = confidence,
                        beats = BeatGrid.fromTimes(IntArray(times.size) { (times[it] * 1000.0).roundToInt() }),
                        downbeatPhase = downbeats.phase,
                        downbeatConfidence = downbeats.confidence,
                    )
            }
        }

        // Energy and structure.
        val fineCount = front.energy.blockCount
        val fineRms = EnergyCurves.rms(front.energy.meanSquare, fineCount)
        val lowBlocks = EnergyCurves.lowBandPerBlock(onset.lowMeanSquare, frames, fineCount, front.energy.blockSamples)
        val measuredSec = front.samples.toDouble() / front.sampleRate
        val gridTrusted = analysis.beatConfidence >= TRUSTED_GRID && beatTimes.isNotEmpty()
        val bars = if (gridTrusted) analysis.downbeatTimesMs().let { d -> DoubleArray(d.size) { d[it] / 1000.0 } } else DoubleArray(0)
        val structure = Structure.analyse(fineRms, fineCount, bars, measuredSec)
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
                val stage =
                    if (rate % 2 == 0) Resampler(rate, rate / 2, halfband = true) else Resampler(rate, AnalysisParams.NOMINAL_RATE)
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

    private companion object {
        const val READ_BLOCK = 8192
        const val DEFAULT_EXPECTED_SECONDS = 240.0
        const val MIN_BEATS = 8

        // Share of beats within 15% of a beat of the fitted grid above which the grid interval is trusted over the envelope estimate.
        const val STEADY = 0.8

        // Beat confidence from which the beat grid defines the bars used for structure; below it two-second bars are assumed.
        const val TRUSTED_GRID = 0.3
    }
}
