/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T44: three picks for today and the songs the owner used to play, from plain facts and a date.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.MUSIC_VIDEO_TYPE_OMV
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlinx.serialization.encodeToString
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TodayPicksTest {
    private val day = LocalDate(2026, 12, 11)
    private val now = 1_800_000_000_000L

    @Test
    fun goDeeperIsForArtistsKnownByThreeSongsOrFewer() {
        val facts =
            facts(
                songs =
                    listOf(known(song("b1", "B one", "B"))) +
                        (1..3).map { known(song("c$it", "C $it", "C")) } +
                        (1..4).map { known(song("d$it", "D $it", "D")) } +
                        (1..2).map { known(song("e$it", "E $it", "E"), liked = true) },
                artists =
                    listOf(
                        KnownArtist("UCA", "A", null, plays90 = 12, songsPlayed90 = 0, likedSongs = 0),
                        KnownArtist("UCB", "B", null, plays90 = 5, songsPlayed90 = 1, likedSongs = 0),
                        KnownArtist("UCC", "C", null, plays90 = 9, songsPlayed90 = 3, likedSongs = 0),
                        KnownArtist("UCD", "D", null, plays90 = 7, songsPlayed90 = 4, likedSongs = 0),
                        KnownArtist("UCE", "E", null, plays90 = 0, songsPlayed90 = 0, likedSongs = 2),
                    ),
            )
        assertEquals(listOf("UCC", "UCB", "UCE"), deeperArtists(facts).map { it.id })

        // The count is checked again where the album is chosen, so a reason can never claim zero songs.
        val four = shelf(artist("UCD", "D"), albums = listOf(albumOf("d-album", "D album", artist("UCD", "D"))))
        val zero = shelf(artist("UCA", "A"), albums = listOf(albumOf("a-album", "A album", artist("UCA", "A"))))
        val three = shelf(artist("UCC", "C"), albums = listOf(albumOf("c-album", "C album", artist("UCC", "C"))))
        val songs =
            mapOf(
                "d-album" to listOf(song("d-new", "D new", "D")),
                "a-album" to listOf(song("a-new", "A new", "A")),
                "c-album" to listOf(song("c-new", "C new", "C")),
            )
        assertNull(goDeeper(listOf(four), songs, facts, emptyList(), day))
        assertNull(goDeeper(listOf(zero), songs, facts, emptyList(), day))
        val picked = goDeeper(listOf(three), songs, facts, emptyList(), day)
        assertEquals("c-album", picked?.item?.id)
        assertEquals("UCC", deeperArtists(facts).first().id)
        assertEquals(PickReason.FewSongs("C", 3), picked?.reason)
    }

    @Test
    fun goDeeperSkipsAlbumsWithASongTheOwnerKnows() {
        val c = artist("UCC", "C")
        val facts =
            facts(
                songs =
                    (1..2).map { known(song("c$it", "C $it", "C")) } +
                        known(song("single", "Song", "C")),
                artists = listOf(KnownArtist("UCC", "C", null, 9, 3, 0)),
            )
        val shelves = listOf(shelf(c, albums = listOf(albumOf("a1", "Known", c), albumOf("a2", "Unknown", c))))
        val albumSongs =
            mapOf(
                "a1" to listOf(song("video", "Song", "C")),
                "a2" to listOf(song("new1", "New", "C")),
            )
        val picked = goDeeper(shelves, albumSongs, facts, emptyList(), day)
        assertEquals(PickKind.GO_DEEPER, picked?.kind)
        assertEquals("a2", picked?.item?.id)
    }

    @Test
    fun anAlbumWhoseSongsAreNotLoadedIsNotOffered() {
        val c = artist("UCC", "C")
        val facts =
            facts(
                songs = (1..2).map { known(song("c$it", "C $it", "C")) },
                artists = listOf(KnownArtist("UCC", "C", null, 9, 2, 0)),
            )
        val shelves = listOf(shelf(c, albums = listOf(albumOf("a1", "Not loaded", c))))
        assertNull(goDeeper(shelves, emptyMap(), facts, emptyList(), day))
        assertNull(goDeeper(shelves, mapOf("a1" to emptyList()), facts, emptyList(), day))
    }

    @Test
    fun nearNeverOffersAnArtistTheOwnerLikes() {
        val favourite = KnownArtist("UCF", "F", null, 10, 5, 0)
        val facts =
            facts(
                songs = emptyList(),
                artists = listOf(favourite, KnownArtist("", "L", null, 0, 0, 3)),
            )
        val likedShelf = shelf(artist("UCL2", "L"), albums = listOf(albumOf("l1", "L album", artist("UCL2", "L"))))
        val newShelf = shelf(artist("UCN", "N"), albums = listOf(albumOf("n1", "N album", artist("UCN", "N"))))
        val picked = somewhereNear(favourite, listOf(likedShelf, newShelf), facts, emptyList(), day)
        assertEquals(PickKind.SOMEWHERE_NEAR, picked?.kind)
        assertEquals("n1", picked?.item?.id)
        assertEquals(PickReason.FansAlsoLike("UCF", "F", "N"), picked?.reason)
        assertNull(somewhereNear(favourite, listOf(likedShelf), facts, emptyList(), day))
    }

    @Test
    fun nearFavouriteIsOneOfTheTopFiveAndNotTheMixLeader() {
        val leaders = (1..7).map { KnownArtist("UC$it", "L$it", null, 10 - it, 5, 0) }
        val mix = leaders[0]
        val favourites = (0 until 10).map { offset -> nearFavourite(leaders, mix, day.plus(offset, DateTimeUnit.DAY)) }
        assertTrue(favourites.none { it?.id == mix.id })
        assertTrue(favourites.all { it == null || leaders.take(5).any { leader -> leader.id == it?.id } })
        assertEquals(leaders[0].id, nearFavourite(leaders.take(1), mix, day)?.id)
        assertNull(nearFavourite(emptyList(), mix, day))
    }

    @Test
    fun comeBackWantsSixtyDays() {
        fun playedDaysAgo(days: Long) =
            facts(
                songs = listOf(known(song("old", "Old", "A"), plays = 5).copy(latestPossiblePlay = now - days * DAY_MS)),
                artists = desiredArtists("A"),
            )
        assertNull(comeBack(playedDaysAgo(59), emptyMap(), emptyList(), emptyList(), now, day))
        assertEquals("old", comeBack(playedDaysAgo(60), emptyMap(), emptyList(), emptyList(), now, day)?.item?.id)
        assertEquals(PickReason.PlayedALot(5), comeBack(playedDaysAgo(60), emptyMap(), emptyList(), emptyList(), now, day)?.reason)
    }

    @Test
    fun comeBackFallsBackInOrder() {
        val old = known(song("old", "Old", "A"), plays = 5).copy(latestPossiblePlay = now - 90L * DAY_MS)
        val recap = song("recap", "Recap song", "R")
        val forgotten = song("forgot", "Forgotten", "G")
        val liked = song("liked", "Liked", "L")
        val history =
            facts(listOf(old, known(liked, liked = true)), desiredArtists("A", "L"), coveredSince = now - 30L * DAY_MS)
        val noHistory =
            facts(listOf(known(liked, liked = true)), desiredArtists("L"), coveredSince = now - 30L * DAY_MS)
        val recaps = mapOf(2023 to listOf(recap))

        assertEquals(PickReason.PlayedALot(5), comeBack(history, recaps, listOf(forgotten), emptyList(), now, day)?.reason)
        assertEquals(PickReason.FromRecap(2023), comeBack(noHistory, recaps, listOf(forgotten), emptyList(), now, day)?.reason)
        assertEquals(PickReason.YouTubeForgotten, comeBack(noHistory, emptyMap(), listOf(forgotten), emptyList(), now, day)?.reason)
        assertEquals(PickReason.LikedNotRecent, comeBack(noHistory, emptyMap(), emptyList(), emptyList(), now, day)?.reason)
    }

    @Test
    fun thisYearsRecapIsNotComingBack() {
        val facts = facts(artists = desiredArtists("A"))
        val thisYear = mapOf(day.year to listOf(song("recap", "Recap song", "R")))
        assertNull(comeBack(facts, thisYear, emptyList(), emptyList(), now, day))
        val older = mapOf(day.year - 2 to listOf(song("old-recap", "Old recap", "R")))
        assertEquals(
            PickReason.FromRecap(day.year - 2),
            comeBack(facts, older, emptyList(), emptyList(), now, day)?.reason,
        )
    }

    @Test
    fun recapYearIsReadFromAnyLanguage() {
        assertEquals(2023, recapYear("LRYR2023playlist", "2023 Recap"))
        assertEquals(2024, recapYear("LRYRwhatever", "Récap 2024"))
        assertEquals(2019, recapYear("LRYRwhatever", "Año 2019 en música"))
        assertEquals(2024, recapYear("VLLRYRwhatever", "2024 Recap"))
        assertNull(recapYear("VLPL2023", "2023"))
        assertNull(recapYear("LRYRwhatever", "Recap"))
        assertNull(recapYear("LRYRwhatever", "Live 20234"))
    }

    @Test
    fun likedIsNotUsedWithAShortHistory() {
        val liked = known(song("liked", "Liked", "L"), liked = true)

        fun factsCovering(days: Long) = facts(listOf(liked), desiredArtists("L"), coveredSince = now - days * DAY_MS)

        assertNull(comeBack(factsCovering(6), emptyMap(), emptyList(), emptyList(), now, day))
        assertNull(comeBack(facts(emptyList(), coveredSince = null), emptyMap(), emptyList(), emptyList(), now, day))
        assertEquals(
            PickReason.LikedNotRecent,
            comeBack(factsCovering(7), emptyMap(), emptyList(), emptyList(), now, day)?.reason,
        )
    }

    @Test
    fun aVideoPlayedYesterdayIsNotAComeBack() {
        val audio = song("audio", "Song", "A")
        val video = song("video", "Song", "A")
        val merged =
            KnownSong(
                song = audio,
                ids = setOf("audio", "video"),
                plays = 1,
                latestPossiblePlay = now - DAY_MS,
                liked = true,
                downloaded = false,
            )
        val facts = facts(listOf(merged), desiredArtists("A"), coveredSince = now - 400L * DAY_MS)
        assertNull(comeBack(facts, emptyMap(), emptyList(), emptyList(), now, day))
        assertNull(comeBack(facts, mapOf(2023 to listOf(video)), emptyList(), emptyList(), now, day))
    }

    @Test
    fun usedToPlayNeverUsesLikedAlone() {
        val liked =
            facts(
                listOf(known(song("liked", "Liked", "L"), liked = true), known(song("once", "Once", "L"), plays = 1)),
                desiredArtists("L"),
                coveredSince = now - 400L * DAY_MS,
            )
        assertTrue(usedToPlay(liked, emptyMap(), emptyList(), now, day, null).isEmpty())

        val played = known(song("old", "Old", "A"), plays = 6).copy(latestPossiblePlay = now - 120L * DAY_MS)
        val withHistory = facts(listOf(liked.songs.first(), played), desiredArtists("L", "A"))
        assertEquals(listOf("old"), usedToPlay(withHistory, emptyMap(), emptyList(), now, day, null).map { it.id })
    }

    @Test
    fun notTodayGivesAnotherOfTheSameKind() {
        val a = known(song("a", "A", "X"), plays = 5).copy(latestPossiblePlay = now - 90L * DAY_MS)
        val b = known(song("b", "B", "X"), plays = 5).copy(latestPossiblePlay = now - 91L * DAY_MS)
        val facts = facts(listOf(a, b), desiredArtists("X"))
        val first = comeBack(facts, emptyMap(), emptyList(), emptyList(), now, day)
        val second = comeBack(facts, emptyMap(), emptyList(), listOf(NotToday(first!!.item.id, day)), now, day)
        assertNotEquals(first.item.id, second?.item?.id)
        assertTrue(second?.item?.id == "a" || second?.item?.id == "b")
    }

    @Test
    fun notTodayLastsThirtyDays() {
        val only = known(song("only", "Only", "X"), plays = 5).copy(latestPossiblePlay = now - 90L * DAY_MS)
        val facts = facts(listOf(only), desiredArtists("X"))
        val hidden = listOf(NotToday("only", day))
        assertNull(comeBack(facts, emptyMap(), emptyList(), hidden, now, day.plus(1, DateTimeUnit.DAY)))
        assertNull(comeBack(facts, emptyMap(), emptyList(), hidden, now, day.plus(29, DateTimeUnit.DAY)))
        assertEquals("only", comeBack(facts, emptyMap(), emptyList(), hidden, now, day.plus(30, DateTimeUnit.DAY))?.item?.id)
        assertTrue(hidden.hides("only", day.plus(29, DateTimeUnit.DAY)))
        assertFalse(hidden.hides("only", day.plus(30, DateTimeUnit.DAY)))
        assertEquals(1, hidden.prunedOn(day.plus(29, DateTimeUnit.DAY)).size)
        assertTrue(hidden.prunedOn(day.plus(30, DateTimeUnit.DAY)).isEmpty())
    }

    @Test
    fun threePicksAreTheSameAllDay() {
        val c = artist("UCC", "C")
        val favourite = KnownArtist("UCF", "F", null, 10, 5, 0)
        val old = known(song("old", "Old", "A"), plays = 6).copy(latestPossiblePlay = now - 90L * DAY_MS)
        val facts =
            facts(
                listOf(old) + (1..2).map { known(song("c$it", "C $it", "C"), plays = 1) },
                listOf(favourite, KnownArtist("UCC", "C", null, 9, 3, 0)),
            )
        val shelves = listOf(shelf(c, albums = listOf(albumOf("a1", "Album", c, songCount = 8))))
        val near = listOf(shelf(artist("UCN", "N"), albums = listOf(albumOf("n1", "N album", artist("UCN", "N")))))
        val albumSongs = mapOf("a1" to listOf(song("new1", "New one", "C")))
        val recaps = mapOf(2023 to listOf(song("recap", "Recap song", "R")))
        val forgotten = listOf(song("forgot", "Forgotten", "G"))

        val first =
            listOf(
                goDeeper(shelves, albumSongs, facts, emptyList(), day),
                somewhereNear(favourite, near, facts, emptyList(), day),
                comeBack(facts, recaps, forgotten, emptyList(), now, day),
                usedToPlay(facts, recaps, forgotten, now, day, null),
            )
        val again =
            listOf(
                goDeeper(shelves, albumSongs, facts, emptyList(), day),
                somewhereNear(favourite, near, facts, emptyList(), day),
                comeBack(facts, recaps, forgotten, emptyList(), now, day),
                usedToPlay(facts, recaps, forgotten, now, day, null),
            )
        assertEquals(first, again)
        assertEquals("old", (first[2] as TodayPick).item.id)
        assertEquals("a1", (first[0] as TodayPick).item.id)
    }

    @Test
    fun shelvesAreReadByTypeNotByTitle() {
        val c = artist("UCC", "C")
        val near = artist("UCNear", "Near")
        val album = albumOf("al1", "Album one", c, songCount = 8)
        val single = albumOf("single1", "Single one", c, type = "Single", songCount = 2)
        val library = albumOf("lib1", "Library album", c, songCount = 9)
        val latest = albumOf("latest1", "Latest", c, songCount = 7)
        val video = song("vid1", "Video one", "C").copy(musicVideoType = MUSIC_VIDEO_TYPE_OMV)
        val top = song("top1", "Top one", "C")
        val other = song("other1", "Other one", "C")
        val page =
            ArtistPageResult(
                sections =
                    linkedMapOf<String, List<YTItem>>(
                        "header" to listOf(c),
                        "動画" to listOf(video),
                        "アルバム" to listOf(single, album),
                        "保存済み" to listOf(library),
                        "トップ" to listOf(top),
                        "曲" to listOf(other),
                        "似ている" to listOf(near, c),
                        "latest_release" to listOf(latest),
                    ),
                sectionBrowseIds =
                    mapOf<String, Pair<String?, String?>>(
                        "保存済み" to ("MPLAUCc" to null),
                        "トップ" to ("VLOLtop" to null),
                    ),
            )
        val shelf = page.toShelf(c)
        assertEquals(listOf("single1", "al1"), shelf.albums.map { it.id })
        assertEquals(listOf("top1"), shelf.songs.map { it.id })
        assertEquals(listOf("UCNear"), shelf.similar.map { it.id })
        assertEquals(listOf("al1", "single1"), albumsToFetch(listOf(shelf), emptyList(), day).map { it.id })
    }

    @Test
    fun anAlbumOnTwoShelvesIsFetchedOnce() {
        val c = artist("UCC", "C")
        val d = artist("UCD", "D")
        val shared = albumOf("shared", "Shared", c)
        val shelves = listOf(shelf(c, albums = listOf(shared)), shelf(d, albums = listOf(shared)))
        assertEquals(listOf("shared"), albumsToFetch(shelves, emptyList(), day).map { it.id })
        val nine = (1..9).map { shelf(artist("UC$it", "S$it"), albums = listOf(albumOf("a$it", "A", c))) }
        assertEquals(6, albumsToFetch(nine, emptyList(), day).size)
    }

    @Test
    fun everyRecapSongGetsItsDay() {
        val facts = facts(artists = desiredArtists("R"))
        val recaps = mapOf(2023 to (1..100).map { song("recap$it", "Recap $it", "R") })
        for (start in 0 until 4) {
            val seen = HashSet<String>()
            for (offset in 0 until 365) {
                val date = LocalDate(2026, 1, 1).plus(start * 37 + offset, DateTimeUnit.DAY)
                seen += comeBack(facts, recaps, emptyList(), emptyList(), now, date)!!.item.id
            }
            assertTrue(seen.size >= 90, "start $start: ${seen.size} different songs")
        }
    }

    @Test
    fun usedToPlayChangesFromDayToDay() {
        val facts = facts(artists = desiredArtists("R"))
        val recaps =
            mapOf(
                2023 to (1..100).map { song("a$it", "A $it", "R") },
                2024 to (1..100).map { song("b$it", "B $it", "R") },
            )
        for (start in 0 until 4) {
            val seen = HashSet<String>()
            var previous = emptySet<String>()
            var shared = 0
            for (offset in 0 until 60) {
                val date = LocalDate(2026, 1, 1).plus(start * 23 + offset, DateTimeUnit.DAY)
                val today = usedToPlay(facts, recaps, emptyList(), now, date, null).map { it.id }
                assertEquals(4, today.size)
                seen += today
                shared += today.count { it in previous }
                previous = today.toSet()
            }
            assertTrue(seen.size >= 100, "start $start: ${seen.size} different songs")
            assertTrue(shared / 59.0 < 1.0, "start $start: ${shared / 59.0} shared on average")
        }
    }

    @Test
    fun favouritesAndStrangersAreNotPaired() {
        val leaders = (1..5).map { KnownArtist("UCL$it", "L$it", null, 10, 5, 0) }
        val facts = facts(artists = leaders)
        val strangers =
            (1..10).map { number ->
                val stranger = artist("UCS$number", "S$number")
                shelf(stranger, albums = listOf(albumOf("s$number", "S$number album", stranger)))
            }
        val pairs = HashSet<String>()
        for (start in 0 until 4) {
            for (offset in 0 until 365) {
                val date = LocalDate(2026, 1, 1).plus(start * 41 + offset, DateTimeUnit.DAY)
                val favourite = nearFavourite(leaders, leaderOfTheDay(leaders, date), date) ?: continue
                val near = somewhereNear(favourite, strangers, facts, emptyList(), date) ?: continue
                pairs += "${favourite.id}/${(near.reason as PickReason.FansAlsoLike).artist}"
            }
        }
        assertTrue(pairs.size >= 30, "${pairs.size} different pairs")
    }

    @Test
    fun hidingOneKeepsTheOrderOfTheRest() {
        val items = (1..30).map { "item$it" }
        for (start in 0 until 3) {
            val date = LocalDate(2026, 1, 1).plus(start * 13, DateTimeUnit.DAY)
            val order = items.inDayOrder(date, "a-place") { it }
            val hidden = order[7]
            val without = items.filterNot { it == hidden }.inDayOrder(date, "a-place") { it }
            assertEquals(order.filterNot { it == hidden }, without)
            assertNotEquals(order, items.inDayOrder(date, "another-place") { it })
        }
    }

    @Test
    fun oneArtistDoesNotUseUpEveryAlbumFetch() {
        val c = artist("UCC", "C")
        val albums = (1..6).map { albumOf("c$it", "C $it", c) }
        val others =
            (1..4).map { number ->
                val other = artist("UCO$number", "O$number")
                shelf(other, albums = listOf(albumOf("o$number", "O$number album", other)))
            }
        val shelves = listOf(shelf(c, albums = albums)) + others
        val chosen = HashSet<String>()
        for (offset in 0 until 10) {
            val date = LocalDate(2026, 1, 1).plus(offset, DateTimeUnit.DAY)
            val fetched = albumsToFetch(shelves, emptyList(), date)
            assertEquals(6, fetched.size)
            assertEquals(2, fetched.count { it.id.startsWith("c") })
            assertTrue(others.all { other -> fetched.any { it.id == other.albums.single().id } })
            chosen += fetched.filter { it.id.startsWith("c") }.map { it.id }
        }
        assertTrue(chosen.size >= 5, "${chosen.size} of the artist's albums")
    }

    @Test
    fun deeperArtistsTodayUsesTheWholePool() {
        val facts =
            facts(
                songs = (1..30).map { known(song("s$it", "S $it", "S$it")) },
                artists = (1..30).map { KnownArtist("UCS$it", "S$it", null, 30 - it, 1, 0) },
            )
        val all = deeperArtists(facts)
        assertEquals(30, all.size)
        val pool = all.take(20).mapTo(HashSet()) { it.id }
        val picked = HashSet<String>()
        for (offset in 0 until 60) {
            val date = LocalDate(2026, 1, 1).plus(offset, DateTimeUnit.DAY)
            val today = deeperArtistsToday(facts, date)
            assertEquals(5, today.size)
            assertTrue(today.all { it.id in pool })
            picked += today.map { it.id }
        }
        assertTrue(picked.size >= 18, "${picked.size} of the pool")
    }

    @Test
    fun todayPicksSurviveSavingAndLoading() {
        val json = homePicksJson
        val pick = TodayPick(PickKind.GO_DEEPER, albumOf("a1", "Album", artist("UCC", "C")), PickReason.FewSongs("C", 2))
        assertEquals(pick, json.decodeFromString<TodayPick>(json.encodeToString(pick)))
        val songPick = TodayPick(PickKind.COME_BACK, song("s1", "Song", "C"), PickReason.FromRecap(2023))
        assertEquals(songPick, json.decodeFromString<TodayPick>(json.encodeToString(songPick)))
        val hidden = NotToday("a1", day)
        val saved = json.encodeToString(hidden)
        assertTrue(saved.contains("2026-12-11"), saved)
        assertEquals(hidden, json.decodeFromString<NotToday>(saved))
        val reason = json.encodeToString<PickReason>(PickReason.YouTubeForgotten)
        assertEquals(PickReason.YouTubeForgotten, json.decodeFromString<PickReason>(reason))
    }

    private fun facts(
        songs: List<KnownSong> = emptyList(),
        artists: List<KnownArtist> = desiredArtists("A"),
        coveredSince: Long? = null,
    ) = ListeningFacts(songs, artists, coveredSince)

    private fun artist(
        id: String,
        name: String,
    ): ArtistItem = ArtistItem(id, name, null)

    private fun albumOf(
        id: String,
        title: String,
        artist: ArtistItem,
        type: String? = null,
        songCount: Int? = 10,
    ): AlbumItem =
        AlbumItem(
            id = id,
            title = title,
            thumbnail = null,
            artists = listOf(ArtistTiny(artist.id, artist.title)),
            type = type,
            songCount = songCount,
        )

    private fun shelf(
        artist: ArtistItem,
        albums: List<AlbumItem> = emptyList(),
        songs: List<SongItem> = emptyList(),
        similar: List<ArtistItem> = emptyList(),
    ): ArtistShelf = ArtistShelf(artist, albums, songs, similar)
}
