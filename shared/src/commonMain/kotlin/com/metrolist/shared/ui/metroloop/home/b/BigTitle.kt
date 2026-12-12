/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T68: the big title of the podcast side ("Podcasts"). The mockup sets it with line-height .9, a line box shorter than
 * the font's own height; drawn the same way in a box of the same height, the bottom of the letters falls outside the
 * text's own layout and is cut. So the line is given room (1.25, centred, nothing trimmed) and the text is lifted by
 * the difference, which keeps its baseline exactly where the mockup's .9 line puts it.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.metrolist.shared.ui.metroloop.home.homeFontFamily

/** The line height the mockup writes for the title. */
const val BIG_TITLE_CSS_LINE = 0.9f

/** The line height drawn: tall enough to hold every letter whole. */
const val BIG_TITLE_LINE = 1.25f

/** How far up (in sp) the title is lifted so its baseline stays where the .9 line puts it. Both lines centre their text. */
fun bigTitleLift(sp: Float): Float = (BIG_TITLE_LINE - BIG_TITLE_CSS_LINE) / 2f * sp

/** Centred and untrimmed, so the baseline moves by exactly half the change in line height. */
val BigTitleLineStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

/** The title at [sp], one line, never clipped by the box it sits in; its top is where the mockup's .9 line box starts. */
@Composable
fun BigTitleText(
    text: String,
    color: Color,
    sp: Float,
    modifier: Modifier = Modifier,
) {
    val lift = with(LocalDensity.current) { bigTitleLift(sp).sp.toDp() }
    Text(
        text = text,
        color = color,
        fontFamily = homeFontFamily(),
        fontWeight = FontWeight.Bold,
        fontSize = sp.sp,
        letterSpacing = (-0.06).em,
        lineHeight = (sp * BIG_TITLE_LINE).sp,
        style = TextStyle(lineHeightStyle = BigTitleLineStyle),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Visible,
        modifier =
            modifier
                .wrapContentHeight(align = Alignment.Top, unbounded = true)
                .offset(y = -lift)
                .semantics { heading() },
    )
}
