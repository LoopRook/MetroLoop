/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Timeline lyrics style: stub (T22). Its own task replaces this file, flips [TimelineLyricsReady] and draws the style. Until then the
 * style behaves as Metrolist's own lyrics view. Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009);
 * re-implemented from recorded parameters, no source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics

import androidx.compose.runtime.Composable

/** False until the Timeline renderer lands; the host treats the style as Metrolist's while this is false. */
internal val TimelineLyricsReady: Boolean get() = false

@Composable
internal fun TimelineLyricsView(params: LyricsHostParams) {
    MetrolistLyricsFallback(params)
}
