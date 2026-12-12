/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: the podcast side's service. A fake source stands in for the database and YouTube, so hiding, failures and
 * the request limit are tested without a phone or a network.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.minus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class PodcastHomeTest {
    private val settings = Settings(MapSettings())
    private var zone = TimeZone.of("Europe/Berlin")
    private var now = LocalDateTime(2026, 12, 12, 10, 0).toInstant(zone)
    private val clock =
        object : Clock {
            override fun now(): Instant = now
        }
    private val source = FakePodcastSource()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var home: PodcastHome

    @BeforeTest
    fun setUp() {
        Settings.replaceSharedForTest(settings)
        settings.metroLoopHomeStyle = HomeStyle.HOME_B
        settings.hidePodcasts = false
        home = PodcastHome(source, clock, { zone }, scope, settings, Dispatchers.Unconfined)
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Settings.replaceSharedForTest(null)
    }

    @Test
    fun nothingIsFetchedWhenPodcastsAreHidden() =
        runTest {
            source.factsValue =
                PodcastFacts(
                    unfinished = listOf(Episode(song("e1"), "Sample show", 600_000, 0, 100)),
                    saved = emptyList(),
                    shows = listOf(show("Sample show")),
                )
            settings.hidePodcasts = true

            home.refresh()

            assertTrue(source.calls.isEmpty())
            val shown = home.state.value
            assertTrue(shown.carryOn.isEmpty())
            assertTrue(shown.newEpisodes.isEmpty())

            settings.hidePodcasts = false
            settings.metroLoopHomeStyle = HomeStyle.METROLIST
            home.refresh()
            assertTrue(source.calls.isEmpty())
        }

    @Test
    fun oneFailedShowLeavesTheRest() =
        runTest {
            val yesterday = today().minus(1, DateTimeUnit.DAY)
            source.factsValue = PodcastFacts(emptyList(), emptyList(), listOf(show("good"), show("bad")))
            source.pages["good"] = listOf(item("g1", "today"))
            source.fail = { it == "bad" }
            settings.metroloopHomePodcastsJson =
                episodeStoreJson.encodeToString(
                    EpisodeStore(
                        checked = mapOf("good" to yesterday, "bad" to yesterday),
                        account = "account-a",
                    ),
                )

            home.refresh()

            val store = episodeStoreJson.decodeFromString<EpisodeStore>(settings.metroloopHomePodcastsJson)
            assertEquals(today(), store.checked["good"])
            assertEquals(yesterday, store.checked["bad"])
            val news = home.state.value.newEpisodes
            assertEquals(
                setOf("g1"),
                news.flatMapTo(HashSet()) { group -> group.episodes.map { it.song.id } },
            )
        }

    @Test
    fun noMoreThanThreeRequestsAtOnce() =
        runTest {
            val shows = (1..25).map { show("show" + it) }
            source.factsValue = PodcastFacts(emptyList(), emptyList(), shows)
            shows.forEachIndexed { index, show -> source.pages[show.id] = listOf(item("e" + index, "today")) }
            source.delayMs = 10

            home.refresh()

            assertEquals(25, source.calls.count { it.startsWith("page:") })
            assertEquals(3, source.maxInFlight)
            val store = episodeStoreJson.decodeFromString<EpisodeStore>(settings.metroloopHomePodcastsJson)
            assertEquals(25, store.checked.size)
        }

    @Test
    fun theShowCapIsPerDayNotPerRefresh() =
        runTest {
            val shows = (1..30).map { show("show" + it) }
            source.factsValue = PodcastFacts(emptyList(), emptyList(), shows)

            home.refresh()
            home.refresh()

            assertEquals(25, source.calls.count { it.startsWith("page:") })
            val store = episodeStoreJson.decodeFromString<EpisodeStore>(settings.metroloopHomePodcastsJson)
            assertTrue(store.checked.isEmpty())
        }

    @Test
    fun aFailingShowWaitsBeforeItIsAskedAgain() =
        runTest {
            source.factsValue = PodcastFacts(emptyList(), emptyList(), listOf(show("good"), show("bad")))
            source.fail = { it == "bad" }

            home.refresh()
            assertEquals(2, source.calls.count { it.startsWith("page:") })

            now = now.plus(10.minutes)
            home.refresh()
            assertEquals(2, source.calls.count { it.startsWith("page:") })

            now = now.plus(21.minutes)
            home.refresh()
            assertEquals(3, source.calls.count { it.startsWith("page:") })
        }

    @Test
    fun anotherAccountThrowsTheStoreAway() =
        runTest {
            val store =
                EpisodeStore(
                    seen = listOf(SeenEpisode(Episode(song("e1"), "Sample show", 600_000, 0, 100), today(), today(), old = false)),
                    checked = mapOf("Sample show" to today()),
                    account = "account-a",
                )
            settings.metroloopHomePodcastsJson = episodeStoreJson.encodeToString(store)
            source.accountId = "account-b"
            source.offline = true
            source.factsValue = PodcastFacts(emptyList(), emptyList(), listOf(show("Sample show")))

            home.refresh()

            val kept = episodeStoreJson.decodeFromString<EpisodeStore>(settings.metroloopHomePodcastsJson)
            assertEquals("account-b", kept.account)
            assertTrue(kept.seen.isEmpty())
            assertTrue(kept.checked.isEmpty())
        }

    @Test
    fun aRefreshThatFinishesAfterHidingDoesNotPublish() =
        runTest {
            source.factsValue =
                PodcastFacts(
                    unfinished = listOf(Episode(song("e1"), "Sample show", 600_000, 0, 100)),
                    saved = emptyList(),
                    shows = listOf(show("Sample show")),
                )
            source.gates["page:Sample show"] = CompletableDeferred()

            val job = launch { home.refresh() }
            runCurrent()
            settings.hidePodcasts = true
            source.gates.getValue("page:Sample show").complete(Unit)
            job.join()

            val shown = home.state.value
            assertTrue(shown.carryOn.isEmpty())
            assertTrue(shown.shows.isEmpty())
        }

    private fun today(): LocalDate = now.toLocalDateTime(zone).date

    private fun song(id: String) =
        SongItem(
            id = id,
            title = "Episode " + id,
            thumbnail = null,
            artists = emptyList(),
            album = null,
            duration = 600,
            musicVideoType = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE",
            podcastId = "Sample show",
        )

    private fun item(
        id: String,
        date: String?,
    ) = EpisodeItem(
        id = id,
        title = "Episode " + id,
        thumbnail = null,
        publishDateText = date,
        duration = 600,
        podcastId = "good",
    )

    private fun show(id: String) =
        PodcastItem(
            id = id,
            title = "Show " + id,
            thumbnail = null,
            libraryAddedAt = 1,
        )

    private class FakePodcastSource : PodcastHomeSource {
        var factsValue = PodcastFacts(emptyList(), emptyList(), emptyList())
        var offline = false
        var accountId = "account-a"
        val pages = HashMap<String, List<EpisodeItem>>()
        var fail: (String) -> Boolean = { false }
        var delayMs = 0L
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        val calls = mutableListOf<String>()
        var inFlight = 0
        var maxInFlight = 0

        override suspend fun facts(now: Long): PodcastFacts {
            calls += "facts"
            return factsValue
        }

        override suspend fun showPage(showId: String): List<EpisodeItem> {
            calls += "page:" + showId
            inFlight++
            if (inFlight > maxInFlight) maxInFlight = inFlight
            try {
                gates["page:" + showId]?.await()
                if (delayMs > 0) delay(delayMs)
                if (fail(showId)) throw IllegalStateException("failed request")
                return pages[showId].orEmpty()
            } finally {
                inFlight--
            }
        }

        override fun account(): String = accountId

        override fun online(): Boolean = !offline
    }
}
