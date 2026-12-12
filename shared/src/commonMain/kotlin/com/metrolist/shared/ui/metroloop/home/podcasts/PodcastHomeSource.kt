/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: everything the podcast side needs from the phone and YouTube, behind one small interface so the rules can be
 * driven by a fake in tests. The real one is at the bottom of this file.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlinx.coroutines.flow.first

/**
 * What the podcast service needs from the phone and YouTube Music. Each method either answers or throws; an empty
 * answer means "there is nothing", never "the request failed".
 */
interface PodcastHomeSource {
    suspend fun facts(now: Long): PodcastFacts

    /** One saved show's first page. Throws when the request fails, so the show is not marked checked. */
    suspend fun showPage(showId: String): List<EpisodeItem>

    fun account(): String

    fun online(): Boolean
}

/** Where the real podcast side reads. Only the first page is requested, one browse per show per day. */
class YouTubePodcastHomeSource(
    private val database: MusicDatabase,
    private val youtube: YouTubeRepository = GlobalYouTube.repository,
) : PodcastHomeSource {
    override suspend fun facts(now: Long): PodcastFacts = database.podcastFacts(now)

    override suspend fun showPage(showId: String): List<EpisodeItem> {
        check(online()) { "Offline" }
        return youtube.getPodcastPages(showId).first().episodes
    }

    override fun account(): String = AuthManager().dataSyncId

    override fun online(): Boolean = PlaybackNetworkStateStore.current.connected
}
