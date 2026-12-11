/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T42: what the home tabs do on an opened page. Pure state: the bar and the page's bottom inset read the boolean, the
 * app animates it into the same progress value the tabs already use.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.metrolist.shared.settings.OpenedPageTabs

/** Where the Home button goes when the tabs are folded and cannot carry it. */
enum class HomeButtonPlace { NONE, IN_BAR, BESIDE_BACK }

/**
 * Decides whether the home tabs are shown, for one [choice] and a movement threshold in pixels.
 *
 * [onPage] sets the state of a newly opened page; calling it again with the same page and kind changes nothing, so it is
 * safe from composition. [onScroll] follows the finger: a positive value pulls the page down (towards its start) and
 * unfolds the tabs, a negative value scrolls the page on and folds them. Movement only counts once it passes the
 * threshold in one direction, counted from the last change of direction, so a small wobble never folds or unfolds.
 *
 * Both write [tabsShown] only when the answer changes, so a scroll while nothing can happen does not recompose.
 */
class TabsFolding(
    val choice: OpenedPageTabs,
    private val thresholdPx: Float,
) {
    var tabsShown: Boolean by mutableStateOf(true)
        private set

    private var topLevelPage: Boolean = true
    private var page: Any? = NoPage
    private var travelledPx: Float = 0f

    /** The page on screen changed: apply [choice] to it from the start. */
    fun onPage(
        isTopLevel: Boolean,
        pageKey: Any,
    ) {
        if (page == pageKey && topLevelPage == isTopLevel) return
        page = pageKey
        topLevelPage = isTopLevel
        travelledPx = 0f
        tabsShown =
            when {
                isTopLevel -> true
                choice == OpenedPageTabs.STAY -> true
                choice == OpenedPageTabs.SHRINK_ON_SCROLL -> true
                else -> false
            }
    }

    /**
     * One scroll frame: [consumedY] was scrolled by the page, [leftoverY] is what it could not use (a pull down on a
     * page that cannot scroll). Positive values pull the page down.
     */
    fun onScroll(
        consumedY: Float,
        leftoverY: Float,
    ) {
        if (topLevelPage || choice == OpenedPageTabs.STAY || choice == OpenedPageTabs.HIDE) return
        val delta = consumedY + leftoverY
        if (delta == 0f || delta.isNaN()) return
        if ((delta > 0f) != (travelledPx > 0f)) travelledPx = 0f
        travelledPx += delta
        if (travelledPx >= thresholdPx) {
            travelledPx = 0f
            if (!tabsShown) tabsShown = true
        } else if (travelledPx <= -thresholdPx) {
            travelledPx = 0f
            if (tabsShown) tabsShown = false
        }
    }

    private companion object {
        /** A page key no [onPage] caller can pass, so the first call always applies. */
        val NoPage = Any()
    }
}

/**
 * Where the Home button sits for one page, so Home stays reachable whatever [choice] does to the tabs. With the tabs
 * shown the Home tab is there and nothing is needed. With them folded, the bar carries the button, unless [choice] is
 * [OpenedPageTabs.HIDE]: one page deep the page's own back arrow reaches a top-level page, deeper than that the button
 * floats beside that arrow.
 */
fun homeButtonPlace(
    choice: OpenedPageTabs,
    isTopLevel: Boolean,
    tabsShown: Boolean,
    pagesDeep: Int,
): HomeButtonPlace {
    if (isTopLevel || tabsShown) return HomeButtonPlace.NONE
    return when (choice) {
        OpenedPageTabs.HIDE -> if (pagesDeep >= 2) HomeButtonPlace.BESIDE_BACK else HomeButtonPlace.NONE
        else -> HomeButtonPlace.IN_BAR
    }
}
