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
}
