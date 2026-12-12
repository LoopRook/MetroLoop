/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T47: the picks service. A fake source stands in for YouTube and the database, so the rules about days, failures,
 * saved days, accounts and blocking are tested without a phone or a network.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.AlbumTiny
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.HomeSection
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

class HomePicksTest {
    private val settings = Settings(MapSettings())
    private var zone = TimeZone.of("Europe/Berlin")
    private var now = LocalDateTime(2026, 12, 10, 10, 0).toInstant(zone)
    private val clock =
        object : Clock {
            override fun now(): Instant = now
        }
    private val source = FakePicksSource()
    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private lateinit var picks: HomePicks

    @BeforeTest
    fun setUp() {
        Settings.replaceSharedForTest(settings)
        settings.metroLoopHomeStyle = HomeStyle.HOME_A
        settings.lastResolvedContentLanguage = "de-DE"
        picks = newPicks()
    }

    @AfterTest
    fun tearDown() {
        scope.cancel()
        Settings.replaceSharedForTest(null)
    }

    private fun newPicks(): HomePicks = HomePicks(source, clock, { zone }, scope, settings, Dispatchers.Unconfined)

    @Test
    fun picksChangeOnceADay() =
        runTest {
            configureRealistic()
            picks.refresh()
            assertEquals(LocalDate(2026, 12, 10), picks.state.value.day)
            val firstMix = assertNotNull(picks.state.value.mix)

            now = LocalDateTime(2026, 12, 10, 23, 59).toInstant(zone)
            picks.refresh()
            assertEquals(LocalDate(2026, 12, 10), picks.state.value.day)

            now = LocalDateTime(2026, 12, 11, 0, 1).toInstant(zone)
            picks.refresh()
            assertEquals(LocalDate(2026, 12, 11), picks.state.value.day)
            val secondMix = assertNotNull(picks.state.value.mix)
            assertTrue(firstMix.songs.map { it.id } != secondMix.songs.map { it.id }, "the new day really makes a new mix")

            // The same instant seen in New York is still 10 December; the picks change once, not on every look.
            zone = TimeZone.of("America/New_York")
            picks.refresh()
            assertEquals(LocalDate(2026, 12, 11), picks.state.value.day)
            assertEquals(secondMix, picks.state.value.mix)
        }

    @Test
    fun aPlayDuringTheDayDoesNotChangeTheMix() =
        runTest {
            configureRealistic()
            picks.refresh()
            val mix = assertNotNull(picks.state.value.mix)
            val leaders = picks.state.value.leaders
            val radioCalls = source.calls.count { it.startsWith("radio:") }

            source.factsValue = richerFacts()
            now = LocalDateTime(2026, 12, 10, 12, 0).toInstant(zone)
            picks.refresh()

            assertEquals(mix, picks.state.value.mix)
            assertEquals(leaders, picks.state.value.leaders)
            assertEquals(radioCalls, source.calls.count { it.startsWith("radio:") })
        }

    @Test
    fun otherLeadersAreReadyAfterRefresh() =
        runTest {
            configureRealistic()
            picks.refresh()
            val leaders = picks.state.value.leaders
            assertTrue(leaders.size > 1, "there are other leaders to prepare")
            assertEquals(
                leaders.map { it.id }.toSet(),
                savedPicks().mixSettled,
                "every leader's mix is settled by the refresh",
            )
            val radioCalls = source.calls.count { it.startsWith("radio:") }

            leaders.forEach { leader ->
                picks.lead(leader.id)
                assertEquals(
                    leader.id,
                    picks.state.value.mix
                        ?.leaderId,
                )
                assertNotNull(
                    picks.state.value.mix
                        ?.songs
                        ?.lastOrNull(),
                    "the leader's mix shows at once",
                )
            }

            assertEquals(radioCalls, source.calls.count { it.startsWith("radio:") }, "a ready leader is not fetched again")
        }

    @Test
    fun preparedMixesStayForTheDay() =
        runTest {
            configureRealistic()
            picks.refresh()
            val leaders = picks.state.value.leaders
            val radioCalls = source.calls.count { it.startsWith("radio:") }
            assertEquals(
                leaders.map { it.id }.toSet(),
                savedPicks().mixes.keys,
                "the saved day holds each leader's mix by ID",
            )

            val restarted = newPicks()
            restarted.refresh()

            assertEquals(radioCalls, source.calls.count { it.startsWith("radio:") }, "a restart on the same day refetches no mix")
            leaders.forEach { leader ->
                restarted.lead(leader.id)
                assertEquals(
                    leader.id,
                    restarted.state.value.mix
                        ?.leaderId,
                )
            }
            assertEquals(radioCalls, source.calls.count { it.startsWith("radio:") })
        }

    @Test
    fun preparingMixesKeepsToThreeRequests() =
        runTest {
            configureRealistic()
            source.delayMs = 5
            picks.refresh()

            assertTrue(source.maxInFlight <= 3, "at most three requests at once, saw ${source.maxInFlight}")
            assertTrue(source.maxRadioInFlight <= 1, "one leader at a time, saw ${source.maxRadioInFlight} radios at once")
            assertTrue(
                source.calls.count { it.startsWith("radio:") } >= picks.state.value.leaders.size,
                "preparing asked for every leader's radio",
            )
            assertEquals(
                picks.state.value.leaders
                    .map { it.id }
                    .toSet(),
                savedPicks().mixSettled,
            )
        }

    @Test
    fun loadingEndsBeforePreparingFinishes() =
        runTest {
            configureRealistic()
            val facts = richFacts()
            val leaders = mixLeaders(facts)
            val dayLeader = assertNotNull(leaderOfTheDay(leaders, LocalDate(2026, 12, 10)))
            val preparedFirst = leaders.first { it.id != dayLeader.id }
            val gate = gate("radio:${preparedFirst.id}")
            val job = launch { picks.refresh() }
            runCurrent()

            assertFalse(picks.state.value.loading, "the page stops loading before preparation ends")
            assertNotNull(picks.state.value.mix, "the day's mix is already shown")
            assertEquals(1, source.calls.count { it == "radio:${preparedFirst.id}" }, "preparation is still running")
            assertFalse(preparedFirst.id in savedPicks().mixSettled)

            gate.complete(Unit)
            job.join()
            assertTrue(preparedFirst.id in savedPicks().mixSettled)
        }

    @Test
    fun preparingRunsAlongsideTheArtistCheck() =
        runTest {
            configureRealistic()
            val facts = richFacts()
            val today = LocalDate(2026, 12, 10)
            val leaders = mixLeaders(facts)
            val dayLeader = assertNotNull(leaderOfTheDay(leaders, today))
            val preparedFirst = leaders.first { it.id != dayLeader.id }
            val usedByVisibleParts =
                deeperArtistsToday(facts, today)
                    .mapTo(HashSet()) { it.id }
                    .apply {
                        add(assertNotNull(nearFavourite(leaders, dayLeader, today)).id)
                        add(leaders.first().id)
                    }
            val checkPage =
                artistsToCheck(facts, ReleaseStore(), today)
                    .map { it.id }
                    .first { it !in usedByVisibleParts }
            val radioGate = gate("radio:${preparedFirst.id}")
            val pageGate = gate("artist:$checkPage")
            val job = launch { picks.refresh() }
            runCurrent()

            assertEquals(1, source.calls.count { it == "radio:${preparedFirst.id}" }, "preparing is fetching a leader")
            assertEquals(1, source.calls.count { it == "artist:$checkPage" }, "the daily check is fetching a page")
            assertTrue(source.inFlight >= 2, "preparing and the check are in flight together, saw ${source.inFlight}")

            radioGate.complete(Unit)
            pageGate.complete(Unit)
            job.join()
            assertTrue(source.maxInFlight <= 3, "still at most three requests at once, saw ${source.maxInFlight}")
        }

    @Test
    fun leadWhilePreparingSharesTheRequest() =
        runTest {
            configureRealistic()
            val facts = richFacts()
            val leaders = mixLeaders(facts)
            val dayLeader = assertNotNull(leaderOfTheDay(leaders, LocalDate(2026, 12, 10)))
            val target = leaders.first { it.id != dayLeader.id }
            val gate = gate("radio:${target.id}")
            val job = launch { picks.refresh() }
            runCurrent()
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "preparation is fetching the leader")

            val tap = launch { picks.lead(target.id) }
            runCurrent()
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "the tap waits for the running request")

            gate.complete(Unit)
            tap.join()
            job.join()
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "one shared request for the leader")
            assertEquals(
                target.id,
                picks.state.value.mix
                    ?.leaderId,
            )
        }

    @Test
    fun metrolistStyleStopsPreparing() =
        runTest {
            configureRealistic()
            val facts = richFacts()
            val leaders = mixLeaders(facts)
            val dayLeader = assertNotNull(leaderOfTheDay(leaders, LocalDate(2026, 12, 10)))
            val target = leaders.first { it.id != dayLeader.id }
            val later = leaders.filter { it.id != dayLeader.id && it.id != target.id }
            val gate = gate("radio:${target.id}")
            val job = launch { picks.refresh() }
            runCurrent()
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "preparation is fetching the leader")

            settings.metroLoopHomeStyle = HomeStyle.METROLIST
            gate.complete(Unit)
            job.join()

            assertTrue(
                later.none { leader -> source.calls.any { it == "radio:${leader.id}" } },
                "no leader is prepared after the style changes",
            )
        }

    @Test
    fun aFirstFailureInsideLeadIsRetriedLater() =
        runTest {
            configureRealistic()
            val facts = richFacts()
            val leaders = mixLeaders(facts)
            val dayLeader = assertNotNull(leaderOfTheDay(leaders, LocalDate(2026, 12, 10)))
            val target = leaders.first { it.id != dayLeader.id }
            val gate = gate("radio:${dayLeader.id}")
            val job = launch { picks.refresh() }
            runCurrent()
            job.cancelAndJoin()
            gate.complete(Unit)
            runCurrent()

            source.radios[target.id] = emptyList()
            picks.lead(target.id)
            assertEquals(
                target.id,
                picks.state.value.mix
                    ?.leaderId,
            )
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "the first attempt inside lead failed")
            assertFalse(target.id in savedPicks().mixSettled)

            now += 31.minutes
            source.radios[target.id] = (1..5).map { song("retry-$it", "Retry $it", target.id, target.name) }
            picks.lead(target.id)
            assertEquals(2, source.calls.count { it == "radio:${target.id}" }, "lead retries a first failure later")
            assertTrue(target.id in savedPicks().mixSettled)
        }

    @Test
    fun aFailedLeaderIsTriedAgainOnLead() =
        runTest {
            configureRealistic()
            val dayLeader = assertNotNull(leaderOfTheDay(mixLeaders(richFacts()), LocalDate(2026, 12, 10)))
            val target = mixLeaders(richFacts()).first { it.id != dayLeader.id }
            source.radios[target.id] = emptyList()
            picks.refresh()

            assertFalse(target.id in savedPicks().mixSettled, "a failed radio leaves the leader unsettled")
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "preparing tried the failed leader once")

            picks.lead(target.id)
            assertEquals(
                target.id,
                picks.state.value.mix
                    ?.leaderId,
            )
            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "a failed radio is not asked again at once")

            now += 31.minutes
            picks.lead(target.id)
            assertEquals(2, source.calls.count { it == "radio:${target.id}" }, "lead retries the failed leader later")
        }

    @Test
    fun cancellingRefreshStopsPreparing() =
        runTest {
            configureRealistic()
            val dayLeader = assertNotNull(leaderOfTheDay(mixLeaders(richFacts()), LocalDate(2026, 12, 10)))
            val leaders = mixLeaders(richFacts())
            val target = leaders.first { it.id != dayLeader.id }
            val later = leaders.filter { it.id != dayLeader.id && it.id != target.id }
            val gate = gate("radio:${target.id}")
            val job = launch { picks.refresh() }
            runCurrent()

            assertEquals(1, source.calls.count { it == "radio:${target.id}" }, "preparing reached the gate")
            job.cancelAndJoin()
            gate.complete(Unit)
            runCurrent()

            assertTrue(later.none { it.id in savedPicks().mixSettled }, "no later leader was prepared after the cancel")
            assertTrue(later.none { leader -> source.calls.count { it == "radio:${leader.id}" } > 0 })
            assertFalse(target.id in savedPicks().mixSettled)
        }

    @Test
    fun blockedAfterSavingIsGone() =
        runTest {
            configureRealistic()
            picks.refresh()
            val blocked =
                picks.state.value.leaders
                    .first()
                    .id
            settings.blockedArtistIds = blocked

            picks.refresh()

            assertTrue(
                picks.state.value.leaders
                    .none { it.id == blocked },
            )
            assertTrue(
                picks.state.value.mix
                    ?.songs
                    .orEmpty()
                    .none { song -> song.artists.any { it.id == blocked } },
            )
            assertTrue(
                picks.state.value.today.none { pick ->
                    val item = pick.item
                    (item is SongItem && item.artists.any { it.id == blocked }) ||
                        (item is AlbumItem && item.artists.any { it.id == blocked }) ||
                        namesArtist(pick.reason, blocked)
                },
            )
            assertTrue(
                picks.state.value.used
                    .none { song -> song.artists.any { it.id == blocked } },
            )
        }

    @Test
    fun anotherAccountStartsClean() =
        runTest {
            configureRealistic()
            picks.refresh()
            val oldLeader =
                picks.state.value.leaders
                    .first()
                    .id
            assertTrue(settings.metroloopHomePicksJson.contains(oldLeader))

            source.accountId = "account-b"
            source.factsValue = otherFacts()
            picks.refresh()

            assertEquals(
                listOf("UCother"),
                picks.state.value.leaders
                    .map { it.id },
            )
            assertFalse(settings.metroloopHomePicksJson.contains(oldLeader))
            assertTrue(settings.metroloopHomePicksJson.contains("UCother"))
        }

    @Test
    fun oneFailureLeavesTheRest() =
        runTest {
            configureRealistic()
            val dayLeader = leaderOfTheDay(mixLeaders(richFacts()), LocalDate(2026, 12, 10))
            assertNotNull(dayLeader)
            source.fail = { it == "radio:${dayLeader.id}" }
            picks.refresh()

            assertNotNull(picks.state.value.mix)
            assertTrue(
                picks.state.value.today
                    .isNotEmpty(),
            )
            assertTrue(
                picks.state.value.releases
                    .isNotEmpty(),
            )
            val firstRadioCalls = source.calls.count { it == "radio:${dayLeader.id}" }
            val homeCalls = source.calls.count { it == "home" }

            source.fail = { false }
            now = LocalDateTime(2026, 12, 10, 12, 0).toInstant(zone)
            picks.refresh()

            assertEquals(firstRadioCalls + 1, source.calls.count { it == "radio:${dayLeader.id}" })
            assertEquals(homeCalls, source.calls.count { it == "home" })
        }

    @Test
    fun artistPagesAreFetchedOnceADay() =
        runTest {
            configureRealistic()
            picks.refresh()
            picks.refresh()

            val pageCalls = source.calls.filter { it.startsWith("artist:") }
            assertTrue(pageCalls.size >= 5, "the day fetched artist pages")
            assertEquals(pageCalls.size, pageCalls.toSet().size, "every artist page was fetched once")
        }

    @Test
    fun noMoreThanThreeRequestsAtOnce() =
        runTest {
            configureRealistic()
            source.delayMs = 5
            picks.refresh()
            assertTrue(source.maxInFlight <= 3, "at most three requests at once, saw ${source.maxInFlight}")
            assertTrue(source.maxInFlight >= 2, "the parts do run beside each other")
        }

    @Test
    fun nothingIsFetchedWithMetrolistsStyle() =
        runTest {
            configureRealistic()
            settings.metroLoopHomeStyle = HomeStyle.METROLIST
            picks.refresh()

            assertTrue(source.calls.isEmpty())
            assertEquals("", settings.metroloopHomePicksJson)
            assertEquals("", settings.metroloopHomeReleasesJson)
        }

    @Test
    fun offlineShowsDownloadsOnly() =
        runTest {
            configureRealistic()
            picks.refresh()
            assertTrue(
                picks.state.value.today
                    .any { it.item is AlbumItem },
                "today kinds=" +
                    picks.state.value.today
                        .map { it.kind.name + ":" + it.item.id },
            )
            assertNotNull(picks.state.value.web)

            source.offline = true
            picks.refresh()

            assertNull(picks.state.value.web)
            assertTrue(
                picks.state.value.releases
                    .isEmpty(),
            )
            assertTrue(
                picks.state.value.mix
                    ?.songs
                    .orEmpty()
                    .isNotEmpty(),
            )
            assertTrue(
                picks.state.value.mix
                    ?.songs
                    .orEmpty()
                    .all { it.downloadedAt != null },
            )
            assertTrue(
                picks.state.value.today
                    .isNotEmpty(),
                "offline today=" +
                    picks.state.value.today
                        .map { it.kind.name + ":" + it.item.id } +
                    " saved=" + settings.metroloopHomePicksJson.take(1500),
            )
            assertTrue(
                picks.state.value.today.all { pick ->
                    val item = pick.item
                    when (item) {
                        is SongItem -> item.downloadedAt != null
                        is AlbumItem -> item.isDownloaded
                        else -> false
                    }
                },
            )
        }

    @Test
    fun emptyHistoryUsesYouTubesPicks() =
        runTest {
            source.factsValue = ListeningFacts(emptyList(), emptyList(), null)
            val quick = (1..40).map { song("quick-$it", "Quick $it", "UCquick", "Quick Artist") }
            source.home =
                listOf(
                    HomeSection("Quick picks", quick, browseId = "FEmusic_quickpicks"),
                    HomeSection("Forgotten", quick.take(5), browseId = "FEmusic_forgotten_favorites"),
                )
            picks.refresh()

            assertTrue(
                picks.state.value.leaders
                    .isEmpty(),
            )
            val mix = assertNotNull(picks.state.value.mix)
            assertEquals("UCquick", mix.leaderId)
            assertEquals(quick.map { it.id }, mix.songs.map { it.id })
            assertEquals(quick.size, mix.newToYou)
            assertTrue(source.calls.none { it.startsWith("radio:") })
        }

    @Test
    fun savedPicksSurviveSavingAndLoading() {
        val leader = KnownArtist("UCleader1", "Leader One", null, 9, 10, 3)
        val mix = YourMix("UCleader1", listOf(song("m1"), song("m2")), setOf("m2"))
        val picks =
            listOf(
                TodayPick(PickKind.GO_DEEPER, album("a1", "Album One"), PickReason.FewSongs("Leader One", 2)),
                TodayPick(
                    PickKind.SOMEWHERE_NEAR,
                    song("n1"),
                    PickReason.FansAlsoLike("UCleader1", "Leader One", "Near Artist"),
                ),
                TodayPick(PickKind.COME_BACK, song("b1"), PickReason.PlayedALot(9)),
                TodayPick(PickKind.COME_BACK, song("b2"), PickReason.FromRecap(2023)),
                TodayPick(PickKind.COME_BACK, song("b3"), PickReason.YouTubeForgotten),
                TodayPick(PickKind.COME_BACK, song("b4"), PickReason.LikedNotRecent),
            )
        val releases =
            ReleaseReason.entries.mapIndexed { index, reason ->
                NewRelease(
                    album("r$index", "Release $index"),
                    reason,
                    "UCleader1",
                    "Leader One",
                    if (reason == ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY) "UCfavourite" else null,
                )
            }
        val saved =
            SavedPicks(
                day = LocalDate(2026, 12, 10),
                account = "account-a",
                language = "de-DE",
                leaders = listOf(leader),
                leaderId = "UCleader1",
                mixes = mapOf("UCleader1" to mix),
                mixSettled = setOf("UCleader1"),
                today = picks,
                used = listOf(song("u1"), song("u2")),
                releases = releases,
                web = WebStop(ArtistItem("UCleader1", "Leader One", null), listOf(ArtistItem("UCnear1", "Near", null))),
                sample = Sample(song("m1"), 60_000, 15_000),
                visited = listOf("UCleader1"),
                hidden = listOf(NotToday("h1", LocalDate(2026, 12, 9))),
                made = setOf("leaders", "mix", "today:GO_DEEPER", "today:SOMEWHERE_NEAR", "today:COME_BACK", "used", "web", "releases"),
                recaps = mapOf(2023 to listOf(song("c1"))),
                recapsOn = LocalDate(2026, 12, 9),
            )

        val text = homePicksJson.encodeToString(saved)
        val withUnknown = text.dropLast(1) + ",\"aKeyFromTheFuture\":42}"
        assertEquals(saved, homePicksJson.decodeFromString<SavedPicks>(withUnknown))

        val store =
            ReleaseStore(
                startedOn = LocalDate(2026, 12, 10),
                seen =
                    listOf(
                        SeenRelease(album("a1", "Album One"), LocalDate(2026, 12, 10), "UCleader1", false),
                        SeenRelease(album("a2", "Album Two"), LocalDate(2026, 11, 1), null, true),
                    ),
                checked = mapOf("UCleader1" to LocalDate(2026, 12, 10)),
            )
        val storeText = releaseStoreJson.encodeToString(store).dropLast(1) + ",\"aKeyFromTheFuture\":42}"
        assertEquals(store, releaseStoreJson.decodeFromString<ReleaseStore>(storeText))
    }

    private fun namesArtist(
        reason: PickReason,
        artistId: String,
    ): Boolean =
        when (reason) {
            is PickReason.FansAlsoLike -> reason.favouriteId == artistId
            else -> false
        }

    private fun savedPicks(): SavedPicks = homePicksJson.decodeFromString(settings.metroloopHomePicksJson)

    private fun savedStore(): ReleaseStore = releaseStoreJson.decodeFromString(settings.metroloopHomeReleasesJson)

    private fun gate(name: String): CompletableDeferred<Unit> = CompletableDeferred<Unit>().also { source.gates[name] = it }

    @Test
    fun aFailedRecapFetchIsNotSavedForAWeek() =
        runTest {
            configureRealistic(includeOldPlay = false)
            source.home = source.home.filterNot { it.browseId == "FEmusic_forgotten_favorites" }
            source.fail = { it == "recaps" }
            picks.refresh()

            val first = savedPicks()
            assertNull(first.recapsOn)
            assertFalse("today:COME_BACK" in first.made)
            assertFalse("used" in first.made)
            assertTrue(
                picks.state.value.today
                    .none { it.kind == PickKind.COME_BACK },
            )
            assertTrue(
                picks.state.value.used
                    .isEmpty(),
            )
            assertEquals(1, source.calls.count { it == "recaps" })

            picks.refresh()
            assertEquals(1, source.calls.count { it == "recaps" }, "a failed recap fetch is not asked again at once")

            now += 31.minutes
            picks.refresh()
            assertEquals(2, source.calls.count { it == "recaps" }, "the retry happens after half an hour")
        }

    @Test
    fun anEmptyRecapAnswerIsAskedAgainTheNextDay() =
        runTest {
            configureRealistic(includeOldPlay = false)
            val recaps = source.recapMap
            source.recapMap = emptyMap()
            picks.refresh()
            assertEquals(1, source.calls.count { it == "recaps" })

            source.recapMap = recaps
            now += 1.days
            picks.refresh()
            assertEquals(2, source.calls.count { it == "recaps" }, "an empty week of recaps is not kept")
            assertTrue(savedPicks().recaps.isNotEmpty())

            now += 1.days
            picks.refresh()
            assertEquals(2, source.calls.count { it == "recaps" }, "recaps that came back are kept for the week")
        }

    @Test
    fun aBlockedArtistLeavesThePageAtOnceDuringARefresh() =
        runTest {
            configureRealistic()
            val releaseGate = gate("releases")
            val job = launch { picks.refresh() }
            runCurrent()
            assertTrue(
                picks.state.value.leaders
                    .any { it.id == "UCleader1" },
            )

            BlockedContent.blockArtist("UCleader1", "Leader One")

            assertEquals(
                null,
                picks.state.value.leaders
                    .firstOrNull { it.id == "UCleader1" },
            )
            assertTrue(
                picks.state.value.mix
                    ?.songs
                    .orEmpty()
                    .none { song -> song.artists.any { it.id == "UCleader1" } },
            )

            releaseGate.complete(Unit)
            job.join()

            assertEquals(
                null,
                picks.state.value.leaders
                    .firstOrNull { it.id == "UCleader1" },
            )
            assertTrue(savedPicks().leaders.none { it.id == "UCleader1" })
        }

    @Test
    fun leadWorksDuringARefresh() =
        runTest {
            configureRealistic()
            val dayLeader = assertNotNull(leaderOfTheDay(mixLeaders(richFacts()), LocalDate(2026, 12, 10)))
            val radioGate = gate("radio:${dayLeader.id}")
            val job = launch { picks.refresh() }
            runCurrent()
            val target = savedPicks().leaders.first { it.id != dayLeader.id }.id

            picks.lead(target)
            radioGate.complete(Unit)
            job.join()

            assertEquals(
                target,
                picks.state.value.mix
                    ?.leaderId,
                "the late day-leader mix does not overwrite the tap",
            )
        }

    @Test
    fun goToWorksDuringARefresh() =
        runTest {
            configureRealistic()
            val pageGate = gate("artist:UCleader1")
            val job = launch { picks.refresh() }
            runCurrent()

            picks.goTo(ArtistItem("UCdeep1", "Deep 1", null))
            assertEquals(
                "UCdeep1",
                picks.state.value.web
                    ?.centre
                    ?.id,
            )

            pageGate.complete(Unit)
            job.join()
            assertEquals(
                "UCdeep1",
                picks.state.value.web
                    ?.centre
                    ?.id,
                "the late web answer does not overwrite the tap",
            )
        }

    @Test
    fun notTodayWorksDuringARefresh() =
        runTest {
            configureRealistic()
            val releaseGate = gate("releases")
            val job = launch { picks.refresh() }
            runCurrent()
            val old =
                picks.state.value.today
                    .firstOrNull { it.kind == PickKind.GO_DEEPER }
            assertNotNull(old)

            picks.notToday(PickKind.GO_DEEPER)

            assertTrue(savedPicks().hidden.any { it.itemId == old.item.id })
            assertTrue(
                picks.state.value.today
                    .none { it.kind == PickKind.GO_DEEPER && it.item.id == old.item.id },
            )
            releaseGate.complete(Unit)
            job.join()
        }

    @Test
    fun aCancelledRefreshKeepsItsFinishedParts() =
        runTest {
            configureRealistic()
            val releaseGate = gate("releases")
            val job = launch { picks.refresh() }
            runCurrent()

            job.cancelAndJoin()

            val saved = savedPicks()
            assertTrue(saved.mixSettled.isNotEmpty())
            assertTrue(saved.today.isNotEmpty())
            assertTrue(saved.used.isNotEmpty())
            assertTrue(
                picks.state.value.today
                    .isNotEmpty(),
            )
            releaseGate.complete(Unit)
        }

    @Test
    fun anAccountSwitchDuringARefreshWritesNothingForTheOldAccount() =
        runTest {
            configureRealistic()
            val releaseGate = gate("releases")
            val job = launch { picks.refresh() }
            runCurrent()

            source.accountId = "account-b"
            releaseGate.complete(Unit)
            job.join()

            if (settings.metroloopHomePicksJson.isNotBlank()) {
                assertEquals("account-a", savedPicks().account, "nothing is written for account b from account a's refresh")
            }
            if (settings.metroloopHomeReleasesJson.isNotBlank()) {
                assertEquals("account-a", savedStore().account)
            }

            source.factsValue = otherFacts()
            picks.refresh()
            assertEquals("account-b", savedPicks().account)
            assertFalse(settings.metroloopHomePicksJson.contains("UCleader1"))
            assertEquals("account-b", savedStore().account)
        }

    @Test
    fun aLanguageChangeStartsCleanAndRefetchesPages() =
        runTest {
            configureRealistic()
            picks.refresh()
            val pageCalls = source.calls.count { it == "artist:UCleader1" }

            settings.lastResolvedContentLanguage = "fr-FR"
            picks.refresh()

            assertEquals("fr-FR", savedPicks().language)
            assertTrue(source.calls.count { it == "artist:UCleader1" } > pageCalls, "the page cache belongs to the language")
        }

    @Test
    fun aFailedFactsOnANewDayKeepsYesterdaysPicks() =
        runTest {
            configureRealistic()
            picks.refresh()
            val day = picks.state.value.day
            val mix = picks.state.value.mix

            now = LocalDateTime(2026, 12, 11, 10, 0).toInstant(zone)
            source.fail = { it == "facts" }
            picks.refresh()

            assertEquals(day, picks.state.value.day)
            assertEquals(mix, picks.state.value.mix)
            assertTrue(
                picks.state.value.today
                    .isNotEmpty(),
            )
        }

    @Test
    fun aFailedSongDetailsLeavesTheWebUnsettled() =
        runTest {
            configureRealistic()
            source.fail = { it.startsWith("details:") }
            picks.refresh()

            assertEquals(
                30_000L,
                picks.state.value.sample
                    ?.startMs,
            )
            assertFalse("web" in savedPicks().made)

            now += 31.minutes
            source.fail = { false }
            picks.refresh()

            assertEquals(
                80_000L,
                picks.state.value.sample
                    ?.startMs,
            )
            assertTrue("web" in savedPicks().made)
        }

    @Test
    fun aBlockedFavouriteDisappearsFromAReleaseReason() =
        runTest {
            configureRealistic()
            picks.refresh()
            val liked =
                savedPicks().releases.firstOrNull { it.reason == ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY }
            assertNotNull(liked)
            val favouriteId = assertNotNull(liked.favouriteId)
            val favouriteName = liked.artist.orEmpty()

            BlockedContent.blockArtist(favouriteId, favouriteName)
            picks.refresh()

            assertTrue(
                picks.state.value.releases.none {
                    it.reason == ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY && it.favouriteId == favouriteId
                },
            )
            assertTrue(
                savedPicks().releases.none {
                    it.reason == ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY && it.artist == favouriteName
                },
            )
        }

    @Test
    fun aFailedRequestIsRetriedAtMostEveryThirtyMinutes() =
        runTest {
            configureRealistic(includeOldPlay = false)
            source.home = source.home.filterNot { it.browseId == "FEmusic_forgotten_favorites" }
            source.fail = { it == "home" || it == "recaps" }
            picks.refresh()
            assertEquals(1, source.calls.count { it == "home" })

            picks.refresh()
            assertEquals(1, source.calls.count { it == "home" }, "not on every refresh")

            now += 31.minutes
            picks.refresh()
            assertEquals(2, source.calls.count { it == "home" })
        }

    @Test
    fun aFailedRadioForATappedLeaderIsRetriedLater() =
        runTest {
            configureRealistic()
            source.radios["UCleader2"] = emptyList()
            picks.refresh()
            assertFalse("UCleader2" in savedPicks().mixSettled)
            assertEquals(1, source.calls.count { it == "radio:UCleader2" }, "preparing tried the failed leader once")

            picks.lead("UCleader2")
            assertEquals(
                "UCleader2",
                picks.state.value.mix
                    ?.leaderId,
            )
            assertFalse("UCleader2" in savedPicks().mixSettled)
            assertEquals(1, source.calls.count { it == "radio:UCleader2" })

            picks.lead("UCleader1")
            picks.lead("UCleader2")
            assertEquals(1, source.calls.count { it == "radio:UCleader2" }, "an empty radio is not asked again at once")

            now += 31.minutes
            picks.lead("UCleader1")
            picks.lead("UCleader2")
            assertEquals(2, source.calls.count { it == "radio:UCleader2" })

            val unsettled = savedPicks().leaders.firstOrNull { it.id !in savedPicks().mixSettled }
            assertNotNull(unsettled)
            source.offline = true
            val radiosBefore = source.calls.count { it.startsWith("radio:") }
            picks.lead(unsettled.id)
            assertEquals(
                unsettled.id,
                picks.state.value.mix
                    ?.leaderId,
            )
            assertEquals(radiosBefore, source.calls.count { it.startsWith("radio:") })
        }

    @Test
    fun aTimeZoneMovedBackKeepsTapsWorking() =
        runTest {
            configureRealistic()
            now = LocalDateTime(2026, 12, 11, 10, 0).toInstant(zone)
            picks.refresh()
            assertEquals(LocalDate(2026, 12, 11), picks.state.value.day)

            zone = TimeZone.of("America/New_York")
            now = LocalDateTime(2026, 12, 11, 3, 0).toInstant(TimeZone.of("Europe/Berlin"))

            picks.lead("UCleader2")
            assertEquals(
                "UCleader2",
                picks.state.value.mix
                    ?.leaderId,
            )
            picks.goTo(ArtistItem("UCdeep1", "Deep 1", null))
            assertEquals(
                "UCdeep1",
                picks.state.value.web
                    ?.centre
                    ?.id,
            )
        }

    @Test
    fun savedPicksFillMissingThumbnailsFromSongCoversWithoutNetwork() =
        runTest {
            val today = LocalDate(2026, 12, 10)
            val saved =
                SavedPicks(
                    day = today,
                    account = "account-a",
                    language = "de-DE",
                    leaders =
                        listOf(
                            KnownArtist("UCleader1", "Leader One", null, 9, 3, 1),
                            KnownArtist("UCleader2", "Leader Two", "https://existing.test/leader2", 5, 2, 0),
                        ),
                    leaderId = "UCleader1",
                    mixes =
                        mapOf(
                            "UCleader1" to YourMix("UCleader1", listOf(song("m1", "Mix 1", "UCleader1", "Leader One")), emptySet()),
                            "UCleader2" to YourMix("UCleader2", listOf(song("m2", "Mix 2", "UCleader2", "Leader Two")), emptySet()),
                        ),
                    mixSettled = setOf("UCleader1", "UCleader2"),
                    web =
                        WebStop(
                            centre = ArtistItem("UCleader1", "Leader One", null),
                            around =
                                listOf(
                                    ArtistItem("UCnear1", "Near 1", null),
                                    ArtistItem("UCnear2", "Near 2", "https://existing.test/near2"),
                                ),
                        ),
                    made =
                        setOf(
                            "leaders",
                            "used",
                            "web",
                            "releases",
                            "today:GO_DEEPER",
                            "today:SOMEWHERE_NEAR",
                            "today:COME_BACK",
                        ),
                )
            settings.metroloopHomePicksJson = homePicksJson.encodeToString(saved)
            settings.metroloopHomeReleasesJson =
                releaseStoreJson.encodeToString(ReleaseStore(checked = mapOf("UCleader1" to today), account = "account-a"))
            val leaderSong =
                SongItem("s-l1", "Leader Track", "https://cover.test/leader1", listOf(ArtistTiny("UCleader1", "Leader One")), null)
            val nearSong =
                SongItem("s-n1", "Near Track", "https://cover.test/near1", listOf(ArtistTiny("UCnear1", "Near 1")), null)
            source.factsValue =
                ListeningFacts(
                    songs =
                        listOf(
                            KnownSong(leaderSong, setOf(leaderSong.id), 4, 1_000L, liked = true, downloaded = false),
                            KnownSong(nearSong, setOf(nearSong.id), 2, 1_000L, liked = false, downloaded = false),
                        ),
                    artists = listOf(KnownArtist("UCleader1", "Leader One", null, 4, 1, 1)),
                    coveredSince = now.toEpochMilliseconds() - 10L * DAY_MS,
                )
            source.fail = { it != "facts" }

            picks.refresh()

            assertEquals(listOf("facts"), source.calls)
            val leaders = picks.state.value.leaders
            assertEquals("https://cover.test/leader1", leaders.first { it.id == "UCleader1" }.thumbnail)
            assertEquals("https://existing.test/leader2", leaders.first { it.id == "UCleader2" }.thumbnail)
            val web = assertNotNull(picks.state.value.web)
            assertEquals("https://cover.test/leader1", web.centre.thumbnail)
            assertEquals("https://cover.test/near1", web.around.first { it.id == "UCnear1" }.thumbnail)
            assertEquals("https://existing.test/near2", web.around.first { it.id == "UCnear2" }.thumbnail)
            assertEquals("https://cover.test/leader1", savedPicks().web?.centre?.thumbnail)
        }

    @Test
    fun webTriesNextStartArtistWhenFirstHasNoSimilar() =
        runTest {
            configureRealistic()
            source.pages["UCleader1"] =
                page(
                    ArtistItem("UCleader1", "Leader One", null),
                    albums = listOf(album("alb-l1", "Album L1", "2026", "UCleader1")),
                    similar = emptyList(),
                )

            picks.refresh()

            val web = assertNotNull(picks.state.value.web)
            assertEquals("UCleader2", web.centre.id)
            assertTrue(web.around.isNotEmpty())

            // When the first three candidates all have no usable similar artists, stop after three tries and leave web out.
            settings.metroloopHomePicksJson = ""
            settings.metroloopHomeReleasesJson = ""
            picks = newPicks()
            for (id in listOf("UCleader1", "UCleader2", "UCleader3")) {
                source.pages[id] =
                    page(
                        ArtistItem(id, id, null),
                        albums = listOf(album("alb-$id", "Album $id", "2026", id)),
                        similar = emptyList(),
                    )
            }
            source.pages["UCback"] =
                page(
                    ArtistItem("UCback", "Come Back Artist", null),
                    albums = listOf(album("alb-back", "Album Back", "2026", "UCback")),
                    similar = listOf(ArtistItem("UCbackNear", "Back Near", null)),
                )

            picks.refresh()

            assertNull(picks.state.value.web)
            assertTrue("web" in savedPicks().made)
        }

    @Test
    fun goToArtistWithNoSimilarKeepsCurrentWebAndReturnsNoSimilar() =
        runTest {
            configureRealistic()
            picks.refresh()
            val before = assertNotNull(picks.state.value.web)
            assertEquals("UCleader1", before.centre.id)

            val noSimilar = picks.goTo(ArtistItem("UCnear1", "Near 1", null))
            assertEquals(WebMoveResult.NO_SIMILAR, noSimilar)
            assertEquals(before, picks.state.value.web)

            val moved = picks.goTo(ArtistItem("UCdeep1", "Deep 1", null))
            assertEquals(WebMoveResult.MOVED, moved)
            val after = assertNotNull(picks.state.value.web)
            assertEquals("UCdeep1", after.centre.id)
        }

    // ---- The owner's phone, as a fixture: hundreds of songs, several places for the picks to come from. ----

    private fun configureRealistic(includeOldPlay: Boolean = true) {
        val facts = factsOf(0, includeOldPlay)
        source.factsValue = facts
        val fresh = (1..40).map { song("fresh-$it", "Fresh $it", "UCfresh", "Fresh Artist") }
        facts.artists.forEach { source.radios[it.id] = fresh }
        source.radios["UCother"] = (1..30).map { song("other-$it", "Other $it", "UCother", "Other Leader") }

        val near = (1..3).map { ArtistItem("UCnear$it", "Near $it", null) }
        val popular =
            facts.songs
                .filter { it.song.artists.any { artist -> artist.id == "UCleader1" } }
                .take(5)
                .mapIndexed { index, known -> if (index == 0) known.song.copy(duration = null) else known.song }
        val knownPages =
            facts.artists.map { artist ->
                val releases =
                    listOf(
                        album("alb-${artist.id}-1", "Album ${artist.name} 1", "2026", artist.id),
                        album("alb-${artist.id}-2", "Album ${artist.name} 2", "2025", artist.id),
                    )
                releases.forEach { release ->
                    source.albumLists[release.id] =
                        (1..6).map { track ->
                            song("${release.id}-t$track", "${release.title} track $track", artist.id, artist.name)
                        }
                }
                source.pages[artist.id] =
                    page(
                        ArtistItem(artist.id, artist.name, null),
                        if (artist.id == "UCleader1") popular else emptyList(),
                        releases,
                        when {
                            artist.id.startsWith("UCleader") -> near
                            artist.id == "UCdeep1" -> listOf(ArtistItem("UCdeepNear1", "Deep Near 1", null))
                            else -> emptyList()
                        },
                    )
            }
        assertTrue(knownPages.size > 5)
        near.forEach { artist ->
            val release = album("alb-${artist.id}-1", "New ${artist.title}", "2025", artist.id)
            source.albumLists[release.id] =
                (1..6).map { song("${release.id}-t$it", "${release.title} $it", artist.id, artist.title) }
            source.pages[artist.id] =
                page(artist, listOf(song("${artist.id}-pop", "Popular ${artist.title}", artist.id, artist.title)), listOf(release))
        }
        source.detailSongs[popular.first().id] = popular.first().copy(duration = 240)

        val youtubeAlbums =
            listOf(
                album("yt-1", "YouTube Release One", "2026", artistId = "UCyoutube1"),
                album("yt-2", "YouTube Release Two", "2019", artistId = "UCyoutube2"),
                // A neighbour of the first leader: the release reason is "Leader One fans like Near 1".
                album("yt-3", "Near Release", "2026", artistId = "UCnear1"),
            )
        source.releaseList = youtubeAlbums
        val quick = fresh.take(20) + popular.take(5)
        source.home =
            listOf(
                HomeSection("Quick picks", quick, browseId = "FEmusic_quickpicks"),
                HomeSection(
                    "Forgotten favourites",
                    (1..10).map { song("forgotten-$it", "Forgotten $it", "UCforgotten", "Forgotten Artist") },
                    browseId = "FEmusic_forgotten_favorites",
                ),
                HomeSection("New releases", youtubeAlbums, browseId = "FEmusic_new_releases"),
            )
        source.recapMap =
            mapOf(
                2023 to (1..60).map { song("recap23-$it", "Recap 2023 $it", "UCrecap", "Recap Artist") },
                2024 to (1..60).map { song("recap24-$it", "Recap 2024 $it", "UCrecap", "Recap Artist") },
            )
    }

    private fun richFacts(): ListeningFacts = factsOf(extraLeaderPlays = 0)

    private fun richerFacts(): ListeningFacts = factsOf(extraLeaderPlays = 40)

    private fun factsOf(
        extraLeaderPlays: Int,
        includeOldPlay: Boolean = true,
    ): ListeningFacts {
        val songs = ArrayList<KnownSong>()
        val artists = ArrayList<KnownArtist>()

        fun addLeader(
            id: String,
            name: String,
            plays: Int,
            count: Int,
        ) {
            repeat(count) { index ->
                val value = song("$id-s$index", "Song $id $index", id, name, duration = 180L + index % 60, downloaded = index == 1)
                songs +=
                    KnownSong(
                        song = value,
                        ids = setOf(value.id),
                        plays = 1 + index % 5,
                        latestPossiblePlay = now.toEpochMilliseconds() - (index % 5).toLong() * DAY_MS,
                        liked = index % 7 == 0,
                        downloaded = value.downloadedAt != null,
                    )
            }
            artists += KnownArtist(id, name, null, plays + extraLeaderPlays, count, count / 3)
        }

        addLeader("UCleader1", "Leader One", 9, 300)
        addLeader("UCleader2", "Leader Two", 5, 80)
        addLeader("UCleader3", "Leader Three", 3, 40)
        repeat(8) { number ->
            val id = "UCdeep${number + 1}"
            val name = "Deep ${number + 1}"
            repeat(2) { index ->
                val value = song("$id-s$index", "Deep song $id $index", id, name)
                songs += KnownSong(value, setOf(value.id), 1, now.toEpochMilliseconds() - DAY_MS, false, false)
            }
            artists += KnownArtist(id, name, null, 1, 2, 0)
        }
        val back = song("UCback-s0", "Old Favourite", "UCback", "Come Back Artist", duration = 210, downloaded = true)
        if (includeOldPlay) {
            songs +=
                KnownSong(
                    song = back,
                    ids = setOf(back.id),
                    plays = 7,
                    latestPossiblePlay = now.toEpochMilliseconds() - 90L * DAY_MS,
                    liked = true,
                    downloaded = true,
                )
            artists += KnownArtist("UCback", "Come Back Artist", null, 2, 1, 1)
        }
        return ListeningFacts(songs, artists, now.toEpochMilliseconds() - 30L * DAY_MS)
    }

    private fun otherFacts(): ListeningFacts {
        val value = song("other-known", "Other Song", "UCother", "Other Leader")
        return ListeningFacts(
            songs = listOf(KnownSong(value, setOf(value.id), 3, now.toEpochMilliseconds() - DAY_MS, false, false)),
            artists = listOf(KnownArtist("UCother", "Other Leader", null, 5, 1, 0)),
            coveredSince = now.toEpochMilliseconds() - 30L * DAY_MS,
        )
    }

    private fun song(
        id: String,
        title: String = "Song $id",
        artistId: String = "UCa",
        artistName: String = "Artist $artistId",
        duration: Long? = 200L,
        downloaded: Boolean = false,
    ): SongItem =
        SongItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(artistId, artistName)),
            album = AlbumTiny("alb", "Album"),
            duration = duration,
            downloadedAt = if (downloaded) 1L else null,
        )

    private fun album(
        id: String,
        title: String,
        year: String? = "2026",
        artistId: String = "UCleader1",
        type: String = "Album",
    ): AlbumItem =
        AlbumItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(artistId, "Artist $artistId")),
            year = year,
            type = type,
            songCount = 6,
        )

    private fun page(
        artist: ArtistItem,
        popular: List<SongItem> = emptyList(),
        albums: List<AlbumItem> = emptyList(),
        similar: List<ArtistItem> = emptyList(),
    ): ArtistPageResult {
        val sections = LinkedHashMap<String, List<YTItem>>()
        sections["header"] = listOf(artist)
        if (popular.isNotEmpty()) sections["Songs"] = popular
        if (albums.isNotEmpty()) sections["Albums"] = albums
        if (similar.isNotEmpty()) sections["Fans might also like"] = similar
        return ArtistPageResult(sections)
    }

    private class FakePicksSource : HomePicksSource {
        var factsValue = ListeningFacts(emptyList(), emptyList(), null)
        var offline = false
        var accountId = "account-a"
        var home: List<HomeSection> = emptyList()
        var recapMap: Map<Int, List<SongItem>> = emptyMap()
        var releaseList: List<AlbumItem> = emptyList()
        val pages = HashMap<String, ArtistPageResult>()
        val radios = HashMap<String, List<SongItem>>()
        val albumLists = HashMap<String, List<SongItem>>()
        val detailSongs = HashMap<String, SongItem>()
        var fail: (String) -> Boolean = { false }
        var delayMs = 0L
        val gates = HashMap<String, CompletableDeferred<Unit>>()
        val calls = mutableListOf<String>()
        var inFlight = 0
        var maxInFlight = 0
        var radioInFlight = 0
        var maxRadioInFlight = 0

        private suspend fun <T> call(
            name: String,
            value: () -> T,
        ): T {
            calls += name
            inFlight++
            if (inFlight > maxInFlight) maxInFlight = inFlight
            if (name.startsWith("radio:")) {
                radioInFlight++
                if (radioInFlight > maxRadioInFlight) maxRadioInFlight = radioInFlight
            }
            try {
                gates[name]?.await()
                if (delayMs > 0) delay(delayMs)
                if (fail(name)) throw IllegalStateException("failed request")
                return value()
            } finally {
                inFlight--
                if (name.startsWith("radio:")) radioInFlight--
            }
        }

        override suspend fun facts(now: Long): ListeningFacts = call("facts") { factsValue }

        override suspend fun artist(id: String): ArtistPageResult = call("artist:$id") { pages[id] ?: ArtistPageResult(emptyMap()) }

        override suspend fun artistRadio(id: String): List<SongItem> = call("radio:$id") { radios[id].orEmpty() }

        override suspend fun album(id: String): List<SongItem> = call("album:$id") { albumLists[id].orEmpty() }

        override suspend fun songDetails(id: String): SongItem? = call("details:$id") { detailSongs[id] }

        override suspend fun homeSections(): List<HomeSection> = call("home") { home }

        override suspend fun recaps(): Map<Int, List<SongItem>> = call("recaps") { recapMap }

        override suspend fun newReleases(): List<AlbumItem> = call("releases") { releaseList }

        override fun account(): String = accountId

        override fun online(): Boolean = !offline
    }
}
