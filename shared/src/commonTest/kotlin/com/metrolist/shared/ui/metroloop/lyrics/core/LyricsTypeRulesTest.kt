// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the display typeface (Inter, OFL-1.1).
package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.ui.text.font.FontWeight
import kotlin.test.Test
import kotlin.test.assertEquals

class LyricsTypeRulesTest {
    @Test
    fun latinTextUsesInter() {
        assertEquals(LyricsFace.INTER, LyricsTypeRules.faceFor("Hello, world 123"))
        assertEquals(LyricsFace.INTER, LyricsTypeRules.faceFor("Ça va très bien, señor — naïve café"))
        assertEquals(LyricsFace.INTER, LyricsTypeRules.faceFor("Tiếng Việt ạ ế"))
        assertEquals(LyricsFace.INTER, LyricsTypeRules.faceFor(""))
    }

    @Test
    fun symbolsAndEmojiDoNotDecideTheFace() {
        assertEquals(LyricsFace.INTER, LyricsTypeRules.faceFor("♪ la la 😀 ♪"))
    }

    @Test
    fun anyLetterOutsideTheSubsetMovesTheLineToTheSystemFont() {
        for (text in listOf("Привет", "Γειά σου", "你好", "こんにちは", "안녕", "नमस्ते", "สวัสดี", "مرحبا", "שלום", "Hello 你好", "Straße Ж")) {
            assertEquals(LyricsFace.SYSTEM, LyricsTypeRules.faceFor(text), text)
        }
    }

    @Test
    fun systemWeightIsBoldForCjkAndExtraBoldOtherwise() {
        assertEquals(FontWeight.Bold, LyricsTypeRules.systemWeightFor("你好世界"))
        assertEquals(FontWeight.Bold, LyricsTypeRules.systemWeightFor("안녕하세요"))
        assertEquals(FontWeight.ExtraBold, LyricsTypeRules.systemWeightFor("Привет"))
        assertEquals(FontWeight.ExtraBold, LyricsTypeRules.systemWeightFor("مرحبا"))
        assertEquals(FontWeight.ExtraBold, LyricsTypeRules.systemWeightFor("नमस्ते"))
    }
}
