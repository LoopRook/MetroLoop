/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the four Kinetic layout presets and the disc size.
 * Re-implemented from recorded numbers; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import kotlin.math.max
import kotlin.math.min

/** Which of the four layouts was chosen. */
enum class KineticLayoutPreset { LANDSCAPE_EXPANDED, TABLET_PORTRAIT, LANDSCAPE_COMPACT, PHONE_PORTRAIT }

/** Sizes of the Kinetic stage. Every length is in dp, every text size in sp. */
data class KineticMetrics(
    val preset: KineticLayoutPreset,
    /** Cells per row: pass to [KineticPlanner.plan]. */
    val maxCharsPerRow: Int,
    val primarySp: Float,
    val primaryLineHeightSp: Float,
    val connectorSp: Float,
    val strokeDp: Float,
    /** The widest the stage gets, however wide the screen. */
    val maxStageWidthDp: Float,
    val topClearanceDp: Float,
    val bottomClearanceDp: Float,
    val horizontalPaddingDp: Float,
    val rowSpacingDp: Float,
    val wordSpacingDp: Float,
    /** Height of the trailing cursor pill. */
    val cursorHeightDp: Float,
    val isLandscape: Boolean,
) {
    /** Room kept free after the last word of a block for the trailing cursor (it grows from [CURSOR_MIN_WIDTH_DP] to [cursorMaxWidthDp]). */
    val cursorReserveDp: Float get() = if (isLandscape) 50f else 62f
    val cursorSpacerDp: Float get() = if (isLandscape) 8f else 10f
    val cursorMaxWidthDp: Float get() = if (isLandscape) 42f else 52f

    /** Width the blocks are laid out in. At least 160 dp, however narrow the screen. */
    fun stageWidthDp(screenWidthDp: Float): Float =
        max(min(screenWidthDp - 2f * horizontalPaddingDp, maxStageWidthDp) - STAGE_INSET_DP, MIN_STAGE_WIDTH_DP)

    companion object {
        const val CURSOR_MIN_WIDTH_DP = 7f
        private const val STAGE_INSET_DP = 16f
        private const val MIN_STAGE_WIDTH_DP = 160f
    }
}

/**
 * Picks the layout for a window of [widthDp] x [heightDp]. [statusTopDp] and [navBottomDp] are the system bar insets.
 * Order: a big landscape window (840 x 500 or more), then a portrait window 600 wide or more (tablet), then any other
 * landscape window, else the phone.
 */
fun resolveKineticMetrics(
    widthDp: Float,
    heightDp: Float,
    statusTopDp: Float = 0f,
    navBottomDp: Float = 0f,
): KineticMetrics {
    val landscape = widthDp > heightDp
    return when {
        landscape && widthDp >= 840f && heightDp >= 500f -> {
            KineticMetrics(
                KineticLayoutPreset.LANDSCAPE_EXPANDED,
                18,
                38f,
                42f,
                22f,
                2f,
                640f,
                max(74f, statusTopDp + 48f),
                max(96f, navBottomDp + 72f),
                24f,
                4f,
                10f,
                36f,
                true,
            )
        }

        widthDp >= 600f && !landscape -> {
            KineticMetrics(
                KineticLayoutPreset.TABLET_PORTRAIT,
                16,
                44f,
                48f,
                25f,
                2f,
                620f,
                max(108f, statusTopDp + 64f),
                max(112f, navBottomDp + 78f),
                28f,
                5f,
                10f,
                40f,
                false,
            )
        }

        landscape -> {
            KineticMetrics(
                KineticLayoutPreset.LANDSCAPE_COMPACT,
                17,
                27f,
                30f,
                15f,
                1.5f,
                480f,
                max(68f, statusTopDp + 48f),
                max(84f, navBottomDp + 64f),
                14f,
                3f,
                8f,
                25f,
                true,
            )
        }

        else -> {
            KineticMetrics(
                KineticLayoutPreset.PHONE_PORTRAIT,
                16,
                31f,
                35f,
                18f,
                1.75f,
                460f,
                max(112f, statusTopDp + 68f),
                max(108f, navBottomDp + 76f),
                18f,
                3f,
                8f,
                28f,
                false,
            )
        }
    }
}

/** Where the artwork disc sits and how big it is. Diameters in dp. */
data class KineticDisc(
    val diameterDp: Float,
    val maxDiameterDp: Float,
    /** The recorded lower limit of [diameterDp]; the disc is never drawn smaller than this (or the width). */
    val minDiameterDp: Float = diameterDp,
)

/**
 * Size of the artwork disc behind the active block. [activeBlockHeightDp] is the measured height of the active block (120 is
 * the default before one is measured). Portrait: the disc grows with the block, between a minimum and a maximum that follow
 * the width and the free height. Landscape: it sits in the left 41% of the free width.
 *
 * Landscape uses [availableHeightDp] as the height the recorded rule calls H'; the notes do not say how H' is derived, so this
 * is an assumption to check on a device.
 */
fun resolveKineticDisc(
    metrics: KineticMetrics,
    widthDp: Float,
    heightDp: Float,
    activeBlockHeightDp: Float = DEFAULT_ACTIVE_BLOCK_HEIGHT_DP,
    safeStartDp: Float = 0f,
    safeEndDp: Float = 0f,
): KineticDisc {
    val available = max(heightDp - metrics.topClearanceDp - metrics.bottomClearanceDp, 0f)
    return if (!metrics.isLandscape) {
        val minDiameter = min(0.7f * widthDp, 0.36f * available).coerceIn(195f, 270f)
        val maxDiameter = min(0.88f * widthDp, 0.52f * available).coerceIn(220f, 430f)
        KineticDisc((activeBlockHeightDp + 86f).coerceIn(minDiameter, max(minDiameter, maxDiameter)), maxDiameter, minDiameter)
    } else {
        val left = max(widthDp - safeStartDp - safeEndDp, 300f) * 0.41f
        val maxDiameter = min(0.86f * left, 0.84f * available).coerceIn(180f, 380f)
        val diameter = min(0.78f * left, 0.74f * available).coerceIn(160f, 260f)
        KineticDisc(diameter, maxDiameter, 160f)
    }
}

private const val DEFAULT_ACTIVE_BLOCK_HEIGHT_DP = 120f
