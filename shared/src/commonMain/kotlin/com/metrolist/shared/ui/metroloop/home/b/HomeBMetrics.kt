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
import com.metrolist.shared.ui.metroloop.home.picks.YourMix

/** The phone width the mockup was drawn for. */
const val HOME_B_DESIGN_WIDTH = 392f

/** Scene numbers to dp for one screen width. */
class HomeBMetrics(
    val scale: Float,
) {
    fun dp(design: Float): Dp = (design * scale).dp
}

fun homeBMetrics(widthDp: Float): HomeBMetrics = HomeBMetrics(widthDp / HOME_B_DESIGN_WIDTH)

/** The top of the design is the top of the screen: its first 44 units are the status bar. */
const val HOME_B_STATUS_BAND = 44f

/** How far the page must move down for a real status bar of [statusInsetDp]: only what is taller than the design's band. */
fun statusShiftDp(
    statusInsetDp: Float,
    scale: Float,
): Float = maxOf(0f, statusInsetDp - HOME_B_STATUS_BAND * scale)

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
const val HOME_B_ICONS_ONLY_ROW_TOP = 60f
const val HOME_B_TOP_ROW_BAND_HEIGHT = 48f
private const val MIX_HEIGHT = 692f
private const val TODAY_HEIGHT = 590f
private const val NEW_GAP = 10f
private const val NEW_HEIGHT = 480f
private const val WEB_OVERLAP = 34f

/**
 * The web part's height. The mockup's part is 756 tall so the song card and the trail (part 6) fit under the covers.
 * Until part 6 exists the section ends 26 under the lowest name: web area end 142 + 404 = 546 (lowest name ends near 520).
 * Part 6 restores 756.
 */
const val WEB_SECTION_HEIGHT = 546f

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
    // Your Mix holds the top row inside its own 692; any other first part gets the row's 92 reserved in front of it.
    var y = 0f - shift + (if (!homeBPartHasData(HomeBPart.MIX, state)) HOME_B_TOP_ROW_HEIGHT else 0f)
    if (homeBPartHasData(HomeBPart.MIX, state)) {
        out += HomeBSection(HomeBPart.MIX, y, MIX_HEIGHT)
        y += MIX_HEIGHT
    }
    if (homeBPartHasData(HomeBPart.TODAY, state)) {
        out += HomeBSection(HomeBPart.TODAY, y, TODAY_HEIGHT)
        y += TODAY_HEIGHT
    }
    val hasNew = homeBPartHasData(HomeBPart.NEW, state)
    if (hasNew) {
        y += NEW_GAP
        out += HomeBSection(HomeBPart.NEW, y, NEW_HEIGHT)
        y += NEW_HEIGHT
    }
    if (homeBPartHasData(HomeBPart.WEB, state)) {
        val webTop = if (hasNew) y - WEB_OVERLAP else y
        out += HomeBSection(HomeBPart.WEB, webTop, WEB_SECTION_HEIGHT)
    }
    return out
}

/** True when [state] has something for [part] to draw. */
fun homeBPartHasData(
    part: HomeBPart,
    state: HomePicksState,
): Boolean =
    when (part) {
        HomeBPart.MIX -> state.leaders.isNotEmpty() || state.mix != null
        HomeBPart.TODAY -> state.today.isNotEmpty()
        HomeBPart.NEW -> state.releases.isNotEmpty()
        HomeBPart.WEB -> state.web?.let { webNodes(it).size > 1 } == true
    }

/** One part's drawn position on the page, in design units from the top of the scroll content (also used for tilt). */
data class HomeBDrawnSection(
    val section: HomeBSection,
    val top: Float,
)

/** Every vertical position [HomeBPage] draws from, in design units from the top of the scroll content. */
data class HomeBPagePlacement(
    val statusShift: Float,
    val sections: List<HomeBDrawnSection>,
    val topRowTop: Float,
    val contentEnd: Float,
)

/**
 * Places the drawn sections, the top row and the scroll content height. [layout] already carries the -46 shift of
 * [HomeTopButtons.ICONS_ONLY]; a real status bar taller than [HOME_B_STATUS_BAND] moves every drawn position (and
 * therefore every scene's tilt origin) down by the excess.
 */
fun homeBPagePlacement(
    layout: List<HomeBSection>,
    state: HomePicksState,
    top: HomeTopButtons,
    statusInsetDp: Float,
    scale: Float,
): HomeBPagePlacement {
    val statusShift = if (scale > 0f) statusShiftDp(statusInsetDp, scale) / scale else 0f
    val iconsOnly = top == HomeTopButtons.ICONS_ONLY
    val topRowBase = if (iconsOnly) HOME_B_ICONS_ONLY_ROW_TOP else HOME_B_STATUS_BAND
    val rowEnd = if (iconsOnly) HOME_B_ICONS_ONLY_ROW_TOP + HOME_B_TOP_ROW_BAND_HEIGHT else HOME_B_TOP_ROW_HEIGHT
    val contentBase = maxOf(layout.maxOfOrNull { it.top + it.height } ?: 0f, rowEnd)
    return HomeBPagePlacement(
        statusShift = statusShift,
        sections = drawnSections(layout, state).map { HomeBDrawnSection(it, it.top + statusShift) },
        topRowTop = topRowBase + statusShift,
        contentEnd = contentBase + statusShift,
    )
}

/**
 * The layout to use now. Nothing may jump while picks are still arriving, so the layout last used ([previous]) is kept
 * while [loading]. A new layout is taken when loading has ended, or when nothing has been laid out yet and there is
 * something to lay out. While the very first refresh runs with nothing to show, the Your Mix slot is reserved.
 */
fun stableSections(
    previous: List<HomeBSection>?,
    state: HomePicksState,
    top: HomeTopButtons,
    loading: Boolean,
): List<HomeBSection> {
    val next = homeBSections(state, top)
    if (!previous.isNullOrEmpty()) return if (loading) previous else next
    if (loading && next.none { it.part == HomeBPart.MIX }) {
        return homeBSections(state.copy(mix = YourMix(leaderId = "", songs = emptyList(), newIds = emptySet())), top)
    }
    return next
}

/** The sections of [layout] that have data: a held slot with no data stays empty, data without a slot waits. */
fun drawnSections(
    layout: List<HomeBSection>,
    state: HomePicksState,
): List<HomeBSection> = layout.filter { homeBPartHasData(it.part, state) }
