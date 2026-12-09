/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Automix phase B, the planner side of tempo matching: it takes the phase A plan of an
 * analysed mix and, for a pair that can be beat matched, puts the window on whole beats (start on a beat of the outgoing
 * track, cue on a beat of the incoming one), attaches the incoming rate, and may stretch the blend to 8 or 16 bars when both
 * tracks have a long steady outro and intro. Any pair that cannot be matched keeps its phase A plan untouched. Original code.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt
import com.metrolist.shared.playback.automix.PlannerConstants as C

internal object MatchedMixPlanner {
    const val REASON_BEATMATCHED = "automix-beatmatched"
    const val REASON_BEATMATCHED_LONG = "automix-beatmatched-long"
    private const val REASON_ALIGNMENT = "alignment"

    /** The last beat of a grid can sit a hair more than one period before the planned end (rounding of the beat times). */
    private const val END_SLACK_MS = 5.0

    /**
     * Annotates [plan] (the phase A plan of an analysed mix of [out] into [inc]) with the tempo decision, and rebuilds it on
     * beats when the pair is matched. A timed plan only gets a note saying why it was not matched; gapless and blocked plans come
     * back unchanged.
     */
    fun apply(
        plan: AutomixPlan,
        out: TrackAnalysis,
        inc: TrackAnalysis,
        duration: Long,
        nextDuration: Long,
        position: Long,
        perBar: Int? = null,
    ): AutomixPlan {
        if (plan.blocked || plan.isGapless) return plan
        // A timed fade (low confidence, a window the analysis could not make) has nothing to match: say so in the log, with
        // the tempo check's own reason.
        if (plan.style != PlanStyle.MIX) {
            val tempo = TempoMatcher.decide(out, inc)
            val note =
                MixMatch(
                    tier = MatchTier.PLAIN_CROSSFADE,
                    outgoingBpm = tempo.outgoingBpm,
                    incomingBpm = tempo.incomingBpm,
                    reason = TempoMatcher.REASON_PHASE_A_PLAN,
                    detail = "planner chose ${plan.style} (${plan.reason}); tempo check: ${tempo.detail}",
                )
            return plan.copy(match = note)
        }
        val decision = TempoMatcher.decide(out, inc)
        val outBeats = out.beatTimesMs()
        val beatMs = out.beats?.intervalMs?.toDouble() ?: 0.0
        val base =
            MixMatch(
                tier = decision.tier,
                outgoingBpm = decision.outgoingBpm,
                incomingBpm = decision.incomingBpm,
                octave = decision.octave,
                beatMs = beatMs,
                reason = decision.reason,
                detail = decision.detail,
            )
        if (decision.tier != MatchTier.BEATMATCHED || outBeats.size < 2 || beatMs <= 0.0) return plan.copy(match = base)
        val matched = rebuild(plan, out, inc, decision, base, duration, nextDuration, position, barBeats(perBar))
        return matched
            ?: plan.copy(
                match =
                    base.copy(
                        tier = MatchTier.DJ_ASSISTED,
                        reason = REASON_ALIGNMENT,
                        detail = "beats do not line up with the planned window (${decision.detail})",
                    ),
            )
    }

    /** Beats in a bar: the track's reported metre when sane, else four. */
    private fun barBeats(perBar: Int?): Int = perBar?.takeIf { it in C.MIN_BEATS_PER_BAR..C.MAX_BEATS_PER_BAR } ?: C.BEATS_PER_BAR

    private fun rebuild(
        plan: AutomixPlan,
        out: TrackAnalysis,
        inc: TrackAnalysis,
        decision: TempoDecision,
        base: MixMatch,
        duration: Long,
        nextDuration: Long,
        position: Long,
        barBeats: Int,
    ): AutomixPlan? {
        val outBeats = out.beatTimesMs()
        val incBeats = inc.beatTimesMs()
        val period = base.beatMs
        val rate = decision.rate.toDouble()
        val contentEnd = out.contentEndMs.toLong().takeIf { it in 1..duration } ?: duration
        val latest = AutomixPlanner.incomingSkipLimit(nextDuration, inc)

        // The window end moves to the nearest beat of the outgoing track that is not after the planned end (so never past the
        // end of the track), by about one beat at most.
        var endIndex = nearestIndex(outBeats, plan.transitionEndMs)
        if (outBeats[endIndex] > min(plan.transitionEndMs, duration) && endIndex > 0) endIndex--
        if (abs(outBeats[endIndex] - plan.transitionEndMs) > period + END_SLACK_MS || outBeats[endIndex] > duration) return null
        val originalBeats = max(1, ((plan.transitionEndMs - plan.transitionStartMs) / period).roundToLong().toInt())

        val barsTrusted = out.downbeatConfidence >= C.MIN_DOWNBEAT_CONFIDENCE && inc.downbeatConfidence >= C.MIN_DOWNBEAT_CONFIDENCE
        val outDownbeats = if (barsTrusted) out.downbeatTimesMs().toHashSet() else emptySet()

        // The cue lands on a beat of the incoming track, on a bar start when the bars are trusted and one is within a beat.
        val incPeriod = inc.beats?.intervalMs?.toDouble() ?: return null
        val cue = cueOnBeat(inc, incBeats, plan.incomingCueMs, latest, incPeriod, barsTrusted)

        var count = originalBeats
        var bars = 0
        var longBlend = false
        val shortEndIndex = endIndex
        val longPlan = longBlendBars(out, inc, outBeats, endIndex, cue, rate, period, nextDuration, contentEnd, barBeats, barsTrusted)
        if (longPlan.beats != 0) {
            val long = longPlan.beats
            // Earlier ends only (up to three beats), so the long blend can start on a bar.
            val candidates = (endIndex downTo max(long, endIndex - 3)).filter { it - long >= 0 }
            val bar = candidates.firstOrNull { !barsTrusted || outBeats[it - long] in outDownbeats } ?: candidates.firstOrNull()
            if (bar != null) {
                endIndex = bar
                count = long
                bars = longPlan.bars
                longBlend = true
            }
        }

        // B3: an ordinary matched blend is at least 16 beats (see C.MATCHED_MIN_BEATS), when the tracks and the 40% rule allow it.
        fun matchedLength(): Int {
            val wanted = min(C.MATCHED_MIN_BEATS, floor(C.MATCHED_MAX_MS / period).toInt())
            val share = C.MAX_FADE_TRACK_FRACTION * min(outBeats[shortEndIndex].toDouble(), nextDuration.toDouble())
            return if (wanted > originalBeats && wanted * period <= share && shortEndIndex - wanted >= 0) wanted else originalBeats
        }

        // A long blend that does not fit falls back to the ordinary length instead of giving the match up.
        fun backToNormalLength() {
            endIndex = shortEndIndex
            count = matchedLength()
            bars = 0
            longBlend = false
        }
        if (!longBlend) count = matchedLength()
        if (longBlend && endIndex - count < 0) backToNormalLength()
        if (endIndex - count < 0) return null

        // The window may not open earlier than max(fade + 4 s, 18 s) before the end of the music.
        fun opensTooEarly(n: Int) = outBeats[endIndex - n] < contentEnd - max(n * period + C.LEAD_EXTRA_MS, C.MIN_LEAD_MS.toDouble())
        while (count > 1 && endIndex - count >= 0 && opensTooEarly(count)) {
            if (longBlend) {
                backToNormalLength()
                continue
            }
            count--
        }
        if (endIndex - count < 0) return null
        val startMs = outBeats[endIndex - count].toLong()
        val endMs = outBeats[endIndex].toLong()
        val fadeMs = endMs - startMs
        if (startMs < 0L || fadeMs < C.MIN_VALID_WINDOW_MS) return null
        // An ordinary blend may not come out shorter than phase A's. A long phase A blend (B2) may: snapping the end to a beat can
        // leave the end more than 4 s before the content end, and the lead rule above then shortens the window; the match is kept
        // as long as what is left is still an ordinary blend (4 bars).
        val phaseALong = plan.fadeDurationMs > C.BLEND_SHORT_BARS * barBeats * period + period
        val shortest = if (phaseALong) C.BLEND_SHORT_BARS * barBeats * period - period else plan.fadeDurationMs - period - 1.0
        if (!longBlend && fadeMs < shortest) return null

        val shouldStart = position > min(C.MIN_START_POSITION_MS, startMs) && position >= startMs && position < endMs
        return plan.copy(
            shouldStart = shouldStart,
            transitionStartMs = startMs,
            transitionEndMs = endMs,
            incomingCueMs = cue,
            fadeDurationMs = fadeMs,
            reason = if (longBlend) REASON_BEATMATCHED_LONG else REASON_BEATMATCHED,
            match =
                base.copy(
                    incomingRate = decision.rate,
                    outgoingRate = decision.outgoingRate,
                    longBlendBars = bars,
                    blendBeats = count,
                    reason = decision.reason,
                    beatMs = period,
                ),
        )
    }

    /**
     * 16 bars when both tracks carry a long, steady stretch for it (the outgoing outro covers the whole blend and the incoming
     * intro covers everything the incoming track plays during it, both stretches steady), 8 bars when one of them does (B3: the
     * B2 test found no pair with both). The keys must not clash
     * (Camelot, see [KeyCompat]), and the blend fits the limits (32 s, 40% of either track). Else 0, and the phase A length
     * stays (which, since B2, is itself sized from the same edges).
     */
    private fun longBlendBars(
        out: TrackAnalysis,
        inc: TrackAnalysis,
        outBeats: IntArray,
        endIndex: Int,
        cueMs: Long,
        rate: Double,
        period: Double,
        nextDuration: Long,
        contentEnd: Long,
        barBeats: Int,
        barsTrusted: Boolean,
    ): LongBlend {
        // B3: one calm side is enough for 8 bars (a bare intro under a full outgoing song, or a full incoming song over an outro).
        val outroStart = out.outroStartMs?.toLong()
        val introEnd = inc.introEndMs?.toLong()
        if (outroStart == null && introEnd == null) return LongBlend.NONE
        // Keys are a weak hint (B2): an unknown or untrusted key never blocks, a clash on the Camelot wheel keeps the blend short.
        if (KeyCompat.verdict(out, inc) == KeyVerdict.CLASH) return LongBlend.NONE
        val endMs = outBeats[endIndex].toDouble()
        // The window may end before the content end by the ring-out that has no beat (see C.BEAT_ONLY_END_SNAP_MAX_MS).
        if (endMs < contentEnd - max(C.LEAD_EXTRA_MS, C.BEAT_ONLY_END_SNAP_MAX_MS)) return LongBlend.NONE
        val edge = C.LONG_BLEND_EDGE_BEATS * period
        // With trusted bars: 16 bars (both sides calm) or 8 bars (one). Without a trusted downbeat there are no bars to count and a
        // blend would open mid-phrase, so it is counted in beats instead (32, one calm side is enough); the lock keeps the beats.
        val lengths =
            if (barsTrusted) {
                listOf(
                    LongBlend(C.BLEND_LONGEST_BARS, C.BLEND_LONGEST_BARS * barBeats),
                    LongBlend(
                        C.BLEND_LONG_BARS,
                        C.BLEND_LONG_BARS * barBeats,
                    ),
                )
            } else {
                listOf(LongBlend(0, C.LONG_BLEND_UNTRUSTED_BEATS))
            }
        for (candidate in lengths) {
            val bars = candidate.bars
            val fade = candidate.beats * period
            if (fade > C.LONG_BLEND_MAX_MS) continue
            if (fade > C.MAX_FADE_TRACK_FRACTION * endMs || fade > C.MAX_FADE_TRACK_FRACTION * nextDuration) continue
            val outFrom = endMs - fade
            val incTo = cueMs + fade * rate
            val outCalm = outroStart != null && outroStart <= outFrom + edge && steady(out.energyCurve, outFrom, endMs)
            val incCalm = introEnd != null && introEnd >= incTo - edge && steady(inc.energyCurve, cueMs.toDouble(), incTo)
            // The longest blend needs both sides calm.
            if (if (bars == C.BLEND_LONGEST_BARS) outCalm && incCalm else outCalm || incCalm) return candidate
        }
        return LongBlend.NONE
    }

    /** A long blend: [beats] beats of the outgoing grid, [bars] of them counted in bars (0 when the downbeat is not trusted). */
    private class LongBlend(
        val bars: Int,
        val beats: Int,
    ) {
        companion object {
            val NONE = LongBlend(0, 0)
        }
    }

    /** True when the level over [fromMs, toMs) is steady: enough samples and a standard deviation within 30% of the mean. */
    internal fun steady(
        curve: EnergyCurve?,
        fromMs: Double,
        toMs: Double,
    ): Boolean {
        if (curve == null || curve.stepMs <= 0) return false
        val first = (fromMs / curve.stepMs).toInt().coerceAtLeast(0)
        val last = (toMs / curve.stepMs).toInt().coerceAtMost(curve.levels.size - 1)
        val n = last - first + 1
        if (n < C.LONG_BLEND_MIN_SAMPLES) return false
        var sum = 0.0
        for (i in first..last) sum += curve.levels[i]
        val mean = sum / n
        if (mean <= 0.0) return false
        var squares = 0.0
        for (i in first..last) squares += (curve.levels[i] - mean) * (curve.levels[i] - mean)
        return sqrt(squares / n) / mean <= C.LONG_BLEND_STEADY_CV
    }

    private fun cueOnBeat(
        inc: TrackAnalysis,
        beats: IntArray,
        wanted: Long,
        latest: Long,
        period: Double,
        barsTrusted: Boolean,
    ): Long {
        var index = nearestIndex(beats, wanted)
        if (barsTrusted) {
            val downbeats = inc.downbeatTimesMs()
            val near = downbeats.minByOrNull { abs(it - wanted) }
            if (near != null && abs(near - wanted) <= period) index = nearestIndex(beats, near.toLong())
        }
        var cue = beats[index].toLong()
        while (cue > latest && index > 0) {
            index--
            cue = beats[index].toLong()
        }
        return cue.coerceIn(0L, max(latest, 0L))
    }

    /** Index of the value nearest [target] in the ascending [times]. */
    internal fun nearestIndex(
        times: IntArray,
        target: Long,
    ): Int {
        var lo = 0
        var hi = times.size - 1
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] < target) lo = mid + 1 else hi = mid
        }
        return if (lo > 0 && abs(times[lo - 1] - target) <= abs(times[lo] - target)) lo - 1 else lo
    }
}
