/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. The branch order, parameters and fallbacks follow the planner of Obsidian Music
 * v3.5.1 by Varun (github.com/Varun7009), as recorded in plans/piece3-automix.md section 1.3. Those parameters were
 * read from Obsidian's decompiled planner. The rules are re-implemented here in new code: the names of three helpers
 * (incomingCuePoint, capIncomingSkip, alignedStart) are kept from the decompiled planner for traceability, but their bodies
 * are written fresh and no decompiled code is copied. Where the decompilation was ambiguous, or Obsidian's rule needs data
 * MetroLoop does not have yet (vocal activity, tempo-matching), the rule is simplified or left out and the difference is
 * listed in reports/automix-a6.md.
 * The analysis it plans on is measured from audio (Obsidian's is synthesised), so low-confidence handling is original.
 */

package com.metrolist.shared.playback.automix

import com.metrolist.shared.utils.Logger
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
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
    /**
     * Obsidian's "advanced" switch. Off (phase A): mixes use plain equal-power gains and are held to 8 s, because no pair
     * traits exist yet. On: mixes use the FILTER shapes (0.8 / 1.6) and may run to 12 s. Timed fades never use the shapes.
     */
    val advanced: Boolean = false,
    /**
     * Phase B "Match tempo". Off (the default) leaves every plan exactly as phase A makes it. On, an analysed mix of a pair with
     * trusted beat grids is put on beats, gets an incoming rate of 0.9 to 1.1 and may become a long blend; any other pair
     * keeps its phase A plan.
     */
    val matchTempo: Boolean = false,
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
    private const val TAG = "AutomixPlanner"

    const val REASON_NO_DURATION = "no-duration"
    const val REASON_NO_NEXT = "no-next-track"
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

    /**
     * Plans the transition from [current] into [next] (null when the queue has no next item). Never throws: an unexpected
     * failure is logged (once per failing call) and answered with a short timed fade, so the playback service cannot be
     * taken down by a plan.
     * A plan is only meaningful for this pair: it carries [AutomixPlan.nextTrackId], and the caller re-plans on queue edits.
     */
    fun plan(
        current: PlannerTrack,
        next: PlannerTrack?,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long,
        settings: PlannerSettings = PlannerSettings(),
        queue: PlannerQueueState = PlannerQueueState(),
    ): AutomixPlan = planWith(current, next, currentAnalysis, nextAnalysis, positionMs, settings, queue) { it.reportedBeatsPerBar() }

    /** [plan] with the beats-per-bar source injected, so tests can stand in for an analyser that reports a metre. */
    internal fun planWith(
        current: PlannerTrack,
        next: PlannerTrack?,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long,
        settings: PlannerSettings,
        queue: PlannerQueueState,
        beatsPerBar: (TrackAnalysis) -> Int?,
    ): AutomixPlan {
        val plan =
            try {
                planChecked(current, next, currentAnalysis, nextAnalysis, positionMs, settings, queue, beatsPerBar)
            } catch (e: Exception) {
                Logger.e(TAG, "Automix planning failed for ${current.id}; using a timed fade", e)
                emergencyPlan(current, next, positionMs)
            }
        return plan.copy(nextTrackId = next?.id.orEmpty())
    }

    /** Last resort after an unexpected exception: a short timed fade at the end, or a blocked plan if even that fails. */
    private fun emergencyPlan(
        current: PlannerTrack,
        next: PlannerTrack?,
        positionMs: Long,
    ): AutomixPlan =
        try {
            if (current.durationMs <= 0L) {
                AutomixPlan.blocked(current.id, REASON_NO_DURATION)
            } else {
                val nextDuration = next?.durationMs?.takeIf { it > 0L } ?: C.DEFAULT_NEXT_DURATION_MS
                rescueMix(current.id, current.durationMs, positionMs.coerceAtLeast(0L), nextDuration, "unexpected-error")
            }
        } catch (e: Exception) {
            AutomixPlan.blocked(current.id, REASON_FALLBACK_PREFIX + "unexpected-error")
        }

    private fun planChecked(
        current: PlannerTrack,
        next: PlannerTrack?,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long,
        settings: PlannerSettings,
        queue: PlannerQueueState,
        beatsPerBar: (TrackAnalysis) -> Int?,
    ): AutomixPlan {
        val duration = current.durationMs
        if (duration <= 0L) return AutomixPlan.blocked(current.id, REASON_NO_DURATION)
        if (next == null) return AutomixPlan.blocked(current.id, REASON_NO_NEXT)

        // Never mix a song into itself (owner decision Q7): the player restarts it without a gap instead.
        if (queue.repeatOne) return gapless(current.id, duration, REASON_REPEAT_ONE)
        if (current.id.isNotBlank() && current.id == next.id) return gapless(current.id, duration, REASON_SAME_SONG)
        if (queue.sameAlbumGapless) return gapless(current.id, duration, REASON_SAME_ALBUM)

        val nextDuration = nextDuration(next, nextAnalysis)
        val position = positionMs.coerceAtLeast(0L)

        // Obsidian's order: short tracks, then the user's manual fade, then analysis, and only then the live/podcast rule.
        if (duration < C.MIN_SMART_DURATION_MS) {
            val fade = limitByIncoming(shortTrackFade(duration), nextDuration)
            return timed(
                trackId = current.id,
                duration = duration,
                position = position,
                endMs = duration,
                fade = fade,
                cue = 0L,
                nextDuration = nextDuration,
                reason = REASON_SHORT_TRACK,
                minPosition = C.MIN_START_POSITION_SHORT_MS,
            )
        }
        if (!settings.dynamicAnalysis) {
            val wanted = (settings.fallbackFadeSec * 1_000L).coerceIn(C.MIN_FADE_MS, C.MAX_MANUAL_FADE_MS)
            val fade = limitByIncoming(min(wanted, duration / 2), nextDuration)
            return timed(current.id, duration, position, duration, fade, 0L, nextDuration, REASON_MANUAL, C.MIN_START_POSITION_MS)
        }

        // An analysis that is stale, foreign, empty or incomplete counts as no analysis at all. A whole analysis whose beat
        // grid cannot be trusted gives the same timed fade with its own reason. Trusted beats with untrusted bars (dance
        // music: steady kick, unknowable bar phase) are planned on beats alone. Trusted bars get the full mix.
        val out = knownAnalysis(currentAnalysis, current.id, duration)
        val inc = knownAnalysis(nextAnalysis, next.id, nextDuration)
        if (out == null || inc == null) {
            return fallbackMix(current.id, duration, position, nextDuration, out, inc, REASON_PLANNED)
        }

        // MetroLoop phase B: with Match tempo on, a plan that is not a mix still carries a note saying why nothing was matched
        // (it only adds the note to the plan; with the option off this does nothing).
        fun noted(plan: AutomixPlan) =
            if (settings.matchTempo) MatchedMixPlanner.apply(plan, out, inc, duration, nextDuration, position, beatsPerBar(out)) else plan
        if (isLive(current, next)) return noted(liveFade(current.id, duration, position, nextDuration))

        val trust = minOf(out.gridTrust(), inc.gridTrust())
        val mix =
            when (trust) {
                GridTrust.NONE -> return noted(fallbackMix(current.id, duration, position, nextDuration, out, inc, REASON_LOW_CONFIDENCE))
                GridTrust.BEATS -> beatOnlyMix(current.id, duration, position, nextDuration, out, inc, settings, beatsPerBar(out))
                GridTrust.BARS -> smartMix(current.id, duration, position, nextDuration, out, inc, settings, beatsPerBar(out))
            }
        if (mix == null) {
            return noted(
                rescueMix(current.id, duration, position, nextDuration, "invalid-window").copy(note = noWindowNote(trust, out, duration)),
            )
        }
        // MetroLoop phase B: with Match tempo off this line does nothing. The plan above is phase A's apart from one deliberate
        // B3 change that applies with Automix on whatever Match tempo says: beatOnlyMix ends a window at the last beat when a
        // quiet tail (up to 8 s, 16 beats) follows it, where phase A fell back to a timed fade (see docs/metroloop/hooks.md).
        return noted(mix)
    }

    private fun isLive(
        current: PlannerTrack,
        next: PlannerTrack,
    ): Boolean = LIVE_TEXT.containsMatchIn(itemText(current) + " " + itemText(next))

    private fun liveFade(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
    ): AutomixPlan {
        val fade = limitByIncoming(C.EQUAL_POWER_FADE_MS, nextDuration)
        return timed(
            trackId = trackId,
            duration = duration,
            position = position,
            endMs = duration,
            fade = fade,
            cue = 0L,
            nextDuration = nextDuration,
            reason = REASON_LIVE,
            minPosition = C.MIN_START_POSITION_MS,
            style = PlanStyle.EQUAL_POWER,
        )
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

    /**
     * The furthest the incoming track may be started or aimed at: 25% of it, and never more than 45 s past its audible start
     * ([C.MAX_INCOMING_SKIP_MS]), so a long track does not lose its first minutes to a far-away "drop".
     */
    internal fun incomingSkipLimit(
        nextDuration: Long,
        inc: TrackAnalysis? = null,
    ): Long {
        val fraction = (nextDuration * C.MAX_INCOMING_SKIP_FRACTION).toLong()
        val audible = inc?.audibleStartMs?.toLong()?.coerceAtLeast(0L) ?: 0L
        return min(fraction, audible + C.MAX_INCOMING_SKIP_MS)
    }

    private fun shortTrackFade(duration: Long): Long =
        min(C.SHORT_TRACK_MAX_FADE_MS, max(duration / C.SHORT_TRACK_DIVISOR, C.SHORT_TRACK_MIN_FADE_MS))

    /**
     * A fixed-length overlap that ends at [endMs]. Timed fades always use plain equal-power gains (Obsidian's non-advanced
     * sound), and the incoming cue is held to [incomingSkipLimit] whatever the caller asked for.
     */
    private fun timed(
        trackId: String,
        duration: Long,
        position: Long,
        endMs: Long,
        fade: Long,
        cue: Long,
        nextDuration: Long,
        reason: String,
        minPosition: Long,
        style: PlanStyle = PlanStyle.TIMED,
    ): AutomixPlan {
        val start = (endMs - fade).coerceAtLeast(0L)
        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, start, endMs, minPosition),
            transitionStartMs = start,
            transitionEndMs = endMs,
            incomingCueMs = min(cue, incomingSkipLimit(nextDuration)).coerceAtLeast(0L),
            fadeDurationMs = endMs - start,
            gainCurve = GainCurve.EQUAL_POWER,
            style = style,
            reason = reason,
            isRealMix = style != PlanStyle.EQUAL_POWER,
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
        val cue = max(C.INCOMING_CUE_MS, inc?.audibleStartMs?.toLong() ?: 0L)
        return timed(trackId, duration, position, end, fade, cue, nextDuration, reason, C.MIN_START_POSITION_MS)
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
        return timed(
            trackId = trackId,
            duration = duration,
            position = position,
            endMs = duration,
            fade = fade,
            cue = C.INCOMING_CUE_MS,
            nextDuration = nextDuration,
            reason = REASON_FALLBACK_PREFIX + why,
            minPosition = C.MIN_START_POSITION_MS,
        )
    }

    // ---- The analysed mix ---------------------------------------------------------------------------------------

    private fun smartMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        out: TrackAnalysis,
        inc: TrackAnalysis,
        settings: PlannerSettings,
        perBar: Int?,
        allowLong: Boolean = true,
    ): AutomixPlan? {
        val contentEnd = resolveContentEnd(out, duration)
        val anchor = chooseAnchor(out, contentEnd, position)
        val beatOut = beatMs(out)

        // Fade length: the plain overlap, stretched so the incoming intro fits, held inside the window limits.
        val blend = overlapMs(out, inc, contentEnd, nextDuration, barsTrusted = allowLong, perBar = perBar)
        val overlap = blend.ms
        val minFade =
            if (beatOut > 0.0) {
                (C.MIN_FADE_BEATS * beatOut).coerceIn(C.MIN_FADE_FLOOR_MS, C.MIN_FADE_CEIL_MS)
            } else {
                C.OVERLAP_MIN_MS
            }
        val maxFade =
            fadeCeiling(
                limit = if (beatOut > 0.0) C.MAX_FADE_BEATS * beatOut else C.MAX_FADE_MS.toDouble(),
                end = anchor,
                nextDuration = nextDuration,
                settings = settings,
                longBlendMs = if (blend.long) overlap else 0.0,
            )

        val latest = incomingSkipLimit(nextDuration, inc)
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
        var startMs = max(start, contentEnd - leadLimit).roundToLong()
        val endMs = anchor.roundToLong()
        // A long blend with Match tempo off has no lock: its start goes onto an outgoing bar line (the first one at or after the
        // planned start, within one bar, so the blend is never longer than planned). The phase check below then only has the
        // incoming side left to settle.
        if (blend.long) startMs = barLineAtOrAfter(out, startMs, endMs, C.BEATS_PER_BAR * beatOut)
        val fadeMs = endMs - startMs
        if (startMs < 0L || fadeMs < max(C.MIN_VALID_WINDOW_MS, fadeFloor(anchor, nextDuration)) || endMs > duration) return null

        // The incoming track begins early enough that its mix-in point lands inside the fade, but never before it is audible.
        val incomingStart = if (distinctMixIn) max(audible, cue - fadeMs) else cue
        var cueMs = capIncomingSkip(incomingStart, latest, beatMs(inc))

        // B2 fix round 2: a long blend (over 4 bars) with Match tempo off has no lock, so it only makes sense when the two grids
        // are in phase at its start. The cue goes onto the incoming grid (a bar line when one is near), and when the predicted
        // beat offset is still over the limit the ordinary 4-bar blend is planned instead.
        if (blend.long) {
            val snapped = gridCue(inc, cueMs, latest)
            val offset = phaseOffsetMs(out, startMs, inc, snapped)
            if (offset == null || abs(offset) > C.LONG_BLEND_MAX_OFFSET_MS) {
                return smartMix(trackId, duration, position, nextDuration, out, inc, settings, perBar, allowLong = false)
            }
            cueMs = snapped
        }

        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, startMs, endMs, C.MIN_START_POSITION_MS),
            transitionStartMs = startMs,
            transitionEndMs = endMs,
            incomingCueMs = cueMs,
            fadeDurationMs = fadeMs,
            gainCurve = mixCurve(settings),
            style = PlanStyle.MIX,
            reason = REASON_SMART,
        )
    }

    /** Beat times are whole milliseconds: a bar line this much before the start counts as the start. */
    private const val GRID_ROUNDING_MS = 10L

    /** The first downbeat of [out] at or after [startMs] and within [barMs] of it, or [startMs] itself when there is none. */
    private fun barLineAtOrAfter(
        out: TrackAnalysis,
        startMs: Long,
        endMs: Long,
        barMs: Double,
    ): Long {
        val near = out.downbeatTimesMs().firstOrNull { it >= startMs - GRID_ROUNDING_MS }
        return if (near != null && near - startMs < barMs &&
            endMs - near >= C.MIN_VALID_WINDOW_MS
        ) {
            maxOf(near.toLong(), startMs)
        } else {
            startMs
        }
    }

    /**
     * The incoming cue for a long blend: the downbeat nearest [wanted] when one lies within a beat of it, else the nearest
     * beat, never before the music is audible (50 ms of slack) and never past [latest]. The analysis' own grid times.
     */
    private fun gridCue(
        inc: TrackAnalysis,
        wanted: Long,
        latest: Long,
    ): Long {
        val from = inc.audibleStartMs - C.GRID_CUE_AUDIBLE_SLACK_MS
        val beats = inc.beatTimesMs().filter { it >= from && it <= latest }
        if (beats.isEmpty()) return wanted
        val beat = beatMs(inc)
        val nearestBeat = beats.minBy { abs(it - wanted) }
        val bar = inc.downbeatTimesMs().filter { it >= from && it <= latest }.minByOrNull { abs(it - wanted) }
        return (if (bar != null && abs(bar - wanted) <= beat) bar else nearestBeat).toLong()
    }

    /**
     * Where the incoming beat falls against the outgoing one when the blend opens at [startMs] on the outgoing track and
     * [cueMs] on the incoming one, in ms of outgoing time, wrapped to half a beat (positive: the incoming beat is late).
     * Null when either grid is missing. Tempos within 1% are treated as equal: the drift they cause is budgeted separately.
     */
    internal fun phaseOffsetMs(
        out: TrackAnalysis,
        startMs: Long,
        inc: TrackAnalysis,
        cueMs: Long,
    ): Double? {
        val outBeats = out.beatTimesMs()
        val incBeats = inc.beatTimesMs()
        val period = beatMs(out)
        if (outBeats.size < 2 || incBeats.size < 2 || period <= 0.0) return null
        val dOut = startMs - outBeats[MatchedMixPlanner.nearestIndex(outBeats, startMs)]
        val dInc = cueMs - incBeats[MatchedMixPlanner.nearestIndex(incBeats, cueMs)]
        var error = (dInc - dOut).toDouble()
        error -= kotlin.math.round(error / period) * period
        return error
    }

    /** Plain equal power unless the advanced switch is on, which selects Obsidian's FILTER shapes. */
    private fun mixCurve(settings: PlannerSettings): GainCurve = if (settings.advanced) GainCurve.FILTER else GainCurve.EQUAL_POWER

    /**
     * The shortest analysed fade: 4 s, giving way only when the music cannot carry it, i.e. never more than half the
     * incoming track or half the time before the mix-out point. So the floor is min(4 s, incoming / 2, end / 2).
     */
    private fun fadeFloor(
        end: Double,
        nextDuration: Long,
    ): Long = min(C.MIN_FADE_MS, min(nextDuration / 2, (end / 2).toLong())).coerceAtLeast(1L)

    /**
     * The longest analysed fade: [limit] (beats), 8 s without pair traits (12 s when advanced), 40% of the mix-out time and
     * of the incoming track, but never below [fadeFloor], so a short incoming track gets a fade of half its length instead
     * of one under 4 s that would swallow it.
     */
    private fun fadeCeiling(
        limit: Double,
        end: Double,
        nextDuration: Long,
        settings: PlannerSettings,
        longBlendMs: Double = 0.0,
    ): Double {
        val cap = if (settings.advanced) C.MAX_FADE_MS else C.MAX_FADE_NO_TRAITS_MS
        // A long blend (B2) is allowed past the usual 8 s / 12 s and 16-beat ceilings, but never past the 40% rules below.
        val raw =
            minOf(
                maxOf(limit, longBlendMs),
                maxOf(cap.toDouble(), longBlendMs),
                C.MAX_FADE_TRACK_FRACTION * end,
                C.MAX_FADE_TRACK_FRACTION * nextDuration,
            )
        return max(raw, fadeFloor(end, nextDuration).toDouble())
    }

    /**
     * A mix on beats only, for a grid whose beats are trusted and whose bars are not. Nothing is anchored to a bar or a
     * phrase: the window ends on the last beat at or before the content end (no outro or other bar-derived exit), starts on
     * a beat, lasts a whole number of beats, and the incoming cue is moved onto a beat of its own track. The length is two
     * or four bars of [perBar] beats when the analyser reports a metre, else 8 or 16 beats. There is no phrase guarantee:
     * without a trusted bar phase the window can open on any beat of a bar.
     */
    private fun beatOnlyMix(
        trackId: String,
        duration: Long,
        position: Long,
        nextDuration: Long,
        out: TrackAnalysis,
        inc: TrackAnalysis,
        settings: PlannerSettings,
        perBar: Int?,
    ): AutomixPlan? {
        val beat = beatMs(out)
        val beats = out.beatTimesMs()
        val contentEnd = resolveContentEnd(out, duration)
        val endIndex = beats.indexOfLast { it <= contentEnd }
        if (beat <= 0.0 || endIndex < 0) return null
        // The window may end up to 2 beats before the content end. A longer tail (the ring-out the beat tracker leaves out) only
        // counts when it is quiet: a grid that merely stopped early would otherwise cut real music.
        val ringOut = tailIsRingOut(out, beats[endIndex], contentEnd)
        if (contentEnd - beats[endIndex] > endSnapLimitMs(beat, ringOut)) return null
        val endMs = beats[endIndex].toLong()

        val minFade = (C.MIN_FADE_BEATS * beat).coerceIn(C.MIN_FADE_FLOOR_MS, C.MIN_FADE_CEIL_MS)
        val maxFade = fadeCeiling(C.MAX_FADE_BEATS * beat, endMs.toDouble(), nextDuration, settings)

        val latest = incomingSkipLimit(nextDuration, inc)
        val cue = incomingCuePoint(inc, latest, nextDuration, bars = false)
        val audible = inc.audibleStartMs.toLong()
        val distinctMixIn = cue > audible + C.DISTINCT_MIX_IN_MS
        val lead = if (distinctMixIn) (cue - audible).toDouble() else 0.0
        val wanted = max(overlapMs(out, inc, contentEnd, nextDuration, barsTrusted = false).ms, lead + C.INTRO_FADE_SHARE * minFade)

        val reach = max(min(minFade, maxFade), fadeFloor(endMs.toDouble(), nextDuration).toDouble())
        var count = beatCount(wanted, beat, reach, maxFade, perBar, nextDuration / 2)

        // The mix may not open earlier than max(fade + 4 s, 18 s) before the end of the music.
        fun opensTooEarly(n: Int) = beats[endIndex - n] < contentEnd - max(n * beat + C.LEAD_EXTRA_MS, C.MIN_LEAD_MS.toDouble())
        while (count > 1 && endIndex - count >= 0 && opensTooEarly(count)) count--
        if (endIndex - count < 0) return null
        val startMs = beats[endIndex - count].toLong()
        val fadeMs = endMs - startMs
        // Whole beats can land one beat short of the floor when the incoming track is short; below 1 s nothing is a mix.
        if (fadeMs < max(C.MIN_VALID_WINDOW_MS, fadeFloor(endMs.toDouble(), nextDuration) - beat.toLong())) return null

        val incomingStart = if (distinctMixIn) max(audible, cue - fadeMs) else cue
        val cueMs = beatCue(inc, incomingStart, latest)

        return AutomixPlan(
            trackId = trackId,
            shouldStart = shouldStart(position, startMs, endMs, C.MIN_START_POSITION_MS),
            transitionStartMs = startMs,
            transitionEndMs = endMs,
            incomingCueMs = cueMs,
            fadeDurationMs = fadeMs,
            gainCurve = mixCurve(settings),
            style = PlanStyle.MIX,
            reason = REASON_BEAT_ONLY,
        )
    }

    /**
     * How far before the content end the last beat of the outgoing grid may be and still end a beat-only window: 2 beats, or when
     * the tail is a [ringOut] up to 8 s but at most 16 beats (see the constants).
     */
    internal fun endSnapLimitMs(
        beat: Double,
        ringOut: Boolean = true,
    ): Double {
        val short = C.BEAT_ONLY_END_SNAP_BEATS * beat
        if (!ringOut) return short
        return max(short, min(C.BEAT_ONLY_END_SNAP_MAX_MS.toDouble(), C.BEAT_ONLY_END_SNAP_MAX_BEATS * beat))
    }

    /** Mean energy of the tail [lastBeatMs, contentEnd) against the 16 s before the last beat; null without an energy curve. */
    internal fun tailEnergyRatio(
        out: TrackAnalysis,
        lastBeatMs: Int,
        contentEnd: Long,
    ): Double? {
        val curve = out.energyCurve ?: return null
        if (curve.stepMs <= 0 || curve.levels.isEmpty()) return null

        fun mean(
            fromMs: Long,
            toMs: Long,
        ): Double? {
            val first = (max(0L, fromMs) / curve.stepMs).toInt().coerceAtMost(curve.levels.size - 1)
            val last = (toMs / curve.stepMs).toInt().coerceIn(first, curve.levels.size - 1)
            val n = last - first + 1
            return if (n <= 0) null else (first..last).sumOf { curve.levels[it].toDouble() } / n
        }
        val tail = mean(lastBeatMs.toLong(), contentEnd) ?: return null
        val body = mean(lastBeatMs.toLong() - C.RING_OUT_BODY_MS, lastBeatMs.toLong()) ?: return null
        return if (body <= 0.0) null else tail / body
    }

    /** True when the tail after the last beat is quiet (see [tailEnergyRatio], [C.RING_OUT_MAX_ENERGY_RATIO]); false without proof. */
    internal fun tailIsRingOut(
        out: TrackAnalysis,
        lastBeatMs: Int,
        contentEnd: Long,
    ): Boolean = tailEnergyRatio(out, lastBeatMs, contentEnd)?.let { it <= C.RING_OUT_MAX_ENERGY_RATIO } ?: false

    /** The numbers behind a plan that found no window, for the `note=` of the log line. */
    private fun noWindowNote(
        trust: GridTrust,
        out: TrackAnalysis,
        duration: Long,
    ): String {
        val beats = out.beatTimesMs()
        val contentEnd = resolveContentEnd(out, duration)
        val beat = beatMs(out)
        val lastBeat = beats.lastOrNull { it <= contentEnd }
        val tail = lastBeat?.let { contentEnd - it }
        val ratio = lastBeat?.let { tailEnergyRatio(out, it, contentEnd) }
        val ringOut = lastBeat?.let { tailIsRingOut(out, it, contentEnd) } ?: false
        return "no window: trust=$trust beats=${beats.size} beatMs=${beat.toLong()} contentEnd=$contentEnd " +
            "lastBeat=${lastBeat ?: "none"} tailMs=${tail ?: "n/a"} tailEnergy=${ratio?.let { round(it * 100.0) / 100.0 } ?: "n/a"} " +
            "snapLimitMs=${endSnapLimitMs(beat, ringOut).toLong()}"
    }

    /**
     * Beats in the fade: a short run (2 bars, 8 beats when the metre is unknown) when that covers [wanted], else a long run
     * (4 bars, 16 beats), backed off to the short run or to what fits under [maxFade], and raised to a run that reaches
     * [minFade] (a fast track needs 16 beats to last 4 s). With a known [perBar] the fallback counts are whole bars where
     * they fit; whatever is chosen is a whole number of beats.
     */
    private fun beatCount(
        wanted: Double,
        beat: Double,
        minFade: Double,
        maxFade: Double,
        perBar: Int?,
        halfIncomingMs: Long,
    ): Int {
        val bar = perBar?.takeIf { it in C.MIN_BEATS_PER_BAR..C.MAX_BEATS_PER_BAR }
        val unit = bar ?: 1
        val short = 2 * (bar ?: C.BEATS_PER_BAR)
        val long = 4 * (bar ?: C.BEATS_PER_BAR)
        val fits = max(1, (maxFade / beat).toInt())
        var n = if (wanted <= short * beat) short else long
        if (n > fits) n = if (short <= fits) short else max(1, fits / unit * unit).coerceAtMost(fits)
        if (n * beat < minFade) {
            val reaching = listOf(short, long).firstOrNull { it <= fits && it * beat >= minFade }
            val inBars = ceil(minFade / beat / unit).toInt() * unit
            n = reaching ?: lastResortCount(minFade, beat, unit, fits, inBars, max(1, (halfIncomingMs / beat).toInt()))
        }
        return n
    }

    /**
     * The fewest whole beats that reach [minFade] when no 8/16 run does: whole bars if they fit under [fits] or [cap], else
     * the whole bars below that when they are within a beat of the floor, else plain beats. Never more than the larger of
     * [fits] and [cap] (half the incoming track), even if that leaves it up to a beat short of the floor.
     */
    private fun lastResortCount(
        minFade: Double,
        beat: Double,
        unit: Int,
        fits: Int,
        inBars: Int,
        cap: Int,
    ): Int {
        val top = max(fits, cap)
        if (inBars <= top) return inBars
        val needed = ceil(minFade / beat).toInt()
        val limit = min(needed, top)
        if (unit > 1) {
            val barred = limit / unit * unit
            if (barred >= unit && barred * beat >= minFade - beat) return barred
        }
        return limit
    }

    /**
     * The incoming cue of a beat-only mix: the beat of [inc] nearest [wanted], or the last beat at or before [latest] when
     * that is past the limit (the limit itself if no beat comes that early), so the cue stays on the grid.
     */
    private fun beatCue(
        inc: TrackAnalysis,
        wanted: Long,
        latest: Long,
    ): Long {
        val onBeat = nearestBeat(inc, wanted).coerceAtLeast(0L)
        if (onBeat <= latest) return onBeat
        return inc.beatTimesMs().lastOrNull { it <= latest }?.toLong() ?: latest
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
                if (c.timeMs - audibleStartOf(a) < C.EARLY_BEATS * beat) rank -= C.EARLY_PENALTY
                Ranked(c.timeMs, rank)
            }.sortedByDescending { it.rank }
    }

    /** Where the music is first heard: the audible start, or the first beat when that comes earlier. */
    private fun audibleStartOf(a: TrackAnalysis): Int = min(a.audibleStartMs, a.beats?.firstMs ?: a.audibleStartMs)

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
     * The point of the incoming track the mix aims for, never beyond [latest] ([incomingSkipLimit]: 25% of the track, at most 45 s in). Order: the best ranked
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
            if (from > 0L && from < duration - C.MIN_ANCHOR_CLEARANCE_MS) {
                beats.firstOrNull { it >= from }?.let { return within(latest, beats, it.toLong()) }
            }
            if (beats.size > eighthBar) return within(latest, beats, beats[eighthBar].toLong())
            return within(latest, beats, from)
        }

        val downbeats = a.downbeatTimesMs()
        val start = (a.introEndMs ?: a.audibleStartMs.takeIf { it > 0 } ?: a.beats?.firstMs ?: 0).toLong().coerceAtLeast(0L)
        if (start > 0L && start < duration - C.MIN_ANCHOR_CLEARANCE_MS) {
            downbeats.firstOrNull { it >= start }?.let { return within(latest, downbeats, it.toLong()) }
        }
        val phrases = a.phraseBoundariesMs
        if (phrases.size > 1 && phrases[1] > C.MIN_FADE_MS) return within(latest, downbeats, phrases[1].toLong())
        if (downbeats.isNotEmpty()) {
            // The eighth downbeat, or the last one when the grid is shorter (Obsidian's min(8, size - 1)). With fewer than eight
            // downbeats, Obsidian's own chain falls through to the anchor instead; keeping the cue on a downbeat is our choice.
            val index = min(C.BARS_PER_PHRASE_FALLBACK_INDEX, downbeats.size - 1)
            return within(latest, downbeats, downbeats[index].toLong())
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

    /** Pulls a start that overshoots the limit back in whole bars. */
    private fun capIncomingSkip(
        startMs: Long,
        latest: Long,
        beatMs: Double,
    ): Long {
        if (startMs <= latest) return startMs
        val over = startMs - latest
        val bar = C.BEATS_PER_BAR * beatMs
        val pulled = if (bar > 0.0) (ceil(over / bar) * bar).roundToLong() else over
        return max(0L, startMs - pulled).coerceAtMost(latest)
    }

    // ---- Fade length and alignment --------------------------------------------------------------------------------

    /** The plain overlap of a pair: its length in ms and whether it is a long blend (more than the ordinary 4 bars). */
    internal class Overlap(
        val ms: Double,
        val bars: Int,
        val long: Boolean,
    )

    /**
     * B2 tuning: the base overlap, in whole bars, from the song edges (see [BlendLength]): the shorter of the outgoing outro
     * and the incoming intro, 4 bars at the most unless the pair may take a long blend, 8 bars when it may (16 when both edges
     * are 16 bars long and steady). A pair may blend long without any rate change when its tempos are within 1% (after octave
     * folding, from the beat grids), both grids are trusted (beats and bars) and the keys do not clash on the Camelot wheel;
     * the drift the remaining gap causes is held to [C.DRIFT_BUDGET_MS]. [barsTrusted] false (a beat-only mix) never blends long.
     * Held to 4 s (6 s from 140 BPM) at the least and, for an ordinary blend, 12 s at the most. The caller further limits it.
     * This replaces Obsidian's 16-beat overlap (8 beats for close tempo and key), which gave the same-tempo pair the shorter one.
     */
    private fun overlapMs(
        out: TrackAnalysis,
        inc: TrackAnalysis,
        contentEnd: Long,
        nextDuration: Long,
        barsTrusted: Boolean,
        perBar: Int? = null,
    ): Overlap {
        val beat = beatMs(out)
        if (beat <= 0.0 || inc.bpm <= 0f) return Overlap(C.OVERLAP_FALLBACK_MS, 0, false)
        // The bar is the track's own metre (3/4, 6/8 ...) when the analyser reported one, else four beats.
        val barMs = (perBar?.takeIf { it in C.MIN_BEATS_PER_BAR..C.MAX_BEATS_PER_BAR } ?: C.BEATS_PER_BAR) * beat
        val gap = abs(1.0 - foldedTempoRatio(TempoMatcher.tempoBpm(out), TempoMatcher.tempoBpm(inc)))
        val gridsTrusted =
            out.beatConfidence >= C.MATCH_MIN_BEAT_CONFIDENCE && inc.beatConfidence >= C.MATCH_MIN_BEAT_CONFIDENCE && barsTrusted
        val longAllowed = gridsTrusted && gap <= C.SAME_TEMPO_GAP && KeyCompat.verdict(out, inc) != KeyVerdict.CLASH

        val outro = out.outroStartMs?.let { (contentEnd - it).toDouble() }?.takeIf { it > 0.0 }
        val intro = inc.introEndMs?.let { (it - inc.audibleStartMs).toDouble() }?.takeIf { it > 0.0 }
        val sixteen = C.BLEND_LONGEST_BARS * barMs
        val steady =
            longAllowed && MatchedMixPlanner.steady(out.energyCurve, contentEnd - sixteen, contentEnd.toDouble()) &&
                MatchedMixPlanner.steady(inc.energyCurve, inc.audibleStartMs.toDouble(), inc.audibleStartMs + sixteen)
        val maxMs = min(C.LONG_BLEND_MAX_MS, C.LONG_BLEND_TRACK_FRACTION * min(contentEnd, nextDuration))
        val bars = BlendLength.bars(outro, intro, barMs, longAllowed, steady, driftGap = gap, maxMs = maxMs)
        val floor = if (out.bpm >= C.FAST_TEMPO_BPM) C.OVERLAP_MIN_FAST_MS else C.OVERLAP_MIN_MS
        val long = bars > C.BLEND_SHORT_BARS
        val ceiling = if (long) C.LONG_BLEND_MAX_MS else C.MAX_FADE_MS.toDouble()
        return Overlap((bars * barMs).coerceIn(floor, ceiling), bars, long)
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

    /**
     * True while the position is inside the window `[start, end)`. A restored position at the start of the track never
     * triggers a mix: it has to be past [minPosition], or past the window start when the window opens earlier than that.
     */
    private fun shouldStart(
        position: Long,
        start: Long,
        end: Long,
        minPosition: Long,
    ): Boolean = position > min(minPosition, start) && position >= start && position < end

    /** Limits a fade so it never exceeds half the incoming track (a 3 s clip cannot carry an 8 s fade); at least 1 ms. */
    private fun limitByIncoming(
        fade: Long,
        nextDuration: Long,
    ): Long = min(fade, max(nextDuration / 2, 1L))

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
     * An incomplete analysis (`complete == false`, or a decode that ended well before the end) returns null here too.
     */
    private fun knownAnalysis(
        analysis: TrackAnalysis?,
        trackId: String,
        durationMs: Long,
    ): TrackAnalysis? {
        if (analysis == null || analysis.contentEndMs <= 0) return null
        // An analysis that is incomplete (nothing decoded, or cut short) is no analysis; the engine filters these too.
        if (!analysis.complete || analysis.isTruncated()) return null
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

    /**
     * Beats per bar as reported by the analyser, or null when it does not say. The analyser assumes four beats to the bar
     * today and reports no metre, so this is always null and the beat-only tier uses 8 / 16 beats. When the analysis core
     * exposes a metre, this is the only place to read it; tests inject one through [planWith].
     */
    private fun TrackAnalysis.reportedBeatsPerBar(): Int? = null
}
