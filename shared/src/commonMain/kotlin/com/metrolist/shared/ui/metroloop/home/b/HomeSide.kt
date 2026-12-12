/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T58: which side of style B's Home is showing, and the rules for moving between the two. Pure, so it is tested without
 * a screen. One [HomeSideState] lives for the process so the bottom bar, the Home tab and the back gesture all reach it.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class HomeSide { MUSIC, PODCASTS }

enum class HomeSideAction {
    /** The Home tab was pressed on Home: scroll the side on screen to its top. */
    TOP_OF_SIDE,

    /** The Home tab was pressed elsewhere: go to Home, on the side last used. */
    GO_HOME,
}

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

    /** True when the bottom bar should draw its Podcasts/Music button. */
    fun buttonShown(): Boolean = !podcastsHidden()

    /**
     * The button always goes to the side it names: podcasts from music, music from podcasts. The caller takes the app to
     * Home, with any opened pages closed, when [onHome] is false.
     */
    @Suppress("UNUSED_PARAMETER")
    fun pressButton(onHome: Boolean): HomeSide {
        refresh()
        if (podcastsHidden()) return HomeSide.MUSIC
        val target = if (mutableSide.value == HomeSide.MUSIC) HomeSide.PODCASTS else HomeSide.MUSIC
        mutableSide.value = target
        return target
    }

    /** The Home tab keeps the side last used; on Home itself it scrolls that side to the top. */
    fun pressHomeTab(onHome: Boolean): HomeSideAction {
        refresh()
        return if (onHome) HomeSideAction.TOP_OF_SIDE else HomeSideAction.GO_HOME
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
