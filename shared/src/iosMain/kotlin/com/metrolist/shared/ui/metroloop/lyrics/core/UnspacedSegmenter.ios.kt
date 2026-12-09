/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): word breaks for unspaced scripts. Re-implemented
 * from recorded rules; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

/** No word-break service here, so the token is cut into two-grapheme chunks. */
internal actual fun platformWordSegments(
    text: String,
    languageTag: String,
): List<String> = chunkGraphemes(text, 2)
