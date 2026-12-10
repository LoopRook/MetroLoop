/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25 fix round): which text a line shows. Pure, so the romanization rules are tested on the JVM. It follows
 * Metrolist's own rules for "romanize as main" and "show original" (`Lines.kt`, `ActiveLinePrep`), which are private there, so the
 * rules are kept here. Style design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); re-implemented from recorded
 * parameters, no source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.components.lyrics.words.isSameLyricsText
import com.metrolist.shared.ui.components.lyrics.words.romanizedSyllableText
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine

/**
 * What one line draws. [main] is the big text; [mainWords] are the timed words that belong to it (empty: light the line whole);
 * [secondary] is the small line under it (the romanization, or the original when the romanization is the main text); [translation]
 * is the small translated line.
 */
internal data class FluidLineTexts(
    val main: String,
    val mainWords: List<WordTimestamp>,
    val secondary: String?,
    val translation: String?,
)

internal fun List<WordTimestamp>.joinedSyllables(): String = joinToString("") { romanizedSyllableText(it) }.trim()

internal fun fluidLineTexts(
    entry: LyricsEntry?,
    line: StyledLine,
    romanizationOn: Boolean,
    romanizeAsMain: Boolean,
    showOriginal: Boolean,
    showTranslations: Boolean,
): FluidLineTexts {
    val originalWords =
        entry
            ?.words
            ?.filter { !it.isBackground && !it.isLineTimed && it.endTime > it.startTime }
            .orEmpty()
    val romanWords =
        entry
            ?.romanizedWords
            ?.filter { !it.isBackground && !it.isLineTimed }
            .orEmpty()
    val originalMain = originalWords.takeIf { it.isNotEmpty() }?.joinedSyllables()?.takeIf { it.isNotEmpty() } ?: line.text
    val romanized =
        if (!romanizationOn) {
            null
        } else {
            val raw =
                if (romanWords.isNotEmpty()) {
                    romanWords.joinedSyllables()
                } else {
                    (entry?.romanizedText ?: line.romanized)?.replace(' ', ' ')?.trim()
                }
            raw?.takeIf { it.isNotBlank() && !isSameLyricsText(it, line.text) && !isSameLyricsText(it, originalMain) }
        }
    val romanAsMain = romanizeAsMain && romanized != null
    val main = if (romanAsMain) romanized.orEmpty() else line.text
    val mainWords = if (romanAsMain) romanWords else originalWords
    val secondary = if (romanAsMain) line.text.takeIf { showOriginal } else romanized
    val translation =
        (entry?.translatedText ?: line.translation)?.replace(' ', ' ')?.trim()?.takeIf {
            showTranslations &&
                it.isNotBlank() &&
                !isSameLyricsText(it, line.text) &&
                !isSameLyricsText(it, originalMain) &&
                !isSameLyricsText(it, romanized)
        }
    return FluidLineTexts(main = main, mainWords = mainWords, secondary = secondary, translation = translation)
}

/** The text a long press shares: the original line, then its translation when one is shown. */
internal fun fluidShareText(
    line: StyledLine,
    texts: FluidLineTexts,
): String = listOfNotNull(line.text, texts.translation).joinToString("\n")
