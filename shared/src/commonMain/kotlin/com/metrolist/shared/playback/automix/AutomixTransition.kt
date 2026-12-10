/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Original code: the engine side of Automix. It turns a plan from [AutomixPlanner] into
 * the numbers a player needs, decides whether a transition is an Automix mix, and chooses what the progress bar shows. It has
 * no platform imports so that every rule here runs in the JVM tests; the Android engine only calls it.
 */

package com.metrolist.shared.playback.automix

import com.metrolist.shared.model.SongItem

/**
 * Engine-side numbers of one planned overlap, in milliseconds. [startMs] and [endMs] are positions on the outgoing track's
 * timeline; [cueMs] is the position on the incoming track where it starts playing.
 */
data class MixTiming(
    val trackId: String,
    val nextTrackId: String,
    val startMs: Long,
    val endMs: Long,
    val cueMs: Long,
    val curve: GainCurve,
    val reason: String,
    /** The phase B tempo decision; null when Match tempo is off. Only a matched one changes playback. */
    val match: MixMatch? = null,
) {
    val fadeMs: Long get() = endMs - startMs

    /** True when the incoming track is sped up and phase locked for this mix. */
    val isMatched: Boolean get() = match?.isMatched == true

    /** The incoming rate, relative to the user's speed: 1.0 unless this mix is matched. */
    val incomingRate: Float get() = if (isMatched) match?.incomingRate ?: 1f else 1f

    /** True when this timing was planned for exactly the transition [currentId] into [nextId]. */
    fun isFor(
        currentId: String?,
        nextId: String?,
    ): Boolean = currentId != null && nextId != null && trackId == currentId && nextTrackId == nextId

    /**
     * True when a mix should begin at [positionMs]: inside `[startMs, endMs)` and past the start-of-track guard. Nothing
     * else starts a mix (the same test as [AutomixPlan.shouldStart], applied to the plan each tick). The window end is part
     * of the test, so trailing silence or a seek past the window never starts one.
     */
    fun shouldStartAt(positionMs: Long): Boolean =
        positionMs > minOf(START_GUARD_MS, startMs) && positionMs >= startMs && positionMs < endMs

    /**
     * Fade progress 0..1 at [positionMs]. [fromMs] is where the fade actually began: [startMs], or later when the incoming
     * track was slow to render or the mix began inside the window, so the gains never jump. Past [endMs] it is 1.
     */
    fun progressAt(
        positionMs: Long,
        fromMs: Long = startMs,
    ): Float {
        val span = endMs - fromMs
        if (span <= 0L) return 1f
        return ((positionMs - fromMs).toFloat() / span).coerceIn(0f, 1f)
    }

    /**
     * Where the fade really runs when the incoming track is audible only at [actualPositionMs] of the outgoing track: the
     * planned start, or later when the incoming track was slow to render or the mix began inside the window. It ends at the
     * planned end, but never sooner than [MIN_LATE_FADE_MS] after it began. A start past the planned end therefore still
     * ramps over a short span instead of jumping to the end of the fade (a hard cut and a level step). That late ramp is the
     * one case where the outgoing track plays past `transitionEndMs`; it is held to [trackEndMs] (the outgoing duration), and
     * to the rest of the track when that is shorter than the ramp, so the fade never outlasts the song it fades.
     */
    fun fadeWindowFrom(
        actualPositionMs: Long,
        trackEndMs: Long = Long.MAX_VALUE,
    ): FadeWindow {
        val from = maxOf(startMs, actualPositionMs)
        val late = from + MIN_LATE_FADE_MS
        // With room left the ramp is at least MIN_LATE_FLOOR_MS (so a late start never jumps); with less than that left of the
        // track it ends with the track, however short.
        val end =
            when {
                endMs >= late -> endMs
                trackEndMs - from >= MIN_LATE_FLOOR_MS -> minOf(late, trackEndMs)
                else -> maxOf(trackEndMs, from + 1L)
            }
        return FadeWindow(startMs = from, endMs = end)
    }

    /**
     * The two gains (0..1) at fade [progress]: the plan's curve, with the headroom trim for the pair. [incomingCap] holds the
     * incoming gain at or below a level while the nudge of phase B4 corrects the beat (see [NudgePolicy]); 1 changes nothing.
     */
    fun gainsAt(
        progress: Float,
        incomingCap: Float = 1f,
    ): MixGains {
        val incoming = minOf(curve.incoming(progress), incomingCap)
        val outgoing = curve.outgoing(progress)
        val headroom = curve.headroom(incoming, outgoing)
        return MixGains(outgoing = outgoing * headroom, incoming = incoming * headroom)
    }

    companion object {
        /** A mix never starts in the first second of the outgoing track (or at its window start when that is earlier). */
        const val START_GUARD_MS = 1_000L

        /** The shortest ramp a late start gets, so the gains never step. */
        const val MIN_LATE_FADE_MS = 1_500L

        /** The shortest ramp when the outgoing track is about to end anyway. */
        const val MIN_LATE_FLOOR_MS = 300L
    }
}

/** The span of the outgoing track's timeline over which a mix actually fades. */
data class FadeWindow(
    val startMs: Long,
    val endMs: Long,
) {
    val lengthMs: Long get() = endMs - startMs
}

data class MixGains(
    val outgoing: Float,
    val incoming: Float,
)

/** The overlap numbers of this plan, or null when it has none: blocked, gapless, no next track, or an empty window. */
fun AutomixPlan.toMixTiming(): MixTiming? {
    if (blocked || isGapless || style == PlanStyle.BLOCKED) return null
    if (nextTrackId.isEmpty() || transitionEndMs <= transitionStartMs || fadeDurationMs <= 0L) return null
    return MixTiming(
        trackId = trackId,
        nextTrackId = nextTrackId,
        startMs = transitionStartMs,
        endMs = transitionEndMs,
        cueMs = incomingCueMs.coerceAtLeast(0L),
        curve = gainCurve,
        reason = reason,
        match = match,
    )
}

/** What the engine does about the next song transition. */
sealed interface AutomixDecision {
    /** Automix is off: the ordinary crossfade or gapless code runs, unchanged. */
    data object Inactive : AutomixDecision

    /** Automix is on but this transition does not overlap (gapless, repeat-one, stale plan...): no crossfade runs either. */
    data class NoMix(
        val why: String,
    ) : AutomixDecision

    data class Mix(
        val timing: MixTiming,
    ) : AutomixDecision
}

object AutomixTransitions {
    /** A position that moved this much more than playing explains is a seek, not a tick. */
    const val SEEK_TOLERANCE_MS = 1_000L

    /** The fastest playback speed the position can advance at, for telling a seek from normal progress. */
    const val MAX_PLAYBACK_SPEED = 4L

    /**
     * How far before the end of a track the engine must already poll its position finely: the earliest a window can open is
     * 18 s before the content end (planner constant), so 20 s covers it.
     */
    const val FINE_POLL_LEAD_MS = 20_000L

    /** Margin added to the distance from the window start to the end of the track when the lead follows the plan. */
    const val POLL_LEAD_MARGIN_MS = 2_000L

    /** No lead beyond this: a window that opens further back is simply started late. */
    const val MAX_POLL_LEAD_MS = 120_000L

    /**
     * Whether the transition into [nextId] is an Automix mix. [plan] is the latest plan; it is rejected when it was made
     * for another current or next track (a queue edit, a skip), so a stale plan never drives the engine.
     */
    fun decide(
        automixOn: Boolean,
        stopAfterCurrentSong: Boolean,
        repeatOne: Boolean,
        currentId: String?,
        nextId: String?,
        plan: AutomixPlan?,
    ): AutomixDecision {
        if (!automixOn) return AutomixDecision.Inactive
        if (stopAfterCurrentSong) return AutomixDecision.NoMix("stop-after-current-song")
        if (repeatOne) return AutomixDecision.NoMix(AutomixPlanner.REASON_REPEAT_ONE)
        if (currentId == null || nextId == null) return AutomixDecision.NoMix("no-next-track")
        if (plan == null) return AutomixDecision.NoMix("no-plan")
        if (!isPlanFor(plan, currentId, nextId)) return AutomixDecision.NoMix("stale-plan")
        val timing = plan.toMixTiming() ?: return AutomixDecision.NoMix(plan.reason)
        return AutomixDecision.Mix(timing)
    }

    /**
     * True when the position went from [previousMs] (seen at [previousAtMs] on the clock) to [positionMs] (at [nowMs]) by more
     * than playing alone can explain: any move back, or a move forward beyond the elapsed time at the fastest speed. The
     * plan must be made again after a seek, because the best mix-out point may now be behind the playhead.
     */
    fun isSeek(
        previousMs: Long,
        previousAtMs: Long,
        wasPlaying: Boolean,
        positionMs: Long,
        nowMs: Long,
    ): Boolean {
        val moved = positionMs - previousMs
        val explained = if (wasPlaying) (nowMs - previousAtMs).coerceAtLeast(0L) * MAX_PLAYBACK_SPEED else 0L
        return moved < -SEEK_TOLERANCE_MS || moved > explained + SEEK_TOLERANCE_MS
    }

    /**
     * Whether the transition's next song is one the engine can mix into: the song right after the current one, the one the
     * preload prepares. At the end of a repeat-all queue the next index wraps to the start; that song is never preloaded, so
     * no mix could happen and none is planned or shown.
     */
    fun nextIsPreloadable(
        currentIndex: Int,
        nextIndex: Int?,
    ): Boolean = nextIndex != null && nextIndex == currentIndex + 1

    /**
     * True when the playhead is already past the end of this mix window although no mix ran (a seek that a coarse background
     * tick missed, or one past the window): the plan is made again once from the new position. Never true for a window that
     * ends at the end of the track, where there is nothing left to plan.
     */
    fun windowMissed(
        timing: MixTiming,
        positionMs: Long,
        durationMs: Long,
    ): Boolean = positionMs >= timing.endMs && positionMs < durationMs - SEEK_TOLERANCE_MS

    /**
     * How far before the end of a track of [durationMs] the position must be polled finely (100 ms) so that a mix window
     * opening at [windowStartMs] is not started late: the distance from the window start to the end, plus a margin. At least
     * [FINE_POLL_LEAD_MS], the lead that covers the no-analysis plans, and at most [MAX_POLL_LEAD_MS].
     */
    fun pollLeadMs(
        durationMs: Long,
        windowStartMs: Long?,
    ): Long {
        val needed = if (windowStartMs == null) 0L else durationMs - windowStartMs + POLL_LEAD_MARGIN_MS
        return needed.coerceIn(FINE_POLL_LEAD_MS, MAX_POLL_LEAD_MS)
    }

    /** A plan belongs to exactly one pair of tracks. */
    fun isPlanFor(
        plan: AutomixPlan,
        currentId: String?,
        nextId: String?,
    ): Boolean = currentId != null && nextId != null && plan.trackId == currentId && plan.nextTrackId == nextId

    /**
     * The window the progress bar marks. With Automix off it is [crossfadeWindow], today's plain crossfade window, untouched
     * (and null when crossfade is off too). With Automix on it is the plan's window, or null when there is no plan, the plan
     * is for other tracks, or nothing overlaps.
     */
    fun plannedWindow(
        automixOn: Boolean,
        crossfadeWindow: PlannedMixWindow?,
        stopAfterCurrentSong: Boolean,
        repeatOne: Boolean,
        currentId: String?,
        nextId: String?,
        plan: AutomixPlan?,
    ): PlannedMixWindow? {
        if (!automixOn) return crossfadeWindow
        if (decide(true, stopAfterCurrentSong, repeatOne, currentId, nextId, plan) !is AutomixDecision.Mix) return null
        return plan?.toPlannedMixWindow()
    }

    /**
     * Plans the transition from [current] into [next]. Only analyses the planner can trust are passed on: a missing,
     * incomplete, truncated or inconsistent one counts as no analysis, which gives the planner's fallback path.
     */
    fun plan(
        current: SongItem,
        currentDurationMs: Long,
        next: SongItem?,
        currentAnalysis: TrackAnalysis?,
        nextAnalysis: TrackAnalysis?,
        positionMs: Long,
        repeatOne: Boolean,
        sameAlbumGapless: Boolean,
        matchTempo: Boolean = false,
    ): AutomixPlan =
        AutomixPlanner.plan(
            current = current.toPlannerTrack(currentDurationMs),
            next = next?.toPlannerTrack((next.duration ?: 0L).coerceAtLeast(0L) * 1_000L),
            currentAnalysis = currentAnalysis.usableForPlanning(),
            nextAnalysis = nextAnalysis.usableForPlanning(),
            positionMs = positionMs,
            // The user's crossfade length is not an input: Automix always takes its own fade, from the analysis or, without
            // one, the planner's fixed fallback.
            settings = PlannerSettings(dynamicAnalysis = true, matchTempo = matchTempo),
            queue = PlannerQueueState(repeatOne = repeatOne, sameAlbumGapless = sameAlbumGapless),
        )

    /** One line for the log: everything the owner needs to check a mix against what was heard. */
    fun describe(
        plan: AutomixPlan,
        currentAnalysed: Boolean,
        nextAnalysed: Boolean,
    ): String =
        "plan cur=${plan.trackId} next=${plan.nextTrackId} style=${plan.style} reason=${plan.reason} " +
            "start=${plan.transitionStartMs} end=${plan.transitionEndMs} fade=${plan.fadeDurationMs} cue=${plan.incomingCueMs} " +
            "curve=${plan.gainCurve.riseShape}/${plan.gainCurve.fallShape} blocked=${plan.blocked} " +
            "analysis=cur:$currentAnalysed,next:$nextAnalysed" + describeMatch(plan.match) +
            (if (plan.note.isEmpty()) "" else " note=(${plan.note})")

    // MetroLoop: Automix phase B. Only plans made with "Match tempo" on carry a match, so the line is unchanged when it is off.
    private fun tenth(value: Double): Double = kotlin.math.round(value * 10.0) / 10.0

    private fun describeMatch(match: MixMatch?): String =
        if (match == null) {
            ""
        } else {
            " match=${match.tier} rate=${match.incomingRate} octave=${match.octave} bpm=${tenth(match.outgoingBpm)}->" +
                "${tenth(match.incomingBpm)} bars=${match.longBlendBars} beats=${match.blendBeats} why=${match.reason}" +
                (if (match.detail.isEmpty()) "" else " (${match.detail})")
        }
}

/** An analysis the planner may use: whole, consistent, not cut short. The store only returns such analyses; this is a guard. */
fun TrackAnalysis?.usableForPlanning(): TrackAnalysis? = this?.takeIf { it.complete && !it.isTruncated() && it.isConsistent() }

internal fun SongItem.toPlannerTrack(durationMs: Long): PlannerTrack =
    PlannerTrack(
        id = id,
        durationMs = durationMs.coerceAtLeast(0L),
        title = title,
        artist = artists.joinToString(", ") { it.name },
        album = album?.name.orEmpty(),
    )
