/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: the pure numbers behind style B's page. Scene geometry is drawn for a 392 dp phone; every scene number is a
 * "design unit" and [HomeBMetrics] turns it into dp for the real width. Text sizes are in sp and never scaled.
 */

package com.metrolist.shared.ui.metroloop.home.b

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState

/** The phone width the mockup was drawn for. */
const val HOME_B_DESIGN_WIDTH = 392f

/** Scene numbers to dp for one screen width. */
class HomeBMetrics(
    val scale: Float,
) {
    fun dp(design: Float): Dp = (design * scale).dp
}

fun homeBMetrics(widthDp: Float): HomeBMetrics = HomeBMetrics(widthDp / HOME_B_DESIGN_WIDTH)

private const val TILT_CENTRE = 380f
private const val TILT_RANGE = 420f
private const val TILT_PER_UNIT = 7f
private const val TILT_MAX = 9f

/**
 * How far a scene leans forward or back (degrees) at [scroll]. The scene's middle at screen height 380 stands upright;
 * above leans one way and below the other, to at most 9 degrees. Zero when the phone's animations are off.
 */
fun sceneTiltX(
    sceneTop: Float,
    sceneHeight: Float,
    scroll: Float,
    animationsOn: Boolean,
): Float {
    if (!animationsOn) return 0f
    val o = (sceneTop - scroll + sceneHeight / 2f - TILT_CENTRE) / TILT_RANGE
    return (-o * TILT_PER_UNIT).coerceIn(-TILT_MAX, TILT_MAX)
}

/** The largest size from [maxSp] down in [stepSp] steps for which [fits] is true; [minSp] when none fits. */
fun fitTextSize(
    maxSp: Float,
    minSp: Float,
    stepSp: Float,
    fits: (Float) -> Boolean,
): Float {
    var size = maxSp
    while (size > minSp) {
        if (fits(size)) return size
        size -= stepSp
    }
    return minSp
}

enum class HomeBPart { MIX, TODAY, NEW, WEB }

/** One part's place on the page, in design units. */
data class HomeBSection(
    val part: HomeBPart,
    val top: Float,
    val height: Float,
)

const val HOME_B_ICONS_ONLY_SHIFT = 46f
const val HOME_B_TOP_ROW_HEIGHT = 92f
private const val MIX_HEIGHT = 692f
private const val TODAY_HEIGHT = 590f
private const val NEW_GAP = 10f
private const val NEW_HEIGHT = 480f
private const val WEB_OVERLAP = 34f
private const val WEB_HEIGHT = 756f

/**
 * The parts that have something to show, in order. A part with nothing is left out, and the parts below close up and
 * keep their gaps. With icons only everything moves up 46.
 */
fun homeBSections(
    state: HomePicksState,
    top: HomeTopButtons,
): List<HomeBSection> {
    val shift = if (top == HomeTopButtons.ICONS_ONLY) HOME_B_ICONS_ONLY_SHIFT else 0f
    val out = ArrayList<HomeBSection>(4)
    var y = 0f - shift
    if (state.mix != null) {
        out += HomeBSection(HomeBPart.MIX, y, MIX_HEIGHT)
        y += MIX_HEIGHT
    }
    if (state.today.isNotEmpty()) {
        out += HomeBSection(HomeBPart.TODAY, y, TODAY_HEIGHT)
        y += TODAY_HEIGHT
    }
    if (state.releases.isNotEmpty()) {
        y += NEW_GAP
        out += HomeBSection(HomeBPart.NEW, y, NEW_HEIGHT)
        y += NEW_HEIGHT
    }
    if (state.web != null) {
        val webTop = if (state.releases.isNotEmpty()) y - WEB_OVERLAP else y
        out += HomeBSection(HomeBPart.WEB, webTop, WEB_HEIGHT)
    }
    return out
}
