/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: one PodcastHome for the whole process, so the day's show checks are not repeated each time the page is shown.
 * Used from the main thread only.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.db.MusicDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlin.time.Clock

object PodcastHomeHolder {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var home: PodcastHome? = null
    private var owner: MusicDatabase? = null

    /** Runs [block] in the process scope, so it finishes even if the page that asked for it is left. */
    fun launch(block: suspend () -> Unit) {
        scope.launch { block() }
    }

    /** The podcast side for [database]; a new one is made only if the database is not the one used before. */
    fun get(database: MusicDatabase): PodcastHome {
        val existing = home
        if (existing != null && owner === database) return existing
        return PodcastHome(
            source = YouTubePodcastHomeSource(database),
            clock = Clock.System,
            zone = { TimeZone.currentSystemDefault() },
            scope = scope,
        ).also {
            home = it
            owner = database
        }
    }
}
