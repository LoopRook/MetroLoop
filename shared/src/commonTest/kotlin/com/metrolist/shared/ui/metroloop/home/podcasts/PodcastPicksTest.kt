/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: the podcast side's plain rules. Every unit is named: [Episode.lengthMs] and [Episode.positionMs] are
 * milliseconds, while [SongItem.duration] is seconds and never used here.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PodcastPicksTest {
    private val today = LocalDate(2026, 12, 12)

    @Test
    fun unknownLengthNeverFits() {
        val episodes =
            listOf(
                Episode(song("a"), "Sample show", lengthMs = -1_000, positionMs = 0, lastPlayed = null),
                Episode(song("b"), "Sample show", lengthMs = 0, positionMs = 0, lastPlayed = null),
            )
        assertTrue(episodes.all { it.leftMs == null })
        for (choice in TimeChoice.entries) {
            val facts = PodcastFacts(episodes, episodes, emptyList())
            assertNull(fitsIn(choice, facts, episodes), choice.name)
        }
    }

    @Test
    fun finishedEpisodesAreNotCarriedOn() {
        val finished = Episode(song("a"), "Sample show", lengthMs = 600_000, positionMs = 580_000, lastPlayed = 300)
        val kept = Episode(song("b"), "Sample show", lengthMs = 600_000, positionMs = 569_000, lastPlayed = 200)
        val carried = carryOn(PodcastFacts(listOf(finished, kept), emptyList(), emptyList()))
        assertEquals(listOf("b"), carried.map { it.song.id })
    }

    @Test
    fun carryOnIsLatestPlayedFirst() {
        val a = Episode(song("a"), "Sample show", lengthMs = 600_000, positionMs = 0, lastPlayed = 100)
        val b = Episode(song("b"), "Sample show", lengthMs = 600_000, positionMs = 0, lastPlayed = 300)
        val c = Episode(song("c"), "Sample show", lengthMs = 600_000, positionMs = 0, lastPlayed = 200)
        val carried = carryOn(PodcastFacts(listOf(a, c, b), emptyList(), emptyList()))
        assertEquals(listOf("b", "c", "a"), carried.map { it.song.id })
    }

    @Test
    fun fifteenThirtyAndHourPlus() {
        for (minutes in listOf(14, 15, 16, 29, 30, 31, 59, 60, 61)) {
            assertEquals(minutes <= 15, fits(TimeChoice.FIFTEEN, minutes), "15 for " + minutes)
            assertEquals(minutes <= 30, fits(TimeChoice.THIRTY, minutes), "30 for " + minutes)
            assertEquals(minutes >= 60, fits(TimeChoice.HOUR_PLUS, minutes), "60+ for " + minutes)
        }
    }

    @Test
    fun unfinishedFitsBeforeNew() {
        val unfinished = withLeft("u", 10)
        val new = withLeft("n", 5)
        val facts = PodcastFacts(listOf(unfinished), emptyList(), emptyList())
        assertEquals("u", fitsIn(TimeChoice.FIFTEEN, facts, listOf(new))?.song?.id)
    }

    @Test
    fun nothingFitsSaysSo() {
        val facts =
            PodcastFacts(
                unfinished = listOf(withLeft("u", 45)),
                saved = listOf(withLeft("s", 40)),
                shows = emptyList(),
            )
        assertNull(fitsIn(TimeChoice.FIFTEEN, facts, listOf(withLeft("n", 40))))
        assertNull(fitsIn(TimeChoice.THIRTY, facts, listOf(withLeft("n", 40))))
    }

    @Test
    fun finishedEpisodesNeverFit() {
        val finishedSaved = Episode(song("s"), "Sample show", 600_000, 590_000, lastPlayed = null)
        val finishedNew = Episode(song("n"), "Sample show", 600_000, 595_000, lastPlayed = null)
        for (choice in TimeChoice.entries) {
            assertNull(fitsIn(choice, PodcastFacts(emptyList(), listOf(finishedSaved), emptyList()), listOf(finishedNew)))
        }
    }

    @Test
    fun anEpisodeAgedOverSevenDaysIsNotNews() {
        val store =
            EpisodeStore(checked = mapOf("Sample show" to today.minus(10, DateTimeUnit.DAY)))
                .withShowPage(
                    "Sample show",
                    listOf(item("old", "21 days ago"), item("fresh", "2 days ago")),
                    today,
                )
        val groups = newEpisodes(store, today)
        assertEquals(
            setOf("fresh"),
            groups.flatMapTo(HashSet()) { group -> group.episodes.map { it.song.id } },
        )
        assertEquals(listOf(today.minus(2, DateTimeUnit.DAY)), groups.map { it.day })
    }

    @Test
    fun anEmptyFirstPageMarksNothingChecked() {
        val empty = EpisodeStore().withShowPage("Sample show", emptyList(), today)
        assertTrue("Sample show" !in empty.checked)
        val tomorrow = today.plus(1, DateTimeUnit.DAY)
        val later = empty.withShowPage("Sample show", (1..200).map { item("e" + it, "today") }, tomorrow)
        assertTrue(later.seen.all { it.old })
        assertTrue(newEpisodes(later, tomorrow).isEmpty())
    }

    @Test
    fun firstCheckOfAShowIsNotNews() {
        val items = (1..200).map { item("e" + it, "today") }
        val store = EpisodeStore().withShowPage("Sample show", items, today)
        assertEquals(200, store.seen.size)
        assertTrue(store.seen.all { it.old })
        assertEquals(today, store.checked["Sample show"])
        assertTrue(newEpisodes(store, today).isEmpty())
    }

    @Test
    fun aNewEpisodeStaysSevenDays() {
        val start = today.minus(9, DateTimeUnit.DAY)
        var store = EpisodeStore(checked = mapOf("Sample show" to start))
        store = store.withShowPage("Sample show", listOf(item("late", "today")), today.minus(6, DateTimeUnit.DAY))
        val firstSeen = today.minus(6, DateTimeUnit.DAY)
        assertEquals(setOf("late"), newEpisodes(store, firstSeen).flatMapTo(HashSet()) { group -> group.episodes.map { it.song.id } })
        assertEquals(1, newEpisodes(store, today).size)
        assertTrue(newEpisodes(store, today.plus(1, DateTimeUnit.DAY)).isEmpty())
    }

    @Test
    fun showsAreNewestFirst() {
        val a = show("a", savedAt = 100)
        val b = show("b", savedAt = 200)
        val c = show("c", savedAt = 300)
        val store =
            EpisodeStore(
                seen =
                    listOf(
                        SeenEpisode(episode("a1", "a"), today.minus(2, DateTimeUnit.DAY), today.minus(2, DateTimeUnit.DAY), old = false),
                        SeenEpisode(episode("b1", "b"), today.minus(1, DateTimeUnit.DAY), today.minus(1, DateTimeUnit.DAY), old = false),
                    ),
            )
        val ordered = yourShows(PodcastFacts(emptyList(), emptyList(), listOf(c, b, a)), store)
        assertEquals(listOf("b", "a", "c"), ordered.map { it.first.id })
        assertEquals(today.minus(1, DateTimeUnit.DAY), ordered.first().second)
        assertNull(ordered.last().second)
    }

    @Test
    fun storeSurvivesSavingAndLoading() {
        val store =
            EpisodeStore(
                seen =
                    listOf(
                        SeenEpisode(
                            episode = Episode(song("e1"), "Sample show", 1_200_000, 0, 100),
                            day = today.minus(1, DateTimeUnit.DAY),
                            firstSeen = today.minus(1, DateTimeUnit.DAY),
                            old = false,
                        ),
                    ),
                checked = mapOf("Sample show" to today),
                account = "account-a",
            )
        val text = episodeStoreJson.encodeToString(store)
        assertEquals(store, episodeStoreJson.decodeFromString<EpisodeStore>(text))
    }

    @Test
    fun anEpisodeWithoutAShowIsNeverCarriedOnOrPicked() {
        val video = Episode(song("v"), null, lengthMs = 600_000, positionMs = 100_000, lastPlayed = 900)
        val episode = Episode(song("e"), "Sample show", lengthMs = 600_000, positionMs = 100_000, lastPlayed = 100)
        val facts = PodcastFacts(listOf(video, episode), listOf(video), emptyList())

        assertEquals(listOf("e"), carryOn(facts).map { it.song.id })
        assertEquals("e", fitsIn(TimeChoice.THIRTY, facts, listOf(video))?.song?.id)
        assertNull(fitsIn(TimeChoice.THIRTY, PodcastFacts(listOf(video), listOf(video), emptyList()), listOf(video)))
    }

    @Test
    fun anEpisodeWithoutAShowIsNotNews() {
        val store =
            EpisodeStore(
                seen =
                    listOf(
                        SeenEpisode(Episode(song("v"), null, 600_000, 0, null), today, today, old = false),
                        SeenEpisode(episode("e1", "Sample show"), today, today, old = false),
                    ),
            )
        assertEquals(
            setOf("e1"),
            newEpisodes(store, today).flatMapTo(HashSet()) { group -> group.episodes.map { it.song.id } },
        )
    }

    private fun fits(
        choice: TimeChoice,
        minutesLeft: Int,
    ): Boolean = fitsIn(choice, PodcastFacts(listOf(withLeft("x", minutesLeft)), emptyList(), emptyList()), emptyList()) != null

    private fun withLeft(
        id: String,
        minutes: Int,
    ): Episode = Episode(song(id), "Sample show", minutes * 60_000L + 1_000L, 1_000L, lastPlayed = null)

    private fun song(id: String) =
        SongItem(
            id = id,
            title = "Episode " + id,
            thumbnail = null,
            artists = emptyList(),
            album = null,
            duration = 1_200,
            musicVideoType = "MUSIC_VIDEO_TYPE_PODCAST_EPISODE",
            podcastId = "Sample show",
        )

    private fun episode(
        id: String,
        showId: String,
    ) = Episode(song(id), showId, 600_000, 0, lastPlayed = null)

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

    private fun show(
        id: String,
        savedAt: Long?,
    ) = PodcastItem(
        id = id,
        title = "Show " + id,
        thumbnail = null,
        libraryAddedAt = savedAt,
    )
}
