/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T45: the first-seen store and New this week, from plain facts and a date.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistTiny
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NewReleasesTest {
    private val day = LocalDate(2026, 12, 11)

    @Test
    fun firstCheckOfAnArtistIsNotNews() {
        val albums = (2015..2026).map { release("a$it", "Album $it", "A", "$it") }
        val store = ReleaseStore(startedOn = date(-7)).withArtistPage("UCA", albums, date(3))
        assertTrue(store.seen.all { it.old })
        assertTrue(newThisWeek(store, factsOf(artist("UCA", "A", plays = 9)), emptyMap(), date(3)).isEmpty())
        assertEquals(date(3), store.checked["UCA"])
    }

    @Test
    fun firstDayShowsEachArtistsNewestFromThisYear() {
        val a = listOf(release("a2025", "A 2025", "A", "2025"), release("a2026", "A 2026", "A", "2026"))
        val b = listOf(release("b2026", "B 2026", "B", "2026"), release("b2014", "B 2014", "B", "2014"))
        val store =
            ReleaseStore()
                .withArtistPage("UCA", a, day)
                .withArtistPage("UCB", b, day)
        val news =
            newThisWeek(
                store,
                factsOf(artist("UCA", "A", plays = 1), artist("UCB", "B", plays = 1)),
                emptyMap(),
                day,
            )
        assertEquals(setOf("a2026", "b2026"), news.map { it.album.id }.toSet())
        assertEquals(
            mapOf("a2026" to false, "a2025" to true, "b2026" to false, "b2014" to true),
            store.seen.associate { it.album.id to it.old },
        )
    }

    @Test
    fun aReleaseThatAppearsLaterIsNewForSevenDays() {
        val store = ReleaseStore(startedOn = day).withArtistPage("UCA", emptyList(), day)
        val later = store.withArtistPage("UCA", listOf(release("late", "Late", "A")), date(5))
        val facts = factsOf(artist("UCA", "A", plays = 2))
        assertEquals(listOf("late"), newThisWeek(later, facts, emptyMap(), date(5)).map { it.album.id })
        assertEquals(1, newThisWeek(later, facts, emptyMap(), date(11)).size)
        assertTrue(newThisWeek(later, facts, emptyMap(), date(12)).isEmpty())
    }

    @Test
    fun theSameReleaseFromBothListsIsShownOnce() {
        val clean = release("clean", "Same Album", "A")
        val explicit = release("explicit", "Same Album", "A", explicit = true)
        val store =
            ReleaseStore()
                .withArtistPage("UCA", listOf(clean), day)
                .withYouTubeList(listOf(explicit), day)
        val news = newThisWeek(store, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day)
        assertEquals(1, news.size)
        assertEquals("explicit", news.single().album.id)
    }

    @Test
    fun youTubeFillsUpToSixAtTheEnd() {
        val four = listOf("A", "B", "C", "D")
        val fourFacts = factsOf(*four.map { artist("UC$it", it, plays = 2) }.toTypedArray())
        var store = ReleaseStore()
        for (name in four) {
            store = store.withArtistPage("UC$name", listOf(release("own$name", "$name Album", name)), day)
        }
        val youtube = (1..9).map { release("yt$it", "YT $it", "YT$it") }
        val news = newThisWeek(store.withYouTubeList(youtube, day), fourFacts, emptyMap(), day)
        assertEquals(6, news.size)
        assertEquals(4, news.count { it.reason != ReleaseReason.ON_YOUTUBE_MUSIC })
        assertTrue(news.takeLast(2).all { it.reason == ReleaseReason.ON_YOUTUBE_MUSIC })

        val seven = four + listOf("E", "F", "G")
        val sevenFacts = factsOf(*seven.map { artist("UC$it", it, plays = 2) }.toTypedArray())
        var full = ReleaseStore()
        for (name in seven) {
            full = full.withArtistPage("UC$name", listOf(release("own$name", "$name Album", name)), day)
        }
        val fullNews = newThisWeek(full.withYouTubeList(youtube, day), sevenFacts, emptyMap(), day)
        assertEquals(7, fullNews.size)
        assertEquals(0, fullNews.count { it.reason == ReleaseReason.ON_YOUTUBE_MUSIC })
    }

    @Test
    fun expiredReleasesNeverComeBack() {
        val store = ReleaseStore(startedOn = date(-10)).withArtistPage("UCA", emptyList(), date(-10))
        val first = store.withArtistPage("UCA", listOf(release("old", "Old News", "A")), day)
        val facts = factsOf(artist("UCA", "A", plays = 2))
        assertEquals(1, newThisWeek(first, facts, emptyMap(), day).size)
        val later = first.withYouTubeList(listOf(release("old", "Old News", "A")), date(60))
        assertTrue(newThisWeek(later, facts, emptyMap(), date(60)).isEmpty())
        assertTrue(later.seen.any { it.album.id == "old" })
    }

    @Test
    fun anOldAlbumFoundLaterIsNotNews() {
        val store = ReleaseStore(startedOn = date(1), checked = mapOf("UCA" to date(4)))
        val later = store.withArtistPage("UCA", listOf(release("old", "Old Album", "A", "2014")), date(5))
        assertTrue(newThisWeek(later, factsOf(artist("UCA", "A", plays = 3)), emptyMap(), date(5)).isEmpty())
        assertTrue(later.seen.single { it.album.id == "old" }.old)
    }

    @Test
    fun aFirstCheckDoesNotHideYouTubesNews() {
        val album = release("a", "A Album", "A")
        val afterPage = ReleaseStore(startedOn = date(-2)).withArtistPage("UCA", listOf(album), date(3))
        assertTrue(afterPage.seen.single().old)
        val afterYouTube = afterPage.withYouTubeList(listOf(album), date(3))
        val news = newThisWeek(afterYouTube, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), date(3))
        assertEquals(listOf("a"), news.map { it.album.id })
        assertEquals(ReleaseReason.YOU_PLAYED, news.single().reason)
        assertEquals("A", news.single().artist)
    }

    @Test
    fun aYouTubeReleaseByAnArtistTheyPlaySaysSo() {
        val store = ReleaseStore().withYouTubeList(listOf(release("yt", "Fresh", "A")), day)
        val news = newThisWeek(store, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day)
        assertEquals(ReleaseReason.YOU_PLAYED, news.single().reason)
        assertEquals("A", news.single().artist)
    }

    @Test
    fun anotherArtistWithTheSameNameIsNotTheOneTheyPlay() {
        fun reasonWith(knownId: String): ReleaseReason {
            val store = ReleaseStore().withYouTubeList(listOf(release("yt", "Fresh", "Nova")), day)
            return newThisWeek(store, factsOf(artist(knownId, "Nova", plays = 5)), emptyMap(), day).single().reason
        }
        assertEquals(ReleaseReason.ON_YOUTUBE_MUSIC, reasonWith("UCother"))
        assertEquals(ReleaseReason.YOU_PLAY_A_LOT, reasonWith("LA123"))
        assertEquals(ReleaseReason.YOU_PLAY_A_LOT, reasonWith(""))
    }

    @Test
    fun aNameWithNothingLeftAfterCleaningMatchesNobody() {
        val store = ReleaseStore().withYouTubeList(listOf(release("yt", "Fresh", "!!!")), day)
        val news = newThisWeek(store, factsOf(artist("", "???", plays = 5)), emptyMap(), day)
        assertEquals(ReleaseReason.ON_YOUTUBE_MUSIC, news.single().reason)
    }

    @Test
    fun aYouTubeReleaseByASimilarArtistNamesTheFavourite() {
        val store = ReleaseStore().withYouTubeList(listOf(release("yt", "Fresh", "S")), day)
        val news = newThisWeek(store, factsOf(), mapOf("UCS" to "Favourite"), day)
        assertEquals(ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY, news.single().reason)
        assertEquals("Favourite", news.single().artist)
    }

    @Test
    fun neverMoreThanTwentyPagesADay() {
        val facts = factsOf(*(1..60).map { artist("UCP$it", "P$it", plays = 100 - it) }.toTypedArray())
        var store = ReleaseStore()
        var total = 0
        repeat(5) {
            val batch = artistsToCheck(facts, store, day)
            total += batch.size
            store = store.copy(checked = store.checked + batch.associate { it.id to day })
        }
        assertEquals(20, total)
        assertTrue(artistsToCheck(facts, store, day).isEmpty())
    }

    @Test
    fun anAlbumNamedAfterItsSingleIsNews() {
        val single = release("single", "X", "A", type = "Single")
        val album = release("album", "X", "A", type = "Album")
        val store =
            ReleaseStore(startedOn = date(-20), checked = mapOf("UCA" to date(-11)))
                .withArtistPage("UCA", listOf(single), date(-10))
        val slimmed = store.withArtistPage("UCA", emptyList(), day)
        val slim = slimmed.seen.single { it.album.id == "single" }.album
        assertEquals("Single", slim.type)
        assertEquals(null, slim.thumbnail)
        val withAlbum = slimmed.withArtistPage("UCA", listOf(album), day)
        val news = newThisWeek(withAlbum, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day)
        assertEquals(listOf("album"), news.map { it.album.id })

        val untyped = release("u1", "Same", "A", type = null)
        val typed = release("u2", "Same", "A", type = "Album")
        val same =
            ReleaseStore()
                .withArtistPage("UCA", listOf(untyped), day)
                .withArtistPage("UCA", listOf(typed), day)
        assertEquals(1, newThisWeek(same, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day).size)
    }

    @Test
    fun sameTitleWithDifferentTypesStaysApart() {
        val seen =
            listOf(
                SeenRelease(release("single", "X", "A", type = "Single"), day, null, old = false),
                SeenRelease(release("album", "X", "A", type = "Album"), day, null, old = false),
            )
        val store = ReleaseStore(startedOn = day, seen = seen)
        val news = newThisWeek(store, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day)
        assertEquals(listOf("single", "album"), news.map { it.album.id })
    }

    @Test
    fun youtubeTurnsAnyRecentOldReleaseIntoNews() {
        val store =
            ReleaseStore(startedOn = date(-20))
                .withArtistPage("UCA", listOf(release("a", "A Album", "A")), date(-10))
        assertTrue(store.seen.single().old)
        val later = store.withYouTubeList(listOf(release("a", "A Album", "A")), date(-9))
        val news = newThisWeek(later, factsOf(artist("UCA", "A", plays = 2)), emptyMap(), date(-9))
        assertEquals(listOf("a"), news.map { it.album.id })

        val expired =
            ReleaseStore(startedOn = date(-30))
                .withArtistPage("UCB", listOf(release("b", "B Album", "B")), date(-8))
        assertTrue(expired.seen.single().old)
        val hidden = expired.withYouTubeList(listOf(release("b", "B Album", "B")), date(-1))
        assertTrue(hidden.seen.single().old)
        assertTrue(newThisWeek(hidden, factsOf(artist("UCB", "B", plays = 2)), emptyMap(), date(-1)).isEmpty())
    }

    @Test
    fun aFailedPageIsTriedAgain() {
        val facts = factsOf(artist("UCA", "A", plays = 5), artist("UCB", "B", plays = 3))
        val store = ReleaseStore(checked = mapOf("UCA" to day))
        assertEquals(listOf("UCB"), artistsToCheck(facts, store, day).map { it.id })
        assertEquals(listOf("UCB"), artistsToCheck(facts, store, day).map { it.id })
        val done = store.withArtistPage("UCB", emptyList(), day)
        assertTrue(artistsToCheck(facts, done, day).isEmpty())
    }

    @Test
    fun artistsToCheckTakesPlayedThenLikedAndSkipsPagesWithoutAnId() {
        val played = (1..5).map { artist("UCP$it", "P$it", plays = 10 - it) }
        val liked = (1..30).map { artist("UCL$it", "L$it", liked = 100 - it) }
        val madeUp = artist("LA1", "Made Up", plays = 50)
        val facts = factsOf(*(played + liked + madeUp).toTypedArray())
        val check = artistsToCheck(facts, ReleaseStore(), day)
        assertEquals(20, check.size)
        assertEquals((1..5).map { "P$it" }, check.take(5).map { it.name })
        assertEquals((1..15).map { "L$it" }, check.drop(5).map { it.name })
        val done = ReleaseStore(checked = mapOf("UCP1" to day))
        assertTrue(artistsToCheck(facts, done, day).none { it.id == "UCP1" })
    }

    @Test
    fun similarArtistsAreNamedByTheirFavourite() {
        val store = ReleaseStore().withArtistPage("UCS", listOf(release("s", "S Album", "S")), day)
        val news = newThisWeek(store, factsOf(), mapOf("UCS" to "Favourite"), day)
        assertEquals(ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY, news.single().reason)
        assertEquals("Favourite", news.single().artist)
    }

    @Test
    fun anArtistAppearsAtMostTwice() {
        val store = ReleaseStore(startedOn = date(-2), checked = mapOf("UCA" to date(-2)))
        val albums = (1..3).map { release("a$it", "Album $it", "A") }
        val news = newThisWeek(store.withArtistPage("UCA", albums, day), factsOf(artist("UCA", "A", plays = 2)), emptyMap(), day)
        assertEquals(listOf("a1", "a2"), news.map { it.album.id })
    }

    @Test
    fun storeSurvivesSavingAndLoading() {
        val store =
            ReleaseStore(
                startedOn = date(3),
                seen = listOf(SeenRelease(release("one", "One", "A", explicit = true), date(3), "UCA", old = false)),
                checked = mapOf("UCA" to date(3)),
            )
        val json = releaseStoreJson.encodeToString(store)
        assertEquals(store, releaseStoreJson.decodeFromString<ReleaseStore>(json))
        val unknown = """{"startedOn":"2026-12-11","seen":[],"checked":{},"future":true}"""
        assertEquals(day, releaseStoreJson.decodeFromString<ReleaseStore>(unknown).startedOn)
    }

    private fun date(offset: Int): LocalDate = LocalDate.fromEpochDays(day.toEpochDays() + offset)

    private fun artist(
        id: String,
        name: String,
        plays: Int = 0,
        liked: Int = 0,
    ): KnownArtist = KnownArtist(id, name, null, plays, if (plays > 0) 1 else 0, liked)

    private fun factsOf(vararg artists: KnownArtist): ListeningFacts = ListeningFacts(emptyList(), artists.toList(), null)

    private fun release(
        id: String,
        title: String,
        artist: String,
        year: String? = "2026",
        explicit: Boolean = false,
        type: String? = "Album",
    ): AlbumItem =
        AlbumItem(
            id = id,
            title = title,
            thumbnail = "https://example.test/$id",
            artists = listOf(ArtistTiny("UC$artist", artist)),
            year = year,
            isExplicit = explicit,
            type = type,
            songCount = 10,
            duration = 1_000,
        )
}
