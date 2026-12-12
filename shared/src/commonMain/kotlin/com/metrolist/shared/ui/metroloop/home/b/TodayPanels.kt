/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: pure placement, tap rules and title fit for "Three for today". Every rectangle is the mockup's zero-tilt
 * projected screen box in design units, ordered back-to-front so panel 3 draws over 2 over 1.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.BrowseItem
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.TodayPick

/** One panel's place and type scale in "Three for today", in design units. */
data class PanelSpot(
    val kind: PickKind,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val z: Float,
    val dark: Boolean,
    val titleSp: Float,
    val picture: Float,
)

/** What tapping a "Three for today" panel does, following design doc section 3.3. */
enum class TodayTap {
    OPEN_ALBUM,
    OPEN_ARTIST,
    PLAY_SONG,
    OPEN_PLAYLIST,
}

/** Result of fitting a title within its vertical budget down to its floor size. */
data class FittedTitle(
    val sp: Float,
    val ellipsize: Boolean,
    val maxLines: Int = PANEL_TITLE_MAX_LINES,
)

/** Measured height and visual overflow of a title at one candidate size and line limit. */
data class TitleMeasure(
    val height: Float,
    val overflow: Boolean,
)

const val PANEL_TITLE_MIN_SP = 16f
const val PANEL_TITLE_MAX_LINES = 2
private const val PANEL_TITLE_STEP_SP = 1f

// Back-to-front order (z: -60, +20, +80) using the zero-tilt projected rects from measurements section 5.
private val ALL_SPOTS =
    listOf(
        PanelSpot(
            kind = PickKind.SOMEWHERE_NEAR,
            x = 235.4f,
            y = 81.1f,
            w = 146.3f,
            h = 217.5f,
            z = -60f,
            dark = true,
            titleSp = 24f,
            picture = 84f,
        ),
        PanelSpot(
            kind = PickKind.GO_DEEPER,
            x = 16.0f,
            y = 108.9f,
            w = 245.5f,
            h = 345.7f,
            z = 20f,
            dark = false,
            titleSp = 52f,
            picture = 206f,
        ),
        PanelSpot(
            kind = PickKind.COME_BACK,
            x = 185.0f,
            y = 406.1f,
            w = 199.8f,
            h = 160.2f,
            z = 80f,
            dark = false,
            titleSp = 27f,
            picture = 62f,
        ),
    )

/** Present picks at their fixed mockup places in back-to-front order; missing kinds are left out and places do not move. */
fun todayPanels(picks: List<TodayPick>): List<PanelSpot> {
    if (picks.isEmpty()) return emptyList()
    val present = picks.mapTo(HashSet(picks.size)) { it.kind }
    return ALL_SPOTS.filter { it.kind in present }
}

/** Albums open their album page (including Go deeper), artists open their artist page, songs play, playlists open. */
fun todayTap(pick: TodayPick): TodayTap =
    when (pick.item) {
        is AlbumItem -> TodayTap.OPEN_ALBUM
        is ArtistItem -> TodayTap.OPEN_ARTIST
        is SongItem, is EpisodeItem -> TodayTap.PLAY_SONG
        is PlaylistItem, is PodcastItem, is BrowseItem -> TodayTap.OPEN_PLAYLIST
    }

/** Largest title size for [spot] down to [PANEL_TITLE_MIN_SP] where [fits] holds; flags ellipsis if the floor still overflows. */
fun fitPanelTitle(
    spot: PanelSpot,
    fits: (Float) -> Boolean,
): FittedTitle {
    val sp = fitTextSize(spot.titleSp, PANEL_TITLE_MIN_SP, PANEL_TITLE_STEP_SP, fits)
    return FittedTitle(sp = sp, ellipsize = !fits(sp), maxLines = PANEL_TITLE_MAX_LINES)
}

/**
 * Fits a title from [maxSp] down to [minSp] inside [availableHeight], capping the rendered line count to how many
 * [minSp] lines actually fit so a title at the floor never overlaps the reason line or picture below it.
 */
fun fitTitleForBudget(
    maxSp: Float,
    minSp: Float,
    stepSp: Float,
    maxLines: Int,
    availableHeight: Float,
    oneLineFloorHeight: Float,
    measure: (sp: Float, maxLines: Int) -> TitleMeasure,
): FittedTitle {
    val budgetLines =
        if (oneLineFloorHeight > 0f) {
            (availableHeight / oneLineFloorHeight).toInt().coerceIn(1, maxLines)
        } else {
            1
        }

    fun fitsAt(
        sp: Float,
        lines: Int,
    ): Boolean {
        val measured = measure(sp, lines)
        return !measured.overflow && measured.height <= availableHeight
    }

    val sp = fitTextSize(maxSp, minSp, stepSp) { candidate -> fitsAt(candidate, budgetLines) }
    val lastMeasure = measure(sp, budgetLines)
    val fits = !lastMeasure.overflow && lastMeasure.height <= availableHeight
    val finalLines =
        if (!fits && budgetLines > 1 && lastMeasure.height > availableHeight) {
            1
        } else {
            budgetLines
        }
    val finalFits = if (finalLines == budgetLines) fits else fitsAt(sp, finalLines)
    return FittedTitle(sp = sp, ellipsize = !finalFits, maxLines = finalLines)
}
