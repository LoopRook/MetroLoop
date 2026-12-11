/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T47: fetching today's picks, saving them, and bringing a saved day back to life. The rules are in the plain functions
 * of T43 to T46; this file only feeds them, keeps their answers for the day and never writes a name or a song to a log.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.heardInShortsItemIds
import com.metrolist.shared.model.isQuickPicksSection
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.state.GlobalYouTube
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.serializers.LocalDateIso8601Serializer
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Instant

/** No more than three requests are in the air at once. */
private const val MAX_REQUESTS = 3

/** How long a sample plays. [SongItem.duration] is in seconds; a [Sample] is in milliseconds. */
private const val SAMPLE_SECONDS = 15

/** How many of the favourite's neighbours are worth a page of their own. */
private const val STRANGER_PAGES = 5

/** Recaps are fetched once a week. */
private const val RECAP_DAYS = 7

private const val MADE_LEADERS = "leaders"
private const val MADE_MIX = "mix"
private const val MADE_USED = "used"
private const val MADE_WEB = "web"
private const val MADE_RELEASES = "releases"

private fun madeKey(kind: PickKind): String = "today:${kind.name}"

/** What the test page draws. Nothing here is public to the log. */
data class HomePicksState(
    val day: LocalDate? = null,
    val leaders: List<KnownArtist> = emptyList(),
    val mix: YourMix? = null,
    val today: List<TodayPick> = emptyList(),
    val used: List<SongItem> = emptyList(),
    val releases: List<NewRelease> = emptyList(),
    val web: WebStop? = null,
    val sample: Sample? = null,
    val loading: Boolean = false,
)

/**
 * The saved day. [made] names the parts already answered today, so a refresh never asks again; [mixes] keeps every
 * leader's mix so switching back gives the same songs; [recaps] and [hidden] outlive the day.
 */
@Serializable
internal data class SavedPicks(
    val day: LocalDate,
    val account: String,
    val language: String,
    val leaders: List<KnownArtist> = emptyList(),
    val leaderId: String? = null,
    val mixes: Map<String, YourMix> = emptyMap(),
    val today: List<TodayPick> = emptyList(),
    val used: List<SongItem> = emptyList(),
    val releases: List<NewRelease> = emptyList(),
    val web: WebStop? = null,
    val sample: Sample? = null,
    val visited: List<String> = emptyList(),
    val hidden: List<NotToday> = emptyList(),
    val made: Set<String> = emptySet(),
    val recaps: Map<Int, List<SongItem>> = emptyMap(),
    @Serializable(with = LocalDateIso8601Serializer::class) val recapsOn: LocalDate? = null,
) {
    fun mixOf(leaderId: String?): YourMix? = leaderId?.let(mixes::get)
}

private class Parted<T>(
    val value: T,
    val settled: Boolean,
    val similar: Map<String, String> = emptyMap(),
)

/**
 * Fetches the picks of the local day, saves them, and answers the test page. [clock] and [zone] are passed in, so days
 * are the phone's own and nothing here reads the clock for itself.
 */
class HomePicks(
    private val source: HomePicksSource,
    private val clock: Clock,
    private val zone: () -> TimeZone,
    private val scope: CoroutineScope,
    private val settings: Settings = Settings.shared,
) {
    private val _state = MutableStateFlow(HomePicksState())
    val state: StateFlow<HomePicksState> = _state.asStateFlow()

    private val gate = Mutex()
    private val requests = Semaphore(MAX_REQUESTS)
    private val pageLocks = HashMap<String, Mutex>()
    private val pageCache = HashMap<String, ArtistPageResult>()
    private var cacheDay: LocalDate? = null

    init {
        // A blocked artist must leave the picks at once, also while the test page stays open.
        scope.launch {
            BlockedContent.version.collect { version ->
                if (version == 0) return@collect
                gate.withLock {
                    val saved = readSaved() ?: return@withLock
                    val filtered = filterSaved(saved)
                    if (filtered != saved) {
                        save(filtered)
                        publish(filtered, _state.value.loading)
                    }
                }
            }
        }
    }

    /** Saved picks show at once, then are brought up to date. */
    suspend fun refresh() {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) {
            _state.value = HomePicksState()
            return
        }
        gate.withLock { doRefresh() }
    }

    /** Another leader; that leader's mix stays the same all day. */
    suspend fun lead(artistId: String) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        gate.withLock {
            var saved = readSaved() ?: return@withLock
            if (saved.day != localDay()) return@withLock
            if (saved.leaders.none { it.id == artistId }) return@withLock
            saved = saved.copy(leaderId = artistId)
            val existing = saved.mixes[artistId]
            if (existing == null) {
                val day = localDay()
                val facts =
                    answering { request { source.facts(clock.now().toEpochMilliseconds()) } }.getOrNull()
                        ?: return@withLock
                val leader = saved.leaders.first { it.id == artistId }
                val radio = answering { request { source.artistRadio(artistId) } }
                val raw = radio.getOrNull().orEmpty()
                val mix = buildMix(leader, saved.leaders, facts, raw.let(::playable), day, false)
                saved =
                    saved.copy(
                        mixes = saved.mixes + (artistId to mix),
                        made = if (radio.isSuccess && raw.isNotEmpty()) saved.made + MADE_MIX else saved.made,
                    )
            }
            save(saved)
            publish(saved, loading = false)
        }
    }

    /** Puts today's pick of [kind] away for thirty days and asks for the next one of the same kind at once. */
    suspend fun notToday(kind: PickKind) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        gate.withLock {
            var saved = readSaved() ?: return@withLock
            val pick = saved.today.firstOrNull { it.kind == kind } ?: return@withLock
            saved =
                saved.copy(
                    hidden = (saved.hidden + NotToday(pick.item.id, saved.day)).prunedOn(saved.day),
                    today = saved.today.filterNot { it == pick },
                    made = saved.made - madeKey(kind),
                )
            save(saved)
            publish(saved, loading = true)
            doRefresh()
        }
    }

    /** Moves the web to [artist]; the artists visited in this session come last. */
    suspend fun goTo(artist: ArtistItem) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        gate.withLock {
            var saved = readSaved() ?: return@withLock
            if (saved.day != localDay()) return@withLock
            val facts =
                answering { request { source.facts(clock.now().toEpochMilliseconds()) } }.getOrNull()
                    ?: return@withLock
            val page = pageOrNull(artist.id) ?: return@withLock
            val shelf = page.toShelf(artist)
            val visited = if (saved.web?.centre?.id == artist.id) saved.visited else saved.visited + artist.id
            val web = webStop(artist, shelf.similar, facts, visited)
            val sample = sampleFor(shelf.songs, facts)
            saved = saved.copy(web = web, sample = sample, visited = visited, made = saved.made + MADE_WEB)
            save(saved)
            publish(saved, loading = false)
        }
    }

    private suspend fun doRefresh() {
        val now = clock.now().toEpochMilliseconds()
        val today = Instant.fromEpochMilliseconds(now).toLocalDateTime(zone()).date
        if (cacheDay != today) {
            pageCache.clear()
            pageLocks.clear()
            cacheDay = today
        }
        val account = source.account()
        val language = contentLanguage()

        var saved = readSaved()
        if (saved != null && (saved.account != account || saved.language != language)) {
            saved = null
            clearSavedText()
        }
        // A time zone change can move the local day back; the picks then change once, not once per look.
        if (saved != null && saved.day.toEpochDays() > today.toEpochDays()) {
            publish(filterSaved(saved), loading = false)
            return
        }
        val previous = saved
        if (saved == null || saved.day.toEpochDays() < today.toEpochDays()) {
            if (previous != null) publish(previous, loading = true) else _state.value = HomePicksState(loading = true)
            saved =
                SavedPicks(
                    day = today,
                    account = account,
                    language = language,
                    hidden = previous?.hidden?.prunedOn(today).orEmpty(),
                    recaps = previous?.recaps.orEmpty(),
                    recapsOn = previous?.recapsOn,
                )
        } else {
            saved = filterSaved(saved)
            publish(saved, loading = true)
        }

        val facts =
            answering { request { source.facts(now) } }.getOrElse {
                publish(filterSaved(saved), loading = false)
                return
            }

        if (MADE_LEADERS !in saved.made) {
            saved = saved.copy(leaders = mixLeaders(facts), made = saved.made + MADE_LEADERS)
        }
        val leaders = saved.leaders

        if (!source.online()) {
            _state.value = offlineView(saved, facts, today)
            return
        }

        var mixes = saved.mixes
        var leaderId = saved.leaderId?.takeIf { id -> leaders.any { it.id == id } }
        val chosen = leaderId?.let { id -> leaders.first { it.id == id } } ?: leaderOfTheDay(leaders, today)
        if (chosen != null) leaderId = chosen.id
        var mixMade = MADE_MIX in saved.made
        var mix = leaderId?.let(mixes::get)

        val needsComeBack = madeKey(PickKind.COME_BACK) !in saved.made
        val needsUsed = MADE_USED !in saved.made
        val needsHome = (MADE_MIX !in saved.made && leaders.isEmpty()) || needsComeBack || needsUsed
        var home: Result<List<HomeSection>> = Result.success(emptyList())
        if (needsHome) {
            home = answering { request { source.homeSections() } }
        }

        var recaps = saved.recaps
        var recapsFailed = false
        val recapsFresh = saved.recapsOn?.let { today.toEpochDays() - it.toEpochDays() in 0 until RECAP_DAYS } == true
        val needsRecaps = needsComeBack || needsUsed
        if (needsRecaps && !recapsFresh) {
            val fetched = answering { request { source.recaps() } }
            if (fetched.isSuccess) {
                recaps = fetched.getOrThrow()
                saved = saved.copy(recaps = recaps, recapsOn = today)
            } else {
                recapsFailed = true
            }
        }
        recaps = recaps.mapValues { (_, songs) -> playable(songs) }

        if (!mixMade || mix == null) {
            if (chosen != null) {
                val radio = answering { request { source.artistRadio(chosen.id) } }
                val raw = radio.getOrNull().orEmpty()
                val fresh = raw.let(::playable)
                mix = buildMix(chosen, leaders, facts, fresh, today, offline = false)
                mixes = mixes + (chosen.id to mix)
                // The repository answers an empty list on a failed radio, so a non-empty answer is what settles the mix.
                if (radio.isSuccess && raw.isNotEmpty()) mixMade = true
            } else {
                val sections = home.getOrNull().orEmpty()
                if (home.isSuccess) {
                    val picks = quickPicks(sections)
                    leaderId =
                        picks
                            .firstOrNull()
                            ?.artists
                            ?.firstOrNull()
                            ?.id
                            .orEmpty()
                    mix =
                        picks.takeIf { it.isNotEmpty() }?.let {
                            YourMix(
                                leaderId.orEmpty(),
                                it,
                                it
                                    .filter { song ->
                                        facts.song(song) == null
                                    }.mapTo(LinkedHashSet()) { song -> song.id },
                            )
                        }
                    if (mix != null) mixes = mixes + (leaderId to mix)
                    mixMade = true
                }
            }
        }
        saved =
            saved.copy(
                leaderId = leaderId,
                mixes = mixes,
                made = if (mixMade) saved.made + MADE_MIX else saved.made - MADE_MIX,
            )

        val hidden = saved.hidden
        val visited = saved.visited
        val made = saved.made
        val nearLeader = chosen
        val alreadyBack =
            saved.today
                .firstOrNull { it.kind == PickKind.COME_BACK }
                ?.item
                ?.id

        var deeper: Parted<TodayPick?>? = null
        var near: Parted<TodayPick?>? = null
        var comeback: Parted<TodayPick?>? = null
        var used: Parted<List<SongItem>>? = null
        var web: Parted<Pair<WebStop, Sample?>?>? = null
        coroutineScope {
            val deeperDeferred =
                async {
                    if (madeKey(PickKind.GO_DEEPER) in made) null else goDeeperTask(facts, hidden, today)
                }
            val nearDeferred =
                async {
                    if (madeKey(PickKind.SOMEWHERE_NEAR) in made) null else somewhereNearTask(facts, leaders, nearLeader, hidden, today)
                }
            val comebackDeferred =
                async {
                    if (madeKey(PickKind.COME_BACK) in made) null else comeBackTask(facts, home, recaps, recapsFailed, hidden, now, today)
                }
            val usedDeferred =
                async {
                    if (MADE_USED in made) {
                        null
                    } else {
                        val except =
                            comebackDeferred
                                .await()
                                ?.value
                                ?.item
                                ?.id ?: alreadyBack
                        usedTask(facts, home, recaps, recapsFailed, now, today, except)
                    }
                }
            val webDeferred =
                async {
                    if (MADE_WEB in made) null else webTask(facts, visited)
                }
            deeper = deeperDeferred.await()
            near = nearDeferred.await()
            comeback = comebackDeferred.await()
            used = usedDeferred.await()
            web = webDeferred.await()
        }

        var todayPicks =
            saved.today.filterNot { pick ->
                when (pick.kind) {
                    PickKind.GO_DEEPER -> replaces(deeper)
                    PickKind.SOMEWHERE_NEAR -> replaces(near)
                    PickKind.COME_BACK -> replaces(comeback)
                }
            }
        deeper?.value?.let { todayPicks += it }
        near?.value?.let { todayPicks += it }
        comeback?.value?.let { todayPicks += it }
        todayPicks = todayPicks.distinctBy { it.kind }

        var madeNow = saved.made
        madeNow = deeper.settledNow(madeKey(PickKind.GO_DEEPER), madeNow)
        madeNow = near.settledNow(madeKey(PickKind.SOMEWHERE_NEAR), madeNow)
        madeNow = comeback.settledNow(madeKey(PickKind.COME_BACK), madeNow)
        if (used != null) {
            if (used.settled) madeNow += MADE_USED else madeNow -= MADE_USED
        }
        val usedPart = used
        saved =
            saved.copy(
                today = todayPicks,
                used = if (usedPart?.settled == true) usedPart.value else saved.used,
                made = madeNow,
            )
        if (web != null) {
            saved =
                if (web.settled) {
                    saved.copy(
                        web = web.value?.first,
                        sample = web.value?.second,
                        made = saved.made + MADE_WEB,
                    )
                } else {
                    saved
                }
        }

        val similar =
            buildMap {
                deeper?.similar?.let { putAll(it) }
                near?.similar?.let { putAll(it) }
                web?.similar?.let { putAll(it) }
            }

        saved = refreshReleases(saved, facts, similar, today)

        saved = filterSaved(saved.copy(day = today).copy(hidden = saved.hidden.prunedOn(today)))
        save(saved)
        publish(saved, loading = false)
    }

    /** A ran part replaces the saved pick only when it settled or found something; a failure leaves the pick alone. */
    private fun replaces(part: Parted<TodayPick?>?): Boolean = part != null && (part.settled || part.value != null)

    private fun Parted<*>?.settledNow(
        key: String,
        made: Set<String>,
    ): Set<String> =
        if (this == null) {
            made
        } else if (settled) {
            made + key
        } else {
            made - key
        }

    private suspend fun goDeeperTask(
        facts: ListeningFacts,
        hidden: List<NotToday>,
        today: LocalDate,
    ): Parted<TodayPick?> {
        val artists = deeperArtistsToday(facts, today)
        var failed = false
        val similar = LinkedHashMap<String, String>()
        val shelves =
            artists.mapNotNull { known ->
                val page =
                    pageOrNull(known.id) ?: run {
                        failed = true
                        null
                    } ?: return@mapNotNull null
                val shelf = page.toShelf(ArtistItem(known.id, known.name, known.thumbnail))
                shelf.similar.forEach { artist -> similar.putIfAbsent(artist.id, known.name) }
                shelf
            }
        val albums = albumsToFetch(shelves, hidden, today)
        val albumSongs = HashMap<String, List<SongItem>>()
        for (album in albums) {
            val songs = albumSongsOrNull(album.id)
            if (songs == null) failed = true else albumSongs[album.id] = songs
        }
        val pick = goDeeper(shelves, albumSongs, facts, hidden, today)
        return Parted(pick, pick != null || !failed, similar)
    }

    private suspend fun somewhereNearTask(
        facts: ListeningFacts,
        leaders: List<KnownArtist>,
        mixLeader: KnownArtist?,
        hidden: List<NotToday>,
        today: LocalDate,
    ): Parted<TodayPick?> {
        val favourite = nearFavourite(leaders, mixLeader, today) ?: return Parted(null, true)
        val page =
            pageOrNull(favourite.id) ?: return Parted(null, false)
        val shelf = page.toShelf(ArtistItem(favourite.id, favourite.name, favourite.thumbnail))
        val similar = shelf.similar.associate { it.id to favourite.name }
        var failed = false
        val strangers =
            shelf.similar.take(STRANGER_PAGES).mapNotNull { artist ->
                val strangerPage =
                    pageOrNull(artist.id) ?: run {
                        failed = true
                        null
                    } ?: return@mapNotNull null
                strangerPage.toShelf(artist)
            }
        val pick = somewhereNear(favourite, strangers, facts, hidden, today)
        return Parted(pick, pick != null || !failed, similar)
    }

    private suspend fun comeBackTask(
        facts: ListeningFacts,
        home: Result<List<HomeSection>>,
        recaps: Map<Int, List<SongItem>>,
        recapsFailed: Boolean,
        hidden: List<NotToday>,
        now: Long,
        today: LocalDate,
    ): Parted<TodayPick?> {
        val forgotten = if (home.isSuccess) forgottenSongs(home.getOrThrow()) else emptyList()
        val pick = comeBack(facts, recaps, forgotten, hidden, now, today)
        val failed = home.isFailure || recapsFailed
        return Parted(pick, pick != null || !failed)
    }

    private suspend fun usedTask(
        facts: ListeningFacts,
        home: Result<List<HomeSection>>,
        recaps: Map<Int, List<SongItem>>,
        recapsFailed: Boolean,
        now: Long,
        today: LocalDate,
        except: String?,
    ): Parted<List<SongItem>> {
        val forgotten = if (home.isSuccess) forgottenSongs(home.getOrThrow()) else emptyList()
        val songs = usedToPlay(facts, recaps, forgotten, now, today, except)
        val failed = home.isFailure || recapsFailed
        return Parted(songs, songs.isNotEmpty() || !failed)
    }

    private suspend fun webTask(
        facts: ListeningFacts,
        visited: List<String>,
    ): Parted<Pair<WebStop, Sample?>?> {
        val start = webStart(facts) ?: return Parted(null, true)
        val centre = ArtistItem(start.id, start.name, start.thumbnail)
        val page = pageOrNull(centre.id) ?: return Parted(null, false)
        val shelf = page.toShelf(centre)
        val web = webStop(centre, shelf.similar, facts, visited)
        val sample = sampleFor(shelf.songs, facts)
        return Parted(web to sample, true, shelf.similar.associate { it.id to start.name })
    }

    private suspend fun sampleFor(
        songs: List<SongItem>,
        facts: ListeningFacts,
    ): Sample? {
        val base = sampleOf(songs, facts, SAMPLE_SECONDS) ?: return null
        if (base.song.duration != null) return base
        // Popular lists may carry no length: ask for the chosen song's details first. SongItem.duration is seconds.
        val detailed = answering { request { source.songDetails(base.song.id) } }.getOrNull() ?: return base
        if (!songAllowed(detailed)) return null
        return sampleOf(songs.map { if (it.id == detailed.id) detailed else it }, facts, SAMPLE_SECONDS)
    }

    private suspend fun refreshReleases(
        saved: SavedPicks,
        facts: ListeningFacts,
        similar: Map<String, String>,
        today: LocalDate,
    ): SavedPicks {
        var store = readStore()
        var settled = MADE_RELEASES in saved.made
        var changed = false
        if (!settled) {
            val list = answering { request { source.newReleases() } }
            if (list.isSuccess) {
                store = store.withYouTubeList(list.getOrThrow().filter(::albumAllowed), today)
                settled = true
                changed = true
                saveStore(store)
            }
        }
        val similarNow = LinkedHashMap(similar)
        for (artist in artistsToCheck(facts, store, today)) {
            val page = pageOrNull(artist.id) ?: continue
            val shelf = page.toShelf(ArtistItem(artist.id, artist.name, artist.thumbnail))
            shelf.similar.forEach { neighbour -> similarNow.putIfAbsent(neighbour.id, artist.name) }
            store = store.withArtistPage(artist.id, shelf.albums, today)
            changed = true
            saveStore(store)
        }
        // Nothing new was read, so the saved news (with the reasons that were true when it was made) still stands.
        if (!changed && saved.releases.isNotEmpty()) return saved
        val releases =
            newThisWeek(store, facts, similarNow, today)
                .filter { albumAllowed(it.album) && releaseReasonAllowed(it) }
        return saved.copy(releases = releases, made = if (settled) saved.made + MADE_RELEASES else saved.made - MADE_RELEASES)
    }

    /** Downloaded songs must stay playable without YouTube; the rest of today waits for the connection. */
    private fun offlineView(
        saved: SavedPicks,
        facts: ListeningFacts,
        today: LocalDate,
    ): HomePicksState {
        val leaders = saved.leaders
        val leaderId = saved.leaderId?.takeIf { id -> leaders.any { it.id == id } } ?: leaderOfTheDay(leaders, today)?.id
        val leader = leaderId?.let { id -> leaders.firstOrNull { it.id == id } }
        val kept = saved.mixOf(leaderId)?.let { mix -> mix.copy(songs = mix.songs.filter { downloadedSong(it, facts) }) }
        val mix =
            when {
                kept != null && kept.songs.isNotEmpty() -> kept
                leader != null -> buildMix(leader, leaders, facts, emptyList(), today, offline = true)
                else -> kept
            }
        val picks = saved.today.filter { downloadedPick(it.item, facts) }
        val used = saved.used.filter { downloadedSong(it, facts) }
        return HomePicksState(
            day = saved.day,
            leaders = leaders,
            mix = mix,
            today = picks,
            used = used,
            releases = emptyList(),
            web = null,
            sample = null,
            loading = false,
        )
    }

    private fun downloadedPick(
        item: YTItem,
        facts: ListeningFacts,
    ): Boolean =
        when (item) {
            is SongItem -> downloadedSong(item, facts)
            is AlbumItem -> item.isDownloaded
            else -> false
        }

    private fun downloadedSong(
        song: SongItem,
        facts: ListeningFacts,
    ): Boolean = song.downloadedAt != null || facts.song(song)?.downloaded == true

    private suspend fun pageOrNull(id: String): ArtistPageResult? {
        if (id.isBlank()) return null
        return answering { page(id) }.getOrNull()
    }

    private suspend fun page(id: String): ArtistPageResult {
        pageCache[id]?.let { return filterPage(it) }
        val lock = synchronized(pageLocks) { pageLocks.getOrPut(id) { Mutex() } }
        return lock.withLock {
            val raw = pageCache[id] ?: request { source.artist(id) }.also { pageCache[id] = it }
            filterPage(raw)
        }
    }

    private suspend fun albumSongsOrNull(id: String): List<SongItem>? =
        answering { request { source.album(id) } }.getOrNull()?.filter(::songAllowed)

    private suspend fun <T> answering(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private suspend fun <T> request(block: suspend () -> T): T = requests.withPermit { block() }

    private fun filterPage(page: ArtistPageResult): ArtistPageResult =
        page.copy(
            sections =
                page.sections
                    .mapValues { (title, items) ->
                        if (title == "header") items else items.filter(::itemAllowed)
                    }.filterValues { it.isNotEmpty() },
        )

    private fun playable(songs: List<SongItem>): List<SongItem> =
        BlockedContent.filterPlayableSongs(songs).filterNot { it.isPodcastOrEpisode() }

    private fun songAllowed(song: SongItem): Boolean = !song.isPodcastOrEpisode() && playable(listOf(song)).isNotEmpty()

    private fun albumAllowed(album: AlbumItem): Boolean =
        album.id.isNotBlank() &&
            BlockedContent.filterItems(listOf(album)).isNotEmpty() &&
            album.artists.none { isBlockedArtist(it.name, it.id) }

    private fun itemAllowed(item: YTItem): Boolean =
        when (item) {
            is SongItem -> songAllowed(item)
            is AlbumItem -> albumAllowed(item)
            is ArtistItem -> item.id.isNotBlank() && !isBlockedArtist(item.title, item.id)
            else -> BlockedContent.filterItems(listOf(item)).isNotEmpty()
        }

    private fun isBlockedArtist(
        name: String,
        id: String?,
    ): Boolean {
        val snapshot = BlockedContent.snapshot()
        return snapshot.isArtistBlocked(ArtistTiny(id?.takeIf { it.isNotBlank() }, name)) ||
            snapshot.isArtistBlocked(ArtistTiny(null, name))
    }

    private fun isBlockedArtistId(id: String): Boolean = id.isNotBlank() && BlockedContent.snapshot().isArtistBlocked(ArtistTiny(id, ""))

    private fun releaseReasonAllowed(release: NewRelease): Boolean =
        when (release.reason) {
            ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY -> !isBlockedArtist(release.artist.orEmpty(), null)
            ReleaseReason.ON_YOUTUBE_MUSIC -> true
            else -> !isBlockedArtist(release.artist.orEmpty(), release.artistId)
        }

    private fun pickAllowed(pick: TodayPick): Boolean {
        if (pick.item.id.isBlank() || !itemAllowed(pick.item)) return false
        return when (val reason = pick.reason) {
            is PickReason.FewSongs -> {
                !isBlockedArtist(reason.artist, null)
            }

            is PickReason.FansAlsoLike -> {
                !isBlockedArtist(reason.favourite, reason.favouriteId) && !isBlockedArtist(reason.artist, null)
            }

            else -> {
                true
            }
        }
    }

    /** Blocked content goes the moment saved picks are read, then that place is asked for again. */
    private fun filterSaved(saved: SavedPicks): SavedPicks {
        val leaders = saved.leaders.filterNot { isBlockedArtist(it.name, it.id) }
        val leaderIds = leaders.mapTo(HashSet()) { it.id }
        val quickPickMix = leaders.isEmpty()
        val mixes =
            saved.mixes
                .mapNotNull { (id, mix) ->
                    if (isBlockedArtistId(id) || (!quickPickMix && id !in leaderIds)) {
                        null
                    } else {
                        val songs = playable(mix.songs)
                        if (songs.isEmpty()) null else id to mix.copy(songs = songs)
                    }
                }.toMap()
        val leaderId = saved.leaderId?.takeIf { it in mixes } ?: mixes.keys.firstOrNull()
        val keptToday = saved.today.filter(::pickAllowed).distinctBy { it.kind }
        val droppedKinds = saved.today.filterNot { it in keptToday }.mapTo(HashSet()) { it.kind }
        var made = saved.made
        droppedKinds.forEach { made = made - madeKey(it) }
        if (saved.mixOf(saved.leaderId) != null && leaderId == null) made = made - MADE_MIX
        val web =
            saved.web?.let { stop ->
                if (isBlockedArtist(stop.centre.title, stop.centre.id)) {
                    null
                } else {
                    val around = stop.around.filter { itemAllowed(it) }.filterIsInstance<ArtistItem>()
                    stop.copy(around = around)
                }
            }
        if (saved.web != null && web == null) made = made - MADE_WEB
        val sample = saved.sample?.takeIf { songAllowed(it.song) }
        val released = saved.releases.filter { albumAllowed(it.album) && releaseReasonAllowed(it) }
        return saved.copy(
            leaders = leaders,
            leaderId = leaderId,
            mixes = mixes,
            today = keptToday,
            used = playable(saved.used),
            releases = released,
            web = web,
            sample = sample,
            made = made,
        )
    }

    private fun publish(
        saved: SavedPicks,
        loading: Boolean,
    ) {
        _state.value =
            HomePicksState(
                day = saved.day,
                leaders = saved.leaders,
                mix = saved.mixOf(saved.leaderId),
                today = PickKind.entries.mapNotNull { kind -> saved.today.firstOrNull { it.kind == kind } },
                used = saved.used,
                releases = saved.releases,
                web = saved.web,
                sample = saved.sample,
                loading = loading,
            )
    }

    private fun readSaved(): SavedPicks? =
        settings.metroloopHomePicksJson
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { homePicksJson.decodeFromString<SavedPicks>(it) }.getOrNull() }

    private fun save(saved: SavedPicks) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        settings.metroloopHomePicksJson = homePicksJson.encodeToString(saved)
    }

    private fun readStore(): ReleaseStore =
        settings.metroloopHomeReleasesJson
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { releaseStoreJson.decodeFromString<ReleaseStore>(it) }.getOrNull() }
            ?: ReleaseStore()

    private fun saveStore(store: ReleaseStore) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        settings.metroloopHomeReleasesJson = releaseStoreJson.encodeToString(store)
    }

    private fun clearSavedText() {
        settings.metroloopHomePicksJson = ""
        settings.metroloopHomeReleasesJson = ""
    }

    private fun localDay(): LocalDate = Instant.fromEpochMilliseconds(clock.now().toEpochMilliseconds()).toLocalDateTime(zone()).date

    /** The language the picks belong to, from the app's own resolved content language; never a guessed default. */
    private fun contentLanguage(): String {
        val resolved = settings.lastResolvedContentLanguage
        if (resolved.isNotBlank()) return resolved
        val configured = settings.contentLanguage
        return if (configured.isBlank() || configured.equals(GlobalYouTube.SYSTEM, ignoreCase = true)) "" else configured
    }
}

/** Quick picks from YouTube Music's own list, blocked content already gone. */
private fun quickPicks(sections: List<HomeSection>): List<SongItem> {
    val excluded = sections.heardInShortsItemIds()
    val songs =
        sections
            .filter(HomeSection::isQuickPicksSection)
            .flatMap { section -> section.items.filterIsInstance<SongItem>() }
            .filterNot { it.id in excluded }
    return BlockedContent.filterPlayableSongs(songs).filterNot { it.isPodcastOrEpisode() }
}

/** YouTube Music's "Forgotten favourites" shelf, when the page happens to carry it. */
private fun forgottenSongs(sections: List<HomeSection>): List<SongItem> {
    val songs =
        sections
            .filter { it.browseId?.startsWith("FEmusic_forgotten_favorites") == true }
            .flatMap { section -> section.items.filterIsInstance<SongItem>() }
    return BlockedContent
        .filterPlayableSongs(songs)
        .filterNot { it.isPodcastOrEpisode() }
        .distinctBy { it.id }
}
