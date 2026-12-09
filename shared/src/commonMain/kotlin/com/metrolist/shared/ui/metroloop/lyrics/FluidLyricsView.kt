/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style: stub (T22). Its own task replaces this file, draws the style and flips [FluidLyricsReady]. While the flag is
 * false the host never calls this and Metrolist's own lyrics view draws (the Lyrics page locks nothing for this style either).
 * Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source
 * copied.
 */

@file:Suppress("FunctionName", "UNUSED_PARAMETER")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.runtime.Composable

/** False until the Fluid renderer lands. Flip it in the same change that implements [FluidLyricsView]. */
internal val FluidLyricsReady: Boolean get() = false

@Composable
internal fun FluidLyricsView(params: LyricsHostParams) {
    error("The Fluid lyrics renderer is not built yet; FluidLyricsReady must stay false until it is.")
}
