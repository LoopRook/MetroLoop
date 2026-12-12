/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T58: which side of Home (style A or B) is showing, and the rules for moving between the two. Pure, so it is tested without
 * a screen. One [HomeSideState] lives for the process so the bottom bar, the Home tab and the back gesture all reach it.
 */

package com.metrolist.shared.ui.metroloop.home.side

import com.metrolist.shared.settings.HomeAPodcasts
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HomeSide { MUSIC, PODCASTS }

class HomeSideState(
    private val podcastsHidden: () -> Boolean,
) {
    private val mutableSide = MutableStateFlow(HomeSide.MUSIC)

    /** The side on screen. A cold start is music, and hiding podcasts puts it back to music. */
    val side: StateFlow<HomeSide> = mutableSide.asStateFlow()

    /** Call when the hidden setting may have changed. While podcasts are hidden the side is music. */
    fun refresh() {
        if (podcastsHidden()) mutableSide.value = HomeSide.MUSIC
    }

    /** The side on screen right now, read when an event arrives (a scroll-to-top, for one), never captured earlier. */
    fun current(): HomeSide {
        refresh()
        return mutableSide.value
    }

    /**
     * The button always goes to the side it names: podcasts from music, music from podcasts. The caller takes the app to
     * Home, with any opened pages closed, when it is not there.
     */
    fun pressButton(): HomeSide {
        refresh()
        if (podcastsHidden()) return HomeSide.MUSIC
        val target = if (mutableSide.value == HomeSide.MUSIC) HomeSide.PODCASTS else HomeSide.MUSIC
        mutableSide.value = target
        return target
    }

    /** Goes straight to [side] (style A's switch at the top). Podcasts are refused while hidden. Returns the side now showing. */
    fun set(side: HomeSide): HomeSide {
        refresh()
        if (podcastsHidden()) return HomeSide.MUSIC
        mutableSide.value = side
        return side
    }

    /** Back on the podcast side returns to music. True when it did. */
    fun back(): Boolean {
        refresh()
        if (mutableSide.value != HomeSide.PODCASTS) return false
        mutableSide.value = HomeSide.MUSIC
        return true
    }
}

/** The process's one [HomeSideState], with each side's scroll kept while the app is open. */
object HomeSideHolder {
    val state: HomeSideState by lazy { HomeSideState { Settings.shared.hidePodcasts } }

    /** Where the podcast side was scrolled to, kept for the life of the app. (Music's is on HomePicksHolder.) */
    var podcastScrollValue: Int = 0
}

/** What the bottom bar and the back gesture do about the sides: [barButton] draws the Podcasts/Music button, [sideActive] lets back leave the podcast side. */
data class HomeSideUse(
    val barButton: Boolean,
    val sideActive: Boolean,
)

/**
 * Style B always has the bar button; style A has it only when "Podcasts sits" says the bottom bar, but side back applies
 * to both. Nothing applies while podcasts are hidden or no fork style is on.
 */
fun homeSideUse(
    style: HomeStyle,
    placementA: HomeAPodcasts,
    podcastsHidden: Boolean,
): HomeSideUse =
    when {
        podcastsHidden -> HomeSideUse(barButton = false, sideActive = false)
        style == HomeStyle.HOME_B -> HomeSideUse(barButton = true, sideActive = true)
        style == HomeStyle.HOME_A -> HomeSideUse(barButton = placementA == HomeAPodcasts.BUTTON_IN_BAR, sideActive = true)
        else -> HomeSideUse(barButton = false, sideActive = false)
    }
