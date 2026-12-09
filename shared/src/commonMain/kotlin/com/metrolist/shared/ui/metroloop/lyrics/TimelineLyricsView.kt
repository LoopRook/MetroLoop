/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Timeline lyrics style: stub (T22). Its own task replaces this file, draws the style and flips [TimelineLyricsReady]. While the flag is
 * false the host never calls this and Metrolist's own lyrics view draws (the Lyrics page locks nothing for this style either).
 * Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded parameters, no source
 * copied.
 */

@file:Suppress("FunctionName", "UNUSED_PARAMETER")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.runtime.Composable

/** False until the Timeline renderer lands. Flip it in the same change that implements [TimelineLyricsView]. */
internal val TimelineLyricsReady: Boolean get() = false

@Composable
internal fun TimelineLyricsView(params: LyricsHostParams) {
    error("The Timeline lyrics renderer is not built yet; TimelineLyricsReady must stay false until it is.")
}
