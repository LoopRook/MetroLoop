/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: the pure numbers behind style B's podcast side (measurements sections 1 and 3 to 7): where each part goes, which
 * parts have something to show, the dial's ticks, the depth of the time panels and how a day is named. Everything is in
 * design units (a 392 wide phone); [homeBMetrics] turns them into dp.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import com.metrolist.shared.ui.metroloop.home.podcasts.TimeChoice
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate

/**
 * The parts of the podcast side, top to bottom. TITLE is the bare "Podcasts" title and stands in only when Carry on is
 * missing (Carry on draws the title itself, in its own 3D).
 */
enum class PodcastPart { TITLE, CARRY_ON, TIME, NEW, SHOWS }

/** One part's place on the page, in design units. */
data class PodcastSection(
    val part: PodcastPart,
    val top: Float,
    val height: Float,
)

const val PODCAST_CARRY_HEIGHT = 704f

/**
 * The bare title's place: drawn where Carry on's title lands (zero-tilt top 117.8, 50.1 tall), and the next part's first
 * content starts 17.5 below it, as the dial does under the title in the mockup.
 */
const val PODCAST_TITLE_LEFT = 32.7f
const val PODCAST_TITLE_TOP = 117.8f
const val PODCAST_TITLE_WIDTH = 222.7f
const val PODCAST_TITLE_HEIGHT = 50.1f
const val PODCAST_TITLE_CONTENT_TOP = 185.5f

/** "How long have you got?": its heading is 30 under the part's top, its scene (404 tall) at 76. */
const val PODCAST_TIME_HEADING_TOP = 30f
const val PODCAST_TIME_SCENE_TOP = 76f
const val PODCAST_TIME_SCENE_HEIGHT = 404f
private const val TIME_HEIGHT = PODCAST_TIME_SCENE_TOP + PODCAST_TIME_SCENE_HEIGHT

/** New episodes and Your shows: a heading 34 under the part's top, then the rows from 80. */
const val PODCAST_LIST_HEADING_TOP = 34f
const val PODCAST_LIST_ROWS_TOP = 80f
const val PODCAST_NEW_ROW_HEIGHT = 76f
const val PODCAST_SHOW_CARD_HEIGHT = 212f
const val PODCAST_SHOW_GAP = 18f
const val PODCAST_SHOW_COLUMNS = 2

/** The top row's end in design units: 92 with names, 120 with icons only (the icons sit 28 lower). */
const val PODCAST_NAMES_ROW_END = 92f
const val PODCAST_ICONS_ONLY_ROW_END = 120f
const val PODCAST_ICONS_ONLY_SHIFT = 46f

private fun gridRows(shows: Int): Int = (shows + PODCAST_SHOW_COLUMNS - 1) / PODCAST_SHOW_COLUMNS

private fun newHeight(rows: Int): Float = PODCAST_LIST_ROWS_TOP + rows * PODCAST_NEW_ROW_HEIGHT

private fun showsHeight(gridRows: Int): Float =
    PODCAST_LIST_ROWS_TOP + gridRows * PODCAST_SHOW_CARD_HEIGHT + (gridRows - 1) * PODCAST_SHOW_GAP

private fun newRowCount(state: PodcastHomeState): Int = state.newEpisodes.sumOf { it.episodes.size }

/** True when [state] has something for [part] to draw. Time is offered when anything could be played to fill it. */
fun podcastPartHasData(
    part: PodcastPart,
    state: PodcastHomeState,
): Boolean =
    when (part) {
        PodcastPart.TITLE -> true
        PodcastPart.CARRY_ON -> state.carryOn.isNotEmpty()
        PodcastPart.TIME -> state.carryOn.isNotEmpty() || state.saved.isNotEmpty() || newRowCount(state) > 0
        PodcastPart.NEW -> newRowCount(state) > 0
        PodcastPart.SHOWS -> state.shows.isNotEmpty()
    }

/** How far under a part's top its first content (its heading) starts. */
private fun contentOffset(part: PodcastPart): Float =
    when (part) {
        PodcastPart.TIME -> PODCAST_TIME_HEADING_TOP
        PodcastPart.NEW, PodcastPart.SHOWS -> PODCAST_LIST_HEADING_TOP
        else -> 0f
    }

private fun layoutOf(
    carryOn: Boolean,
    time: Boolean,
    newRows: Int,
    shows: Int,
    top: HomeTopButtons,
): List<PodcastSection> {
    val iconsOnly = top == HomeTopButtons.ICONS_ONLY
    val out = ArrayList<PodcastSection>(5)
    // The title is always at the top: Carry on draws it inside its 704, otherwise the bare title is its own part. The
    // next part's first content then sits the same 17.5 under it as the dial does. Icons only moves it all up 46.
    var y = if (iconsOnly) -PODCAST_ICONS_ONLY_SHIFT else 0f

    var afterTitle = false

    fun place(
        part: PodcastPart,
        height: Float,
    ) {
        val top = if (afterTitle) y - contentOffset(part) else y
        afterTitle = false
        out += PodcastSection(part, top, height)
        y = top + height
    }
    if (carryOn) {
        place(PodcastPart.CARRY_ON, PODCAST_CARRY_HEIGHT)
    } else {
        out += PodcastSection(PodcastPart.TITLE, y, PODCAST_TITLE_CONTENT_TOP)
        y += PODCAST_TITLE_CONTENT_TOP
        afterTitle = true
    }
    if (time) place(PodcastPart.TIME, TIME_HEIGHT)
    if (newRows > 0) place(PodcastPart.NEW, newHeight(newRows))
    if (shows > 0) place(PodcastPart.SHOWS, showsHeight(gridRows(shows)))
    return out
}

/**
 * The parts that have something to show, in order. A part with nothing is left out and the parts below close up. With
 * icons only everything moves up 46, as the mockup does.
 */
fun podcastSections(
    state: PodcastHomeState,
    top: HomeTopButtons,
): List<PodcastSection> =
    layoutOf(
        carryOn = podcastPartHasData(PodcastPart.CARRY_ON, state),
        time = podcastPartHasData(PodcastPart.TIME, state),
        newRows = newRowCount(state),
        shows = state.shows.size,
        top = top,
    )

/**
 * The layout to use now. Nothing may jump while the page is still filling, so the layout last used ([previous]) is kept
 * while [loading]. While the very first refresh runs with nothing to show, the Carry on slot is reserved.
 */
fun stablePodcastSections(
    previous: List<PodcastSection>?,
    state: PodcastHomeState,
    top: HomeTopButtons,
    loading: Boolean,
): List<PodcastSection> {
    val next = podcastSections(state, top)
    if (!previous.isNullOrEmpty()) return if (loading) previous else next
    if (loading && next.none { it.part == PodcastPart.CARRY_ON }) {
        return layoutOf(
            carryOn = true,
            time = podcastPartHasData(PodcastPart.TIME, state),
            newRows = newRowCount(state),
            shows = state.shows.size,
            top = top,
        )
    }
    return next
}

/** The sections of [layout] that have data: a held slot with no data stays empty, data without a slot waits. */
fun drawnPodcastSections(
    layout: List<PodcastSection>,
    state: PodcastHomeState,
): List<PodcastSection> = layout.filter { podcastPartHasData(it.part, state) }

/** How many rows a held [section] has room for: episode rows for New, grid rows for Your shows, else 0. */
fun rowsThatFit(section: PodcastSection): Int =
    when (section.part) {
        PodcastPart.NEW -> {
            ((section.height - PODCAST_LIST_ROWS_TOP) / PODCAST_NEW_ROW_HEIGHT + 0.001f).toInt()
        }

        PodcastPart.SHOWS -> {
            ((section.height - PODCAST_LIST_ROWS_TOP + PODCAST_SHOW_GAP) / (PODCAST_SHOW_CARD_HEIGHT + PODCAST_SHOW_GAP) + 0.001f).toInt()
        }

        else -> {
            0
        }
    }

// The dial: one tick a minute, all sixty lit above an hour.
private const val DIAL_TICKS = 60
private const val MS_PER_MINUTE = 60_000L

private fun minutesCeil(ms: Long): Int = ((ms + MS_PER_MINUTE - 1) / MS_PER_MINUTE).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()

/** How many of the dial's sixty ticks are lit for [leftMs]; part of a minute counts as the minute. 0 when unknown. */
fun ticksLit(leftMs: Long?): Int {
    if (leftMs == null || leftMs <= 0L) return 0
    return minutesCeil(leftMs).coerceAtMost(DIAL_TICKS)
}

/** The number in the dial's middle: minutes left, "60+" above an hour, null when the length is unknown. */
fun dialNumber(leftMs: Long?): String? {
    if (leftMs == null) return null
    val minutes = if (leftMs <= 0L) 0 else minutesCeil(leftMs)
    return if (minutes > DIAL_TICKS) "$DIAL_TICKS+" else minutes.toString()
}

/** Whole minutes of [ms], rounded up; null when unknown or zero, so no "0 min" is ever shown. */
fun wholeMinutes(ms: Long?): Int? = if (ms == null || ms <= 0L) null else minutesCeil(ms)

/** A day named for a heading line: today, yesterday, or the weekday within the last week; null when older or ahead. */
sealed interface DayWord {
    data object Today : DayWord

    data object Yesterday : DayWord

    data class Weekday(
        val day: DayOfWeek,
    ) : DayWord
}

fun dayWord(
    day: LocalDate?,
    today: LocalDate,
): DayWord? {
    if (day == null) return null
    val ago = (today.toEpochDays() - day.toEpochDays()).toInt()
    return when (ago) {
        0 -> DayWord.Today
        1 -> DayWord.Yesterday
        in 2..6 -> DayWord.Weekday(day.dayOfWeek)
        else -> null
    }
}

// Depth. CSS translateZ with perspective 900; a point at z is drawn scaled by 900 / (900 - z) about the scene's origin.
const val PODCAST_PERSPECTIVE = 900f
const val PODCAST_ORIGIN_X = 196f
const val CARRY_ORIGIN_Y = 295.68f
const val TIME_ORIGIN_Y = 169.68f

/** A box in a scene: [left], [top], size and depth [z], all as the mockup's CSS writes them. */
data class Place(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
    val z: Float,
)

/** Where a [Place] lands on screen at zero tilt. */
data class ProjectedBox(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
)

fun depthScale(z: Float): Float = PODCAST_PERSPECTIVE / (PODCAST_PERSPECTIVE - z)

fun projectPlace(
    place: Place,
    originY: Float,
): ProjectedBox {
    val s = depthScale(place.z)
    return ProjectedBox(
        left = PODCAST_ORIGIN_X + (place.left - PODCAST_ORIGIN_X) * s,
        top = originY + (place.top - originY) * s,
        width = place.width * s,
        height = place.height * s,
    )
}

val CARRY_TITLE = Place(20f, 104f, 242f, 54f, -70f)
val CARRY_DIAL = Place(164f, 178f, 212f, 250f, -60f)
val CARRY_EPISODE = Place(18f, 314f, 192f, 196f, 30f)
val CARRY_PLAY = Place(246f, 404f, 104f, 104f, 84f)
val CARRY_CUBE_LEFT = Place(84f, 534f, 66f, 66f, 60f)
val CARRY_CUBE_RIGHT = Place(236f, 534f, 66f, 66f, 60f)
const val CARRY_CUBE_Z = 60f
const val CARRY_TIP_TOP = 658f

val TIME_RESULT = Place(44f, 176f, 304f, 176f, 24f)
val TIME_PLAY = Place(28f, 284f, 78f, 78f, 70f)

private const val TIME_PANEL_NEAR = 52f
private const val TIME_PANEL_FAR = -30f

/** The depth of [panel] while [active] is the chosen one: the chosen panel pops forward, the others sit back. */
fun timePanelZ(
    active: TimeChoice,
    panel: TimeChoice,
): Float = if (active == panel) TIME_PANEL_NEAR else TIME_PANEL_FAR

/** The panels back to front, so the chosen one is drawn last and so stands over the others. */
fun timePanelDrawOrder(active: TimeChoice): List<TimeChoice> = TimeChoice.entries.sortedBy { timePanelZ(active, it) }

/** A time panel's box with the panel at depth [z]. */
fun timePanelPlace(
    panel: TimeChoice,
    z: Float,
): Place =
    when (panel) {
        TimeChoice.FIFTEEN -> Place(20f, 12f, 104f, 118f, z)
        TimeChoice.THIRTY -> Place(134f, 0f, 116f, 134f, z)
        TimeChoice.HOUR_PLUS -> Place(262f, 16f, 110f, 124f, z)
    }

/** The minutes written big on a time panel. */
fun timePanelMinutes(panel: TimeChoice): Int =
    when (panel) {
        TimeChoice.FIFTEEN -> 15
        TimeChoice.THIRTY -> 30
        TimeChoice.HOUR_PLUS -> 60
    }

// The Carry on order: the owner's swaps are remembered as ids, and the episodes are read fresh each time.
const val PODCAST_CARRY_MAX = 3

/** The ids of the episodes Carry on shows: the first three. Used as the key that resets a swap. */
fun carryIds(episodes: List<Episode>): List<String> = episodes.take(PODCAST_CARRY_MAX).map { it.song.id }

/** [order] with the first id and the one at [index] swapped; unchanged when [index] is out of range. */
fun swapLead(
    order: List<String>,
    index: Int,
): List<String> {
    if (index <= 0 || index >= order.size) return order
    return order.toMutableList().also {
        it[0] = order[index]
        it[index] = order[0]
    }
}

/**
 * The episodes to draw: [order]'s ids, each read from the current [episodes] so time left and position are never stale.
 * When [order] is not about the same episodes any more, the plain first three.
 */
fun resolveCarry(
    episodes: List<Episode>,
    order: List<String>,
): List<Episode> {
    val top = episodes.take(PODCAST_CARRY_MAX)
    if (order.size != top.size || order.toSet() != top.mapTo(HashSet()) { it.song.id }) return top
    val byId = top.associateBy { it.song.id }
    return order.mapNotNull { byId[it] }
}
