/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T43: leaders and the mix they make, all from plain facts and a date.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class YourMixTest {
    private val day = LocalDate(2026, 12, 11)

    @Test
    fun mostPlayedLeadThenMostLiked() {
        val facts =
            facts(
                artists =
                    listOf(
                        KnownArtist("UCplayed", "Played", null, plays90 = 5, songsPlayed90 = 3, likedSongs = 0),
                        KnownArtist("UClikedMost", "LikedMost", null, plays90 = 0, songsPlayed90 = 0, likedSongs = 8),
                        KnownArtist("UClikedSome", "LikedSome", null, plays90 = 0, songsPlayed90 = 0, likedSongs = 3),
                        KnownArtist("UCplayedOnce", "PlayedOnce", null, plays90 = 1, songsPlayed90 = 1, likedSongs = 0),
                        KnownArtist("", "NoPage", null, plays90 = 40, songsPlayed90 = 9, likedSongs = 9),
                    ),
            )
        assertEquals(
            listOf("UCplayed", "UClikedMost", "UClikedSome", "UCplayedOnce"),
            mixLeaders(facts).map { it.id },
        )
    }

    @Test
    fun leaderChangesDailyThroughTheTopFive() {
        val leaders = desiredArtists("A", "B", "C", "D", "E", "F")
        val first = leaderOfTheDay(leaders, day)
        val start = leaders.indexOfFirst { it.id == first?.id }
        val expected = (0 until 5).map { leaders[(start + it) % 5].name }
        assertEquals(expected, (0 until 5).map { leaderOfTheDay(leaders, day.plus(it, DateTimeUnit.DAY))?.name })
        assertEquals(first, leaderOfTheDay(leaders, day.plus(5, DateTimeUnit.DAY)))
        assertNotEquals(first, leaderOfTheDay(leaders, day.plus(1, DateTimeUnit.DAY)))
        assertEquals("A", leaderOfTheDay(desiredArtists("A"), day)?.name)
    }

    @Test
    fun aMixIsThirdsAndCountsWhatIsReallyNew() {
        val leader = KnownArtist("UCLeader", "Leader", null, 10, 10, 0)
        val other = KnownArtist("UCOther", "Other", null, 4, 4, 0)
        val facts =
            facts(
                songs =
                    (1..20).map { known(song("leader$it", "Leader $it", "Leader"), plays = it) } +
                        (1..20).map { known(song("other$it", "Other $it", "Other"), plays = it) },
                artists = listOf(leader, other),
            )
        val mix = buildMix(leader, mixLeaders(facts), facts, (1..20).map { song("fresh$it", "Fresh $it", "Fresh") }, day, offline = false)
        assertEquals(30, mix.songs.size)
        assertEquals(10, mix.songs.count { it.id.startsWith("leader") })
        assertEquals(10, mix.songs.count { it.id.startsWith("other") })
        assertEquals(10, mix.songs.count { it.id.startsWith("fresh") })
        assertEquals(10, mix.newToYou)
        assertEquals(mix.songs.count { it.id.startsWith("fresh") }, mix.newIds.size)
    }

    @Test
    fun freshSongsTheOwnerKnowsAreNotCountedAsNew() {
        val leader = KnownArtist("UCLeader", "Leader", null, 10, 10, 0)
        val facts =
            facts(
                songs = (1..20).map { known(song("leader$it", "Leader $it", "Leader"), plays = it) },
                artists = listOf(leader),
            )
        val fresh =
            listOf(
                song("video", "Leader 1 (Official Video)", "Leader"),
                song("fresh1", "Fresh 1", "Fresh"),
                song("fresh2", "Fresh 2", "Fresh"),
            )
        val mix = buildMix(leader, mixLeaders(facts), facts, fresh, day, offline = false)
        assertTrue("video" !in mix.songs.map { it.id })
        assertEquals(2, mix.newToYou)
        assertEquals(setOf("fresh1", "fresh2"), mix.newIds)
    }

    @Test
    fun sameDaySameMixNextDayAnother() {
        val leader = KnownArtist("UCLeader", "Leader", null, 10, 10, 0)
        val facts =
            facts(
                songs = (1..40).map { known(song("leader$it", "Leader $it", "Leader"), plays = 1) },
                artists = listOf(leader),
            )
        val fresh = (1..20).map { song("fresh$it", "Fresh $it", "Fresh") }
        val first = buildMix(leader, mixLeaders(facts), facts, fresh, day, offline = false)
        val again = buildMix(leader, mixLeaders(facts), facts, fresh, day, offline = false)
        val nextDay = buildMix(leader, mixLeaders(facts), facts, fresh, day.plus(1, DateTimeUnit.DAY), offline = false)
        assertEquals(first, again)
        assertNotEquals(first.songs.map { it.id }, nextDay.songs.map { it.id })
    }

    @Test
    fun nobodyButTheLeaderPlaysTwiceInARow() {
        val leader = KnownArtist("UCLeader", "Leader", null, 30, 10, 0)
        val facts =
            facts(
                songs =
                    (1..20).map { known(song("leader$it", "Leader $it", "Leader")) } +
                        listOf("B", "C", "D").flatMap { name ->
                            (1..10).map { known(song("$name$it", "$name $it", name)) }
                        },
                artists =
                    listOf(leader) +
                        listOf(
                            KnownArtist("UCB", "B", null, 8, 10, 0),
                            KnownArtist("UCC", "C", null, 6, 10, 0),
                            KnownArtist("UCD", "D", null, 5, 10, 0),
                        ),
            )
        val mix = buildMix(leader, mixLeaders(facts), facts, emptyList(), day, offline = false)
        assertEquals(30, mix.songs.size)
        mix.songs.zipWithNext().forEach { (first, second) ->
            val artist = second.artists.first().name
            if (artist != "Leader") {
                assertNotEquals(artist, first.artists.first().name, "twice in a row: ${mix.songs.map { it.id }}")
            }
        }
    }

    @Test
    fun oneArtistStillMakesAMix() {
        val leader = KnownArtist("UCLeader", "Leader", null, 4, 4, 0)
        val facts =
            facts(
                songs = (1..4).map { known(song("leader$it", "Leader $it", "Leader"), plays = 1) },
                artists = listOf(leader),
            )
        val mix = buildMix(leader, mixLeaders(facts), facts, emptyList(), day, offline = false)
        assertEquals(4, mix.songs.size)
        assertEquals(0, mix.newToYou)
        assertTrue(mix.newIds.isEmpty())
    }

    @Test
    fun onePlayIsEnoughForALeader() {
        val facts =
            facts(
                artists = listOf(KnownArtist("UCOnce", "Once", null, plays90 = 1, songsPlayed90 = 1, likedSongs = 0)),
            )
        assertEquals(listOf("UCOnce"), mixLeaders(facts).map { it.id })
    }

    @Test
    fun noHistoryNoLikesNoLeader() {
        val facts = facts()
        assertTrue(mixLeaders(facts).isEmpty())
        assertNull(leaderOfTheDay(mixLeaders(facts), day))
    }

    @Test
    fun offlineUsesDownloadsOnly() {
        val leader = KnownArtist("UCLeader", "Leader", null, 6, 6, 0)
        val facts =
            facts(
                songs =
                    (1..6).map { known(song("leader$it", "Leader $it", "Leader")) } +
                        (1..4).map { known(song("down$it", "Down $it", "Leader"), downloaded = true) },
                artists = listOf(leader),
            )
        val mix = buildMix(leader, mixLeaders(facts), facts, (1..20).map { song("fresh$it", "Fresh $it", "Fresh") }, day, offline = true)
        assertEquals(4, mix.songs.size)
        assertTrue(mix.songs.all { it.id.startsWith("down") })
        assertEquals(0, mix.newToYou)
    }

    @Test
    fun theFirstSongIsTheLeaders() {
        val leader = KnownArtist("UCLeader", "Leader", null, 10, 10, 0)
        val other = KnownArtist("UCOther", "Other", null, 8, 10, 0)
        val facts =
            facts(
                songs =
                    (1..20).map { known(song("leader$it", "Leader $it", "Leader"), plays = it) } +
                        (1..20).map { known(song("other$it", "Other $it", "Other"), plays = it) },
                artists = listOf(leader, other),
            )
        val fresh = (1..20).map { song("fresh$it", "Fresh $it", "Fresh") }
        val leaders = mixLeaders(facts)
        assertEquals(listOf("UCLeader", "UCOther"), leaders.map { it.id })
        for (offset in 0 until 6) {
            val date = day.plus(offset, DateTimeUnit.DAY)
            for (leading in leaders) {
                val mix = buildMix(leading, leaders, facts, fresh, date, offline = false)
                assertTrue(
                    isLeaderSong(mix.songs.first(), leading),
                    "day $date, leader ${leading.id}: first is ${mix.songs.first().id}",
                )
            }
        }
    }

    @Test
    fun leaderWithoutKnownSongsStartsWithAFreshOne() {
        val leader = KnownArtist("UCLeader", "Leader", null, 5, 0, 0)
        val other = KnownArtist("UCOther", "Other", null, 4, 3, 0)
        val facts =
            facts(
                songs = (1..5).map { known(song("other$it", "Other $it", "Other")) },
                artists = listOf(leader, other),
            )
        val fresh = (1..5).map { song("fresh$it", "Fresh $it", "Fresh") }
        val mix = buildMix(leader, mixLeaders(facts), facts, fresh, day, offline = false)
        assertEquals("fresh1", mix.songs.first().id)
    }

    @Test
    fun theLeaderNeverFillsMoreThanHalfAndTopUpsChangeDaily() {
        val leader = KnownArtist("UCLeader", "Leader", null, 40, 40, 0)
        val facts =
            facts(
                songs = (1..40).map { known(song("leader$it", "Leader $it", "Leader"), downloaded = true) },
                artists = listOf(leader),
            )
        val days = (0 until 10).map { day.plus(it, DateTimeUnit.DAY) }
        val mixes = days.map { buildMix(leader, listOf(leader), facts, emptyList(), it, offline = true) }
        mixes.forEach { mix -> assertEquals(15, mix.songs.size) }
        // Over ten days the songs come from the whole pool, not from the same few at its top.
        assertTrue(mixes.flatMap { it.songs }.distinctBy { it.id }.size > 30)
    }

    private fun facts(
        songs: List<KnownSong> = emptyList(),
        artists: List<KnownArtist> = emptyList(),
    ) = ListeningFacts(songs, artists, null)
}
