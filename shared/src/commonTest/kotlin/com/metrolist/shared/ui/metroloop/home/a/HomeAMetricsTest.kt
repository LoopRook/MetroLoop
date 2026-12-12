/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's page numbers against the measurements (research/style-a-measurements.md sections 1, 2 and 10). Names
 * here are invented.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.unit.dp
import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeAPodcasts
import com.metrolist.shared.ui.metroloop.home.picks.HomePicksState
import com.metrolist.shared.ui.metroloop.home.picks.NewRelease
import com.metrolist.shared.ui.metroloop.home.picks.PickKind
import com.metrolist.shared.ui.metroloop.home.picks.PickReason
import com.metrolist.shared.ui.metroloop.home.picks.ReleaseReason
import com.metrolist.shared.ui.metroloop.home.picks.TodayPick
import com.metrolist.shared.ui.metroloop.home.picks.WebStop
import com.metrolist.shared.ui.metroloop.home.picks.YourMix
import com.metrolist.shared.ui.metroloop.home.podcasts.DayGroup
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import com.metrolist.shared.ui.metroloop.home.side.HomeSide
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeAMetricsTest {
    private val artist = ArtistItem(id = "a", title = "Artist", thumbnail = null)
    private val otherArtist = ArtistItem(id = "b", title = "Other Artist", thumbnail = null)
    private val album = AlbumItem(id = "al", title = "Album", thumbnail = null, artists = emptyList())

    private fun song(id: String) = SongItem(id = id, title = "Song $id", thumbnail = null, artists = emptyList(), album = null)

    private fun full(used: Int = 3) =
        HomePicksState(
            mix = YourMix(leaderId = "a", songs = listOf(song("m")), newIds = emptySet()),
            today = listOf(TodayPick(PickKind.GO_DEEPER, album, PickReason.LikedNotRecent)),
            releases = listOf(NewRelease(album, ReleaseReason.ON_YOUTUBE_MUSIC, artistId = null, artist = null)),
            web = WebStop(centre = artist, around = listOf(otherArtist)),
            used = List(used) { song("u$it") },
        )

    @Test
    fun scenesScaleWithTheScreen() {
        assertEquals(1f, homeAMetrics(392f).scale)
        assertEquals(236.dp, homeAMetrics(392f).dp(236f))
        assertEquals(412.dp, homeAMetrics(412f).dp(392f))
    }

    @Test
    fun musicSectionsSitAtTheMeasuredPageY() {
        val s = homeASections(full())
        assertEquals(listOf(HomeAPart.MIX, HomeAPart.TODAY, HomeAPart.NEW, HomeAPart.WEB, HomeAPart.USED), s.map { it.part })
        assertEquals(0f, s[0].top)
        assertEquals(676f, s[0].height)
        // The heading is at 684 and the card ends at 1196.8.
        assertEquals(684f, s[1].top, 0.01f)
        assertEquals(512.8f, s[1].height, 0.01f)
        assertEquals(1236.8f, s[2].top, 0.01f)
        assertEquals(500f, s[2].height)
        // The web overlaps the end of New this week by 34.
        assertEquals(1702.8f, s[3].top, 0.01f)
        assertEquals(756f, s[3].height)
        assertEquals(2492.8f, s[4].top, 0.01f)
        // Heading 30.8, 12 gap, three rows of 66: ends at 2733.6.
        assertEquals(2733.6f, s[4].top + s[4].height, 0.01f)
    }

    @Test
    fun usedRowsGrowUpToFourAndNoneHidesThePart() {
        val four = homeASections(full(used = 4)).last()
        assertEquals(2492.8f + 30.8f + 12f + 4 * 66f, four.top + four.height, 0.01f)
        val one = homeASections(full(used = 1)).last()
        assertEquals(30.8f + 12f + 66f, one.height, 0.01f)
        assertTrue(homeASections(full(used = 0)).none { it.part == HomeAPart.USED })
    }

    @Test
    fun emptyPartsAreLeftOutAndTheRestCloseUp() {
        val noMix = homeASections(full().copy(mix = null))
        // The top row's 92 is reserved in front of the first part, then the heading's own 8.
        assertEquals(HomeAPart.TODAY, noMix.first().part)
        assertEquals(92f + 8f, noMix.first().top, 0.01f)
        val noToday = homeASections(full().copy(today = emptyList()))
        assertTrue(noToday.none { it.part == HomeAPart.TODAY })
        assertEquals(676f + 40f, noToday.first { it.part == HomeAPart.NEW }.top, 0.01f)
        val noNew = homeASections(full().copy(releases = emptyList()))
        assertEquals(1196.8f + 40f, noNew.first { it.part == HomeAPart.WEB }.top, 0.01f)
        assertTrue(homeASections(HomePicksState()).isEmpty())
    }

    @Test
    fun aWebWithNobodyAroundIsLeftOut() {
        val alone = full().copy(web = WebStop(centre = artist, around = emptyList()))
        assertTrue(homeASections(alone).none { it.part == HomeAPart.WEB })
    }

    @Test
    fun layoutHoldsWhilePicksArrive() {
        val before = homeASections(full().copy(mix = null))
        val held = stableHomeASections(before, full(), loading = true)
        assertEquals(before, held)
        assertEquals(homeASections(full()), stableHomeASections(before, full(), loading = false))
        // The very first refresh with nothing yet reserves the Your Mix slot.
        val first = stableHomeASections(null, HomePicksState(loading = true), loading = true)
        assertEquals(listOf(HomeAPart.MIX), first.map { it.part })
        assertTrue(stableHomeASections(null, HomePicksState(), loading = false).isEmpty())
    }

    // ---- podcast side ----

    private fun episode(id: String) =
        Episode(
            song =
                SongItem(
                    id = id,
                    title = "Episode $id",
                    thumbnail = null,
                    artists = listOf(ArtistTiny(null, "Invented Show")),
                    album = null,
                ),
            showId = "show",
            lengthMs = 40 * 60_000L,
            positionMs = 10 * 60_000L,
            lastPlayed = 1L,
        )

    private val show = PodcastItem(id = "show", title = "Invented Show", thumbnail = null)

    private fun podcasts() =
        PodcastHomeState(
            carryOn = listOf(episode("a"), episode("b")),
            newEpisodes = listOf(DayGroup(LocalDate(2026, 12, 10), List(3) { episode("n$it") })),
            shows = List(4) { show.copy(id = "s$it") to null },
            saved = listOf(episode("s")),
        )

    @Test
    fun podcastSectionsSitAtTheMeasuredPageYWithTheSwitch() {
        val s = homeAPodcastSections(podcasts(), HomeAPodcasts.SWITCH_AT_TOP)
        assertEquals(
            listOf(
                HomeAPodcastPart.TITLE,
                HomeAPodcastPart.CARRY_ON,
                HomeAPodcastPart.ALSO,
                HomeAPodcastPart.HOW_LONG,
                HomeAPodcastPart.NEW,
                HomeAPodcastPart.SHOWS,
            ),
            s.map { it.part },
        )
        assertEquals(104f, s[0].top)
        assertEquals(62.7f, s[0].height, 0.01f)
        assertEquals(188.7f, s[1].top, 0.01f)
        assertEquals(376f, s[1].height)
        assertEquals(598.7f, s[2].top, 0.01f)
        assertEquals(871f, s[3].top, 0.01f)
        assertEquals(1161.8f, s[4].top, 0.01f)
        assertEquals(500f, s[4].height)
        assertEquals(1695.8f, s[5].top, 0.01f)
        // The shows row ends at 1942.8; the measured scroll height is 2123.
        assertEquals(1942.8f, s[5].top + s[5].height, 0.01f)
    }

    @Test
    fun podcastSectionsWithTheBarButtonStartHigherAndLandFourLower() {
        val s = homeAPodcastSections(podcasts(), HomeAPodcasts.BUTTON_IN_BAR)
        assertEquals(94f, s[0].top)
        // The title box carries 14 of padding, so Carry on lands 4 below where the switch mode puts it.
        assertEquals(192.7f, s[1].top, 0.01f)
        assertEquals(598.7f + 4f, s[2].top, 0.01f)
        assertEquals(1695.8f + 4f, s[5].top, 0.01f)
    }

    @Test
    fun emptyPodcastPartsAreLeftOutButTheTitleStays() {
        assertEquals(
            listOf(HomeAPodcastPart.TITLE),
            homeAPodcastSections(PodcastHomeState(), HomeAPodcasts.SWITCH_AT_TOP).map { it.part },
        )
        val oneCard = podcasts().copy(carryOn = listOf(episode("a")))
        // Nothing else unfinished: no "Also unfinished", but the card stays.
        val s = homeAPodcastSections(oneCard, HomeAPodcasts.SWITCH_AT_TOP)
        assertTrue(s.none { it.part == HomeAPodcastPart.ALSO })
        assertTrue(s.any { it.part == HomeAPodcastPart.CARRY_ON })
        val noShows = homeAPodcastSections(podcasts().copy(shows = emptyList()), HomeAPodcasts.SWITCH_AT_TOP)
        assertTrue(noShows.none { it.part == HomeAPodcastPart.SHOWS })
        val noNew = homeAPodcastSections(podcasts().copy(newEpisodes = emptyList()), HomeAPodcasts.SWITCH_AT_TOP)
        assertTrue(noNew.none { it.part == HomeAPodcastPart.NEW })
        assertEquals(1161.8f, noNew.first { it.part == HomeAPodcastPart.SHOWS }.top, 0.01f)
    }

    @Test
    fun podcastLayoutHoldsWhileLoadingAndReservesCarryOn() {
        val held = homeAPodcastSections(podcasts(), HomeAPodcasts.SWITCH_AT_TOP)
        val growing = podcasts().copy(shows = emptyList())
        assertEquals(held, stableHomeAPodcastSections(held, growing, HomeAPodcasts.SWITCH_AT_TOP, loading = true))
        assertEquals(
            homeAPodcastSections(growing, HomeAPodcasts.SWITCH_AT_TOP),
            stableHomeAPodcastSections(held, growing, HomeAPodcasts.SWITCH_AT_TOP, loading = false),
        )
        val first =
            stableHomeAPodcastSections(null, PodcastHomeState(loading = true), HomeAPodcasts.SWITCH_AT_TOP, loading = true)
        assertEquals(listOf(HomeAPodcastPart.TITLE, HomeAPodcastPart.CARRY_ON), first.map { it.part })
    }

    // ---- the pinned top row ----

    @Test
    fun theMusicTopRowIsPinnedWhileYourMixShrinksThenScrollsAway() {
        assertEquals(0f, homeATopRowOffset(HomeSide.MUSIC, 0f, hasMix = true))
        assertEquals(0f, homeATopRowOffset(HomeSide.MUSIC, 241f, hasMix = true))
        // Measured: at scroll 400 it is at y -159.
        assertEquals(-159f, homeATopRowOffset(HomeSide.MUSIC, 400f, hasMix = true))
    }

    @Test
    fun withoutYourMixTheMusicTopRowScrollsFromTheStart() {
        // No Your Mix: the first part starts under the row, so the row must not stay pinned over it.
        assertEquals(-60f, homeATopRowOffset(HomeSide.MUSIC, 60f, hasMix = false))
        assertEquals(0f, homeATopRowOffset(HomeSide.MUSIC, 0f, hasMix = false))
        val noMix = homeASections(full().copy(mix = null))
        assertTrue(noMix.none { it.part == HomeAPart.MIX })
    }

    @Test
    fun howLongNeedsAnEpisodeWithAKnownLength() {
        val unknown = episode("u").copy(lengthMs = null, positionMs = null)
        val onlyUnknown = PodcastHomeState(carryOn = listOf(unknown), saved = listOf(unknown))
        assertTrue(homeAPodcastSections(onlyUnknown, HomeAPodcasts.SWITCH_AT_TOP).none { it.part == HomeAPodcastPart.HOW_LONG })
        assertTrue(homeAPodcastSections(podcasts(), HomeAPodcasts.SWITCH_AT_TOP).any { it.part == HomeAPodcastPart.HOW_LONG })
    }

    @Test
    fun thePodcastTopRowScrollsFromTheStart() {
        assertEquals(-120f, homeATopRowOffset(HomeSide.PODCASTS, 120f, hasMix = true))
        assertEquals(0f, homeATopRowOffset(HomeSide.PODCASTS, -10f, hasMix = true))
    }
}
