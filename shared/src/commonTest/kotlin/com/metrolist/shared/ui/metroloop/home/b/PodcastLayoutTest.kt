/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T57: the podcast side's pure numbers: where each part goes, the dial's ticks, the depth of the time panels.
 * Names here are invented.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.HomeTopButtons
import com.metrolist.shared.ui.metroloop.home.podcasts.DayGroup
import com.metrolist.shared.ui.metroloop.home.podcasts.Episode
import com.metrolist.shared.ui.metroloop.home.podcasts.PodcastHomeState
import com.metrolist.shared.ui.metroloop.home.podcasts.TimeChoice
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PodcastLayoutTest {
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

    private val day = LocalDate(2026, 12, 10)
    private val show = PodcastItem(id = "show", title = "Invented Show", thumbnail = null)

    private fun full(
        newRows: Int = 3,
        shows: Int = 4,
    ) = PodcastHomeState(
        carryOn = listOf(episode("a"), episode("b")),
        newEpisodes = listOf(DayGroup(day, List(newRows) { episode("n$it") })),
        shows = List(shows) { show.copy(id = "s$it") to null },
        saved = listOf(episode("s")),
    )

    @Test
    fun sectionsSitWhereTheMockupPutsThem() {
        val sections = podcastSections(full(), HomeTopButtons.WITH_NAMES)
        assertEquals(listOf(PodcastPart.CARRY_ON, PodcastPart.TIME, PodcastPart.NEW, PodcastPart.SHOWS), sections.map { it.part })
        assertEquals(0f, sections[0].top)
        assertEquals(704f, sections[0].height)
        // The heading of "How long have you got?" is at 734 (30 under its part's top), its scene at 780.
        assertEquals(704f, sections[1].top)
        assertEquals(734f, sections[1].top + PODCAST_TIME_HEADING_TOP)
        assertEquals(780f, sections[1].top + PODCAST_TIME_SCENE_TOP, 0.5f)
        // New episodes: heading at 1218, three rows from 1264 to 1492.
        assertEquals(1218f, sections[2].top + PODCAST_LIST_HEADING_TOP, 0.5f)
        assertEquals(1264f, sections[2].top + PODCAST_LIST_ROWS_TOP, 0.5f)
        assertEquals(1492f, sections[2].top + sections[2].height, 0.5f)
        // Your shows: heading 1526, grid 1572 to 2014 (two rows of 212 and a gap of 18).
        assertEquals(1526f, sections[3].top + PODCAST_LIST_HEADING_TOP, 0.5f)
        assertEquals(1572f, sections[3].top + PODCAST_LIST_ROWS_TOP, 0.5f)
        assertEquals(2014f, sections[3].top + sections[3].height, 0.5f)
    }

    @Test
    fun moreRowsMakeTheListsTaller() {
        val sections = podcastSections(full(newRows = 5, shows = 5), HomeTopButtons.WITH_NAMES)
        assertEquals(76f * 5, sections[2].height - PODCAST_LIST_ROWS_TOP)
        // Five shows are three grid rows.
        assertEquals(3 * 212f + 2 * 18f, sections[3].height - PODCAST_LIST_ROWS_TOP)
    }

    @Test
    fun emptyPartsAreLeftOutAndTheRestClosesUp() {
        val noShows = podcastSections(full().copy(shows = emptyList()), HomeTopButtons.WITH_NAMES)
        assertEquals(listOf(PodcastPart.CARRY_ON, PodcastPart.TIME, PodcastPart.NEW), noShows.map { it.part })

        val noNews = podcastSections(full().copy(newEpisodes = emptyList()), HomeTopButtons.WITH_NAMES)
        assertEquals(listOf(PodcastPart.CARRY_ON, PodcastPart.TIME, PodcastPart.SHOWS), noNews.map { it.part })
        assertEquals(1184f, noNews[2].top)

        // Without Carry on the top row's 92 is kept free in front of the first part.
        val noCarry = podcastSections(full().copy(carryOn = emptyList()), HomeTopButtons.WITH_NAMES)
        assertEquals(PodcastPart.TIME, noCarry.first().part)
        assertEquals(92f, noCarry.first().top)

        // A show-less, news-less, history-less phone has nothing to draw but the top row.
        assertTrue(podcastSections(PodcastHomeState(), HomeTopButtons.WITH_NAMES).isEmpty())
    }

    @Test
    fun iconsOnlyMovesEverythingUp46() {
        val names = podcastSections(full(), HomeTopButtons.WITH_NAMES)
        val icons = podcastSections(full(), HomeTopButtons.ICONS_ONLY)
        assertEquals(names.size, icons.size)
        names.zip(icons).forEach { (n, i) ->
            assertEquals(n.part, i.part)
            assertEquals(n.top - 46f, i.top)
            assertEquals(n.height, i.height)
        }
        // The icons sit lower than the first part would put them: reserved space below them without Carry on.
        val noCarry = podcastSections(full().copy(carryOn = emptyList()), HomeTopButtons.ICONS_ONLY)
        assertEquals(PODCAST_ICONS_ONLY_ROW_END, noCarry.first().top)
    }

    @Test
    fun aHeldLayoutIsKeptWhileLoadingAndRowsAreCappedToIt() {
        val held = podcastSections(full(), HomeTopButtons.WITH_NAMES)
        val growing = full(newRows = 6)
        assertEquals(held, stablePodcastSections(held, growing, HomeTopButtons.WITH_NAMES, loading = true))
        val after = stablePodcastSections(held, growing, HomeTopButtons.WITH_NAMES, loading = false)
        assertEquals(6 * 76f, after[2].height - PODCAST_LIST_ROWS_TOP)
        // Rows beyond the held section's height are not drawn until the layout is taken again.
        assertEquals(3, rowsThatFit(held[2]))
        // The first refresh with nothing to show keeps the Carry on slot, so nothing jumps when it arrives.
        val first = stablePodcastSections(null, PodcastHomeState(loading = true), HomeTopButtons.WITH_NAMES, loading = true)
        assertEquals(listOf(PodcastPart.CARRY_ON), first.map { it.part })
        assertTrue(drawnPodcastSections(first, PodcastHomeState(loading = true)).isEmpty())
    }

    @Test
    fun theDialLightsOneTickAMinute() {
        assertEquals(0, ticksLit(0L))
        assertEquals(1, ticksLit(1L * 60_000L))
        assertEquals(1, ticksLit(30_000L)) // part of a minute counts as the minute
        assertEquals(59, ticksLit(59L * 60_000L))
        assertEquals(60, ticksLit(60L * 60_000L))
        assertEquals(60, ticksLit(61L * 60_000L))
        assertEquals(60, ticksLit(10_000L * 60_000L))
        assertEquals(0, ticksLit(null))
        assertEquals(0, ticksLit(-5L))
    }

    @Test
    fun theDialSaysSixtyPlusAboveAnHour() {
        assertEquals("21", dialNumber(21L * 60_000L))
        assertEquals("60", dialNumber(60L * 60_000L))
        assertEquals("60+", dialNumber(61L * 60_000L))
        assertNull(dialNumber(null))
    }

    @Test
    fun theChosenTimePanelIsNearestAndDrawnLast() {
        for (choice in TimeChoice.entries) {
            val zs = TimeChoice.entries.associateWith { timePanelZ(choice, it) }
            assertEquals(52f, zs.getValue(choice))
            TimeChoice.entries.filter { it != choice }.forEach { assertEquals(-30f, zs.getValue(it)) }
            // Drawn back to front: the chosen one is last, so it is on top.
            assertEquals(choice, timePanelDrawOrder(choice).last())
            assertEquals(TimeChoice.entries.toSet(), timePanelDrawOrder(choice).toSet())
        }
    }

    @Test
    fun theCarryOnPartsStandInTheMockupsDepthOrder() {
        // Nearest first: red play, cubes, episode card, dial, title.
        val depths = listOf(CARRY_PLAY.z, CARRY_CUBE_Z, CARRY_EPISODE.z, CARRY_DIAL.z, CARRY_TITLE.z)
        assertEquals(depths.sortedDescending(), depths)
    }

    @Test
    fun projectionMatchesTheMeasuredZeroTiltBoxes() {
        // Measurements section 3, "computed screen (zero-tilt)".
        val title = projectPlace(CARRY_TITLE, CARRY_ORIGIN_Y)
        assertEquals(32.7f, title.left, 0.15f)
        assertEquals(117.8f, title.top, 0.15f)
        val dial = projectPlace(CARRY_DIAL, CARRY_ORIGIN_Y)
        assertEquals(166.0f, dial.left, 0.15f)
        assertEquals(185.4f, dial.top, 0.15f)
        assertEquals(198.8f, dial.width, 0.15f)
        assertEquals(234.4f, dial.height, 0.15f)
        val episode = projectPlace(CARRY_EPISODE, CARRY_ORIGIN_Y)
        assertEquals(11.9f, episode.left, 0.15f)
        assertEquals(314.6f, episode.top, 0.15f)
        assertEquals(198.6f, episode.width, 0.15f)
        val play = projectPlace(CARRY_PLAY, CARRY_ORIGIN_Y)
        assertEquals(251.1f, play.left, 0.15f)
        assertEquals(415.2f, play.top, 0.15f)
        assertEquals(114.7f, play.width, 0.15f)
    }

    @Test
    fun daysAreNamedInPlainWords() {
        val today = LocalDate(2026, 12, 10) // a Thursday
        assertEquals(DayWord.Today, dayWord(today, today))
        assertEquals(DayWord.Yesterday, dayWord(LocalDate(2026, 12, 9), today))
        assertEquals(DayWord.Weekday(DayOfWeek.MONDAY), dayWord(LocalDate(2026, 12, 7), today))
        assertNull(dayWord(null, today))
        assertNull(dayWord(LocalDate(2026, 11, 1), today))
        assertNull(dayWord(LocalDate(2026, 12, 11), today))
    }

    @Test
    fun minutesRoundUpAndUnknownIsLeftOut() {
        assertEquals(44, wholeMinutes(44L * 60_000L))
        assertEquals(1, wholeMinutes(1L))
        assertNull(wholeMinutes(0L))
        assertNull(wholeMinutes(null))
    }
}
