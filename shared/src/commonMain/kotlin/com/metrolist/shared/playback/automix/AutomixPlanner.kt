/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The branch order, parameters and fallbacks follow the planner of Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009), as recorded in plans/piece3-automix.md section 1.3. Those parameters were
 * read from Obsidian's decompiled planner; this file re-implements the rules in fresh code and copies and transliterates
 * none of it. Where the decompilation was ambiguous, or Obsidian's rule needs data MetroLoop does not have yet (vocal
 * activity, tempo-matching), the rule is simplified or left out and the difference is listed in reports/automix-a6.md.
 * The analysis it plans on is measured from audio (Obsidian's is synthesised), so low-confidence handling is original.
 */

package com.metrolist.shared.playback.automix

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import com.metrolist.shared.playback.automix.PlannerConstants as C

/** What the planner needs to know about one queue item. [durationMs] is the player's duration, 0 when unknown. */
data class PlannerTrack(
    val id: String,
    val durationMs: Long,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
)

/** User settings the planner reads. */
data class PlannerSettings(
    /** Off means plain timed fades of [fallbackFadeSec] (4-30 s). */
    val dynamicAnalysis: Boolean = true,
    val fallbackFadeSec: Int = 8,
)

/** Queue facts the caller already knows. */
data class PlannerQueueState(
    /** Repeat-one is on: the "next" track is this track again. */
    val repeatOne: Boolean = false,
    /**
     * The two tracks share an album and the user keeps same-album playback gapless. The caller computes this with the
     * existing crossfade rule (`Settings.crossfadeGapless && songsShareAlbum(current, next)`), so there is one rule.
     */
    val sameAlbumGapless: Boolean = false,
)

/** Pure planner: the same inputs always give the same plan, and nothing here touches a player. */
object AutomixPlanner {
    private val LIVE_TEXT = Regex("\\b(podcast|episode|audiobook|live|concert|performance)\\b", RegexOption.IGNORE_CASE)

    private const val DEFAULT_BEAT_MS = 500.0

    const val REASON_NO_DURATION = "no-duration"
    const val REASON_REPEAT_ONE = "repeat-one-gapless-restart"
    const val REASON_SAME_SONG = "same-song-gapless-restart"
    const val REASON_SAME_ALBUM = "same-album-gapless"
    const val REASON_SHORT_TRACK = "short-track-adaptive-blend"
    const val REASON_LIVE = "speech-or-live-smooth-fallback"
    const val REASON_MANUAL = "automix-manual-timed"
    const val REASON_PLANNED = "automix-planned"
    const val REASON_LOW_CONFIDENCE = "automix-planned-low-confidence"
    const val REASON_SMART = "smart-duration"
    const val REASON_BEAT_ONLY = "automix-planned-beat-only"
    const val REASON_FALLBACK_PREFIX = "automix-fallback-"

    fun plan(
        current: PlannerTrack,
        next: PlannerTrack,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long,
        settings: PlannerSettings = PlannerSettings(),
        queue: PlannerQueueState = PlannerQueueState(),
    ): AutomixPlan {
        val duration = current.durationMs
        if (duration <= 0L) return AutomixPlan.blocked(current.id, REASON_NO_DURATION)

        // Never mix a song into itself (owner decision Q7): the player restarts it without a gap instead.
        if (queue.repeatOne) return gapless(current.id, duration, REASON_REPEAT_ONE)
        if (current.id.isNotBlank() && current.id == next.id) return gapless(current.id, duration, REASON_SAME_SONG)
        if (queue.sameAlbumGapless) return gapless(current.id, duration, REASON_SAME_ALBUM)

        val nextDuration = nextDuration(next, nextAnalysis)
        val position = positionMs.coerceAtLeast(0L)

        if (duration < C.MIN_SMART_DURATION_MS) {
            val fade = limitByIncoming(shortTrackFade(duration), nextDuration)
            return timed(current.id, duration, position, duration, fade, 0L, REASON_SHORT_TRACK, C.MIN_START_POSITION_SHORT_MS)
        }
        if (LIVE_TEXT.containsMatchIn(itemText(current) + " " + itemText(next))) {
            val fade = limitByIncoming(C.EQUAL_POWER_FADE_MS, nextDuration)
            return timed(
                trackId = current.id,
                duration = duration,
                position = position,
                endMs = duration,
                fade = fade,
                cue = 0L,
                reason = REASON_LIVE,
                minPosition = C.MIN_START_POSITION_MS,
                style = PlanStyle.EQUAL_POWER,
                curve = GainCurve.EQUAL_POWER,
            )
        }
        if (!settings.dynamicAnalysis) {
            val wanted = (settings.fallbackFadeSec * 1_000L).coerceIn(C.MIN_FADE_MS, C.MAX_MANUAL_FADE_MS)
            val fade = limitByIncoming(min(wanted, duration / 2), nextDuration)
            return timed(current.id, duration, position, duration, fade, 0L, REASON_MANUAL, C.MIN_START_POSITION_MS)
        }

        // An analysis that is stale, foreign, empty or incomplete counts as no analysis at all. A whole analysis whose beat
        // grid cannot be trusted gives the same timed fade with its own reason. Trusted beats with untrusted bars (dance
        // music: steady kick, unknowable bar phase) are planned on beats alone. Trusted bars get the full mix.
        val out = knownAnalysis(currentAnalysis, current.id, duration)
        val inc = knownAnalysis(nextAnalysis, next.id, nextDuration)
        if (out == null || inc == null) {
            return fallbackMix(current.id, duration, position, nextDuration, out, inc, REASON_PLANNED)
        }
        val trust = minOf(out.gridTrust(), inc.gridTrust())
        val mix =
            when (trust) {
                GridTrust.NONE -> return fallbackMix(current.id, duration, position, nextDuration, out, inc, REASON_LOW_CONFIDENCE)
                GridTrust.BEATS -> beatOnlyMix(current.id, duration, position, nextDuration, out, inc)
                GridTrust.BARS -> smartMix(current.id, duration, position, nextDuration, out, inc)
            }
        return mix ?: rescueMix(current.id, duration, position, nextDuration, "invalid-window")
    }

    /** How much of an analysis's grid can be planned on. Ordered, so the weaker of two tracks decides. */
    private enum class GridTrust { NONE, BEATS, BARS }

    // ---- Branches that need no analysis -----------------------------------------------------------------------

    private fun gapless(
        trackId: String,
        duration: Long,
        reason: String,
    ) = AutomixPlan(
        trackId = trackId,
        shouldStart = false,
        transitionStartMs = duration,
        transitionEndMs = duration,
        incomingCueMs = 0L,
        fadeDurationMs = 0L,
        gainCurve = GainCurve.EQUAL_POWER,
        style = PlanStyle.GAPLESS,
        reason = reason,
        markerVisible = false,
        isRealMix = false,
    )

    private fun shortTrackFade(duration: Long): Long =
        min(C.SHORT_TRACK_MAX_FADE_MS, max(duration / C.SHORT_TRACK_DIVISOR, C.SHORT_TRACK_MIN_FADE_MS))

    /** A fixed-length overlap that ends at [endMs]. */
    private fun timed(
        trackId: String,
        duration: Long,
        position: Long,
        endMs: Long,
        fade: Long,
        cue: Long,
        reason: String,
        minPosition: Long,
        style: PlanStyle = PlanStyle.TIMED,
        curve: GainCurve = GainCurve.FILTER,
    ): AutomixPlan {
        val start = (endMs - fade).coerceAtLeast(0L)
        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, start, duration, minPosition),
            transitionStartMs = start,
            transitionEndMs = endMs,
            incomingCueMs = cue,
            fadeDurationMs = endMs - start,
            gainCurve = curve,
            style = style,
            reason = reason,
        )
    }

    /** No analysis, or one that cannot be trusted: Obsidian's 6.5 / 8 / 9 s fade and 450 ms cue. */
    private fun fallbackMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        out: TrackAnalysis?,
        inc: TrackAnalysis?,
        reason: String,
    ): AutomixPlan {
        val fade =
            limitByIncoming(
                when {
                    duration > C.FALLBACK_LONG_TRACK_MS -> C.FALLBACK_FADE_LONG_MS
                    duration > C.FALLBACK_MEDIUM_TRACK_MS -> C.FALLBACK_FADE_MEDIUM_MS
                    else -> C.FALLBACK_FADE_SHORT_MS
                }.coerceIn(C.MIN_FADE_MS, C.MAX_FADE_MS),
                nextDuration,
            )
        // Trailing silence is measured from energy, not from beats, so it is still believed when the grid is not.
        val contentEnd = out?.contentEndMs?.toLong() ?: 0L
        val silent = duration - contentEnd
        val end = if (contentEnd > 0L && silent > C.INTERIOR_ANCHOR_MS && silent <= C.MAX_DISCARDED_MUSIC_MS) contentEnd else duration
        val wanted = max(C.INCOMING_CUE_MS, inc?.audibleStartMs?.toLong() ?: 0L)
        val cue = min(wanted, (nextDuration * C.MAX_INCOMING_SKIP_FRACTION).toLong())
        return timed(trackId, duration, position, end, fade, cue, reason, C.MIN_START_POSITION_MS)
    }

    /** The analysis was usable but produced a window that makes no sense: a short timed fade at the end. */
    private fun rescueMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        why: String,
    ): AutomixPlan {
        val fade = limitByIncoming((duration / C.RESCUE_DIVISOR).coerceIn(C.RESCUE_FADE_MIN_MS, C.RESCUE_FADE_MAX_MS), nextDuration)
        return timed(trackId, duration, position, duration, fade, C.INCOMING_CUE_MS, REASON_FALLBACK_PREFIX + why, C.MIN_START_POSITION_MS)
    }

    // ---- The analysed mix ---------------------------------------------------------------------------------------

    private fun smartMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        out: TrackAnalysis,
        inc: TrackAnalysis,
    ): AutomixPlan? {
        val contentEnd = resolveContentEnd(out, duration)
        val anchor = chooseAnchor(out, contentEnd, position)
        val beatOut = beatMs(out)

        // Fade length: the plain overlap, stretched so the incoming intro fits, held inside the window limits.
        val overlap = overlapMs(out, inc)
        val minFade =
            if (beatOut > 0.0) {
                (C.MIN_FADE_BEATS * beatOut).coerceIn(C.MIN_FADE_FLOOR_MS, C.MIN_FADE_CEIL_MS)
            } else {
                C.OVERLAP_MIN_MS
            }
        val maxFade =
            minOf(
                if (beatOut > 0.0) C.MAX_FADE_BEATS * beatOut else C.MAX_FADE_MS.toDouble(),
                C.MAX_FADE_MS.toDouble(),
                C.MAX_FADE_TRACK_FRACTION * anchor,
                C.MAX_FADE_TRACK_FRACTION * nextDuration,
            )

        val latest = (nextDuration * C.MAX_INCOMING_SKIP_FRACTION).toLong()
        val cue = incomingCuePoint(inc, latest, nextDuration)
        val audible = inc.audibleStartMs.toLong()
        val distinctMixIn = cue > audible + C.DISTINCT_MIX_IN_MS
        val lead = if (distinctMixIn) (cue - audible).toDouble() else 0.0

        val wanted = max(overlap, lead + C.INTRO_FADE_SHARE * minFade)
        val fade = wanted.coerceIn(min(minFade, maxFade), maxFade)

        val rawStart = max(0.0, anchor - fade)
        val start =
            alignedStart(
                out,
                target = rawStart,
                maximum = anchor - max(C.START_MARGIN_MS, min(C.MIN_FADE_MS.toDouble(), maxFade)),
                minimum = max(0.0, anchor - maxFade),
                preferEarlier = wanted > overlap + C.EXTENDED_FADE_MS,
            )

        // The mix may not open earlier than max(fade + 4 s, 18 s) before the end of the music.
        val leadLimit = max(fade + C.LEAD_EXTRA_MS, C.MIN_LEAD_MS.toDouble())
        val startMs = max(start, contentEnd - leadLimit).roundToLong()
        val endMs = anchor.roundToLong()
        val fadeMs = endMs - startMs
        if (startMs < 0L || fadeMs < min(C.MIN_FADE_MS, C.SHORT_TRACK_MIN_FADE_MS) || endMs > duration) return null

        // The incoming track begins early enough that its mix-in point lands inside the fade, but never before it is audible.
        val incomingStart = if (distinctMixIn) max(audible, cue - fadeMs) else cue
        val cueMs = capIncomingSkip(incomingStart, latest, beatMs(inc))

        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, startMs, duration, C.MIN_START_POSITION_MS),
            transitionStartMs = startMs,
            transitionEndMs = endMs,
            incomingCueMs = cueMs,
            fadeDurationMs = fadeMs,
            gainCurve = GainCurve.FILTER,
            style = PlanStyle.MIX,
            reason = REASON_SMART,
        )
    }

    /**
     * A mix on beats only, for a grid whose beats are trusted and whose bars are not. Nothing is anchored to a bar or a
     * phrase: the window ends on the last beat at or before the content end (no outro or other bar-derived exit), lasts a
     * whole number of beats (8 or 16 where the limits allow, so the phrase is still likely to line up), starts on a beat,
     * and the incoming cue is moved onto a beat of its own track.
     */
    private fun beatOnlyMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        out: TrackAnalysis,
        inc: TrackAnalysis,
    ): AutomixPlan? {
        val beat = beatMs(out)
        val beats = out.beatTimesMs()
        val contentEnd = resolveContentEnd(out, duration)
        val endIndex = beats.indexOfLast { it <= contentEnd }
        if (beat <= 0.0 || endIndex < 0 || contentEnd - beats[endIndex] > C.BEAT_ONLY_END_SNAP_BEATS * beat) return null
        val endMs = beats[endIndex].toLong()

        val minFade = (C.MIN_FADE_BEATS * beat).coerceIn(C.MIN_FADE_FLOOR_MS, C.MIN_FADE_CEIL_MS)
        val maxFade =
            minOf(
                C.MAX_FADE_BEATS * beat,
                C.MAX_FADE_MS.toDouble(),
                C.MAX_FADE_TRACK_FRACTION * endMs,
                C.MAX_FADE_TRACK_FRACTION * nextDuration,
            )

        val latest = (nextDuration * C.MAX_INCOMING_SKIP_FRACTION).toLong()
        val cue = incomingCuePoint(inc, latest, nextDuration, bars = false)
        val audible = inc.audibleStartMs.toLong()
        val distinctMixIn = cue > audible + C.DISTINCT_MIX_IN_MS
        val lead = if (distinctMixIn) (cue - audible).toDouble() else 0.0
        val wanted = max(overlapMs(out, inc), lead + C.INTRO_FADE_SHARE * minFade)

        var count = beatCount(wanted, beat, min(minFade, maxFade), maxFade)

        // The mix may not open earlier than max(fade + 4 s, 18 s) before the end of the music.
        fun opensTooEarly(n: Int) = beats[endIndex - n] < contentEnd - max(n * beat + C.LEAD_EXTRA_MS, C.MIN_LEAD_MS.toDouble())
        while (count > 1 && endIndex - count >= 0 && opensTooEarly(count)) count--
        if (endIndex - count < 0) return null
        val startMs = beats[endIndex - count].toLong()
        val fadeMs = endMs - startMs
        if (fadeMs < min(C.MIN_FADE_MS, C.SHORT_TRACK_MIN_FADE_MS)) return null

        val incomingStart = if (distinctMixIn) max(audible, cue - fadeMs) else cue
        val onBeat = nearestBeat(inc, incomingStart)
        val cueMs = capIncomingSkip(onBeat, latest, beatMs(inc), stepBeats = 1)

        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, startMs, duration, C.MIN_START_POSITION_MS),
            transitionStartMs = startMs,
            transitionEndMs = endMs,
            incomingCueMs = cueMs,
            fadeDurationMs = fadeMs,
            gainCurve = GainCurve.FILTER,
            style = PlanStyle.MIX,
            reason = REASON_BEAT_ONLY,
        )
    }

    /**
     * Beats in the fade: 8 when that covers [wanted], else 16, backed off to 8 or to what fits under [maxFade], and raised to
     * 16 or to the least that reaches [minFade] (a fast track needs 16 beats to last 4 s).
     */
    private fun beatCount(
        wanted: Double,
        beat: Double,
        minFade: Double,
        maxFade: Double,
    ): Int {
        val fits = max(1, (maxFade / beat).toInt())
        var n = if (wanted <= C.OVERLAP_BEATS_SHORT * beat) C.OVERLAP_BEATS_SHORT else C.OVERLAP_BEATS_LONG
        if (n > fits) n = if (C.OVERLAP_BEATS_SHORT <= fits) C.OVERLAP_BEATS_SHORT else fits
        if (n * beat < minFade) {
            n = if (C.OVERLAP_BEATS_LONG <= fits) C.OVERLAP_BEATS_LONG else min(fits, ceil(minFade / beat).toInt())
        }
        return n
    }

    /** The beat of [a] closest to [timeMs], or [timeMs] itself when the analysis has no beats. */
    private fun nearestBeat(
        a: TrackAnalysis,
        timeMs: Long,
    ): Long = nearest(a.beatTimesMs(), timeMs.toDouble(), Double.MAX_VALUE, 0.0)?.roundToLong() ?: timeMs

    /** The end of the music: the analysed content end, or the track end when that is missing or past the track. */
    private fun resolveContentEnd(
        out: TrackAnalysis,
        duration: Long,
    ): Long = out.contentEndMs.toLong().takeIf { it in 1..duration } ?: duration

    /**
     * Best place to leave the outgoing track. After a seek past an interior point the point is gone, so the content
     * end is used.
     */
    private fun chooseAnchor(
        out: TrackAnalysis,
        contentEnd: Long,
        position: Long,
    ): Double {
        val best = rankMixOut(out, contentEnd).firstOrNull()?.timeMs?.toLong() ?: contentEnd
        val passed = position >= best - C.ANCHOR_PASSED_TOLERANCE_MS && best < contentEnd - C.INTERIOR_ANCHOR_MS
        return (if (passed) contentEnd else best).toDouble()
    }

    // ---- Candidate ranking --------------------------------------------------------------------------------------

    internal class Ranked(
        val timeMs: Int,
        val rank: Double,
    )

    /**
     * Mix-in candidates best first: score + type weight, a bonus on a downbeat, a penalty close to the audible start.
     * With [bars] false (bar phase not trusted) phrase candidates are left out and the bonus is for a beat.
     */
    internal fun rankMixIn(
        a: TrackAnalysis,
        bars: Boolean = true,
    ): List<Ranked> {
        val beat = beatMs(a).takeIf { it > 0.0 } ?: DEFAULT_BEAT_MS
        val downbeats = if (bars) a.downbeatTimesMs() else a.beatTimesMs()
        return a.mixInCandidates
            .filter { it.timeMs >= 0 && (bars || it.type != MixCandidateType.PHRASE) }
            .map { c ->
                var rank = c.score + mixInWeight(c.type)
                if (nearest(downbeats, c.timeMs.toDouble(), beat / 2, 0.0) != null) rank += C.DOWNBEAT_BONUS
                if (c.timeMs - a.audibleStartMs < C.EARLY_BEATS * beat) rank -= C.EARLY_PENALTY
                Ranked(c.timeMs, rank)
            }.sortedByDescending { it.rank }
    }

    private fun mixInWeight(type: MixCandidateType): Double =
        when (type) {
            MixCandidateType.MAIN_DROP -> C.MIX_IN_MAIN_DROP
            MixCandidateType.INTRO_DROP -> C.MIX_IN_INTRO_DROP
            MixCandidateType.PICKUP -> C.MIX_IN_PICKUP
            MixCandidateType.PHRASE -> C.MIX_IN_PHRASE
            else -> 0.0
        }

    /**
     * Mix-out candidates best first: score + type weight. A candidate is dropped when it would discard more than 12 s
     * of audible music, or sits more than 12 s before the content end.
     */
    internal fun rankMixOut(
        a: TrackAnalysis,
        contentEnd: Long,
    ): List<Ranked> {
        val found = a.mixOutCandidates.filter { it.timeMs > 0 && it.timeMs <= contentEnd }.toMutableList()
        if (found.isEmpty()) {
            val outro = a.outroStartMs
            if (outro != null && outro > 0 && outro < contentEnd - C.INTERIOR_ANCHOR_MS) {
                found += MixCandidate(outro, C.MIX_OUT_OUTRO_START.toFloat(), MixCandidateType.OUTRO_START)
            }
        }
        if (found.none { abs(it.timeMs - contentEnd) < C.ANCHOR_PASSED_TOLERANCE_MS }) {
            found += MixCandidate(contentEnd.toInt(), C.MIX_OUT_CONTENT_END.toFloat(), MixCandidateType.CONTENT_END)
        }
        return found
            .filter {
                val tail = contentEnd - it.timeMs
                tail <= C.MAX_DISCARDED_MUSIC_MS && max(tail, audibleMsBetween(a, it.timeMs, contentEnd)) <= C.MAX_DISCARDED_MUSIC_MS
            }.map { Ranked(it.timeMs, it.score + mixOutWeight(it.type)) }
            .sortedWith(compareByDescending<Ranked> { it.rank }.thenByDescending { it.timeMs })
    }

    private fun mixOutWeight(type: MixCandidateType): Double =
        when (type) {
            MixCandidateType.ENERGY_CLIFF -> C.MIX_OUT_ENERGY_CLIFF
            MixCandidateType.OUTRO_START -> C.MIX_OUT_OUTRO_START
            MixCandidateType.CONTENT_END -> C.MIX_OUT_CONTENT_END
            else -> 0.0
        }

    /** Milliseconds of audible music (level at least 10% of the 85th percentile) in `[from, to)`; [to] - [from] without a curve. */
    private fun audibleMsBetween(
        a: TrackAnalysis,
        from: Int,
        to: Long,
    ): Long {
        val curve = a.energyCurve ?: return to - from
        if (curve.levels.isEmpty() || curve.stepMs <= 0) return to - from
        val sorted = curve.levels.sorted()
        val reference = sorted[((sorted.size - 1) * C.AUDIBLE_PERCENTILE).toInt()]
        val threshold = reference * C.AUDIBLE_FRACTION
        var samples = 0L
        for (i in curve.levels.indices) {
            val t = i.toLong() * curve.stepMs
            if (t >= from && t < to && curve.levels[i] >= threshold) samples++
        }
        return samples * curve.stepMs
    }

    // ---- Incoming cue -------------------------------------------------------------------------------------------

    /**
     * The point of the incoming track the mix aims for, never beyond [latest] (25% of the track). Order: the best ranked
     * mix-in candidate that fits; else the intro end (or audible start, or first beat) moved onto a downbeat; else the
     * second phrase boundary; else the eighth downbeat. With [bars] false nothing bar- or phrase-anchored is used: the
     * intro end and phrases are skipped, and beats stand in for downbeats (the first beat after the audible start, else
     * the beat eight bars in).
     */
    internal fun incomingCuePoint(
        a: TrackAnalysis,
        latest: Long,
        duration: Long,
        bars: Boolean = true,
    ): Long {
        rankMixIn(a, bars).firstOrNull { it.timeMs <= latest }?.let { return it.timeMs.toLong() }
        if (!bars) {
            val beats = a.beatTimesMs()
            val from = (a.audibleStartMs.takeIf { it > 0 } ?: a.beats?.firstMs ?: 0).toLong().coerceAtLeast(0L)
            val eighthBar = C.BARS_PER_PHRASE_FALLBACK_INDEX * C.BEATS_PER_BAR
            if (from > 0L && from < duration - C.MIN_INCOMING_CLEARANCE_MS) {
                beats.firstOrNull { it >= from }?.let { return within(latest, beats, it.toLong()) }
            }
            if (beats.size > eighthBar) return within(latest, beats, beats[eighthBar].toLong())
            return within(latest, beats, from)
        }

        val downbeats = a.downbeatTimesMs()
        val start = (a.introEndMs ?: a.audibleStartMs.takeIf { it > 0 } ?: a.beats?.firstMs ?: 0).toLong().coerceAtLeast(0L)
        if (start > 0L && start < duration - C.MIN_INCOMING_CLEARANCE_MS) {
            downbeats.firstOrNull { it >= start }?.let { return within(latest, downbeats, it.toLong()) }
        }
        val phrases = a.phraseBoundariesMs
        if (phrases.size > 1 && phrases[1] > C.MIN_FADE_MS) return within(latest, downbeats, phrases[1].toLong())
        if (downbeats.size >= C.BARS_PER_PHRASE_FALLBACK_INDEX) {
            return within(latest, downbeats, downbeats[C.BARS_PER_PHRASE_FALLBACK_INDEX].toLong())
        }
        return within(latest, downbeats, start)
    }

    private fun within(
        latest: Long,
        downbeats: IntArray,
        target: Long,
    ): Long {
        if (target <= latest) return target
        val before = downbeats.lastOrNull { it <= latest }
        return before?.toLong() ?: latest
    }

    /** Pulls a start that overshoots the 25% limit back in whole bars (whole beats when [stepBeats] is 1). */
    private fun capIncomingSkip(
        startMs: Long,
        latest: Long,
        beatMs: Double,
        stepBeats: Int = C.BEATS_PER_BAR,
    ): Long {
        if (startMs <= latest) return startMs
        val over = startMs - latest
        val bar = stepBeats * beatMs
        val pulled = if (bar > 0.0) (ceil(over / bar) * bar).roundToLong() else over
        return max(0L, startMs - pulled).coerceAtMost(latest)
    }

    // ---- Fade length and alignment --------------------------------------------------------------------------------

    /**
     * Base overlap in ms: 16 beats of the outgoing track, 8 when the tempos are within 7% and the keys are close.
     * Held to 4 s (6 s from 140 BPM) at the least and 12 s at the most. The caller further limits it.
     */
    private fun overlapMs(
        out: TrackAnalysis,
        inc: TrackAnalysis,
    ): Double {
        val beat = beatMs(out)
        if (beat <= 0.0 || inc.bpm <= 0f) return C.OVERLAP_FALLBACK_MS
        val ratio = foldedTempoRatio(out.bpm.toDouble(), inc.bpm.toDouble())
        val keyClose = keyDistance(out, inc)?.let { it <= C.KEY_CLOSE_SEMITONES } ?: true
        val beats = if (abs(1.0 - ratio) <= C.TEMPO_CLOSE && keyClose) C.OVERLAP_BEATS_SHORT else C.OVERLAP_BEATS_LONG
        val floor = if (out.bpm >= C.FAST_TEMPO_BPM) C.OVERLAP_MIN_FAST_MS else C.OVERLAP_MIN_MS
        return (beats * beat).coerceIn(floor, C.MAX_FADE_MS.toDouble())
    }

    /** Next tempo over current, with the next folded by octaves into 0.67..1.5 of the current. */
    internal fun foldedTempoRatio(
        current: Double,
        next: Double,
    ): Double {
        if (current <= 0.0 || next <= 0.0) return 1.0
        var folded = next
        while (folded / current > C.TEMPO_OCTAVE_HIGH) folded /= 2
        while (folded / current < C.TEMPO_OCTAVE_LOW) folded *= 2
        return folded / current
    }

    /**
     * Semitone distance of the two trusted keys (+1 when the modes differ), or null when either key is missing or not
     * trusted. Key confidence is a weak hint, so a null never blocks anything.
     */
    internal fun keyDistance(
        a: TrackAnalysis,
        b: TrackAnalysis,
    ): Int? {
        val ka = a.key?.takeIf { a.keyConfidence >= C.KEY_TRUST } ?: return null
        val kb = b.key?.takeIf { b.keyConfidence >= C.KEY_TRUST } ?: return null
        val up = (ka.pitchClass - kb.pitchClass + C.SEMITONES) % C.SEMITONES
        val down = (kb.pitchClass - ka.pitchClass + C.SEMITONES) % C.SEMITONES
        return min(up, down) + if (ka.minor != kb.minor) 1 else 0
    }

    /**
     * Moves the start onto a phrase boundary (within max(1 s, 4 beats)) or else a downbeat (within max(0.75 s, 2 beats)).
     * Only called with a trusted grid, so the bars can be believed. [preferEarlier] looks at or before the target only.
     * The result stays inside `[minimum, maximum]`.
     */
    private fun alignedStart(
        a: TrackAnalysis,
        target: Double,
        maximum: Double,
        minimum: Double,
        preferEarlier: Boolean,
    ): Double {
        val beat = beatMs(a)
        val phraseTolerance = max(C.PHRASE_SNAP_MIN_MS, C.PHRASE_SNAP_BEATS * beat)
        val downbeatTolerance = max(C.DOWNBEAT_SNAP_MIN_MS, C.DOWNBEAT_SNAP_BEATS * beat)
        val snapped =
            pick(a.phraseBoundariesMs.toIntArray(), target, phraseTolerance, minimum, preferEarlier)
                ?: pick(a.downbeatTimesMs(), target, downbeatTolerance, minimum, preferEarlier)
        return max(minimum, min(maximum, snapped ?: target))
    }

    private fun pick(
        values: IntArray,
        target: Double,
        tolerance: Double,
        minimum: Double,
        preferEarlier: Boolean,
    ): Double? =
        if (preferEarlier) {
            var best: Double? = null
            for (v in values) if (v >= minimum && v <= target && target - v <= tolerance && (best == null || v > best)) best = v.toDouble()
            best
        } else {
            nearest(values, target, tolerance, minimum)
        }

    private fun nearest(
        values: IntArray,
        target: Double,
        tolerance: Double,
        minimum: Double,
    ): Double? {
        var best: Double? = null
        var bestDistance = Double.MAX_VALUE
        for (v in values) {
            val d = abs(v - target)
            if (v >= minimum && d <= tolerance && d < bestDistance) {
                best = v.toDouble()
                bestDistance = d
            }
        }
        return best
    }

    // ---- Small helpers ------------------------------------------------------------------------------------------

    /** Beat period of [a] in ms, 0 when it has no tempo. */
    private fun beatMs(a: TrackAnalysis): Double {
        val grid = a.beats
        if (grid != null && grid.intervalMs > 0f) return grid.intervalMs.toDouble()
        return if (a.bpm > 0f) 60_000.0 / a.bpm else 0.0
    }

    private fun shouldStart(
        position: Long,
        start: Long,
        duration: Long,
        minPosition: Long,
    ): Boolean = position > minPosition && position >= start && position < duration

    /** Limits a fade so it never exceeds half the incoming track (a 3 s clip cannot carry an 8 s fade). */
    private fun limitByIncoming(
        fade: Long,
        nextDuration: Long,
    ): Long = min(fade, max(nextDuration / 2, C.SHORT_TRACK_MIN_FADE_MS.coerceAtMost(nextDuration)))

    private fun nextDuration(
        next: PlannerTrack,
        analysis: TrackAnalysis?,
    ): Long =
        when {
            next.durationMs > 0L -> next.durationMs
            analysis != null && analysis.durationMs > 0L -> analysis.durationMs
            else -> C.DEFAULT_NEXT_DURATION_MS
        }

    private fun itemText(track: PlannerTrack): String = "${track.title} ${track.artist} ${track.album}"

    /**
     * The analysis if it can be believed at all, else null (which the planner treats as "no analysis"): it belongs to this
     * track, was made from the same audio length (the cache's 5 s rule), and has a measured content end (0 means unknown).
     * The analysis core is adding a `complete` flag; an incomplete analysis must return null here too.
     */
    private fun knownAnalysis(
        analysis: TrackAnalysis?,
        trackId: String,
        durationMs: Long,
    ): TrackAnalysis? {
        if (analysis == null || analysis.contentEndMs <= 0) return null
        if (trackId.isNotBlank() && analysis.trackId != trackId) return null
        val sameLength =
            analysis.durationMs <= 0L || durationMs <= 0L || abs(analysis.durationMs - durationMs) <= C.MAX_DURATION_MISMATCH_MS
        return analysis.takeIf { sameLength }
    }

    /**
     * How far the grid can be planned on. These two functions are the only place the confidence fields are read: when the
     * analysis core exposes its breakdown (tempo, beat alignment, stability, downbeat), the decision belongs here and
     * nowhere else.
     */
    private fun TrackAnalysis.gridTrust(): GridTrust =
        when {
            !beatsTrusted() -> GridTrust.NONE
            !barsTrusted() -> GridTrust.BEATS
            else -> GridTrust.BARS
        }

    /** A tempo and a beat grid that is really there: enough to plan on beats. */
    private fun TrackAnalysis.beatsTrusted(): Boolean = hasBeatGrid && beatConfidence >= C.MIN_BEAT_CONFIDENCE

    /**
     * The bar phase can be believed too, so bars and phrases may anchor the mix. Dance music with a kick on every beat has
     * a steady grid and an unknowable bar phase: it fails here and is planned on beats alone.
     */
    private fun TrackAnalysis.barsTrusted(): Boolean = beatsTrusted() && downbeatConfidence >= C.MIN_DOWNBEAT_CONFIDENCE
}
