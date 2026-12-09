/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's four layout presets. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.max

enum class TimelinePreset { TABLET_LANDSCAPE, TABLET_PORTRAIT, PHONE_LANDSCAPE, PHONE_PORTRAIT }

/**
 * Sizes of the Timeline stage. Every length is in dp and every text size in sp, so a layout built from them
 * does not depend on the screen density.
 */
data class TimelineMetrics(
    val preset: TimelinePreset,
    val primaryTextSp: Float,
    val primaryLineHeightSp: Float,
    val previewTextSp: Float,
    val previewLineHeightSp: Float,
    val wordSpacingDp: Float,
    val railOffsetDp: Float,
    /** How far one phrase sits above the one before it. */
    val stepDropDp: Float,
    /** The horizontal run of the S-shaped connector between two phrases. */
    val connectorSpanDp: Float,
    val ringRadiusDp: Float,
    val ringStrokeDp: Float,
    val lineStrokeDp: Float,
    val edgePaddingDp: Float,
    val topClearanceDp: Float,
    val bottomClearanceDp: Float,
) {
    /** The ring is drawn smaller than the layout radius: clamp(radius * 0.74, 8.2, 10.6). */
    val drawnRingRadiusDp: Float get() = (ringRadiusDp * 0.74f).coerceIn(8.2f, 10.6f)
    val drawnRingStrokeDp: Float get() = ringStrokeDp.coerceIn(2.8f, 3.6f)

    /** The space between two dots of an instrumental phrase. */
    val dotSpacingDp: Float get() = (ringRadiusDp * 3.1f).coerceIn(36f, 48f)
}

/** Below this the shortest screen side makes a phone. */
const val TIMELINE_TABLET_MIN_DP = 600f

/**
 * Picks the preset for a screen of [widthDp] x [heightDp] (the stage area), with the status bar [statusTopDp]
 * and the navigation bar [navBottomDp] insets. Non-positive sizes are treated as 1 dp, never a crash.
 */
fun resolveTimelineMetrics(
    widthDp: Float,
    heightDp: Float,
    statusTopDp: Float = 0f,
    navBottomDp: Float = 0f,
): TimelineMetrics {
    val w = max(widthDp, 1f)
    val h = max(heightDp, 1f)
    val top = max(statusTopDp, 0f)
    val bottom = max(navBottomDp, 0f)
    val tablet = minOf(w, h) >= TIMELINE_TABLET_MIN_DP
    val landscape = w > h
    return when {
        tablet && landscape -> {
            TimelineMetrics(
                TimelinePreset.TABLET_LANDSCAPE,
                28f,
                38f,
                19f,
                27f,
                17f,
                18f,
                88f,
                156f,
                13.8f,
                3.5f,
                8.8f,
                38f,
                max(72f, top + 44f),
                max(92f, bottom + 68f),
            )
        }

        tablet -> {
            TimelineMetrics(
                TimelinePreset.TABLET_PORTRAIT,
                26f,
                35f,
                18f,
                25f,
                15f,
                17f,
                82f,
                124f,
                12.8f,
                3.3f,
                8.2f,
                30f,
                max(96f, top + 58f),
                max(102f, bottom + 72f),
            )
        }

        landscape -> {
            TimelineMetrics(
                TimelinePreset.PHONE_LANDSCAPE,
                24f,
                32f,
                16f,
                22f,
                14f,
                15f,
                (0.165f * h).coerceIn(60f, 74f),
                122f,
                12f,
                3.1f,
                7.6f,
                24f,
                max(58f, top + 40f),
                max(74f, bottom + 54f),
            )
        }

        else -> {
            TimelineMetrics(
                TimelinePreset.PHONE_PORTRAIT,
                22f,
                30f,
                15f,
                21f,
                12f,
                15f,
                (0.082f * h).coerceIn(64f, 78f),
                88f,
                11.6f,
                3f,
                7.4f,
                18f,
                max(96f, top + 56f),
                max(98f, bottom + 70f),
            )
        }
    }
}
