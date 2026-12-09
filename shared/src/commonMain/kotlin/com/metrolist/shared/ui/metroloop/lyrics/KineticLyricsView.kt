/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Kinetic lyrics style: stub (T22). Its own task replaces this file, draws the style and flips [KineticLyricsReady]. While the flag is
 * false the host never calls this and Metrolist's own lyrics view draws (the Lyrics page locks nothing for this style either).
 * Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source
 * copied.
 */

@file:Suppress("FunctionName", "UNUSED_PARAMETER")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.runtime.Composable

/** False until the Kinetic renderer lands. Flip it in the same change that implements [KineticLyricsView]. */
internal val KineticLyricsReady: Boolean get() = false

@Composable
internal fun KineticLyricsView(params: LyricsHostParams) {
    error("The Kinetic lyrics renderer is not built yet; KineticLyricsReady must stay false until it is.")
}
