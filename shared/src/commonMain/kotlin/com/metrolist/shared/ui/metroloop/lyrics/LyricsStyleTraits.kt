/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Lyrics style traits (T22). Pure: what each lyrics style draws for itself, so the backdrop gating (T31), the translation line
 * and the Lyrics settings locks read one table. Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009);
 * re-implemented from recorded parameters, no source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.settings.MetroLoopLyricsStyle

data class LyricsStyleTraits(
    /** Kinetic and Timeline draw their own opaque backdrop, so the player's mesh and contrast scrim are hidden. */
    val ownsBackdrop: Boolean,
    /** Every fork style blurs its own unfocused lines, so Metrolist's progressive blur is locked. */
    val ownsLineBlur: Boolean,
    /** Only Fluid draws a second (translation or romanization) line in v1. */
    val showsTranslation: Boolean,
    /** The style has its own browse and resume behaviour. */
    val supportsBrowse: Boolean,
)

private val MetrolistTraits =
    LyricsStyleTraits(
        ownsBackdrop = false,
        ownsLineBlur = false,
        showsTranslation = false,
        supportsBrowse = false,
    )

private val FluidTraits =
    LyricsStyleTraits(
        ownsBackdrop = false,
        ownsLineBlur = true,
        showsTranslation = true,
        supportsBrowse = true,
    )

private val OpaqueStyleTraits =
    LyricsStyleTraits(
        ownsBackdrop = true,
        ownsLineBlur = true,
        showsTranslation = false,
        supportsBrowse = true,
    )

fun traitsOf(style: MetroLoopLyricsStyle): LyricsStyleTraits =
    when (style) {
        MetroLoopLyricsStyle.METROLIST -> MetrolistTraits
        MetroLoopLyricsStyle.FLUID -> FluidTraits
        MetroLoopLyricsStyle.KINETIC, MetroLoopLyricsStyle.TIMELINE -> OpaqueStyleTraits
    }
