// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): which text a Fluid line shows.
package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FluidTextTest {
    private fun styled(
        text: String,
        translation: String? = null,
        romanized: String? = null,
    ) = StyledLine(
        index = 0,
        startMs = 1000,
        endMs = 3000,
        text = text,
        words = emptyList(),
        timing = LineTiming.WORD,
        agent = null,
        align = LineAlign.START,
        isBackground = false,
        backing = null,
        translation = translation,
        romanized = romanized,
    )

    private fun word(
        text: String,
        start: Double,
        end: Double,
    ) = WordTimestamp(text, start, end, hasTrailingSpace = false)

    // 'konnichiwa' with a timed romanization
    private val entry =
        LyricsEntry(
            time = 1000,
            text = "こんにちは",
            words = listOf(word("こん", 1.0, 1.5), word("にちは", 1.5, 2.0)),
            romanizedText = "kon nichi wa",
            romanizedWords = listOf(word("kon", 1.0, 1.5), word("nichiwa", 1.5, 2.0)),
            translatedText = "Hello",
        )
    private val line = styled("こんにちは", translation = "Hello", romanized = "kon nichi wa")

    private fun texts(
        romanizationOn: Boolean = false,
        asMain: Boolean = false,
        showOriginal: Boolean = true,
        translations: Boolean = false,
        e: LyricsEntry? = entry,
    ) = fluidLineTexts(e, line, romanizationOn, asMain, showOriginal, translations)

    @Test
    fun withNoOptionsTheOriginalIsTheMainTextWithItsOwnWords() {
        val t = texts()
        assertEquals("こんにちは", t.main)
        assertEquals(listOf("こん", "にちは"), t.mainWords.map { it.text })
        assertNull(t.secondary)
        assertNull(t.translation)
    }

    @Test
    fun romanizationOnShowsItAsTheSmallSecondLine() {
        val t = texts(romanizationOn = true)
        assertEquals("こんにちは", t.main)
        assertEquals("konnichiwa", t.secondary)
    }

    @Test
    fun romanizeAsMainSwapsTheTextAndTheWordsAndKeepsTheOriginalBelow() {
        val t = texts(romanizationOn = true, asMain = true)
        assertEquals("konnichiwa", t.main)
        assertEquals(listOf("kon", "nichiwa"), t.mainWords.map { it.text })
        assertEquals("こんにちは", t.secondary)
    }

    @Test
    fun showOriginalOffHidesTheOriginalWhenRomanizationIsTheMainText() {
        val t = texts(romanizationOn = true, asMain = true, showOriginal = false)
        assertEquals("konnichiwa", t.main)
        assertNull(t.secondary)
    }

    @Test
    fun showOriginalOffDoesNothingWhenRomanizationIsNotTheMainText() {
        val t = texts(romanizationOn = true, asMain = false, showOriginal = false)
        assertEquals("こんにちは", t.main)
        assertEquals("konnichiwa", t.secondary)
    }

    @Test
    fun romanizeAsMainWithNoRomanizationFallsBackToTheOriginal() {
        val plain = LyricsEntry(time = 1000, text = "Hello", words = listOf(word("Hello", 1.0, 2.0)))
        val t =
            fluidLineTexts(
                plain,
                styled("Hello"),
                romanizationOn = true,
                romanizeAsMain = true,
                showOriginal = true,
                showTranslations = false,
            )
        assertEquals("Hello", t.main)
        assertNull(t.secondary)
        assertEquals(listOf("Hello"), t.mainWords.map { it.text })
    }

    @Test
    fun aRomanizationThatEqualsTheOriginalIsNotShown() {
        val same = LyricsEntry(time = 1000, text = "Hello", romanizedText = "hello")
        val t =
            fluidLineTexts(
                same,
                styled("Hello"),
                romanizationOn = true,
                romanizeAsMain = true,
                showOriginal = true,
                showTranslations = false,
            )
        assertEquals("Hello", t.main)
        assertNull(t.secondary)
    }

    @Test
    fun aLineWithOnlyAnUntimedRomanizationUsesItsTextAndNoWordsWhenItIsTheMain() {
        val e = LyricsEntry(time = 1000, text = "こんにちは", romanizedText = "konnichiwa")
        val t =
            fluidLineTexts(e, styled("こんにちは"), romanizationOn = true, romanizeAsMain = true, showOriginal = true, showTranslations = false)
        assertEquals("konnichiwa", t.main)
        assertTrue(t.mainWords.isEmpty(), "no timed words, so the line is lit whole")
    }

    @Test
    fun translationShowsOnlyWhenOnAndDifferent() {
        assertEquals("Hello", texts(translations = true).translation)
        assertNull(texts(translations = false).translation)
        val same = LyricsEntry(time = 1000, text = "Hello", translatedText = "hello")
        assertNull(fluidLineTexts(same, styled("Hello"), false, false, true, true).translation)
    }

    @Test
    fun withNoSourceEntryTheStyledLineIsUsedAsIs() {
        val t = fluidLineTexts(null, styled("Hi", translation = "Salut", romanized = "hi"), true, false, true, true)
        assertEquals("Hi", t.main)
        assertTrue(t.mainWords.isEmpty())
        assertEquals("Salut", t.translation)
    }

    @Test
    fun theShareTextIsTheOriginalLineThenItsTranslation() {
        val withTranslation = texts(translations = true)
        assertEquals("こんにちは\nHello", fluidShareText(line, withTranslation))
        assertEquals("こんにちは", fluidShareText(line, texts()))
        // the original is shared even when romanization is the main text
        assertEquals("こんにちは", fluidShareText(line, texts(romanizationOn = true, asMain = true)))
    }
}
