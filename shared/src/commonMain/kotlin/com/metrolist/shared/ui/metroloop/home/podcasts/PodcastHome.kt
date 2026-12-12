/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: fetching the podcast side's facts and new episodes, saving the first-seen store, and publishing the state the
 * page draws. The rules themselves are in PodcastPicks.kt; this file only feeds them and never logs a title.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** No more than three show pages are in the air at once. */
private const val MAX_REQUESTS = 3

/** One request per saved show per day, for at most this many shows. */
private const val SHOWS_PER_CHECK = 25

class PodcastHome(
    private val source: PodcastHomeSource,
    private val clock: Clock,
    private val zone: () -> TimeZone,
    @Suppress("UNUSED_PARAMETER") scope: CoroutineScope,
    private val settings: Settings = Settings.shared,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow(PodcastHomeState())
    val state: StateFlow<PodcastHomeState> = _state.asStateFlow()

    private val storeLock = Mutex()
    private val refreshLock = Mutex()
    private val requests = Semaphore(MAX_REQUESTS)

    @Volatile
    private var facts: PodcastFacts = PodcastFacts(emptyList(), emptyList(), emptyList())

    @Volatile
    private var newest: List<Episode> = emptyList()

    /** Saved data shows at once, then each saved show's first page is checked once a day. */
    suspend fun refresh() {
        if (paused()) {
            clear()
            return
        }
        withContext(dispatcher) {
            refreshLock.withLock { doRefresh() }
        }
    }

    /** The episode a time panel would offer, or null when nothing fits. */
    fun fits(choice: TimeChoice): Episode? = fitsIn(choice, facts, newest)

    private suspend fun doRefresh() {
        val now = clock.now().toEpochMilliseconds()
        val today = localDay()
        _state.value = _state.value.copy(loading = true)
        val loaded =
            answering { source.facts(now) }.getOrElse {
                _state.value = _state.value.copy(loading = false)
                return
            }
        val account = source.account()
        var store = storeLock.withLock { storeFor(account) }
        if (source.online()) {
            val pages = fetchPages(showsToCheck(loaded, store, today))
            for ((showId, answer) in pages) {
                answer.getOrNull()?.let { episodes -> store = store.withShowPage(showId, episodes, today) }
            }
        }
        // A failed page is not marked checked, so the next refresh asks for it again.
        val settled = store
        storeLock.withLock { writeStore(settled) }

        val groups = newEpisodes(store, today).forShows(loaded.shows)
        facts = loaded
        newest = groups.flatMap { it.episodes }
        _state.value =
            PodcastHomeState(
                carryOn = carryOn(loaded),
                newEpisodes = groups,
                shows = yourShows(loaded, store),
                saved = loaded.saved,
                loading = false,
            )
    }

    private suspend fun fetchPages(showIds: List<String>): Map<String, Result<List<EpisodeItem>>> =
        coroutineScope {
            showIds
                .map { showId ->
                    async {
                        showId to answering { requests.withPermit { source.showPage(showId) } }
                    }
                }.awaitAll()
                .toMap()
        }

    /** Only shows the owner still follows: unsaving a show, or blocking its host, takes its news away at once. */
    private fun List<DayGroup>.forShows(shows: List<PodcastItem>): List<DayGroup> {
        val ids = shows.mapTo(HashSet()) { it.id }
        return mapNotNull { group ->
            val episodes = group.episodes.filter { episode -> (episode.showId ?: episode.song.podcastId) in ids }
            if (episodes.isEmpty()) null else group.copy(episodes = episodes)
        }
    }

    private fun showsToCheck(
        facts: PodcastFacts,
        store: EpisodeStore,
        today: LocalDate,
    ): List<String> {
        val lastPlayed = HashMap<String, Long>()
        (facts.unfinished + facts.saved).forEach { episode ->
            val showId = episode.showId ?: episode.song.podcastId ?: return@forEach
            val at = episode.lastPlayed ?: return@forEach
            if (at > (lastPlayed[showId] ?: Long.MIN_VALUE)) lastPlayed[showId] = at
        }
        return facts.shows
            .filter { it.id.isNotBlank() && store.checked[it.id] != today }
            .sortedWith(
                compareByDescending<PodcastItem> { lastPlayed[it.id] ?: Long.MIN_VALUE }
                    .thenByDescending { it.libraryAddedAt ?: Long.MIN_VALUE }
                    .thenBy { it.title },
            ).take(SHOWS_PER_CHECK)
            .map { it.id }
    }

    private fun storeFor(account: String): EpisodeStore {
        val stored = readStore()
        return when {
            stored.account == null -> stored.copy(account = account)
            stored.account != account -> EpisodeStore(account = account)
            else -> stored
        }
    }

    private fun paused(): Boolean = settings.metroLoopHomeStyle == HomeStyle.METROLIST || settings.hidePodcasts

    private fun clear() {
        facts = PodcastFacts(emptyList(), emptyList(), emptyList())
        newest = emptyList()
        _state.value = PodcastHomeState()
    }

    private fun readStore(): EpisodeStore =
        settings.metroloopHomePodcastsJson
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { episodeStoreJson.decodeFromString<EpisodeStore>(it) }.getOrNull() }
            ?: EpisodeStore()

    private fun writeStore(store: EpisodeStore) {
        if (paused()) return
        settings.metroloopHomePodcastsJson = episodeStoreJson.encodeToString(store)
    }

    private fun localDay(): LocalDate = Instant.fromEpochMilliseconds(clock.now().toEpochMilliseconds()).toLocalDateTime(zone()).date

    private suspend fun <T> answering(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
}
