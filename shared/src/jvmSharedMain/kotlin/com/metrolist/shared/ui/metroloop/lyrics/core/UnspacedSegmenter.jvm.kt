/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): word breaks for unspaced scripts. Re-implemented
 * from recorded rules; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import java.text.BreakIterator
import java.util.Locale

internal actual fun platformWordSegments(
    text: String,
    languageTag: String,
): List<String> {
    val iterator = BreakIterator.getWordInstance(Locale.forLanguageTag(languageTag))
    iterator.setText(text)
    val out = ArrayList<String>()
    var start = iterator.first()
    var end = iterator.next()
    while (end != BreakIterator.DONE) {
        out += text.substring(start, end)
        start = end
        end = iterator.next()
    }
    return out
}
