/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: what the podcast side knows, as plain facts. The loader only reads the phone; every rule built on these facts
 * is a plain function of them and the date.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import androidx.room3.RoomRawQuery
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.Song
import com.metrolist.shared.db.entities.isEpisodeComplete
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import com.metrolist.shared.settings.SongBlockSnapshot
import kotlinx.coroutines.flow.first
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.serialization.Serializable

/**
 * One episode as the side uses it. [song.duration] is in seconds; [lengthMs] and [positionMs] are milliseconds, and
 * [positionMs] is where the owner stopped playing. [lastPlayed] is when the app last recorded a play, or null.
 */
@Serializable
data class Episode(
    val song: SongItem,
    val showId: String?,
    val lengthMs: Long?,
    val positionMs: Long?,
    val lastPlayed: Long?,
)

/** The time left, or null when the length is unknown or zero, so nothing ever divides by it or calls it "NaN min". */
val Episode.leftMs: Long?
    get() {
        val length = lengthMs ?: return null
        if (length <= 0L) return null
        return (length - (positionMs ?: 0L)).coerceAtLeast(0L)
    }

/** True when less than thirty seconds are left, exactly as the phone's own progress rows decide it. */
internal fun Episode.isFinished(): Boolean = lengthMs?.takeIf { it > 0L }?.let { isEpisodeComplete(positionMs, it) } ?: false

/**
 * A music video saved to a watch-later list reaches the phone marked as an episode too. Only an episode that names
 * its show is a podcast episode: played and saved episodes, and every episode a show page returns, carry the show id.
 */
internal val Episode.hasShow: Boolean
    get() = !showId.isNullOrBlank()

/** The phone's own answer: unfinished episodes in play order, the saved list, and the shows it follows. */
class PodcastFacts(
    val unfinished: List<Episode>,
    val saved: List<Episode>,
    val shows: List<PodcastItem>,
)

/**
 * Reads the phone once. Unfinished means started and not complete; an unfinished episode with an unknown length is
 * kept and goes last in Carry on. Blocked shows and hosts are dropped by their artist checks, never by
 * [BlockedContent.filterSongs], which would also drop every episode while podcasts are hidden.
 */
suspend fun MusicDatabase.podcastFacts(now: Long): PodcastFacts {
    val progress = dao().episodeListeningProgress().first().associateBy { it.id }
    val savedSongs = dao().savedPodcastEpisodesByCreateDateAsc().first()
    val savedIds = savedSongs.mapTo(HashSet()) { it.song.id }
    val startedIds = progress.values.filter { it.hasStarted }.mapTo(LinkedHashSet()) { it.id }
    val missing = startedIds.filterNot { it in savedIds }
    val extraSongs = if (missing.isEmpty()) emptyList() else dao().getSongsByIds(missing)

    val rows = LinkedHashMap<String, Song>()
    savedSongs.forEach { rows[it.song.id] = it }
    extraSongs.forEach { rows.putIfAbsent(it.song.id, it) }
    val lastPlayed = lastPlayedAt(rows.keys)
    val blocked = BlockedContent.snapshot()

    fun Song.toEpisode(): Episode {
        val state = progress[song.id]
        val seconds = state?.duration?.takeIf { it > 0 }?.toLong() ?: song.duration.takeIf { it > 0 }?.toLong()
        return Episode(
            song = toSongItem(),
            showId = song.albumId.takeIf { song.isEpisode },
            lengthMs = seconds?.times(1_000L),
            positionMs = state?.playbackPosition,
            lastPlayed = lastPlayed[song.id],
        )
    }

    val episodes =
        rows.values
            .map { it.toEpisode() }
            .filter { it.hasShow }
            .filterNot { blocked.isEpisodeBlocked(it) }
    val unfinished =
        episodes.filter { episode ->
            val state = progress[episode.song.id] ?: return@filter false
            state.hasStarted && !state.isComplete()
        }
    val saved =
        episodes
            .filter { scene -> savedIds.contains(scene.song.id) }
            .sortedWith(compareByDescending<Episode> { it.song.libraryAddedAt ?: Long.MIN_VALUE }.thenBy { it.song.id })

    val shows = ArrayList<PodcastItem>()
    dao().subscribedPodcasts().first().forEach { entity ->
        shows +=
            PodcastItem(
                id = entity.id,
                title = entity.title,
                thumbnail = entity.thumbnailUrl,
                author = entity.author,
                channelId = entity.channelId,
                libraryAddedAt = entity.bookmarkedAt?.toInstant(TimeZone.UTC)?.toEpochMilliseconds(),
                libraryUpdatedAt = entity.lastUpdateTime.toInstant(TimeZone.UTC).toEpochMilliseconds(),
            )
    }
    dao().bookmarkedPodcastChannels().first().forEach { item ->
        shows +=
            PodcastItem(
                id = item.artist.id,
                title = item.artist.name,
                thumbnail = item.artist.thumbnailUrl,
                author = item.artist.name,
                channelId = item.artist.channelId ?: item.artist.id,
                libraryAddedAt =
                    item.artist.bookmarkedAt
                        ?.toInstant(TimeZone.UTC)
                        ?.toEpochMilliseconds(),
                libraryUpdatedAt =
                    item.artist.lastUpdateTime
                        .toInstant(TimeZone.UTC)
                        .toEpochMilliseconds(),
            )
    }
    val visibleShows =
        shows
            .filterNot { blocked.isArtistBlocked(ArtistTiny(it.id, it.title)) }
            .filterNot { blocked.isArtistBlocked(ArtistTiny(null, it.author.orEmpty())) }
            .distinctBy { it.id }
            .sortedWith(compareByDescending<PodcastItem> { it.libraryAddedAt ?: Long.MIN_VALUE }.thenBy { it.title })

    return PodcastFacts(unfinished, saved, visibleShows)
}

private fun SongBlockSnapshot.isEpisodeBlocked(episode: Episode): Boolean {
    val song = episode.song
    if (isArtistBlocked(ArtistTiny(song.album?.id, song.album?.name.orEmpty()))) return true
    if (isArtistBlocked(ArtistTiny(song.podcastId, song.album?.name.orEmpty()))) return true
    return song.artists.any { isArtistBlocked(it) }
}

/** The last event of each episode, newest wins. Only the rows of the episodes asked for are read. */
private suspend fun MusicDatabase.lastPlayedAt(ids: Set<String>): Map<String, Long> {
    if (ids.isEmpty()) return emptyMap()
    val result = HashMap<String, Long>()
    ids.chunked(EVENT_BIND_LIMIT).forEach { chunk ->
        val query =
            RoomRawQuery(
                "SELECT e.id, e.songId, e.timestamp AS playedAt, e.source, e.remoteSynced, e.remoteAccountKey, " +
                    "e.remoteDateLabel, e.remoteOrder, e.remoteFeedbackToken, " +
                    "CASE WHEN e.playTimeKnown THEN e.playTime ELSE NULL END AS playTimeMs FROM event e " +
                    "WHERE e.songId IN (" +
                    chunk.joinToString { "?" } +
                    ")",
            ) { statement ->
                chunk.forEachIndexed { index, id -> statement.bindText(index + 1, id) }
            }
        dao().historySyncRows(query).forEach { row ->
            val known = result[row.songId]
            if (known == null || row.playedAt > known) result[row.songId] = row.playedAt
        }
    }
    return result
}

private const val EVENT_BIND_LIMIT = 500
