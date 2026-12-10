/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Timeline lyrics style (T29): which measured ribbon may be drawn. Ours; the original
 * has no counterpart.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsFace

/**
 * What a ribbon build is made from: the plan, the metrics, the text cache (one per song and typography) and the stage width.
 * The plan and the cache are compared by identity, so a new song, a new provider or an offset change is always a new key.
 */
internal class TimelineBuildKey(
    val plan: TimelinePlan,
    val metrics: TimelineMetrics,
    val textCache: Any,
    val widthDp: Float,
) {
    fun sameAs(other: TimelineBuildKey): Boolean =
        plan === other.plan && textCache === other.textCache && metrics == other.metrics && widthDp == other.widthDp
}

/** A plan with the faces and the ribbon layout made from it, published together so the three always match. */
internal class TimelineBuilt(
    val key: TimelineBuildKey,
    val faces: Array<LyricsFace>,
    val world: TimelineWorld,
) {
    val plan: TimelinePlan get() = key.plan
}

/**
 * The build to draw for [key]: [published] only when it was made from exactly this key. While a new song, provider, offset
 * or size is still being measured there is none, so the old song's ribbon is never drawn for the new one.
 */
internal fun timelineBuildFor(
    published: TimelineBuilt?,
    key: TimelineBuildKey,
): TimelineBuilt? = published?.takeIf { it.key.sameAs(key) }
