/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T47: everything today's picks need from YouTube and the database, behind one small interface so the rules can be
 * driven by a fake in tests. The real one is at the bottom of this file.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.api.YouTubeRepository
import com.metrolist.shared.auth.AuthManager
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.refreshYouTubeHistory
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.PlaylistItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import com.metrolist.shared.youtube.playback.PlaybackNetworkStateStore
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * What the picks service needs from the phone and YouTube Music. Each method either answers or throws; an empty answer
 * means "there is nothing", never "the request failed".
 */
interface HomePicksSource {
    suspend fun facts(now: Long): ListeningFacts

    /** An artist page. Throws when the page is a stored copy or empty, so the caller can try again later. */
    suspend fun artist(id: String): ArtistPageResult

    /** The leader's radio, in order of fit. */
    suspend fun artistRadio(id: String): List<SongItem>

    /** The album's full list, unfiltered, so the caller can check every song the owner knows. */
    suspend fun album(id: String): List<SongItem>

    suspend fun songDetails(id: String): SongItem?

    /** The home page and up to three more pages. */
    suspend fun homeSections(): List<HomeSection>

    /** Library playlists that are a Recap, by year. Throws when the playlist list failed or was incomplete. */
    suspend fun recaps(): Map<Int, List<SongItem>>

    /** YouTube Music's own new release shelf. */
    suspend fun newReleases(): List<AlbumItem>

    fun account(): String

    fun online(): Boolean
}

/**
 * Where the real picks read. A failure is thrown, so the service never mistakes it for an empty answer. The home cache
 * is per account and language: another account must never reuse the previous account's quick picks.
 */
class YouTubeHomePicksSource(
    private val database: MusicDatabase,
    private val youtube: YouTubeRepository = GlobalYouTube.repository,
    private val settings: Settings = Settings.shared,
    private val clock: Clock = Clock.System,
) : HomePicksSource {
    private val homeLock = Mutex()
    private var homeCache: Triple<HomeCacheKey, Long, List<HomeSection>>? = null

    override suspend fun facts(now: Long): ListeningFacts {
        // Plays from the website and other apps reach the app only through YouTube's history. Metrolist copies it
        // when its History page opens; the picks copy it first, so the facts count them too. It asks at most once in
        // five minutes, and does nothing when history is paused or nobody is signed in. A failure keeps what is there.
        if (online()) {
            try {
                database.refreshYouTubeHistory()
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
            }
        }
        return database.listeningFacts(now)
    }

    override suspend fun artist(id: String): ArtistPageResult {
        check(online()) { "Offline" }
        val page = youtube.getArtist(id)
        // getArtist falls back to a stored copy when the request fails. Stored copies carry no section browse IDs.
        // MetroLoop: L4 this is a guess; a fresh page with no "see all" links is treated as failed and retried.
        check(page.sections.isNotEmpty()) { "Empty artist page" }
        check(page.sectionBrowseIds.isNotEmpty()) { "Stored artist page" }
        return page
    }

    override suspend fun artistRadio(id: String): List<SongItem> = youtube.startArtistRadio(id)

    override suspend fun album(id: String): List<SongItem> {
        check(online()) { "Offline" }
        return youtube.getAlbumWithoutFallback(id).songs
    }

    override suspend fun songDetails(id: String): SongItem? = youtube.getSongMetadata(id)

    override suspend fun homeSections(): List<HomeSection> =
        homeLock.withLock {
            val now = clock.now().toEpochMilliseconds()
            val key = HomeCacheKey(account(), contentLanguage(settings))
            homeCache?.takeIf { it.first == key && now - it.second < HOME_CACHE_MS }?.third?.let { return@withLock it }
            val first = youtube.getHomePageData()
            val sections = first.sections.toMutableList()
            var continuation = first.continuation
            var pages = 1
            while (continuation != null && pages < HOME_PAGES) {
                val (more, next) = youtube.getHomeSectionsContinuation(continuation)
                sections += more
                continuation = next
                pages++
            }
            sections.also { homeCache = Triple(key, now, it) }
        }

    override suspend fun recaps(): Map<Int, List<SongItem>> {
        val yearNow = clock.now().toLocalDateTime(TimeZone.currentSystemDefault()).year
        val result = LinkedHashMap<Int, List<SongItem>>()
        // getUserPlaylists() hides a failed or incomplete list as an empty one; that must not settle a week of recaps.
        val library = youtube.getUserPlaylistsResult()
        check(library.complete) { "Incomplete playlist library" }
        for (playlist in library.items.filterIsInstance<PlaylistItem>()) {
            val year = recapYear(playlist.id, playlist.title)?.takeIf { it < yearNow } ?: continue
            val sections =
                youtube
                    .getPlaylistResult(playlist.id, applyContentFilters = false, allowOfflineFallback = false)
                    .getOrThrow()
            val songs =
                sections.values
                    .flatten()
                    .filterIsInstance<SongItem>()
                    .distinctBy { it.id }
            if (songs.isNotEmpty()) result[year] = songs
        }
        return result
    }

    override suspend fun newReleases(): List<AlbumItem> =
        homeSections()
            .filter { it.browseId?.startsWith("FEmusic_new_releases") == true && !it.browseId.endsWith("_videos") }
            .flatMap { it.items }
            .filterIsInstance<AlbumItem>()
            .distinctBy { it.id }

    override fun account(): String = AuthManager().dataSyncId

    override fun online(): Boolean = PlaybackNetworkStateStore.current.connected

    private data class HomeCacheKey(
        val account: String,
        val language: String,
    )

    private companion object {
        const val HOME_PAGES = 4
        const val HOME_CACHE_MS = 5 * 60_000L
    }
}

/** The language the picks belong to, from the app's own resolved content language; never a guessed default. */
internal fun contentLanguage(settings: Settings): String {
    val resolved = settings.lastResolvedContentLanguage
    if (resolved.isNotBlank()) return resolved
    val configured = settings.contentLanguage
    return if (configured.isBlank() || configured.equals(GlobalYouTube.SYSTEM, ignoreCase = true)) "" else configured
}
