// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the display typeface (Inter, OFL-1.1).
package com.metrolist.shared.ui.metroloop.lyrics.core

import java.io.File
import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Guards the bundled Inter files: each must be a real font of the right weight, small, and shipped with its licence. */
class InterFontFilesTest {
    private val fontDir = File("src/commonMain/composeResources/font")
    private val weights =
        mapOf(
            "inter_regular.ttf" to 400,
            "inter_medium.ttf" to 500,
            "inter_semibold.ttf" to 600,
            "inter_bold.ttf" to 700,
            "inter_extrabold.ttf" to 800,
            "inter_black.ttf" to 900,
        )

    private fun table(
        bytes: ByteArray,
        tag: String,
    ): Int? {
        val buffer = ByteBuffer.wrap(bytes)
        val tableCount = buffer.getShort(4).toInt() and 0xFFFF
        for (i in 0 until tableCount) {
            val entry = 12 + i * 16
            val name = String(bytes, entry, 4, Charsets.ISO_8859_1)
            if (name == tag) return buffer.getInt(entry + 8)
        }
        return null
    }

    @Test
    fun everyWeightIsAValidFontWithItsWeightClass() {
        for ((file, weight) in weights) {
            val bytes = File(fontDir, file).readBytes()
            assertEquals(0x00010000, ByteBuffer.wrap(bytes).getInt(0), "$file is a TrueType font")
            val os2 = table(bytes, "OS/2")
            assertTrue(os2 != null, "$file has an OS/2 table")
            assertEquals(weight, ByteBuffer.wrap(bytes).getShort(os2!! + 4).toInt() and 0xFFFF, "$file weight class")
        }
    }

    @Test
    fun theSixFilesStaySmall() {
        val sizes = weights.keys.map { File(fontDir, it).length() }
        assertTrue(sizes.all { it in 20_000..150_000 }, "each file is a Latin subset, not the full font: $sizes")
        assertTrue(sizes.sum() < 400_000, "all six together: ${sizes.sum()}")
    }

    @Test
    fun everyFontHasOutlinesAndACharacterMap() {
        for (file in weights.keys) {
            val bytes = File(fontDir, file).readBytes()
            val cmap = table(bytes, "cmap")
            assertTrue(cmap != null, "$file has a character map")
            assertTrue(table(bytes, "glyf") != null, "$file has outlines")
        }
    }

    @Test
    fun theLicenceTextShipsWithTheFonts() {
        val licence = File("src/commonMain/composeResources/files/licenses/inter/OFL.txt").readText()
        assertTrue("SIL OPEN FONT LICENSE Version 1.1" in licence)
        assertTrue("The Inter Project Authors" in licence)
    }

    /** The code points of the BMP in the font's (3,1) character map, read from its format 4 subtable. */
    private fun bmpCodePoints(bytes: ByteArray): Set<Int> {
        val buffer = ByteBuffer.wrap(bytes)
        val cmap = table(bytes, "cmap")!!
        val subtables = buffer.getShort(cmap + 2).toInt() and 0xFFFF
        var subtable = -1
        for (i in 0 until subtables) {
            val record = cmap + 4 + i * 8
            val platform = buffer.getShort(record).toInt() and 0xFFFF
            val encoding = buffer.getShort(record + 2).toInt() and 0xFFFF
            if (platform == 3 && encoding == 1) subtable = cmap + buffer.getInt(record + 4)
        }
        assertTrue(subtable >= 0, "has a (3,1) character map")
        assertEquals(4, buffer.getShort(subtable).toInt() and 0xFFFF, "format 4")
        val segments = (buffer.getShort(subtable + 6).toInt() and 0xFFFF) / 2
        val endCodes = subtable + 14
        val startCodes = endCodes + segments * 2 + 2
        val deltas = startCodes + segments * 2
        val rangeOffsets = deltas + segments * 2
        val out = HashSet<Int>()
        for (i in 0 until segments) {
            val end = buffer.getShort(endCodes + i * 2).toInt() and 0xFFFF
            val start = buffer.getShort(startCodes + i * 2).toInt() and 0xFFFF
            val offsetAt = rangeOffsets + i * 2
            for (code in start..end) {
                if (code == 0xFFFF) continue
                val rangeOffset = buffer.getShort(offsetAt).toInt() and 0xFFFF
                val glyph =
                    if (rangeOffset == 0) {
                        (code + buffer.getShort(deltas + i * 2)) and 0xFFFF
                    } else {
                        val at = offsetAt + rangeOffset + (code - start) * 2
                        val raw = buffer.getShort(at).toInt() and 0xFFFF
                        if (raw == 0) 0 else (raw + buffer.getShort(deltas + i * 2)) and 0xFFFF
                    }
                if (glyph != 0) out += code
            }
        }
        return out
    }

    @Test
    fun theFontsCoverExactlyWhatTheFaceRuleSendsToInter() {
        for (file in weights.keys) {
            val covered = bmpCodePoints(File(fontDir, file).readBytes())
            for (letter in "AZaz09éÿŁžẠỹ") assertTrue(letter.code in covered, "$file has $letter")
            for (outside in listOf('Ж', 'Ω', '你', 'あ', '한', 'ا', 'न', 'ก')) assertTrue(outside.code !in covered, "$file has no $outside")
            // Every letter the rule lets Inter draw is in the font.
            for (range in LyricsTypeRules.InterSubsetRanges) {
                for (code in range) {
                    if (code.toChar().isLetter()) assertTrue(code in covered, "$file is missing U+${code.toString(16)}")
                }
            }
        }
    }
}
