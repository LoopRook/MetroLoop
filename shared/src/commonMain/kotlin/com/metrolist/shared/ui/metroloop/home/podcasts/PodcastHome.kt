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
import kotlinx.atomicfu.locks.synchronized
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
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

/** No more than three show pages are in the air at once. */
private const val MAX_REQUESTS = 3

/** One request per saved show per day, for at most this many shows. */
private const val SHOWS_PER_CHECK = 25

/** A failed show, or an empty page, is asked again after half an hour, not on every refresh. */
private const val RETRY_MS = 30L * 60_000L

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
    private val memory = Any()
    private val triedToday = HashMap<String, LocalDate>()
    private val failedAt = HashMap<String, Long>()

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
        val local = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone())
        val today = local.date
        _state.value = _state.value.copy(loading = true)
        val loaded =
            answering { source.facts(now) }.getOrElse {
                _state.value = _state.value.copy(loading = false)
                return
            }
        val account = source.account()
        var store = storeLock.withLock { storeFor(account) }
        if (source.online()) {
            val pages = fetchPages(showsToCheck(loaded, store, today, now))
            for ((showId, answer) in pages) {
                answer.fold(
                    onSuccess = { episodes ->
                        clearFailure(showId)
                        store = store.withShowPage(showId, episodes, today, local)
                    },
                    onFailure = { recordFailure(showId, now) },
                )
            }
        }
        // A failed or empty page is not marked checked, so the next day's check still sees a first check.
        val settled = store
        storeLock.withLock { writeStore(settled) }
        // The owner may have hidden podcasts while the pages were in the air: nothing of this refresh may show.
        if (paused()) {
            clear()
            return
        }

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
        now: Long,
    ): List<String> {
        // The 25 are per day: shows already tried today count even when their page failed or came back empty.
        val (attempted, failed) =
            synchronized(memory) {
                triedToday.entries.removeAll { it.value != today }
                HashSet(triedToday.keys) to HashSet(failedAt.keys)
            }
        val room = (SHOWS_PER_CHECK - attempted.size).coerceAtLeast(0)
        val lastPlayed = HashMap<String, Long>()
        (facts.unfinished + facts.saved).forEach { episode ->
            val showId = episode.showId ?: episode.song.podcastId ?: return@forEach
            val at = episode.lastPlayed ?: return@forEach
            if (at > (lastPlayed[showId] ?: Long.MIN_VALUE)) lastPlayed[showId] = at
        }
        val eligible =
            facts.shows
                .filter { show -> show.id.isNotBlank() && store.checked[show.id] != today && !cooling(show.id, now) }
                .sortedWith(
                    compareByDescending<PodcastItem> { lastPlayed[it.id] ?: Long.MIN_VALUE }
                        .thenByDescending { it.libraryAddedAt ?: Long.MIN_VALUE }
                        .thenBy { it.title },
                )
        // A failed show is still one of the day's 25; only a later refresh retries it, after the cool-off.
        val retries = eligible.filter { it.id in attempted && it.id in failed }
        val fresh = eligible.filter { it.id !in attempted }.take(room)
        val chosen = (retries + fresh).map { it.id }.distinct()
        synchronized(memory) { chosen.forEach { triedToday[it] = today } }
        return chosen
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

    private fun cooling(
        showId: String,
        now: Long,
    ): Boolean =
        synchronized(memory) {
            val at = failedAt[showId] ?: return false
            now - at in 0 until RETRY_MS
        }

    private fun recordFailure(
        showId: String,
        now: Long,
    ) {
        synchronized(memory) { failedAt[showId] = now }
    }

    private fun clearFailure(showId: String) {
        synchronized(memory) { failedAt.remove(showId) }
    }

    private suspend fun <T> answering(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Result.failure(error)
        }
}
