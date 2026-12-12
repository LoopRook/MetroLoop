/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T43: what the phone knows about the owner's listening, as plain facts. The loader only reads; every rule built on
 * these facts is a plain function of them and the date.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import androidx.room3.RoomRawQuery
import com.metrolist.shared.api.lyrics.LrcredLyricsProvider
import com.metrolist.shared.db.HistoryStatGroup
import com.metrolist.shared.db.MusicDatabase
import com.metrolist.shared.db.entities.toSongItem
import com.metrolist.shared.db.historySongStatistics
import com.metrolist.shared.db.isPlayable
import com.metrolist.shared.db.statisticsSongs
import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.settings.BlockedContent
import kotlinx.coroutines.flow.first
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.random.Random

internal const val DAY_MS = 86_400_000L

private const val NINETY_DAYS_MS = 90L * DAY_MS

/** A YouTube week or month group is stored as its first day, so a play in it happened at most 31 days later. */
private const val GROUP_SPAN_MS = 31L * DAY_MS

/**
 * One song the owner knows, however many IDs the app stores it under: the audio and the video version, or an upload,
 * are one entry with every ID in [ids].
 */
data class KnownSong(
    val song: SongItem,
    val ids: Set<String>,
    val plays: Int,
    val latestPossiblePlay: Long?,
    val liked: Boolean,
    val downloaded: Boolean,
)

/** An artist the owner has played, liked, or has in the library. [id] is empty when the app has no usable one. */
@Serializable
data class KnownArtist(
    val id: String,
    val name: String,
    val thumbnail: String?,
    val plays90: Int,
    val songsPlayed90: Int,
    val likedSongs: Int,
)

class ListeningFacts(
    val songs: List<KnownSong>,
    val artists: List<KnownArtist>,
    val coveredSince: Long?,
) {
    private val songsById = HashMap<String, KnownSong>()
    private val songsByKey = HashMap<SongKey, KnownSong>()
    private val artistIds = HashSet<String>()
    private val artistNames = HashSet<String>()

    init {
        songs.forEach { known ->
            known.ids.forEach { songsById[it] = known }
            songKey(known.song)?.let { key -> if (key !in songsByKey) songsByKey[key] = known }
        }
        artists.forEach { artist ->
            if (artist.id.isNotBlank()) artistIds += artist.id
            val name = cleanedArtistName(artist.name)
            if (name.isNotEmpty()) artistNames += name
        }
    }

    /** By ID, or by the same cleaned title and first artist, so a video version of a known song counts as known. */
    fun knows(song: SongItem): Boolean = song(song) != null

    /** The known song this is, under any of its IDs, so "played lately" sees plays made under another ID. */
    fun song(song: SongItem): KnownSong? = songsById[song.id] ?: songKey(song)?.let(songsByKey::get)

    /** Played, liked, in the library or downloaded, by ID or by cleaned name. Punctuation does not matter. */
    fun knowsArtist(
        id: String?,
        name: String,
    ): Boolean {
        if (!id.isNullOrBlank() && id in artistIds) return true
        val cleaned = cleanedArtistName(name)
        return cleaned.isNotEmpty() && cleaned in artistNames
    }
}

/**
 * Everything the phone knows, read-only. [now] is passed in so this never reads the clock.
 *
 * Blocked artists and songs are gone already from the history, and are dropped here from the library, the likes and
 * the downloads. Episodes are not dropped by either, so they go here, together with the host of a podcast.
 */
suspend fun MusicDatabase.listeningFacts(now: Long): ListeningFacts {
    // The widest window first: the blocked-content exclusions are prepared for the range they are asked for, so the
    // 90-day call below reuses them instead of rebuilding the list.
    val allTime = historySongStatistics(Long.MIN_VALUE, now)
    val lastNinetyDays = historySongStatistics(now - NINETY_DAYS_MS, now)
    val blocked = BlockedContent.snapshot()
    val library = dao().songsByRowIdAsc().first().map { it.toSongItem() }
    val liked = dao().likedSongsByRowIdAsc().first().map { it.toSongItem() }
    val downloaded = dao().downloadedSongsByCreateDateAsc().first().map { it.toSongItem() }
    val likedById = liked.mapTo(HashSet()) { it.id }
    val downloadedById = downloaded.mapTo(HashSet()) { it.id }

    fun allowed(song: SongItem): Boolean =
        !song.isPodcastOrEpisode() && !blocked.isBlocked(song) && (!song.isUnavailable || song.id in downloadedById)

    val librarySongs = library.filter(::allowed)
    val likedSongs = liked.filter(::allowed)
    val downloadedSongs = downloaded.filter(::allowed)

    val playsById = allTime.playCounts()
    val newestGroups =
        allTime
            .filter { it.isPlayable }
            .groupBy { it.songId }
            .mapNotNull { (_, groups) -> groups.maxByOrNull { it.lastEventId } }

    // Most played songs are in the library already; only the rest need their metadata read.
    val keptById = HashMap<String, SongItem>()
    librarySongs.forEach { keptById[it.id] = it }
    likedSongs.forEach { if (it.id !in keptById) keptById[it.id] = it }
    downloadedSongs.forEach { if (it.id !in keptById) keptById[it.id] = it }
    val playedSongs = HashMap<String, SongItem>()
    keptById.forEach { (id, song) -> if (id in playsById) playedSongs[id] = song }
    val unread = newestGroups.filter { it.songId !in keptById }
    if (unread.isNotEmpty()) statisticsSongs(unread).filter(::allowed).forEach { playedSongs[it.id] = it }

    val latestPlain = HashMap<String, Long>()
    val latestGrouped = HashMap<String, Long>()
    var coveredSince: Long? = null
    val dateRows = dao().historySyncRows(historyDateRows())
    for (row in dateRows) {
        val grouped = !row.remoteDateLabel.isNullOrBlank()
        val latest = if (grouped) latestGrouped else latestPlain
        val known = latest[row.songId]
        if (known == null || row.playedAt > known) latest[row.songId] = row.playedAt
        val possible = latestPossiblePlayAt(row.playedAt, grouped, now)
        if (coveredSince == null || possible < coveredSince) coveredSince = possible
    }

    fun latestPossible(id: String): Long? {
        val plain = latestPlain[id]
        val grouped = latestGrouped[id]?.let { latestPossiblePlayAt(it, true, now) }
        return when {
            plain == null -> grouped
            grouped == null -> plain
            else -> maxOf(plain, grouped)
        }
    }

    val candidates = LinkedHashMap<String, SongCandidate>()
    // The library copy has the best metadata; the history copy is the last resort.
    librarySongs.forEach { offer(candidates, it, LIBRARY) }
    likedSongs.forEach { offer(candidates, it, LIKED) }
    downloadedSongs.forEach { offer(candidates, it, DOWNLOADED) }
    for ((id, count) in playsById) {
        val song = playedSongs[id] ?: continue
        offer(candidates, song, HISTORY)
        candidates.getValue(id).plays = count
    }

    val knownSongs =
        candidates.values
            .onEach { candidate ->
                candidate.liked = candidate.id in likedById
                candidate.downloaded = candidate.id in downloadedById
            }.groupBy { candidate -> songKey(candidate.song!!) ?: candidate.id }
            .values
            .map { group ->
                val primary = group.minWith(compareBy({ it.source }, { it.id })).song!!
                val ids = group.mapTo(LinkedHashSet()) { it.id }
                KnownSong(
                    song = primary,
                    ids = ids,
                    plays = group.sumOf { it.plays },
                    latestPossiblePlay = ids.mapNotNull { latestPossible(it) }.maxOrNull(),
                    liked = group.any { it.liked },
                    downloaded = group.any { it.downloaded },
                )
            }

    val artistCandidates = LinkedHashMap<String, ArtistCandidate>()

    fun artistsOf(song: SongItem): List<ArtistCandidate> =
        song.artists.map { artist ->
            val cleanId = artist.id?.takeIf { it.isNotBlank() }
            val key = cleanId?.let { "id:$it" } ?: "name:${cleanedArtistName(artist.name)}"
            val candidate = artistCandidates.getOrPut(key) { ArtistCandidate(cleanId, artist.name.trim()) }
            if (candidate.thumbnail.isNullOrBlank()) candidate.thumbnail = artist.thumbnail?.takeIf { it.isNotBlank() }
            candidate
        }

    lastNinetyDays.playCounts().forEach { (songId, plays) ->
        val song = playedSongs[songId] ?: return@forEach
        artistsOf(song).forEach { artist ->
            artist.plays90 += plays
            artist.songsPlayed90 += songId
        }
    }
    playedSongs.values.forEach { artistsOf(it) }
    likedSongs.forEach { song -> artistsOf(song).forEach { it.likedSongs++ } }
    librarySongs.forEach { artistsOf(it) }
    downloadedSongs.forEach { artistsOf(it) }

    val knownArtists =
        artistCandidates.values
            .filterNot { artist -> blocked.isArtistBlocked(ArtistTiny(artist.id, artist.name, artist.thumbnail)) }
            .map { candidate ->
                KnownArtist(
                    id = candidate.id.orEmpty(),
                    name = candidate.name.ifBlank { candidate.id.orEmpty() },
                    thumbnail = candidate.thumbnail,
                    plays90 = candidate.plays90,
                    songsPlayed90 = candidate.songsPlayed90.size,
                    likedSongs = candidate.likedSongs,
                )
            }

    return ListeningFacts(knownSongs, fillArtistThumbnails(knownArtists, knownSongs), coveredSince)
}

/**
 * Gives every artist without a picture the cover of their best known song: prefer a song where they are the first
 * artist, then most plays, then liked, then most recent. Artists with their own picture keep it; artists with no
 * song that has a cover stay without one.
 */
internal fun fillArtistThumbnails(
    artists: List<KnownArtist>,
    songs: List<KnownSong>,
): List<KnownArtist> {
    val index = SongCoverIndex(songs)
    return artists.map { artist ->
        if (!artist.thumbnail.isNullOrBlank()) return@map artist
        artist.copy(thumbnail = index.coverFor(artist.id, artist.name))
    }
}

/**
 * Looks up a missing artist thumbnail from [ListeningFacts] without network calls: prefers an existing non-blank
 * thumbnail on [ListeningFacts.artists] and falls back to the same best-known-song cover rule over
 * [ListeningFacts.songs].
 */
internal class ArtistThumbnailLookup(
    facts: ListeningFacts,
) {
    private val artistById = HashMap<String, String>()
    private val artistByIdlessName = HashMap<String, String>()
    private val artistByAnyName = HashMap<String, String>()
    private val songCovers = SongCoverIndex(facts.songs)

    init {
        for (artist in facts.artists) {
            val thumbnail = artist.thumbnail?.takeIf { it.isNotBlank() } ?: continue
            val cleaned = cleanedArtistName(artist.name)
            if (artist.id.isNotBlank()) {
                artistById.putIfAbsent(artist.id, thumbnail)
            } else if (cleaned.isNotEmpty()) {
                artistByIdlessName.putIfAbsent(cleaned, thumbnail)
            }
            if (cleaned.isNotEmpty()) {
                artistByAnyName.putIfAbsent(cleaned, thumbnail)
            }
        }
    }

    fun thumbnailFor(
        id: String?,
        name: String,
    ): String? {
        val cleanId = id?.takeIf { it.isNotBlank() }
        val cleaned = cleanedArtistName(name)
        val fromArtist =
            if (cleanId != null) {
                artistById[cleanId] ?: cleaned.takeIf { it.isNotEmpty() }?.let(artistByIdlessName::get)
            } else {
                cleaned.takeIf { it.isNotEmpty() }?.let(artistByAnyName::get)
            }
        return fromArtist ?: songCovers.coverFor(cleanId.orEmpty(), name)
    }
}

private class SongCoverIndex(
    songs: List<KnownSong>,
) {
    private val bestById = HashMap<String, SongCoverChoice>()
    private val bestByIdlessName = HashMap<String, SongCoverChoice>()
    private val bestByAnyName = HashMap<String, SongCoverChoice>()

    init {
        for (known in songs) {
            val cover = known.song.thumbnail?.takeIf { it.isNotBlank() } ?: continue
            val latest = known.latestPossiblePlay ?: Long.MIN_VALUE
            known.song.artists.forEachIndexed { index, ref ->
                val choice = SongCoverChoice(cover, firstArtist = index == 0, known.plays, known.liked, latest)
                val refId = ref.id?.takeIf { it.isNotBlank() }
                val cleaned = cleanedArtistName(ref.name)
                if (refId != null) {
                    bestById.offer(refId, choice)
                } else if (cleaned.isNotEmpty()) {
                    bestByIdlessName.offer(cleaned, choice)
                }
                if (cleaned.isNotEmpty()) {
                    bestByAnyName.offer(cleaned, choice)
                }
            }
        }
    }

    fun coverFor(
        id: String,
        name: String,
    ): String? {
        val cleaned = cleanedArtistName(name)
        val chosen =
            if (id.isNotBlank()) {
                betterCover(bestById[id], cleaned.takeIf { it.isNotEmpty() }?.let(bestByIdlessName::get))
            } else {
                cleaned.takeIf { it.isNotEmpty() }?.let(bestByAnyName::get)
            }
        return chosen?.thumbnail
    }
}

/** Every event's date, without the joins the history list needs. Read only. */
private fun historyDateRows(): RoomRawQuery =
    RoomRawQuery(
        "SELECT e.id, e.songId, e.timestamp AS playedAt, e.source, e.remoteSynced, e.remoteAccountKey, " +
            "e.remoteDateLabel, e.remoteOrder, e.remoteFeedbackToken, " +
            "CASE WHEN e.playTimeKnown THEN e.playTime ELSE NULL END AS playTimeMs FROM event e",
    )

/** The same date and salt always give the same picks, on every phone. */
fun picksRandom(
    date: LocalDate,
    salt: String,
): Random {
    var seed = date.toEpochDays() * -7046029254386353131L
    for (character in salt) {
        seed = (seed xor character.code.toLong()) * 1099511628211L
        seed = seed xor (seed ushr 29)
    }
    return Random(seed)
}

/**
 * When a play may have happened, latest possible. A YouTube week or month group is stored as its first day, so the
 * play could be up to 31 days later, but never after [now]. Unlabelled rows are real times.
 */
internal fun latestPossiblePlayAt(
    storedAt: Long,
    grouped: Boolean,
    now: Long,
): Long = if (grouped) minOf(storedAt + GROUP_SPAN_MS, now) else storedAt

internal data class SongKey(
    val title: String,
    val artist: String,
)

/** The same song title and first artist, with media tags and punctuation gone; "Live" and "Remix" stay different. */
internal fun songKey(song: SongItem): SongKey? {
    val title = cleanedSongTitle(song.title)
    if (title.isEmpty()) return null
    val first = song.artists.firstOrNull()?.name ?: return null
    val artist = cleanedArtistName(first)
    if (artist.isEmpty()) return null
    return SongKey(title, artist)
}

// The app already cleans song titles for its lyrics search: media tags, features and remasters are dropped.
internal fun cleanedSongTitle(title: String): String = LrcredLyricsProvider.cleanBaseTitle(title)

internal fun cleanedArtistName(name: String): String = LrcredLyricsProvider.normalize(name)

internal fun SongItem.isPodcastOrEpisode(): Boolean = podcastId != null || musicVideoType == "MUSIC_VIDEO_TYPE_PODCAST_EPISODE"

private const val LIBRARY = 1
private const val LIKED = 2
private const val DOWNLOADED = 3
private const val HISTORY = 4

private class SongCandidate(
    val id: String,
) {
    var song: SongItem? = null
    var source = Int.MAX_VALUE
    var plays = 0
    var liked = false
    var downloaded = false
}

private class ArtistCandidate(
    var id: String?,
    var name: String,
) {
    var thumbnail: String? = null
    var plays90 = 0
    var songsPlayed90 = HashSet<String>()
    var likedSongs = 0
}

private fun offer(
    candidates: MutableMap<String, SongCandidate>,
    song: SongItem,
    source: Int,
) {
    val candidate = candidates.getOrPut(song.id) { SongCandidate(song.id) }
    if (source < candidate.source) {
        candidate.song = song
        candidate.source = source
    }
}

private class SongCoverChoice(
    val thumbnail: String,
    val firstArtist: Boolean,
    val plays: Int,
    val liked: Boolean,
    val latestPossiblePlay: Long,
)

private fun SongCoverChoice.beats(other: SongCoverChoice): Boolean {
    if (firstArtist != other.firstArtist) return firstArtist
    if (plays != other.plays) return plays > other.plays
    if (liked != other.liked) return liked
    return latestPossiblePlay > other.latestPossiblePlay
}

private fun betterCover(
    first: SongCoverChoice?,
    second: SongCoverChoice?,
): SongCoverChoice? =
    when {
        first == null -> second
        second == null -> first
        second.beats(first) -> second
        else -> first
    }

private fun MutableMap<String, SongCoverChoice>.offer(
    key: String,
    choice: SongCoverChoice,
) {
    val current = this[key]
    if (current == null || choice.beats(current)) this[key] = choice
}

private fun List<HistoryStatGroup>.playCounts(): Map<String, Int> {
    val counts = HashMap<String, Int>()
    forEach { group ->
        if (group.isPlayable) counts[group.songId] = (counts[group.songId] ?: 0) + group.playCount
    }
    return counts
}
