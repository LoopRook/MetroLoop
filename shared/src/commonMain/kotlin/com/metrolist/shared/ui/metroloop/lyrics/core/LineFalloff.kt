/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): how lines fade, blur and shrink with distance from the focus.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.math.abs

/**
 * Fluid style falloff. `distance` is how many lines a line is from the focus line (the sign does not matter).
 * Blur is in dp and the caller must gate it on the platform (API 31+).
 */
object FluidFalloff {
    /** The farthest distance with its own step; farther lines use it. */
    const val MAX_DISTANCE = 4

    private val alphaByDistance = floatArrayOf(1f, 0.8f, 0.7f, 0.58f, 0.46f)
    private val blurByDistance = floatArrayOf(0f, 1f, 1f, 1.7f, 2.4f)

    const val UNSYNCED_ALPHA = 0.95f
    const val BROWSING_ALPHA = 0.8f
    const val ACTIVE_SCALE = 1f
    const val INACTIVE_SCALE = 0.98f
    const val PRESSED_SCALE = 0.96f

    private fun step(distance: Int): Int = abs(distance).coerceAtMost(MAX_DISTANCE)

    /** Lines of a song with no timing are drawn at 0.95; while the user browses every line is 0.8; else by distance. */
    fun alpha(
        distance: Int,
        synced: Boolean,
        browsing: Boolean,
    ): Float =
        when {
            !synced -> UNSYNCED_ALPHA
            browsing -> BROWSING_ALPHA
            else -> alphaByDistance[step(distance)]
        }

    /** Only synced, blur-enabled, inactive lines outside browsing are blurred. */
    fun blurDp(
        distance: Int,
        synced: Boolean,
        blurEnabled: Boolean,
        browsing: Boolean,
        active: Boolean,
    ): Float = if (!synced || !blurEnabled || browsing || active) 0f else blurByDistance[step(distance)]

    fun scale(
        active: Boolean,
        pressed: Boolean,
    ): Float =
        when {
            pressed -> PRESSED_SCALE
            active -> ACTIVE_SCALE
            else -> INACTIVE_SCALE
        }
}

/**
 * Kinetic style falloff. Blocks are whole lyric blocks, so `distance` counts blocks. [upcoming] is true for a
 * block that has not been sung yet.
 */
object KineticFalloff {
    private val blurLevels = floatArrayOf(0f, 1.15f, 1.85f, 2.5f)
    const val MAX_BLUR_STEP = 3

    const val ACTIVE_ALPHA = 1f
    const val BROWSING_ALPHA = 0.8f
    const val UNSYNCED_ALPHA = 0.92f
    const val ACTIVE_SCALE = 1f
    const val BACKGROUND_ACTIVE_SCALE = 0.88f
    const val BROWSING_SCALE = 0.88f
    const val UNSYNCED_SCALE = 0.9f

    /** Order of precedence: unsynced, active, browsing, then by distance. */
    fun alpha(
        distance: Int,
        active: Boolean,
        upcoming: Boolean,
        synced: Boolean,
        browsing: Boolean,
    ): Float =
        when {
            !synced -> {
                UNSYNCED_ALPHA
            }

            active -> {
                ACTIVE_ALPHA
            }

            browsing -> {
                BROWSING_ALPHA
            }

            else -> {
                when (abs(distance)) {
                    0, 1 -> if (upcoming) 0.46f else 0.36f
                    2 -> 0.26f
                    else -> 0.14f
                }
            }
        }

    fun scale(
        distance: Int,
        active: Boolean,
        backgroundVocal: Boolean,
        synced: Boolean,
        browsing: Boolean,
    ): Float =
        when {
            !synced -> {
                UNSYNCED_SCALE
            }

            active -> {
                if (backgroundVocal) BACKGROUND_ACTIVE_SCALE else ACTIVE_SCALE
            }

            browsing -> {
                BROWSING_SCALE
            }

            else -> {
                when (abs(distance)) {
                    0, 1 -> 0.85f
                    2 -> 0.78f
                    else -> 0.72f
                }
            }
        }

    /** Blur in dp for a block, with the same gating as [FluidFalloff.blurDp]. */
    fun blurDp(
        distance: Int,
        synced: Boolean,
        blurEnabled: Boolean,
        browsing: Boolean,
        active: Boolean,
    ): Float = if (!synced || !blurEnabled || browsing || active) 0f else blurLevels[abs(distance).coerceAtMost(MAX_BLUR_STEP)]
}
