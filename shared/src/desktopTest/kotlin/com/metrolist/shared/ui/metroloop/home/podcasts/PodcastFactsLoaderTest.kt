/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: the podcast facts loader against a temporary database.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Event
import com.metrolist.shared.db.entities.PodcastEntity
import com.metrolist.shared.db.entities.SongEntity
import com.metrolist.shared.db.getDesktopDatabaseBuilder
import com.metrolist.shared.settings.Settings
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

class PodcastFactsLoaderTest {
    private val now = 1_800_000_000_000L

    @BeforeTest
    fun useEmptySettings() {
        Settings.replaceSharedForTest(Settings(MapSettings()))
    }

    @AfterTest
    fun restoreSettings() {
        Settings.replaceSharedForTest(null)
    }

    @Test
    fun twoStartedOneFinishedOneSavedAndOneShow() =
        withTemporaryDatabase { database ->
            database.addEpisode("started", 1_200, positionMs = 600_000)
            database.addEpisode("done", 600, positionMs = 590_000)
            database.addEpisode("saved", 900, positionMs = null, saved = true)
            database.addEpisode("unknown", -1, positionMs = 10_000)
            database.dao().upsert(PodcastEntity(id = SHOW, title = "Sample show", author = "Sample host", bookmarkedAt = STAMP))
            database.play("started", now - 1_000)
            database.play("done", now - 2_000)
            database.play("unknown", now - 3_000)

            val facts = database.podcastFacts(now)

            assertEquals(setOf("started", "unknown"), facts.unfinished.mapTo(HashSet()) { it.song.id })
            assertEquals(listOf("saved"), facts.saved.map { it.song.id })
            val started = facts.unfinished.single { it.song.id == "started" }
            assertEquals(600_000L, started.leftMs)
            assertEquals(now - 1_000, started.lastPlayed)
            assertNull(facts.unfinished.single { it.song.id == "unknown" }.leftMs)
            assertEquals(listOf(SHOW), facts.shows.map { it.id })
            assertEquals("Sample show", facts.shows.single().title)
        }

    @Test
    fun aWatchLaterVideoMarkedAsAnEpisodeIsNotAnEpisode() =
        withTemporaryDatabase { database ->
            database.addEpisode("real-started", 1_800, positionMs = 600_000)
            database.addEpisode("real-saved", 900, positionMs = null, saved = true)
            database.addEpisode("video-started", 240, positionMs = 60_000, showId = null, video = true)
            database.addEpisode("video-saved", 180, positionMs = null, saved = true, showId = null, video = true)
            database.play("real-started", now - 1_000)
            database.play("video-started", now - 2_000)

            val facts = database.podcastFacts(now)

            assertEquals(listOf("real-started"), facts.unfinished.map { it.song.id })
            assertEquals(listOf("real-saved"), facts.saved.map { it.song.id })
            assertEquals(SHOW, facts.saved.single().showId)
        }

    private fun withTemporaryDatabase(block: suspend (MusicDatabase) -> Unit) =
        runBlocking {
            val directory = Files.createTempDirectory("podcast-facts")
            val path: Path = directory.resolve("music.db")
            val database = getDesktopDatabaseBuilder(path.toFile()).build()
            try {
                block(database)
            } finally {
                database.close()
                directory.toFile().deleteRecursively()
            }
        }

    private suspend fun MusicDatabase.addEpisode(
        id: String,
        durationSeconds: Int,
        positionMs: Long?,
        saved: Boolean = false,
        showId: String? = SHOW,
        video: Boolean = false,
    ) {
        dao().upsertSongEntities(
            listOf(
                SongEntity(
                    id = id,
                    title = "Episode " + id,
                    duration = durationSeconds,
                    albumId = showId,
                    albumName = "Sample show",
                    inLibrary = STAMP.takeIf { saved },
                    isEpisode = true,
                    isVideo = video,
                    playbackPosition = positionMs,
                ),
            ),
        )
    }

    private suspend fun MusicDatabase.play(
        songId: String,
        at: Long,
    ) {
        dao().insert(
            Event(
                songId = songId,
                timestamp = Instant.fromEpochMilliseconds(at).toLocalDateTime(TimeZone.UTC),
                playTime = 1_000,
            ),
        )
    }

    private companion object {
        const val SHOW = "MPSPsample"
        val STAMP = LocalDateTime(2026, 1, 1, 0, 0)
    }
}
