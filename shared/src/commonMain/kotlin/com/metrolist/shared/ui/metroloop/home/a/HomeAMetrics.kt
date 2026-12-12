/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: the pure numbers behind style A's page (research/style-a-measurements.md sections 1, 2 and 10). Every position is
 * a "design unit" from a 392 dp phone, measured from the top of the scroll content; [HomeAMetrics] turns one into dp.
 * Text sizes are in sp and never scaled.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeAPodcasts
import com.metrolist.shared.ui.metroloop.home.b.webNodes
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import com.metrolist.shared.ui.metroloop.home.side.HomeSide

/** The phone width the mockup was drawn for. */
const val HOME_A_DESIGN_WIDTH = 392f

/** Scene numbers to dp for one screen width. */
class HomeAMetrics(
    val scale: Float,
) {
    fun dp(design: Float): Dp = (design * scale).dp
}

fun homeAMetrics(widthDp: Float): HomeAMetrics = HomeAMetrics(widthDp / HOME_A_DESIGN_WIDTH)

/** Page side padding of every part (the Three for today card is 12). */
const val HOME_A_SIDE_PADDING = 20f

/** The top row's height; its items are 50 tall and start at 43. */
const val HOME_A_TOP_ROW_HEIGHT = 92f
const val HOME_A_TOP_ROW_ITEM_TOP = 43f
const val HOME_A_TOP_ROW_ITEM_HEIGHT = 50f

/** Your Mix's whole block, and how far the page scrolls while it shrinks (676 minus its 435 sticky part). */
const val HOME_A_MIX_HEIGHT = 676f
const val HOME_A_MIX_SHRINK = 241f

/** A heading (22 sp, 30.8 high) and the gap to what it heads. */
const val HOME_A_HEADING_HEIGHT = 30.8f
const val HOME_A_HEADING_GAP = 12f

private const val TODAY_GAP = 8f
private const val TODAY_CARD_HEIGHT = 470f
private const val NEW_GAP = 40f
private const val NEW_HEIGHT = 500f
private const val WEB_OVERLAP = 34f
private const val USED_GAP = 34f
private const val USED_ROW_HEIGHT = 66f

/**
 * The web's whole part in the mockup. It is tall so the song card and the trail (part 6) fit under the covers; until
 * part 6 the lower part of it is empty.
 */
const val HOME_A_WEB_HEIGHT = 756f

/** The room under the last part, besides the bottom bar and mini player (the mockup ends 10.4 below its last row). */
const val HOME_A_END_MARGIN = 10.4f

/** The music side's parts, top to bottom. */
enum class HomeAPart { MIX, TODAY, NEW, WEB, USED }

/** One part's place on the page, in design units. [top] is the part's first drawn content, [height] runs to its last. */
data class HomeASection(
    val part: HomeAPart,
    val top: Float,
    val height: Float,
) {
    val end: Float get() = top + height
}

/** True when [state] has something for [part] to draw. */
fun homeAPartHasData(
    part: HomeAPart,
    state: HomePicksState,
): Boolean =
    when (part) {
        HomeAPart.MIX -> state.leaders.isNotEmpty() || state.mix != null
        HomeAPart.TODAY -> state.today.isNotEmpty()
        HomeAPart.NEW -> state.releases.isNotEmpty()
        HomeAPart.WEB -> state.web?.let { webNodes(it).size > 1 } == true
        HomeAPart.USED -> state.used.isNotEmpty()
    }

private fun usedHeight(rows: Int): Float = HOME_A_HEADING_HEIGHT + HOME_A_HEADING_GAP + rows * USED_ROW_HEIGHT

private fun musicLayout(
    mix: Boolean,
    today: Boolean,
    new: Boolean,
    web: Boolean,
    usedRows: Int,
): List<HomeASection> {
    val out = ArrayList<HomeASection>(5)
    // Your Mix holds the top row inside its own 676; any other first part gets the row's 92 reserved in front of it.
    var y = 0f
    if (mix) {
        out += HomeASection(HomeAPart.MIX, y, HOME_A_MIX_HEIGHT)
        y += HOME_A_MIX_HEIGHT
    } else {
        y = HOME_A_TOP_ROW_HEIGHT
    }
    if (today) {
        // The heading sits 8 under the previous part, the card 12 under the heading: 684 to 1196.8 in the mockup.
        out += HomeASection(HomeAPart.TODAY, y + TODAY_GAP, HOME_A_HEADING_HEIGHT + HOME_A_HEADING_GAP + TODAY_CARD_HEIGHT)
        y = out.last().end
    }
    if (new) {
        val top = y + NEW_GAP
        out += HomeASection(HomeAPart.NEW, top, NEW_HEIGHT)
        y = top + NEW_HEIGHT
    }
    if (web) {
        // The web overlaps the end of New this week by 34 (the slab shadows fall into it); after anything else it is spaced as a part.
        val top = if (new) y - WEB_OVERLAP else y + NEW_GAP
        out += HomeASection(HomeAPart.WEB, top, HOME_A_WEB_HEIGHT)
        y = top + HOME_A_WEB_HEIGHT
    }
    if (usedRows > 0) {
        val top = y + (if (web) USED_GAP else NEW_GAP)
        out += HomeASection(HomeAPart.USED, top, usedHeight(usedRows))
    }
    return out
}

/**
 * The music side's parts that have something to show, with the measured page y of each. A part with nothing is left out
 * and the parts below close up. The top row is not a section: it sits inside Your Mix's first 92 (or is reserved in front
 * of the first part when there is no Your Mix). Where "Podcasts sits" puts the switch makes no difference here.
 */
fun homeASections(state: HomePicksState): List<HomeASection> =
    musicLayout(
        mix = homeAPartHasData(HomeAPart.MIX, state),
        today = homeAPartHasData(HomeAPart.TODAY, state),
        new = homeAPartHasData(HomeAPart.NEW, state),
        web = homeAPartHasData(HomeAPart.WEB, state),
        usedRows = state.used.size.coerceAtMost(HOME_A_USED_MAX),
    )

/** "You used to play these" shows up to four songs. */
const val HOME_A_USED_MAX = 4

/**
 * The layout to use now. Nothing may jump while the picks are still arriving, so the layout last used ([previous]) is
 * kept while [loading]. While the very first refresh runs with nothing to show, the Your Mix slot is reserved.
 */
fun stableHomeASections(
    previous: List<HomeASection>?,
    state: HomePicksState,
    loading: Boolean,
): List<HomeASection> {
    val next = homeASections(state)
    if (!previous.isNullOrEmpty()) return if (loading) previous else next
    if (loading && next.none { it.part == HomeAPart.MIX }) {
        return musicLayout(
            mix = true,
            today = homeAPartHasData(HomeAPart.TODAY, state),
            new = homeAPartHasData(HomeAPart.NEW, state),
            web = homeAPartHasData(HomeAPart.WEB, state),
            usedRows = state.used.size.coerceAtMost(HOME_A_USED_MAX),
        )
    }
    return next
}

/** The sections of [layout] that have data: a held slot with no data stays empty, data without a slot waits. */
fun drawnHomeASections(
    layout: List<HomeASection>,
    state: HomePicksState,
): List<HomeASection> = layout.filter { homeAPartHasData(it.part, state) }

/** Where the music side's scroll content ends, in design units: the last part and its small margin. */
fun homeAContentEnd(layout: List<HomeASection>): Float = (layout.lastOrNull()?.end ?: HOME_A_TOP_ROW_HEIGHT) + HOME_A_END_MARGIN

// ---- podcast side ----

/** The podcast side's parts, top to bottom. TITLE is always there. */
enum class HomeAPodcastPart { TITLE, CARRY_ON, ALSO, HOW_LONG, NEW, SHOWS }

/** One podcast part's place on the page, in design units. */
data class HomeAPodcastSection(
    val part: HomeAPodcastPart,
    val top: Float,
    val height: Float,
) {
    val end: Float get() = top + height
}

private const val PODCAST_TITLE_TOP_SWITCH = 104f
private const val PODCAST_TITLE_HEIGHT = 62.7f
private const val PODCAST_TITLE_TOP_BAR = 94f
private const val PODCAST_TITLE_PADDING_BAR = 14f
private const val PODCAST_CARRY_GAP = 22f
private const val PODCAST_CARRY_HEIGHT = 376f
private const val PODCAST_PART_GAP = 34f
private const val PODCAST_ALSO_ROW = 195.5f
private const val PODCAST_HOW_PANEL = 214f
private const val PODCAST_NEW_HEIGHT = 500f
private const val PODCAST_SHOWS_ROW = 204.2f

private fun podcastNewCount(state: PodcastHomeState): Int = state.newEpisodes.sumOf { it.episodes.size }

/** The episodes "How long have you got?" can offer. One with no known length never fits, so it does not count. */
private fun howLongCandidates(state: PodcastHomeState) = state.carryOn + state.saved + state.newEpisodes.flatMap { it.episodes }

/** True when [state] has something for [part] to draw. Also unfinished lists the ones the card is not showing. */
fun homeAPodcastPartHasData(
    part: HomeAPodcastPart,
    state: PodcastHomeState,
): Boolean =
    when (part) {
        HomeAPodcastPart.TITLE -> true
        HomeAPodcastPart.CARRY_ON -> state.carryOn.isNotEmpty()
        HomeAPodcastPart.ALSO -> state.carryOn.size > 1
        HomeAPodcastPart.HOW_LONG -> howLongCandidates(state).any { (it.lengthMs ?: 0L) > 0L }
        HomeAPodcastPart.NEW -> podcastNewCount(state) > 0
        HomeAPodcastPart.SHOWS -> state.shows.isNotEmpty()
    }

private fun podcastLayout(
    carryOn: Boolean,
    also: Boolean,
    howLong: Boolean,
    new: Boolean,
    shows: Boolean,
    placement: HomeAPodcasts,
): List<HomeAPodcastSection> {
    val out = ArrayList<HomeAPodcastSection>(6)
    // Switch mode: the title starts at 104. Bar mode: its box starts at 94 and carries 14 of padding on top.
    val bar = placement == HomeAPodcasts.BUTTON_IN_BAR
    val titleTop = if (bar) PODCAST_TITLE_TOP_BAR else PODCAST_TITLE_TOP_SWITCH
    val titleHeight = PODCAST_TITLE_HEIGHT + if (bar) PODCAST_TITLE_PADDING_BAR else 0f
    out += HomeAPodcastSection(HomeAPodcastPart.TITLE, titleTop, titleHeight)
    var y = titleTop + titleHeight

    fun place(
        part: HomeAPodcastPart,
        gap: Float,
        height: Float,
    ) {
        out += HomeAPodcastSection(part, y + gap, height)
        y += gap + height
    }
    if (carryOn) place(HomeAPodcastPart.CARRY_ON, PODCAST_CARRY_GAP, PODCAST_CARRY_HEIGHT)
    val headed = HOME_A_HEADING_HEIGHT + HOME_A_HEADING_GAP
    if (also) place(HomeAPodcastPart.ALSO, PODCAST_PART_GAP, headed + PODCAST_ALSO_ROW)
    if (howLong) place(HomeAPodcastPart.HOW_LONG, PODCAST_PART_GAP, headed + PODCAST_HOW_PANEL)
    if (new) place(HomeAPodcastPart.NEW, PODCAST_PART_GAP, PODCAST_NEW_HEIGHT)
    if (shows) place(HomeAPodcastPart.SHOWS, PODCAST_PART_GAP, headed + PODCAST_SHOWS_ROW)
    return out
}

/**
 * The podcast side's parts that have something to show, in order, with the measured page y of each. The "Podcasts" title
 * is always there. With the button in the bottom bar the title box starts 10 higher and Carry on lands 4 lower.
 */
fun homeAPodcastSections(
    state: PodcastHomeState,
    placement: HomeAPodcasts,
): List<HomeAPodcastSection> =
    podcastLayout(
        carryOn = homeAPodcastPartHasData(HomeAPodcastPart.CARRY_ON, state),
        also = homeAPodcastPartHasData(HomeAPodcastPart.ALSO, state),
        howLong = homeAPodcastPartHasData(HomeAPodcastPart.HOW_LONG, state),
        new = homeAPodcastPartHasData(HomeAPodcastPart.NEW, state),
        shows = homeAPodcastPartHasData(HomeAPodcastPart.SHOWS, state),
        placement = placement,
    )

/**
 * The layout to use now. Nothing may jump while the page is still filling, so the layout last used ([previous]) is kept
 * while [loading]. While the very first refresh runs with nothing to show, the Carry on slot is reserved.
 */
fun stableHomeAPodcastSections(
    previous: List<HomeAPodcastSection>?,
    state: PodcastHomeState,
    placement: HomeAPodcasts,
    loading: Boolean,
): List<HomeAPodcastSection> {
    val next = homeAPodcastSections(state, placement)
    if (!previous.isNullOrEmpty()) return if (loading) previous else next
    if (loading && next.none { it.part == HomeAPodcastPart.CARRY_ON }) {
        return podcastLayout(
            carryOn = true,
            also = homeAPodcastPartHasData(HomeAPodcastPart.ALSO, state),
            howLong = homeAPodcastPartHasData(HomeAPodcastPart.HOW_LONG, state),
            new = homeAPodcastPartHasData(HomeAPodcastPart.NEW, state),
            shows = homeAPodcastPartHasData(HomeAPodcastPart.SHOWS, state),
            placement = placement,
        )
    }
    return next
}

/** The sections of [layout] that have data: a held slot with no data stays empty, data without a slot waits. */
fun drawnHomeAPodcastSections(
    layout: List<HomeAPodcastSection>,
    state: PodcastHomeState,
): List<HomeAPodcastSection> = layout.filter { homeAPodcastPartHasData(it.part, state) }

/** Where the podcast side's scroll content ends, in design units. */
fun homeAPodcastContentEnd(layout: List<HomeAPodcastSection>): Float = (layout.lastOrNull()?.end ?: 0f) + HOME_A_END_MARGIN

// ---- the top row ----

/**
 * How far the top row is moved up on screen at [scroll] (design units, zero or negative). On the music side it is pinned
 * while Your Mix shrinks (the first [HOME_A_MIX_SHRINK] of scroll) and then scrolls away with the block; with no Your Mix
 * ([hasMix] false) there is nothing to shrink, so it scrolls from the start, as it does on the podcast side.
 */
fun homeATopRowOffset(
    side: HomeSide,
    scroll: Float,
    hasMix: Boolean,
): Float =
    when (side) {
        HomeSide.MUSIC -> 0f - maxOf(0f, scroll - (if (hasMix) HOME_A_MIX_SHRINK else 0f))
        HomeSide.PODCASTS -> 0f - maxOf(0f, scroll)
    }

/** The one button next to the switch: the heart on music, Saved episodes on podcasts. */
enum class HomeATopAction { LIKED, SAVED }

/**
 * What the top row shows. [side] is the side actually on screen (music while podcasts are hidden). [switchShown] draws
 * the Music/Podcasts switch with a round [action] button after it; without the switch the action is a pill that carries
 * its name ([labelled]).
 */
data class HomeATopRow(
    val side: HomeSide,
    val switchShown: Boolean,
    val action: HomeATopAction,
    val labelled: Boolean,
)

fun homeATopRow(
    chosen: HomeSide,
    placement: HomeAPodcasts,
    podcastsHidden: Boolean,
): HomeATopRow {
    val side = if (podcastsHidden) HomeSide.MUSIC else chosen
    val switch = !podcastsHidden && placement == HomeAPodcasts.SWITCH_AT_TOP
    return HomeATopRow(
        side = side,
        switchShown = switch,
        action = if (side == HomeSide.PODCASTS) HomeATopAction.SAVED else HomeATopAction.LIKED,
        labelled = !switch,
    )
}
