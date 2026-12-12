/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: YouTube's date text to a day, and where an unreadable date leaves an episode.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.api.toEpisodeItem
import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.SongItem
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.minus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class EpisodeDatesTest {
    private val today = LocalDate(2026, 12, 12)

    @Test
    fun englishDatesAreRead() {
        assertEquals(today, episodeDay("today", today))
        assertEquals(today, episodeDay("Today", today))
        assertEquals(today.minus(1, DateTimeUnit.DAY), episodeDay("yesterday", today))
        assertEquals(today.minus(3, DateTimeUnit.DAY), episodeDay("3 days ago", today))
        assertEquals(today.minus(4, DateTimeUnit.DAY), episodeDay("4d ago", today))
        assertEquals(LocalDate(2026, 7, 4), episodeDay("Jul 4", today))
        assertEquals(LocalDate(2025, 7, 4), episodeDay("July 4, 2025", today))
        assertEquals(LocalDate(2025, 4, 7), episodeDay("4/7/2025", today))
    }

    @Test
    fun hoursAgoUseThePhoneTime() {
        val now = LocalDateTime(today.year, today.monthNumber, today.dayOfMonth, 10, 0)
        assertEquals(today.minus(1, DateTimeUnit.DAY), episodeDay("20 hours ago", today, now))
        assertEquals(today, episodeDay("3 hours ago", today, now))
    }

    @Test
    fun monthsAndYearsAreApproximateDays() {
        assertEquals(today.minus(14, DateTimeUnit.DAY), episodeDay("2 weeks ago", today))
        assertEquals(today.minus(60, DateTimeUnit.DAY), episodeDay("2 months ago", today))
        assertEquals(today.minus(730, DateTimeUnit.DAY), episodeDay("2 years ago", today))
    }

    @Test
    fun unreadableDatesGoLast() {
        listOf("il y a 3 jours", "Premiered 3 days ago", "2025", "   ", null).forEach { text ->
            assertNull(episodeDay(text, today), "read \"" + text + "\"")
        }

        val checked = today.minus(2, DateTimeUnit.DAY)
        val store =
            EpisodeStore(checked = mapOf("Sample show" to checked))
                .withShowPage(
                    "Sample show",
                    listOf(item("a1", null), item("b1", "1 day ago")),
                    today,
                )
        val groups = newEpisodes(store, today)
        assertEquals(listOf(today.minus(1, DateTimeUnit.DAY), null), groups.map { it.day })
        val lastEpisode = groups.last().episodes.single()
        assertEquals("a1", lastEpisode.song.id)
    }

    @Test
    fun aSongEpisodeKeepsItsDateWhenGiven() {
        val song =
            SongItem(
                id = "e1",
                title = "Episode 48: Night trains",
                thumbnail = null,
                artists = emptyList(),
                album = null,
                duration = 600,
            )
        assertEquals("Jul 4", song.toEpisodeItem(publishDateText = "Jul 4").publishDateText)
    }

    private fun item(
        id: String,
        date: String?,
    ) = EpisodeItem(
        id = id,
        title = "Episode " + id,
        thumbnail = null,
        publishDateText = date,
        duration = 1_200,
        podcastId = "Sample show",
    )
}
