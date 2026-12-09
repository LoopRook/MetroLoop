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
) {
    val fadeMs: Long get() = endMs - startMs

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

    /** The two gains (0..1) at fade [progress]: the plan's curve, with the headroom trim for the pair. */
    fun gainsAt(progress: Float): MixGains {
        val incoming = curve.incoming(progress)
        val outgoing = curve.outgoing(progress)
        val headroom = curve.headroom(incoming, outgoing)
        return MixGains(outgoing = outgoing * headroom, incoming = incoming * headroom)
    }

    companion object {
        /** A mix never starts in the first second of the outgoing track (or at its window start when that is earlier). */
        const val START_GUARD_MS = 1_000L
    }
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
    /** The fade seconds used by the planner's timed fallback follow the crossfade length, kept within the planner's 4-30 s. */
    const val FALLBACK_FADE_MIN_SEC = 4
    const val FALLBACK_FADE_MAX_SEC = 30

    /**
     * How far before the end of a track the engine must already poll its position finely: the earliest a window can open is
     * 18 s before the content end (planner constant), so 20 s covers it.
     */
    const val FINE_POLL_LEAD_MS = 20_000L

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
        fallbackFadeSec: Int,
    ): AutomixPlan =
        AutomixPlanner.plan(
            current = current.toPlannerTrack(currentDurationMs),
            next = next?.toPlannerTrack((next.duration ?: 0L).coerceAtLeast(0L) * 1_000L),
            currentAnalysis = currentAnalysis.usableForPlanning(),
            nextAnalysis = nextAnalysis.usableForPlanning(),
            positionMs = positionMs,
            settings =
                PlannerSettings(
                    dynamicAnalysis = true,
                    fallbackFadeSec = fallbackFadeSec.coerceIn(FALLBACK_FADE_MIN_SEC, FALLBACK_FADE_MAX_SEC),
                ),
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
            "analysis=cur:$currentAnalysed,next:$nextAnalysed"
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
