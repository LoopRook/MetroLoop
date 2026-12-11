/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T45: New this week. What the app has seen of new releases, and which of them are news today.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistTiny
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** How many artist pages are checked in one day. */
private const val CHECK_LIMIT = 20

/** Today and the six days before. */
private const val NEWS_DAYS = 7

/** The whole section stops growing at six once YouTube's own list fills the rest. */
private const val YOUTUBE_FILL_LIMIT = 6

/** No artist is shown more than twice. */
private const val ARTIST_LIMIT = 2

/**
 * The same JSON settings as the saved home page: [AlbumItem] keeps a field called `type`, so the class discriminator
 * must be called something else.
 */
internal val releaseStoreJson =
    Json {
        ignoreUnknownKeys = true
        classDiscriminator = "_type"
    }

/** A release the store has seen. [artistId] is the artist page it came from, or null for YouTube Music's own list. */
@Serializable
data class SeenRelease(
    val album: AlbumItem,
    val firstSeen: LocalDate,
    val artistId: String?,
    val old: Boolean,
)

/** [startedOn] is the store's first day; [checked] holds the last day each artist page was read. */
@Serializable
data class ReleaseStore(
    val startedOn: LocalDate? = null,
    val seen: List<SeenRelease> = emptyList(),
    val checked: Map<String, LocalDate> = emptyMap(),
)

enum class ReleaseReason {
    YOU_PLAY_A_LOT,
    YOU_PLAYED,
    YOU_LIKED_SONGS,
    LIKE_AN_ARTIST_YOU_PLAY,
    ON_YOUTUBE_MUSIC,
}

/**
 * A release that is news. For [LIKE_AN_ARTIST_YOU_PLAY], [artist] is the favourite's name and the release's own artist
 * is on [album]; every other reason that names an artist puts it in [artist].
 */
@Serializable
data class NewRelease(
    val album: AlbumItem,
    val reason: ReleaseReason,
    val artistId: String?,
    val artist: String?,
)

/** The 20 most played artists, then the most liked, not read today. Pages without a `UC` ID cannot be opened. */
fun artistsToCheck(
    facts: ListeningFacts,
    store: ReleaseStore,
    today: LocalDate,
): List<KnownArtist> {
    val ready = facts.artists.filter { it.id.startsWith("UC") && store.checked[it.id] != today }
    val played =
        ready
            .filter { it.plays90 > 0 }
            .sortedWith(
                compareByDescending<KnownArtist> { it.plays90 }
                    .thenByDescending { it.likedSongs }
                    .thenBy { it.name },
            ).take(CHECK_LIMIT)
    val chosen = played.mapTo(HashSet()) { it.id }
    val liked =
        ready
            .filter { it.id !in chosen && it.likedSongs > 0 }
            .sortedWith(
                compareByDescending<KnownArtist> { it.likedSongs }
                    .thenByDescending { it.plays90 }
                    .thenBy { it.name },
            ).take(CHECK_LIMIT - played.size)
    return played + liked
}

/**
 * Reads one artist page. A first check stores the back catalogue as old, except that on the store's first day the
 * newest release of each artist counts when it is from this year. Later checks announce this year, or last year until
 * 31 January, because an artist page only shows part of a long list.
 */
fun ReleaseStore.withArtistPage(
    artistId: String,
    albums: List<AlbumItem>,
    today: LocalDate,
): ReleaseStore {
    val started = startedOn ?: today
    val firstCheck = artistId !in checked
    val newestIndex = albums.indices.maxByOrNull { index -> yearOf(albums[index]) ?: Int.MIN_VALUE }
    val seen = seen.toMutableList()
    albums.forEachIndexed { index, album ->
        val found = seen.indexOfFirst { sameRelease(it.album, album) }
        if (found >= 0) {
            seen[found] = seen[found].withBetterAlbum(album)
            return@forEachIndexed
        }
        val announce =
            if (firstCheck) {
                started == today && index == newestIndex && yearOf(album) == today.year
            } else {
                announcedFromArtistPage(yearOf(album), today)
            }
        seen += SeenRelease(album, today, artistId, old = !announce)
    }
    return ReleaseStore(
        startedOn = started,
        seen = seen.map { it.compacted(today) },
        checked = checked + (artistId to today),
    )
}

/** YouTube Music's own list has no dates: anything new to the store is news, whatever its age. */
fun ReleaseStore.withYouTubeList(
    albums: List<AlbumItem>,
    today: LocalDate,
): ReleaseStore {
    val started = startedOn ?: today
    val seen = seen.toMutableList()
    for (album in albums) {
        val found = seen.indexOfFirst { sameRelease(it.album, album) }
        if (found >= 0) {
            val stored = seen[found]
            // A first check earlier today hid it as old; YouTube's own list still says it is news.
            seen[found] =
                if (stored.old && stored.firstSeen == today) {
                    SeenRelease(album, stored.firstSeen, artistId = null, old = false)
                } else {
                    stored.withBetterAlbum(album)
                }
            continue
        }
        seen += SeenRelease(album, today, artistId = null, old = false)
    }
    return ReleaseStore(
        startedOn = started,
        seen = seen.map { it.compacted(today) },
        checked = checked,
    )
}

/** News first seen today or in the six days before. Artists they play, then liked, then similar, then YouTube's own. */
fun newThisWeek(
    store: ReleaseStore,
    facts: ListeningFacts,
    similar: Map<String, String>,
    today: LocalDate,
): List<NewRelease> {
    val todayDays = today.toEpochDays()
    val candidates =
        store.seen
            .filter { !it.old && it.firstSeen.toEpochDays() in (todayDays - (NEWS_DAYS - 1))..todayDays }
            .mapNotNull { entry ->
                reasonFor(entry, facts, similar)?.let { picked ->
                    Candidate(entry.firstSeen, NewRelease(entry.album, picked.reason, releaseArtistId(entry), picked.artist))
                }
            }
    val fromArtists =
        candidates
            .filter { it.release.reason != ReleaseReason.ON_YOUTUBE_MUSIC }
            .sortedWith(
                compareBy<Candidate> { groupOf(it.release.reason) }
                    .thenByDescending { it.firstSeen.toEpochDays() },
            )
    val fromYouTube =
        candidates
            .filter { it.release.reason == ReleaseReason.ON_YOUTUBE_MUSIC }
            .sortedByDescending { it.firstSeen.toEpochDays() }

    val releases = ArrayList<NewRelease>()
    val ids = HashSet<String>()
    val keys = HashSet<AlbumKey>()
    val perArtist = HashMap<String, Int>()

    fun add(candidate: Candidate) {
        val release = candidate.release
        val album = release.album
        if (!ids.add(album.id)) return
        val key = albumKey(album)
        if (key != null && !keys.add(key)) return
        val artistKey = artistKey(release)
        if (artistKey != null) {
            val used = perArtist[artistKey] ?: 0
            if (used >= ARTIST_LIMIT) return
            perArtist[artistKey] = used + 1
        }
        releases += release
    }

    fromArtists.forEach(::add)
    // YouTube's own list only fills the rest of the section, up to six in all, at the end.
    for (candidate in fromYouTube) {
        if (releases.size >= YOUTUBE_FILL_LIMIT) break
        add(candidate)
    }
    return releases
}

private data class Candidate(
    val firstSeen: LocalDate,
    val release: NewRelease,
)

private data class PickedReason(
    val reason: ReleaseReason,
    val artist: String?,
)

private data class AlbumKey(
    val title: String,
    val artist: String,
)

private fun reasonFor(
    entry: SeenRelease,
    facts: ListeningFacts,
    similar: Map<String, String>,
): PickedReason? {
    val pageId = entry.artistId ?: return PickedReason(ReleaseReason.ON_YOUTUBE_MUSIC, null)
    val known = facts.artists.firstOrNull { it.id == pageId }
    val albumArtist = entry.album.artists.firstOrNull()
    val name = known?.name ?: albumArtist?.name
    if (known != null) {
        if (known.plays90 >= 4) return PickedReason(ReleaseReason.YOU_PLAY_A_LOT, name)
        if (known.plays90 > 0) return PickedReason(ReleaseReason.YOU_PLAYED, name)
        if (known.likedSongs > 0) return PickedReason(ReleaseReason.YOU_LIKED_SONGS, name)
    }
    val favourite = similar[pageId] ?: return null
    return PickedReason(ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY, favourite)
}

private fun groupOf(reason: ReleaseReason): Int =
    when (reason) {
        ReleaseReason.YOU_PLAY_A_LOT, ReleaseReason.YOU_PLAYED -> 0
        ReleaseReason.YOU_LIKED_SONGS -> 1
        ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY -> 2
        ReleaseReason.ON_YOUTUBE_MUSIC -> 3
    }

private fun releaseArtistId(entry: SeenRelease): String? {
    val albumArtist = entry.album.artists.firstOrNull()
    val fromAlbum = albumArtist?.id
    if (!fromAlbum.isNullOrBlank()) return fromAlbum
    return entry.artistId?.takeIf { it.isNotBlank() }
}

private fun artistKey(release: NewRelease): String? {
    if (release.artistId != null) return release.artistId
    val first = release.album.artists.firstOrNull()
    val name = first?.name ?: return null
    return cleanedArtistName(name).takeIf { it.isNotEmpty() }
}

/** The same release under another ID, or as the explicit and the clean copy. */
private fun sameRelease(
    stored: AlbumItem,
    album: AlbumItem,
): Boolean {
    if (stored.id == album.id) return true
    val storedKey = albumKey(stored) ?: return false
    return storedKey == albumKey(album)
}

/** The explicit copy is kept unless the owner hides explicit songs. */
private fun SeenRelease.withBetterAlbum(album: AlbumItem): SeenRelease =
    if (!old && album.isExplicit && !this.album.isExplicit) copy(album = album) else this

/** Old releases and expired news keep only what matching them again needs, so the saved store stays small. */
private fun SeenRelease.compacted(today: LocalDate): SeenRelease {
    val expired = firstSeen.toEpochDays() < today.toEpochDays() - (NEWS_DAYS - 1)
    val settled = old && firstSeen.toEpochDays() < today.toEpochDays()
    return if (expired || settled) copy(album = album.slim()) else this
}

private fun AlbumItem.slim(): AlbumItem =
    AlbumItem(
        id = id,
        title = title,
        thumbnail = null,
        artists = artists.take(1).map { ArtistTiny(it.id, it.name) },
    )

/** A release from an artist page is news this year, or last year until the end of January. */
private fun announcedFromArtistPage(
    year: Int?,
    today: LocalDate,
): Boolean = year == today.year || (year == today.year - 1 && today.monthNumber == 1)

private fun yearOf(album: AlbumItem): Int? = album.year?.let { YEAR.find(it)?.value?.toIntOrNull() }

private fun albumKey(album: AlbumItem): AlbumKey? {
    val title = cleanedSongTitle(album.title)
    if (title.isEmpty()) return null
    val first = album.artists.firstOrNull()
    val name = first?.name ?: return null
    val artist = cleanedArtistName(name)
    if (artist.isEmpty()) return null
    return AlbumKey(title, artist)
}

private val YEAR = Regex("\\d{4}")
