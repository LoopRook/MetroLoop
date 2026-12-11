/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T49: one [HomePicks] for the whole process, so the day's work is not repeated each time the Home tab is shown.
 * Used from the main thread only.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.db.MusicDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

object HomePicksHolder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var picks: HomePicks? = null
    private var owner: MusicDatabase? = null

    /** Where the style B page was scrolled to, kept for the life of the app. */
    var scrollValue: Int = 0

    /** Runs [block] in the process scope, so it finishes even if the page that asked for it is left. */
    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** The picks for [database]; a new one is made only if the database is not the one used before. */
    fun get(database: MusicDatabase): HomePicks {
        val existing = picks
        if (existing != null && owner === database) return existing
        return HomePicks(
            source = YouTubeHomePicksSource(database),
            clock = Clock.System,
            zone = { TimeZone.currentSystemDefault() },
            scope = scope,
        ).also {
            picks = it
            owner = database
        }
    }
}
