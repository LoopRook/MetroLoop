/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Window semantics after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the transition window shown on the progress bar.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.playback.automix

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The span of the current track in which the next song is mixed in, in absolute milliseconds.
 * The progress bar turns it into the mix marker. [trackId] names the track the window belongs to,
 * so a window left over from the previous song is never drawn on the next one.
 */
data class PlannedMixWindow(
    val trackId: String,
    val startMs: Long,
    val endMs: Long,
    // Where the incoming track starts. Zero for plain crossfade; Automix fills it in.
    val incomingCueMs: Long = 0L,
    val isRealMix: Boolean = false,
    val reason: String = "",
    // The track this window leads into, so a window made before a queue edit can be rejected. Empty when unknown.
    val nextTrackId: String = "",
)

/** Reason string of the window published for ordinary crossfade. */
const val PLANNED_MIX_REASON_CROSSFADE = "crossfade"

/** A flow that never publishes a window: the default for platforms without a producer. */
val NoPlannedMixWindow: StateFlow<PlannedMixWindow?> = MutableStateFlow<PlannedMixWindow?>(null).asStateFlow()

/**
 * Window for ordinary crossfade with no Automix: `[duration - fade, duration]`.
 * Null when no crossfade will happen ([crossfadeDurationMs] 0, which the caller uses for crossfade off,
 * same-album gapless, repeat-one and stop-after-song) or when the duration is unknown.
 */
fun plainCrossfadeMixWindow(
    trackId: String?,
    durationMs: Long,
    crossfadeDurationMs: Long,
): PlannedMixWindow? {
    if (trackId == null || durationMs <= 0L || crossfadeDurationMs <= 0L) return null
    val fade = minOf(crossfadeDurationMs, durationMs)
    return PlannedMixWindow(
        trackId = trackId,
        startMs = durationMs - fade,
        endMs = durationMs,
        reason = PLANNED_MIX_REASON_CROSSFADE,
    )
}
