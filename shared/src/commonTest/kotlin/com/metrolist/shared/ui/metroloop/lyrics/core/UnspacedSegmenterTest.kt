// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): splitting unspaced scripts.
package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UnspacedSegmenterTest {
    @Test
    fun shortOrSpacedScriptsAreLeftWhole() {
        assertFalse(UnspacedSegmenter.needsSegmentation("你好"))
        assertFalse(UnspacedSegmenter.needsSegmentation("hello"))
        assertFalse(UnspacedSegmenter.needsSegmentation("extraordinary"), "Latin never needs it")
        assertTrue(UnspacedSegmenter.needsSegmentation("今日は天気"))
        assertTrue(UnspacedSegmenter.needsSegmentation("สวัสดีครับ"))
        assertEquals(listOf("你好"), UnspacedSegmenter.segment("你好"))
    }

    @Test
    fun languageFollowsTheScript() {
        assertEquals("ja", UnspacedSegmenter.languageTagFor("今日はいい天気"))
        assertEquals("zh", UnspacedSegmenter.languageTagFor("今天天气很好"))
        assertEquals("th", UnspacedSegmenter.languageTagFor("สวัสดีครับ"))
        assertEquals("km", UnspacedSegmenter.languageTagFor("សួស្តីអ្នក"))
        assertEquals("my", UnspacedSegmenter.languageTagFor("မင်္ဂလာပါ"))
    }

    @Test
    fun segmentsAlwaysRejoinToTheToken() {
        for (token in listOf("今日は天気がいいですね", "今天天气很好我们去公园", "สวัสดีครับยินดีที่ได้รู้จัก", "안녕하세요여러분")) {
            val pieces = UnspacedSegmenter.segment(token)
            assertTrue(pieces.isNotEmpty())
            assertTrue(pieces.none { it.isEmpty() })
            assertEquals(token, pieces.joinToString(""), "token $token")
        }
    }

    @Test
    fun strayPunctuationJoinsANeighbour() {
        assertEquals(listOf("今日は、", "天気"), UnspacedSegmenter.attachOrphanPunctuation(listOf("今日は", "、", "天気")))
        assertEquals(listOf("「今日", "天気"), UnspacedSegmenter.attachOrphanPunctuation(listOf("「", "今日", "天気")))
        assertEquals(listOf("今日。"), UnspacedSegmenter.attachOrphanPunctuation(listOf("今日", "。")))
    }

    @Test
    fun chunkingCutsByGraphemes() {
        assertEquals(listOf("ab", "cd", "e"), chunkGraphemes("abcde", 2))
        assertEquals(listOf("e\u0301a", "b"), chunkGraphemes("e\u0301ab", 2))
        assertTrue(chunkGraphemes("", 2).isEmpty())
    }
}
