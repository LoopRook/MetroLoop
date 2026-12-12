/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T68: the big title is laid out with the real Inter Bold and every letter must lie inside the layout's own box, at the
 * fitted sizes and at 1.3x; its baseline must stay where the mockup's .9 line puts it.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.platform.registerSkikoComposeImplementation
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class BigTitleTest {
    @OptIn(InternalComposeUiApi::class)
    private companion object {
        init {
            registerSkikoComposeImplementation()
        }
    }

    private val inter: FontFamily by lazy {
        val dir = File("src/commonMain/composeResources/font")
        FontFamily(Font("big-title-test-inter-700", File(dir, "inter_bold.ttf").readBytes(), FontWeight.Bold))
    }

    private class Laid(
        val height: Float,
        val baseline: Float,
    )

    private fun lay(
        sp: Float,
        lineFactor: Float,
        fontScale: Float,
        style: Boolean,
    ): Laid {
        val density = Density(2.625f, fontScale)
        val measurer = TextMeasurer(createFontFamilyResolver(), density, LayoutDirection.Ltr, 0)
        val result =
            measurer.measure(
                text = "Podcasts",
                style =
                    TextStyle(
                        fontFamily = inter,
                        fontWeight = FontWeight.Bold,
                        fontSize = sp.sp,
                        letterSpacing = (-0.06).em,
                        lineHeight = (sp * lineFactor).sp,
                        lineHeightStyle = if (style) BigTitleLineStyle else null,
                    ),
                maxLines = 1,
                softWrap = false,
            )
        return Laid(result.size.height.toFloat(), result.getLineBaseline(0))
    }

    // Inter's descender is 0.2415 of its size; the letters of "Podcasts" end on the baseline, but a layout shorter than
    // baseline + descent is the box that cuts anything dipping below it.
    private val descent = 0.2415f

    @Test
    fun theLayoutHoldsTheWholeLineAtEverySizeAndAt1p3x() {
        for (fontScale in listOf(1f, 1.3f)) {
            for (sp in listOf(30f, 44f, 56f, 60f)) {
                val px = sp * fontScale * 2.625f
                val laid = lay(sp, BIG_TITLE_LINE, fontScale, style = true)
                assertTrue(laid.height >= laid.baseline + descent * px - 1f, "sp $sp scale $fontScale: ${laid.height} vs ${laid.baseline}")
            }
        }
    }

    @Test
    fun theShortMockupLineWouldNotHoldIt() {
        // The cause: at .9 the layout ends above where the letters' lowest part does.
        val px = 56f * 2.625f
        val laid = lay(56f, BIG_TITLE_CSS_LINE, 1f, style = false)
        assertTrue(laid.height < laid.baseline + descent * px, "${laid.height} vs ${laid.baseline}")
    }

    @Test
    fun theBaselineStaysWhereTheMockupPutsIt() {
        // CSS centres Inter's ascent + descent (0.96875 + 0.2412 of the size) in the .9 line: the baseline is 0.8137 down.
        for (sp in listOf(30f, 56f, 60f)) {
            val px = sp * 2.625f
            val drawn = lay(sp, BIG_TITLE_LINE, 1f, style = true)
            assertEquals(0.8137f * px, drawn.baseline - bigTitleLift(sp) * 2.625f, 0.012f * px)
        }
    }
}
