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
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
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
import kotlinx.coroutines.withContext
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

/** A failed request, or an empty radio, is asked again after half an hour, not on every refresh. */
private const val RETRY_MS = 30L * 60_000L

/** The release store is written every this many artist pages, and at the end. */
private const val STORE_PAGES_PER_WRITE = 5

private const val MADE_LEADERS = "leaders"
private const val MADE_USED = "used"
private const val MADE_WEB = "web"
private const val MADE_RELEASES = "releases"

private const val EPOCH_MIX = "mix"
private const val EPOCH_WEB = "web"

private fun madeKey(kind: PickKind): String = "today:${kind.name}"

private fun epochKey(kind: PickKind): String = "today:${kind.name}"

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
 * The saved day. [made] names the parts already answered today, so a refresh never asks again; [mixSettled] names the
 * leaders whose mix has its fresh songs; [recaps] and [hidden] outlive the day.
 */
@Serializable
internal data class SavedPicks(
    val day: LocalDate,
    val account: String,
    val language: String,
    val leaders: List<KnownArtist> = emptyList(),
    val leaderId: String? = null,
    val mixes: Map<String, YourMix> = emptyMap(),
    val mixSettled: Set<String> = emptySet(),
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

private class SampleAnswer(
    val sample: Sample?,
    val settled: Boolean,
)

/** What an answer was asked for. Nothing is committed when any of these has changed meanwhile. */
private data class Ask(
    val account: String,
    val language: String,
    val day: LocalDate,
)

private data class CacheKey(
    val account: String,
    val language: String,
    val day: LocalDate,
)

private class RadioAnswer(
    val songs: List<SongItem>,
    val good: Boolean,
)

/**
 * Fetches the picks of the local day, saves them, and answers the test page. [clock] and [zone] are passed in, so days
 * are the phone's own; [dispatcher] keeps the rules, JSON and database work off the caller's thread.
 */
class HomePicks(
    private val source: HomePicksSource,
    private val clock: Clock,
    private val zone: () -> TimeZone,
    private val scope: CoroutineScope,
    private val settings: Settings = Settings.shared,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    private val _state = MutableStateFlow(HomePicksState())
    val state: StateFlow<HomePicksState> = _state.asStateFlow()

    /** Short: read a saved record, change one part, write it and publish. Never held over a request. */
    private val stateLock = Mutex()

    /** One full refresh at a time; taps never wait for it. */
    private val refreshLock = Mutex()

    private val requests = Semaphore(MAX_REQUESTS)

    /** Everything below is in-memory and protected by [memory], never held over a request. */
    private val memory = Any()
    private val pageLocks = HashMap<String, Mutex>()
    private val pageCache = HashMap<String, ArtistPageResult>()

    /** One radio request at a time per leader: a tap waits for preparation's answer instead of asking again. */
    private val radioCalls = HashMap<String, CompletableDeferred<RadioAnswer>>()
    private var cacheKey: CacheKey? = null
    private val epochs = HashMap<String, Int>()
    private val failedAt = HashMap<String, Long>()
    private var refreshing = false
    private var quiet = false

    init {
        // A blocked artist must leave the picks at once, also while a refresh is running and the page stays open.
        scope.launch(dispatcher) {
            BlockedContent.version.collect { version ->
                if (version == 0) return@collect
                stateLock.withLock {
                    val saved = readSaved() ?: return@withLock
                    val filtered = filterSaved(saved, facts = null)
                    if (filtered != saved) savePublished(filtered)
                }
            }
        }
    }

    /** Saved picks show at once, then are brought up to date. Only one refresh runs at a time. */
    suspend fun refresh() {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) {
            _state.value = HomePicksState()
            return
        }
        withContext(dispatcher) {
            refreshLock.withLock { doRefresh() }
        }
    }

    /** Another leader; that leader's mix stays the same all day, and is asked for again when its radio failed. */
    suspend fun lead(artistId: String) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        withContext(dispatcher) {
            val record = currentRecord() ?: return@withContext
            if (record.day.toEpochDays() < localDay().toEpochDays()) return@withContext
            if (record.leaders.none { it.id == artistId }) return@withContext
            val ask = askFor(record)
            val epoch = bumpEpoch(EPOCH_MIX)
            val started =
                commit { current ->
                    if (!askMatches(current, ask)) return@commit null
                    if (current.leaders.none { it.id == artistId }) return@commit null
                    current.copy(leaderId = artistId)
                } ?: return@withContext
            if (artistId in started.mixSettled) return@withContext

            val facts = answering { source.facts(clock.now().toEpochMilliseconds()) }.getOrNull() ?: return@withContext
            val leader = started.leaders.first { it.id == artistId }
            if (!source.online()) {
                val mix = buildMix(leader, started.leaders, facts, emptyList(), ask.day, offline = true)
                commitMix(ask, epoch, artistId, mix, settled = false)
                return@withContext
            }
            val now = clock.now().toEpochMilliseconds()
            val radio = radioFor(artistId, now)
            val mix = buildMix(leader, started.leaders, facts, radio.songs, ask.day, offline = false)
            commitMix(ask, epoch, artistId, mix, radio.good)
        }
    }

    /** Puts today's pick of [kind] away for thirty days and asks for the next one of the same kind at once. */
    suspend fun notToday(kind: PickKind) {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
        withContext(dispatcher) {
            val epoch = bumpEpoch(epochKey(kind))
            val hidden =
                commit { current ->
                    val pick = current.today.firstOrNull { it.kind == kind } ?: return@commit null
                    current.copy(
                        hidden = (current.hidden + NotToday(pick.item.id, current.day)).prunedOn(current.day),
                        today = current.today.filterNot { it == pick },
                        made = current.made - madeKey(kind),
                    )
                } ?: return@withContext
            val ask = askFor(hidden)
            val facts = answering { source.facts(clock.now().toEpochMilliseconds()) }.getOrNull() ?: return@withContext
            makeTodayPart(kind, facts, ask, epoch, hidden.hidden, clock.now().toEpochMilliseconds())
        }
    }

    /**
     * Moves the web to [artist]; the artists visited in this session come last. If [artist]'s page has no usable
     * similar artists, the current web is kept and [WebMoveResult.NO_SIMILAR] is returned so the caller can open the
     * artist's page instead.
     */
    suspend fun goTo(artist: ArtistItem): WebMoveResult {
        if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return WebMoveResult.FAILED
        return withContext(dispatcher) {
            val record = currentRecord() ?: return@withContext WebMoveResult.FAILED
            if (record.day.toEpochDays() < localDay().toEpochDays()) return@withContext WebMoveResult.FAILED
            val ask = askFor(record)
            val epoch = bumpEpoch(EPOCH_WEB)
            val facts =
                answering { source.facts(clock.now().toEpochMilliseconds()) }.getOrNull()
                    ?: return@withContext WebMoveResult.FAILED
            val now = clock.now().toEpochMilliseconds()
            val page = pageOrNull(artist.id, ask, now) ?: return@withContext WebMoveResult.FAILED
            val shelf = page.toShelf(artist)
            val visited = if (record.web?.centre?.id == artist.id) record.visited else record.visited + artist.id
            val web = webStop(artist, shelf.similar, facts, visited)
            if (web.around.isEmpty()) return@withContext WebMoveResult.NO_SIMILAR
            val sample = sampleFor(shelf.songs, facts, now)
            commitWeb(ask, epoch, web, sample.sample, sample.settled, visited, shelf.similar.associate { it.id to artist.title })
            WebMoveResult.MOVED
        }
    }

    private suspend fun doRefresh() {
        val now = clock.now().toEpochMilliseconds()
        val today = localDay()
        val live = Ask(source.account(), contentLanguage(settings), today)
        ensurePageCache(live)
        setRefreshing(true)
        setQuiet(false)
        try {
            var previous: SavedPicks? = null
            var record: SavedPicks? = null
            stateLock.withLock {
                var saved = readSaved()
                if (saved != null && (saved.account != live.account || saved.language != live.language)) {
                    saved = null
                    clearSavedText()
                    resetMemory()
                }
                if (saved == null || saved.day.toEpochDays() < today.toEpochDays()) {
                    val shown = saved?.let { filterSaved(it, facts = null) }
                    previous = shown
                    if (shown != null) publish(shown, loading = true) else _state.value = HomePicksState(loading = true)
                    val created =
                        SavedPicks(
                            day = today,
                            account = live.account,
                            language = live.language,
                            hidden = shown?.hidden?.prunedOn(today).orEmpty(),
                            recaps = shown?.recaps.orEmpty(),
                            recapsOn = shown?.recapsOn,
                        )
                    save(created)
                    record = created
                } else {
                    saved = filterSaved(saved, facts = null)
                    save(saved)
                    publish(saved, loading = true)
                    record = saved
                }
            }
            val start = record ?: return
            // A local day that moved back keeps the saved set; the missing parts are still retried on that day.
            val ask = Ask(start.account, start.language, start.day)

            val facts =
                answering { source.facts(now) }.getOrElse {
                    stateLock.withLock { publish(previous ?: start, loading = false) }
                    return
                }
            commitLeaders(facts, ask)
            fillSavedThumbnails(facts, ask)
            setInitialLeader(ask)

            if (!source.online()) {
                stateLock.withLock {
                    val current = readSaved()
                    if (current != null && askRecordMatches(current, ask)) {
                        _state.value = offlineView(current, facts, current.day)
                    }
                }
                return
            }

            val needed = stateLock.withLock { readSaved() } ?: return
            val needsComeBack = madeKey(PickKind.COME_BACK) !in needed.made
            val needsUsed = MADE_USED !in needed.made
            val emptyLeaders = needed.leaders.isEmpty()
            val chosen = chosenLeader(needed)
            val needsMix = if (chosen == null) "" !in needed.mixSettled else chosen.id !in needed.mixSettled
            val needsHome = needsComeBack || needsUsed || (emptyLeaders && needsMix)

            var home: Result<List<HomeSection>> = Result.success(emptyList())
            if (needsHome) home = homeSections(now)
            var recaps = needed.recaps.mapValues { (_, songs) -> playable(songs) }
            var recapsFailed = false
            // An empty answer is asked again the next day: an empty week would hide recaps that arrive late.
            val recapsFresh =
                needed.recaps.isNotEmpty() &&
                    needed.recapsOn?.let { today.toEpochDays() - it.toEpochDays() in 0 until RECAP_DAYS } == true
            if ((needsComeBack || needsUsed) && !recapsFresh) {
                val fetched = recaps(now)
                if (fetched.isSuccess) {
                    recaps = fetched.getOrThrow().mapValues { (_, songs) -> playable(songs) }
                    commitRecaps(recaps, ask)
                    recapsFailed = false
                } else {
                    recapsFailed = true
                }
            }

            val mixEpoch = epoch(EPOCH_MIX)
            val webEpoch = epoch(EPOCH_WEB)
            val kindEpochs = PickKind.entries.associateWith { epoch(epochKey(it)) }
            val hidden = needed.hidden
            val visited = needed.visited
            val currentLeaders = needed.leaders
            val mixLeader = chosen
            val comeBackMade = madeKey(PickKind.COME_BACK) in needed.made

            coroutineScope {
                launch {
                    if (needsMix) makeMixPart(facts, ask, mixEpoch, mixLeader, currentLeaders, home, now)
                }
                launch {
                    if (madeKey(PickKind.GO_DEEPER) !in needed.made) {
                        makeTodayPart(PickKind.GO_DEEPER, facts, ask, kindEpochs.getValue(PickKind.GO_DEEPER), hidden, now)
                    }
                }
                launch {
                    if (madeKey(PickKind.SOMEWHERE_NEAR) !in needed.made) {
                        makeTodayPart(PickKind.SOMEWHERE_NEAR, facts, ask, kindEpochs.getValue(PickKind.SOMEWHERE_NEAR), hidden, now)
                    }
                }
                val comebackJob =
                    async {
                        if (!comeBackMade) {
                            makeComeBackPart(facts, home, recaps, recapsFailed, hidden, ask, kindEpochs.getValue(PickKind.COME_BACK), now)
                        }
                    }
                launch {
                    if (MADE_USED !in needed.made) {
                        comebackJob.await()
                        makeUsedPart(facts, home, recaps, recapsFailed, ask, now)
                    }
                }
                launch {
                    if (MADE_WEB !in needed.made) makeWebPart(facts, ask, webEpoch, visited, now)
                }
            }

            publishKnownReleases(facts, ask)
            setQuiet(true)
            stateLock.withLock { readSaved()?.let { publish(filterSaved(it, facts = null), loading = false) } }

            // The page is complete and no longer loading: preparation and the check go on quietly, together.
            coroutineScope {
                launch { prepareOtherMixes(facts, ask, now) }
                launch { refreshReleases(facts, ask, now) }
            }
        } finally {
            setRefreshing(false)
            setQuiet(false)
        }
    }

    /** Sets the leader of the day before its mix is made, so the mix commit recognises the leader it asked for. */
    private suspend fun setInitialLeader(ask: Ask) {
        commit { current ->
            if (!askMatches(current, ask)) return@commit null
            if (current.leaderId != null && current.leaders.any { it.id == current.leaderId }) return@commit null
            val chosen = chosenLeader(current) ?: return@commit null
            current.copy(leaderId = chosen.id)
        }
    }

    private fun chosenLeader(saved: SavedPicks): KnownArtist? =
        saved.leaderId?.let { id -> saved.leaders.firstOrNull { it.id == id } } ?: leaderOfTheDay(saved.leaders, saved.day)

    // ---- The parts. Each one asks outside the lock and commits only its own answer, to the current saved day. ----

    private suspend fun commitLeaders(
        facts: ListeningFacts,
        ask: Ask,
    ) {
        commit { current ->
            if (!askMatches(current, ask) || MADE_LEADERS in current.made) return@commit null
            current.copy(leaders = mixLeaders(facts), made = current.made + MADE_LEADERS)
        }
    }

    /** Fills missing thumbnails on today's saved leaders and web from [facts] without any network call. */
    private suspend fun fillSavedThumbnails(
        facts: ListeningFacts,
        ask: Ask,
    ) {
        commit { current ->
            if (!askMatches(current, ask)) return@commit null
            val patched = current.withFilledThumbnails(facts)
            if (patched == current) null else patched
        }
    }

    /**
     * Builds every other leader's mix once, one leader at a time, after the rest of the day is done: the chosen leader
     * skips nothing, and a leader whose radio failed stays for [lead] to try again.
     */
    private suspend fun prepareOtherMixes(
        facts: ListeningFacts,
        ask: Ask,
        now: Long,
    ) {
        val tried = HashSet<String>()
        while (true) {
            if (settings.metroLoopHomeStyle == HomeStyle.METROLIST) return
            val current = currentRecord() ?: return
            if (!askMatches(current, ask)) return
            val leader =
                current.leaders.firstOrNull {
                    it.id != current.leaderId && it.id !in current.mixSettled && it.id !in tried
                } ?: return
            tried += leader.id
            val radio = radioFor(leader.id, now)
            val mix = buildMix(leader, current.leaders, facts, radio.songs, ask.day, offline = false)
            commitPreparedMix(ask, leader.id, mix, radio.good)
        }
    }

    private suspend fun makeMixPart(
        facts: ListeningFacts,
        ask: Ask,
        epoch: Int,
        leader: KnownArtist?,
        leaders: List<KnownArtist>,
        home: Result<List<HomeSection>>,
        now: Long,
    ) {
        if (leader == null) {
            if (home.isFailure) return
            val picks = quickPicks(home.getOrNull().orEmpty())
            val leaderId =
                picks
                    .firstOrNull()
                    ?.artists
                    ?.firstOrNull()
                    ?.id
                    .orEmpty()
            val mix =
                picks.takeIf { it.isNotEmpty() }?.let {
                    YourMix(leaderId, it, it.filter { song -> facts.song(song) == null }.mapTo(LinkedHashSet()) { song -> song.id })
                }
            commitMix(ask, epoch, leaderId, mix, settled = true, requireLeader = false)
            return
        }
        val radio = radioFor(leader.id, now)
        val mix = buildMix(leader, leaders, facts, radio.songs, ask.day, offline = false)
        commitMix(ask, epoch, leader.id, mix, radio.good)
    }

    private suspend fun commitMix(
        ask: Ask,
        epoch: Int,
        leaderId: String,
        mix: YourMix?,
        settled: Boolean,
        requireLeader: Boolean = true,
    ) {
        commit { current ->
            if (!askMatches(current, ask) || epoch != epoch(EPOCH_MIX)) return@commit null
            if (requireLeader && current.leaderId != leaderId) return@commit null
            if (leaderId in current.mixSettled) return@commit null
            val mixes = if (mix == null) current.mixes else current.mixes + (leaderId to mix)
            val mixSettled = if (settled) current.mixSettled + leaderId else current.mixSettled
            current.copy(
                leaderId = if (requireLeader) current.leaderId else leaderId,
                mixes = mixes,
                mixSettled = mixSettled,
            )
        }
    }

    private suspend fun commitPreparedMix(
        ask: Ask,
        leaderId: String,
        mix: YourMix?,
        settled: Boolean,
    ) {
        commit { current ->
            if (!askMatches(current, ask)) return@commit null
            if (current.leaders.none { it.id == leaderId }) return@commit null
            if (leaderId in current.mixSettled) return@commit null
            val mixes = if (mix == null) current.mixes else current.mixes + (leaderId to mix)
            val mixSettled = if (settled) current.mixSettled + leaderId else current.mixSettled
            current.copy(mixes = mixes, mixSettled = mixSettled)
        }
    }

    private suspend fun makeTodayPart(
        kind: PickKind,
        facts: ListeningFacts,
        ask: Ask,
        epoch: Int,
        hidden: List<NotToday>,
        now: Long,
    ) {
        if (kind == PickKind.COME_BACK) {
            val home = homeSections(now)
            val current = currentRecord() ?: return
            var recaps = current.recaps.mapValues { (_, songs) -> playable(songs) }
            var recapsFailed = false
            val fresh =
                current.recaps.isNotEmpty() &&
                    current.recapsOn?.let { ask.day.toEpochDays() - it.toEpochDays() in 0 until RECAP_DAYS } == true
            if (!fresh) {
                val fetched = recaps(now)
                if (fetched.isSuccess) {
                    recaps = fetched.getOrThrow().mapValues { (_, songs) -> playable(songs) }
                    commitRecaps(recaps, ask)
                } else {
                    recapsFailed = true
                }
            }
            makeComeBackPart(facts, home, recaps, recapsFailed, hidden, ask, epoch, now)
            return
        }
        val similar = LinkedHashMap<String, String>()
        val part =
            when (kind) {
                PickKind.GO_DEEPER -> {
                    goDeeperTask(facts, ask, hidden, ask.day, now, similar)
                }

                PickKind.SOMEWHERE_NEAR -> {
                    val current = currentRecord()
                    somewhereNearTask(facts, current?.leaders.orEmpty(), current?.let(::chosenLeader), ask, hidden, ask.day, now, similar)
                }

                PickKind.COME_BACK -> {
                    return
                }
            }
        rememberSimilar(part.similar)
        commitToday(kind, ask, epoch, part)
    }

    private suspend fun makeComeBackPart(
        facts: ListeningFacts,
        home: Result<List<HomeSection>>,
        recaps: Map<Int, List<SongItem>>,
        recapsFailed: Boolean,
        hidden: List<NotToday>,
        ask: Ask,
        epoch: Int,
        now: Long,
    ) {
        val forgotten = if (home.isSuccess) forgottenSongs(home.getOrThrow()) else emptyList()
        val pick = comeBack(facts, recaps, forgotten, hidden, now, ask.day)
        val failed = home.isFailure || recapsFailed
        commitToday(PickKind.COME_BACK, ask, epoch, Parted(pick, pick != null || !failed))
    }

    private suspend fun commitToday(
        kind: PickKind,
        ask: Ask,
        epoch: Int,
        part: Parted<TodayPick?>,
    ) {
        if (!part.settled && part.value == null) return
        commit { current ->
            if (!askMatches(current, ask) || epoch != epoch(epochKey(kind))) return@commit null
            if (madeKey(kind) in current.made) return@commit null
            val pick = part.value
            if (pick != null && current.hidden.hides(pick.item.id, current.day)) return@commit null
            val made = if (part.settled || pick != null) current.made + madeKey(kind) else current.made
            val today = current.today.filterNot { it.kind == kind } + listOfNotNull(pick)
            current.copy(today = today, made = made)
        }
    }

    private suspend fun makeUsedPart(
        facts: ListeningFacts,
        home: Result<List<HomeSection>>,
        recaps: Map<Int, List<SongItem>>,
        recapsFailed: Boolean,
        ask: Ask,
        now: Long,
    ) {
        val forgotten = if (home.isSuccess) forgottenSongs(home.getOrThrow()) else emptyList()
        val backId =
            currentRecord()
                ?.today
                ?.firstOrNull { it.kind == PickKind.COME_BACK }
                ?.item
                ?.id
        val songs = usedToPlay(facts, recaps, forgotten, now, ask.day, except = backId)
        val failed = home.isFailure || recapsFailed
        val settled = songs.isNotEmpty() || !failed
        if (songs.isEmpty() && !settled) return
        commit { current ->
            if (!askMatches(current, ask) || MADE_USED in current.made) return@commit null
            current.copy(used = songs, made = if (settled) current.made + MADE_USED else current.made)
        }
    }

    private suspend fun makeWebPart(
        facts: ListeningFacts,
        ask: Ask,
        epoch: Int,
        visited: List<String>,
        now: Long,
    ) {
        val candidates = webStartCandidates(facts)
        if (candidates.isEmpty()) {
            commitWeb(ask, epoch, null, null, settled = true, visited = visited, similar = emptyMap())
            return
        }
        var anyPageFailed = false
        for (start in candidates) {
            val centre = ArtistItem(start.id, start.name, start.thumbnail)
            val page = pageOrNull(centre.id, ask, now)
            if (page == null) {
                anyPageFailed = true
                continue
            }
            val shelf = page.toShelf(centre)
            val web = webStop(centre, shelf.similar, facts, visited)
            if (web.around.isEmpty()) continue
            val sample = sampleFor(shelf.songs, facts, now)
            commitWeb(ask, epoch, web, sample.sample, sample.settled, visited, shelf.similar.associate { it.id to start.name })
            return
        }
        if (!anyPageFailed) {
            commitWeb(ask, epoch, null, null, settled = true, visited = visited, similar = emptyMap())
        }
    }

    private suspend fun commitWeb(
        ask: Ask,
        epoch: Int,
        web: WebStop?,
        sample: Sample?,
        settled: Boolean,
        visited: List<String>,
        similar: Map<String, String>,
    ) {
        commit { current ->
            if (!askMatches(current, ask) || epoch != epoch(EPOCH_WEB)) return@commit null
            current.copy(
                web = web,
                sample = sample,
                visited = visited,
                made = if (settled) current.made + MADE_WEB else current.made - MADE_WEB,
            )
        }
        // The similar map is only used for this refresh's release reasons.
        rememberSimilar(similar)
    }

    /** Releases the store already knows, so the page can show them without waiting for today's check. */
    private suspend fun publishKnownReleases(
        facts: ListeningFacts,
        ask: Ask,
    ) {
        val releases = knownReleases(releaseStoreFor(ask), facts, ask)
        commit { record ->
            if (!askMatches(record, ask)) return@commit null
            record.copy(releases = releases)
        }
    }

    private suspend fun knownReleases(
        store: ReleaseStore,
        facts: ListeningFacts,
        ask: Ask,
    ): List<NewRelease> {
        val leaders = currentRecord()?.leaders.orEmpty()
        return newThisWeek(store, facts, similarForReleases(), ask.day)
            .filter { albumAllowed(it.album) && releaseReasonAllowed(it, facts, leaders) }
    }

    private suspend fun refreshReleases(
        facts: ListeningFacts,
        ask: Ask,
        now: Long,
    ) {
        var store = releaseStoreFor(ask)
        val current = currentRecord() ?: return
        var settled = MADE_RELEASES in current.made
        if (!settled && !cooling(KEY_RELEASES, now)) {
            val list = answering { source.newReleases() }
            if (list.isSuccess) {
                store = store.withYouTubeList(list.getOrThrow().filter(::albumAllowed), ask.day)
                settled = true
                clearFailure(KEY_RELEASES)
            } else {
                recordFailure(KEY_RELEASES, now)
            }
        }
        var pages = 0
        for (artist in artistsToCheck(facts, store, ask.day)) {
            val page = pageOrNull(artist.id, ask, now) ?: continue
            val shelf = page.toShelf(ArtistItem(artist.id, artist.name, artist.thumbnail))
            store = store.withArtistPage(artist.id, shelf.albums, ask.day)
            pages++
            if (pages % STORE_PAGES_PER_WRITE == 0) saveStoreFor(store, ask)
        }
        saveStoreFor(store, ask)
        val releases = knownReleases(store, facts, ask)
        commit { record ->
            if (!askMatches(record, ask)) return@commit null
            record.copy(
                releases = releases,
                made = if (settled) record.made + MADE_RELEASES else record.made - MADE_RELEASES,
            )
        }
    }

    // ---- Pieces shared by the parts ----

    private suspend fun goDeeperTask(
        facts: ListeningFacts,
        ask: Ask,
        hidden: List<NotToday>,
        today: LocalDate,
        now: Long,
        similar: MutableMap<String, String>,
    ): Parted<TodayPick?> {
        val artists = deeperArtistsToday(facts, today)
        var failed = false
        ensurePageCache(ask)
        val shelves =
            artists.mapNotNull { known ->
                val page =
                    pageOrNull(known.id, ask, now) ?: run {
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
            val songs = albumSongsOrNull(album.id, now)
            if (songs == null) failed = true else albumSongs[album.id] = songs
        }
        val pick = goDeeper(shelves, albumSongs, facts, hidden, today)
        return Parted(pick, pick != null || !failed, similar)
    }

    private suspend fun somewhereNearTask(
        facts: ListeningFacts,
        leaders: List<KnownArtist>,
        mixLeader: KnownArtist?,
        ask: Ask,
        hidden: List<NotToday>,
        today: LocalDate,
        now: Long,
        similarOut: MutableMap<String, String>,
    ): Parted<TodayPick?> {
        val favourite = nearFavourite(leaders, mixLeader, today) ?: return Parted(null, true)
        val page = pageOrNull(favourite.id, ask, now) ?: return Parted(null, false)
        val shelf = page.toShelf(ArtistItem(favourite.id, favourite.name, favourite.thumbnail))
        val similar = shelf.similar.associate { it.id to favourite.name }
        similarOut.putAll(similar)
        var failed = false
        val strangers =
            shelf.similar.take(STRANGER_PAGES).mapNotNull { artist ->
                val strangerPage =
                    pageOrNull(artist.id, ask, now) ?: run {
                        failed = true
                        null
                    } ?: return@mapNotNull null
                strangerPage.toShelf(artist)
            }
        val pick = somewhereNear(favourite, strangers, facts, hidden, today)
        return Parted(pick, pick != null || !failed, similar)
    }

    private suspend fun sampleFor(
        songs: List<SongItem>,
        facts: ListeningFacts,
        now: Long,
    ): SampleAnswer {
        val base = sampleOf(songs, facts, SAMPLE_SECONDS) ?: return SampleAnswer(null, true)
        if (base.song.duration != null) return SampleAnswer(base, true)
        // Popular lists may carry no length: ask for the chosen song's details first. SongItem.duration is seconds.
        if (cooling("details:${base.song.id}", now)) return SampleAnswer(base, false)
        val detailed = answering { request { source.songDetails(base.song.id) } }.getOrNull()
        if (detailed == null || !songAllowed(detailed)) {
            recordFailure("details:${base.song.id}", now)
            return SampleAnswer(base, false)
        }
        clearFailure("details:${base.song.id}")
        return SampleAnswer(sampleOf(songs.map { if (it.id == detailed.id) detailed else it }, facts, SAMPLE_SECONDS), true)
    }

    // ---- Reads and writes. The state lock is short; nothing here waits for a request. ----

    private suspend fun currentRecord(): SavedPicks? = stateLock.withLock { readSaved() }

    private fun askFor(record: SavedPicks): Ask = Ask(source.account(), contentLanguage(settings), record.day)

    private fun currentAsk(): Ask = Ask(source.account(), contentLanguage(settings), localDay())

    private suspend fun commit(block: (SavedPicks) -> SavedPicks?): SavedPicks? =
        stateLock.withLock {
            val current = readSaved() ?: return@withLock null
            val next = block(current) ?: return@withLock null
            savePublished(next)
            next
        }

    private fun askMatches(
        saved: SavedPicks,
        ask: Ask,
    ): Boolean =
        saved.account == ask.account &&
            saved.language == ask.language &&
            saved.day == ask.day &&
            source.account() == ask.account &&
            contentLanguage(settings) == ask.language

    private fun askRecordMatches(
        saved: SavedPicks,
        ask: Ask,
    ): Boolean = saved.account == ask.account && saved.language == ask.language && saved.day == ask.day

    private suspend fun commitRecaps(
        recaps: Map<Int, List<SongItem>>,
        ask: Ask,
    ) {
        commit { current ->
            if (!askMatches(current, ask)) return@commit null
            current.copy(recaps = recaps, recapsOn = ask.day)
        }
    }

    private suspend fun saveStoreFor(
        store: ReleaseStore,
        ask: Ask,
    ) {
        stateLock.withLock {
            val current = readSaved() ?: return@withLock
            if (!askMatches(current, ask)) return@withLock
            saveStore(store.copy(account = ask.account))
        }
    }

    private fun releaseStoreFor(ask: Ask): ReleaseStore {
        val store = readStore()
        return when {
            store.account == null -> store.copy(account = ask.account)
            store.account != ask.account -> ReleaseStore(account = ask.account)
            else -> store
        }
    }

    private fun filterSaved(
        saved: SavedPicks,
        facts: ListeningFacts?,
    ): SavedPicks {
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
                        if (songs.isEmpty() && id !in saved.mixSettled) null else id to mix.copy(songs = songs)
                    }
                }.toMap()
        val leaderId = saved.leaderId?.takeIf { id -> leaders.any { it.id == id } } ?: mixes.keys.firstOrNull()
        val keepSettled =
            mixes.keys +
                listOfNotNull(leaderId) +
                if (quickPickMix) saved.mixSettled.filter { it.isBlank() } else emptyList()
        val keptToday = saved.today.filter(::pickAllowed).distinctBy { it.kind }
        val droppedKinds = saved.today.filterNot { it in keptToday }.mapTo(HashSet()) { it.kind }
        var made = saved.made
        droppedKinds.forEach { made = made - madeKey(it) }
        if (leaders.size != saved.leaders.size) made = made - MADE_LEADERS
        val web =
            saved.web?.let { stop ->
                if (isBlockedArtist(stop.centre.title, stop.centre.id)) {
                    null
                } else {
                    val around = stop.around.filter { itemAllowed(it) }.filterIsInstance<ArtistItem>()
                    if (around.isEmpty()) null else stop.copy(around = around)
                }
            }
        if (saved.web != null && web == null) made = made - MADE_WEB
        val sample = saved.sample?.takeIf { songAllowed(it.song) }
        val released =
            saved.releases.filter { albumAllowed(it.album) && releaseReasonAllowed(it, facts, saved.leaders) }
        return saved.copy(
            leaders = leaders,
            leaderId = leaderId,
            mixes = mixes,
            mixSettled = saved.mixSettled.intersect(keepSettled),
            today = keptToday,
            used = playable(saved.used),
            releases = released,
            web = web,
            sample = sample,
            made = made,
        )
    }

    private suspend fun savePublished(saved: SavedPicks) {
        val shown = filterSaved(saved, facts = null)
        save(shown)
        publish(shown, loading = isRefreshing() && !isQuiet())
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

    // ---- Requests, failures and caches. The maps are in memory only. ----

    private fun isRefreshing(): Boolean = synchronized(memory) { refreshing }

    private fun setRefreshing(value: Boolean) {
        synchronized(memory) { refreshing = value }
    }

    /** True once the page has everything visible: later commits publish without turning the page back to loading. */
    private fun isQuiet(): Boolean = synchronized(memory) { quiet }

    private fun setQuiet(value: Boolean) {
        synchronized(memory) { quiet = value }
    }

    private fun epoch(key: String): Int = synchronized(memory) { epochs[key] ?: 0 }

    private fun bumpEpoch(key: String): Int =
        synchronized(memory) {
            val next = (epochs[key] ?: 0) + 1
            epochs[key] = next
            next
        }

    private fun resetMemory() =
        synchronized(memory) {
            epochs.clear()
            failedAt.clear()
            pageCache.clear()
            pageLocks.clear()
            radioCalls.clear()
            cacheKey = null
        }

    private fun cooling(
        key: String,
        now: Long,
    ): Boolean =
        synchronized(memory) {
            val at = failedAt[key] ?: return false
            now - at in 0 until RETRY_MS
        }

    private fun recordFailure(
        key: String,
        now: Long,
    ) {
        synchronized(memory) { failedAt[key] = now }
    }

    private fun clearFailure(key: String) {
        synchronized(memory) { failedAt.remove(key) }
    }

    private fun ensurePageCache(ask: Ask) {
        val key = CacheKey(ask.account, ask.language, ask.day)
        synchronized(memory) {
            if (cacheKey != key) {
                pageCache.clear()
                pageLocks.clear()
                radioCalls.clear()
                cacheKey = key
            }
        }
    }

    private suspend fun pageOrNull(
        id: String,
        ask: Ask,
        now: Long,
    ): ArtistPageResult? {
        if (id.isBlank()) return null
        val key = "artist:$id"
        if (cooling(key, now)) return null
        return answering { page(id, ask) }.onSuccess { clearFailure(key) }.onFailure { recordFailure(key, now) }.getOrNull()
    }

    private suspend fun page(
        id: String,
        ask: Ask,
    ): ArtistPageResult {
        ensurePageCache(ask)
        synchronized(memory) { pageCache[id] }?.let { return filterPage(it) }
        val lock = synchronized(memory) { pageLocks.getOrPut(id) { Mutex() } }
        return lock.withLock {
            synchronized(memory) { pageCache[id] }?.let { return@withLock filterPage(it) }
            val page = request { source.artist(id) }
            synchronized(memory) { pageCache[id] = page }
            filterPage(page)
        }
    }

    private suspend fun albumSongsOrNull(
        id: String,
        now: Long,
    ): List<SongItem>? {
        val key = "album:$id"
        if (cooling(key, now)) return null
        return answering { request { source.album(id) } }
            .onSuccess { clearFailure(key) }
            .onFailure { recordFailure(key, now) }
            .getOrNull()
            ?.filter(::songAllowed)
    }

    private suspend fun radioFor(
        id: String,
        now: Long,
    ): RadioAnswer {
        val key = "radio:$id"
        if (cooling(key, now)) return RadioAnswer(emptyList(), good = false)
        val mine = CompletableDeferred<RadioAnswer>()
        val shared =
            synchronized(memory) {
                radioCalls[id] ?: mine.also { radioCalls[id] = it }
            }
        if (shared !== mine) return shared.await()
        try {
            val result = answering { request { source.artistRadio(id) } }
            val songs = result.getOrNull().orEmpty().let(::playable)
            val good = result.isSuccess && songs.isNotEmpty()
            if (good) clearFailure(key) else recordFailure(key, now)
            return RadioAnswer(songs, good).also { mine.complete(it) }
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            synchronized(memory) { if (radioCalls[id] === mine) radioCalls.remove(id) }
        }
    }

    private suspend fun homeSections(now: Long): Result<List<HomeSection>> {
        val key = "home"
        if (cooling(key, now)) return Result.failure(IllegalStateException("Cooling"))
        return answering { request { source.homeSections() } }
            .onSuccess { clearFailure(key) }
            .onFailure { recordFailure(key, now) }
    }

    private suspend fun recaps(now: Long): Result<Map<Int, List<SongItem>>> {
        val key = "recaps"
        if (cooling(key, now)) return Result.failure(IllegalStateException("Cooling"))
        return answering { request { source.recaps() } }
            .onSuccess { clearFailure(key) }
            .onFailure { recordFailure(key, now) }
    }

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

    private fun releaseReasonAllowed(
        release: NewRelease,
        facts: ListeningFacts?,
        leaders: List<KnownArtist>,
    ): Boolean =
        when (release.reason) {
            ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY -> {
                val id = release.favouriteId ?: favouriteIdOf(release.artist.orEmpty(), facts, leaders)
                !isBlockedArtist(release.artist.orEmpty(), id) && (id == null || !isBlockedArtistId(id))
            }

            ReleaseReason.ON_YOUTUBE_MUSIC -> {
                true
            }

            else -> {
                !isBlockedArtist(release.artist.orEmpty(), release.artistId)
            }
        }

    private fun favouriteIdOf(
        name: String,
        facts: ListeningFacts?,
        leaders: List<KnownArtist>,
    ): String? {
        val cleaned = cleanedArtistName(name).takeIf { it.isNotEmpty() } ?: return null
        leaders.firstOrNull { cleanedArtistName(it.name) == cleaned && it.id.isNotBlank() }?.let { return it.id }
        return facts?.artists?.firstOrNull { cleanedArtistName(it.name) == cleaned && it.id.isNotBlank() }?.id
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

    // ---- The similar map is only used for this refresh's release reasons. ----

    private val similarNames = LinkedHashMap<String, String>()

    private fun rememberSimilar(values: Map<String, String>) {
        synchronized(memory) { values.forEach { (key, value) -> similarNames.putIfAbsent(key, value) } }
    }

    private fun similarForReleases(): Map<String, String> = synchronized(memory) { LinkedHashMap(similarNames) }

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

    /** Downloaded songs must stay playable without YouTube; the rest of today waits for the connection. */
    private fun offlineView(
        saved: SavedPicks,
        facts: ListeningFacts,
        today: LocalDate,
    ): HomePicksState {
        val patched = saved.withFilledThumbnails(facts)
        val leaders = patched.leaders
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

private const val KEY_RELEASES = "releases"

/** Fills missing thumbnails on saved leaders and web nodes from [facts] without overwriting existing thumbnails. */
internal fun SavedPicks.withFilledThumbnails(facts: ListeningFacts): SavedPicks {
    val lookup = ArtistThumbnailLookup(facts)
    val filledLeaders =
        leaders.map { leader ->
            if (!leader.thumbnail.isNullOrBlank()) {
                leader
            } else {
                val found = lookup.thumbnailFor(leader.id, leader.name)
                if (found != null) leader.copy(thumbnail = found) else leader
            }
        }
    val filledWeb =
        web?.let { stop ->
            val centre = stop.centre.withFilledThumbnail(lookup)
            val around = stop.around.map { it.withFilledThumbnail(lookup) }
            if (centre == stop.centre && around == stop.around) stop else WebStop(centre, around)
        }
    return if (filledLeaders == leaders && filledWeb == web) this else copy(leaders = filledLeaders, web = filledWeb)
}

private fun ArtistItem.withFilledThumbnail(lookup: ArtistThumbnailLookup): ArtistItem {
    if (!thumbnail.isNullOrBlank()) return this
    val found = lookup.thumbnailFor(id, title) ?: return this
    return copy(thumbnail = found)
}
