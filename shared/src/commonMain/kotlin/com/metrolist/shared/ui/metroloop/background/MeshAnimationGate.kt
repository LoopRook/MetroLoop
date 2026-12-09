/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.background

/** The sheet counts as moving while its expansion is above this and at most [MESH_MORPH_MAX]. */
internal const val MESH_MORPH_MIN = 0.01f
internal const val MESH_MORPH_MAX = 0.99f

/** Longest frame step the mesh clock accepts, in milliseconds. Longer gaps (stalls, resume) advance by this much. */
internal const val MESH_MAX_FRAME_MS = 50L

/** Colour retarget tween, in milliseconds. */
internal const val MESH_COLOR_TWEEN_MS = 1400

/** True while the bottom sheet is between collapsed and expanded, so a drag keeps the mesh moving. */
internal fun isSheetMidMorph(sheetProgress: Float): Boolean = sheetProgress > MESH_MORPH_MIN && sheetProgress <= MESH_MORPH_MAX

/**
 * Whether the mesh clock runs. Otherwise the last frame stays on screen.
 *
 * Frozen when Live Background is off, motion is reduced, the player is not visible or an opaque video
 * cover hides the background. Otherwise it runs while music plays, and also while the sheet is being
 * dragged or settling so the pause state never makes the drag look dead.
 */
internal fun shouldAnimateMeshBackground(
    live: Boolean,
    reducedMotion: Boolean,
    playerVisible: Boolean,
    occluded: Boolean,
    playing: Boolean,
    sheetProgress: Float,
): Boolean = live && !reducedMotion && playerVisible && !occluded && (playing || isSheetMidMorph(sheetProgress))

/** Seconds to add to the mesh clock for a frame step of [deltaNanos]; negative steps count as zero, long ones are capped. */
internal fun meshTimeStepSeconds(deltaNanos: Long): Float {
    val maxNanos = MESH_MAX_FRAME_MS * 1_000_000L
    return deltaNanos.coerceIn(0L, maxNanos) / 1_000_000_000f
}
