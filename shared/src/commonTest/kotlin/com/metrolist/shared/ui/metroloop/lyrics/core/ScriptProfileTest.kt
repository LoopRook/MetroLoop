// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): script classes and width units.
package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScriptProfileTest {
    @Test
    fun latinIsLatin() {
        assertEquals(ScriptProfile.LATIN, classifyScript("Hello, world 123 ♪"))
        assertEquals(ScriptProfile.LATIN, classifyScript("Ça va très bien"))
        assertEquals(ScriptProfile.LATIN, classifyScript(""))
    }

    @Test
    fun arabicAndHebrewAreRtl() {
        assertEquals(ScriptProfile.RTL_COMPLEX, classifyScript("مرحبا بالعالم"))
        assertEquals(ScriptProfile.RTL_COMPLEX, classifyScript("שלום"))
    }

    @Test
    fun devanagariAndThaiAreIndicSea() {
        assertEquals(ScriptProfile.COMPLEX_INDIC_SEA, classifyScript("नमस्ते"))
        assertEquals(ScriptProfile.COMPLEX_INDIC_SEA, classifyScript("สวัสดี"))
        assertEquals(ScriptProfile.COMPLEX_INDIC_SEA, classifyScript("សួស្តី"))
    }

    @Test
    fun cjkAndHangulAreCjk() {
        assertEquals(ScriptProfile.CJK_HANGUL, classifyScript("你好世界"))
        assertEquals(ScriptProfile.CJK_HANGUL, classifyScript("こんにちは"))
        assertEquals(ScriptProfile.CJK_HANGUL, classifyScript("안녕하세요"))
    }

    @Test
    fun mixedTextTakesTheStrongestScript() {
        assertEquals(ScriptProfile.CJK_HANGUL, classifyScript("Hello 안녕"))
        assertEquals(ScriptProfile.COMPLEX_INDIC_SEA, classifyScript("你好 नमस्ते"))
        assertEquals(ScriptProfile.RTL_COMPLEX, classifyScript("Hello مرحبا 你好"))
    }

    @Test
    fun rtlDominanceFollowsTheFirstLetterOrHalfTheLetters() {
        assertTrue(isRtlDominant("مرحبا"))
        assertFalse(isRtlDominant("hello"))
        assertFalse(isRtlDominant(""))
        assertTrue(isRtlDominant("مرحبا hello"), "first letter is right-to-left")
        assertTrue(isRtlDominant("hello مرحبا"), "half of the letters are right-to-left")
        assertFalse(isRtlDominant("hello world مرحبا"), "a short quote does not flip the line")
    }

    @Test
    fun combiningMarksAreDetected() {
        assertFalse(hasCombiningMarks("hello é"))
        assertTrue(hasCombiningMarks("e\u0301"))
        assertTrue(hasCombiningMarks("ạ"), "Latin Extended Additional is shaped with marks")
        assertTrue(hasCombiningMarks("नमस्ते"))
    }

    @Test
    fun graphemeClustersKeepMarksAndSequencesTogether() {
        assertEquals(listOf("e\u0301", "a"), graphemeClusters("e\u0301a"))
        assertEquals(1, graphemeCount("👍🏽"))
        assertEquals(1, graphemeCount("🇺🇸"))
        assertEquals(2, graphemeCount("🇺🇸🇯🇵"))
        assertEquals(1, graphemeCount("👨\u200D👩\u200D👧"))
        assertEquals(4, graphemeCount("नमस्ते"))
        assertEquals(0, graphemeCount(""))
    }

    @Test
    fun widthUnitsFollowTheScript() {
        assertEquals(3, visualWidthUnits("abc"))
        assertEquals(4, visualWidthUnits("你好"), "2 x 1.85 = 3.7, rounded up")
        assertEquals(8, visualWidthUnits("你好你好"), "7.4 rounded up")
        assertEquals(7, visualWidthUnits("مرحبا"), "5 x 1.32 = 6.6, rounded up")
        assertEquals(6, visualWidthUnits("नमस्ते"), "4 clusters x 1.32 = 5.28, rounded up")
    }

    @Test
    fun widthUnitsNeverDropBelowOne() {
        assertEquals(1, visualWidthUnits(""))
        assertEquals(1, visualWidthUnits("a"))
        assertEquals(1, visualWidthUnits("e\u0301"))
        assertEquals(1, visualWidthUnits("👍🏽"))
    }

    @Test
    fun aFortyCharacterWordHasAFortyUnitWidth() {
        assertEquals(40, visualWidthUnits("x".repeat(40)))
    }
}
