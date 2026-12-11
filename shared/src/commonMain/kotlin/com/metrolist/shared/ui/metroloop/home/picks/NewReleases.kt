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
    // MetroLoop: T47 the store belongs to one account; null in stores saved before this field existed.
    val account: String? = null,
)

enum class ReleaseReason {
    YOU_PLAY_A_LOT,
    YOU_PLAYED,
    YOU_LIKED_SONGS,
    LIKE_AN_ARTIST_YOU_PLAY,
    ON_YOUTUBE_MUSIC,
}

/**
 * A release that is news. For [LIKE_AN_ARTIST_YOU_PLAY], [artist] is the favourite's name, [favouriteId] is that
 * favourite when it is known, and the release's own artist is on [album]; every other reason that names an artist puts
 * it in [artist].
 */
@Serializable
data class NewRelease(
    val album: AlbumItem,
    val reason: ReleaseReason,
    val artistId: String?,
    val artist: String?,
    // MetroLoop: T47 the favourite behind LIKE_AN_ARTIST_YOU_PLAY, so a later block can find it by ID.
    val favouriteId: String? = null,
)

/** The day's 20 pages, most played first, then most liked. Pages without a `UC` ID cannot be opened. */
fun artistsToCheck(
    facts: ListeningFacts,
    store: ReleaseStore,
    today: LocalDate,
): List<KnownArtist> {
    val openable = facts.artists.filter { it.id.startsWith("UC") }
    val played =
        openable
            .filter { it.plays90 > 0 }
            .sortedWith(
                compareByDescending<KnownArtist> { it.plays90 }
                    .thenByDescending { it.likedSongs }
                    .thenBy { it.name },
            ).take(CHECK_LIMIT)
    val chosen = played.mapTo(HashSet()) { it.id }
    val liked =
        openable
            .filter { it.id !in chosen && it.likedSongs > 0 }
            .sortedWith(
                compareByDescending<KnownArtist> { it.likedSongs }
                    .thenByDescending { it.plays90 }
                    .thenBy { it.name },
            ).take(CHECK_LIMIT - played.size)
    // The day's twenty are chosen before today's reads are dropped, so a refresh never brings page twenty-one.
    return (played + liked).filter { store.checked[it.id] != today }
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
    val index = SeenIndex(seen)
    albums.forEachIndexed { position, album ->
        val found = index.find(album)
        if (found >= 0) {
            seen[found] = seen[found].withBetterAlbum(album)
            index.register(found)
            return@forEachIndexed
        }
        val announce =
            if (firstCheck) {
                started == today && position == newestIndex && yearOf(album) == today.year
            } else {
                announcedFromArtistPage(yearOf(album), today)
            }
        index.add(SeenRelease(album, today, artistId, old = !announce))
    }
    return ReleaseStore(
        startedOn = started,
        seen = seen.map { it.compacted(today) },
        checked = checked + (artistId to today),
    )
}

/**
 * YouTube Music's own list has no dates: anything new to the store is news, whatever its age. It can also turn an old
 * release first seen in the last seven days into news, because the list itself is the news.
 */
fun ReleaseStore.withYouTubeList(
    albums: List<AlbumItem>,
    today: LocalDate,
): ReleaseStore {
    val started = startedOn ?: today
    val seen = seen.toMutableList()
    val index = SeenIndex(seen)
    for (album in albums) {
        val found = index.find(album)
        if (found >= 0) {
            val stored = seen[found]
            seen[found] =
                if (stored.old && inNewsWindow(stored.firstSeen, today)) {
                    SeenRelease(album, stored.firstSeen, artistId = null, old = false)
                } else {
                    stored.withBetterAlbum(album)
                }
            index.register(found)
            continue
        }
        index.add(SeenRelease(album, today, artistId = null, old = false))
    }
    return ReleaseStore(
        startedOn = started,
        seen = seen.map { it.compacted(today) },
        checked = checked,
    )
}

/**
 * News first seen today or in the six days before. Artists they play, then liked, then similar, then YouTube's own.
 * A YouTube release keeps a better reason when its artist gives one; only the plain ones fill the section to six.
 */
fun newThisWeek(
    store: ReleaseStore,
    facts: ListeningFacts,
    similar: Map<String, String>,
    today: LocalDate,
): List<NewRelease> {
    val candidates =
        store.seen
            .filter { !it.old && inNewsWindow(it.firstSeen, today) }
            .mapNotNull { entry ->
                reasonFor(entry, facts, similar)?.let { picked ->
                    Candidate(
                        entry.firstSeen,
                        NewRelease(entry.album, picked.reason, releaseArtistId(entry), picked.artist, picked.favouriteId),
                    )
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
    val keys = HashMap<AlbumKey, MutableList<String?>>()
    val perArtist = HashMap<String, Int>()

    fun add(candidate: Candidate) {
        val release = candidate.release
        val album = release.album
        if (album.id in ids) return
        val key = albumKey(album)
        if (key != null) {
            val types = keys[key]
            if (types != null && types.any { typeMatches(it, album.type) }) return
        }
        val artistKey = artistKey(release)
        if (artistKey != null) {
            val used = perArtist[artistKey] ?: 0
            if (used >= ARTIST_LIMIT) return
            perArtist[artistKey] = used + 1
        }
        ids += album.id
        if (key != null) keys.getOrPut(key) { ArrayList() } += album.type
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
    val favouriteId: String? = null,
)

private data class AlbumKey(
    val title: String,
    val artist: String,
)

private data class ArtistRef(
    val id: String?,
    val name: String,
)

/**
 * Every artist on the release, the page's own artist first. Facts are matched by ID and then by cleaned name. A
 * YouTube release with no true reason is YouTube's own; a page release with none is left out.
 */
private fun reasonFor(
    entry: SeenRelease,
    facts: ListeningFacts,
    similar: Map<String, String>,
): PickedReason? {
    val refs = artistRefs(entry, facts)
    for (ref in refs) {
        val known = facts.knownArtist(ref) ?: continue
        val name = known.name.ifBlank { ref.name }
        when {
            known.plays90 >= 4 -> return PickedReason(ReleaseReason.YOU_PLAY_A_LOT, name)
            known.plays90 > 0 -> return PickedReason(ReleaseReason.YOU_PLAYED, name)
            known.likedSongs > 0 -> return PickedReason(ReleaseReason.YOU_LIKED_SONGS, name)
        }
    }
    for (ref in refs) {
        val id = ref.id ?: continue
        similar[id]?.let { favourite ->
            val favouriteId =
                facts.artists.firstOrNull { cleanedArtistName(it.name) == cleanedArtistName(favourite) }?.id
            return PickedReason(ReleaseReason.LIKE_AN_ARTIST_YOU_PLAY, favourite, favouriteId)
        }
    }
    return if (entry.artistId == null) PickedReason(ReleaseReason.ON_YOUTUBE_MUSIC, null) else null
}

/** By ID, or by name when one of the two has no real ID: two artists with real IDs can share a name. */
private fun ListeningFacts.knownArtist(ref: ArtistRef): KnownArtist? {
    artists.firstOrNull { ref.id != null && it.id == ref.id }?.let { return it }
    val wanted = cleanedArtistName(ref.name)
    if (wanted.isEmpty()) return null
    val hasRealId = ref.id?.startsWith("UC") == true
    return artists.firstOrNull { cleanedArtistName(it.name) == wanted && !(hasRealId && it.id.startsWith("UC")) }
}

private fun artistRefs(
    entry: SeenRelease,
    facts: ListeningFacts,
): List<ArtistRef> {
    val refs = ArrayList<ArtistRef>()

    fun add(ref: ArtistRef) {
        val name = cleanedArtistName(ref.name)
        if (refs.none { it.id == ref.id && cleanedArtistName(it.name) == name }) refs += ref
    }
    val pageId = entry.artistId
    if (pageId != null) {
        val albumArtist = entry.album.artists.firstOrNull { it.id == pageId }
        var name = albumArtist?.name
        if (name == null) {
            val fact = facts.artists.firstOrNull { it.id == pageId }
            name = fact?.name
        }
        add(ArtistRef(pageId, name ?: ""))
    }
    entry.album.artists.forEach { add(ArtistRef(it.id?.takeIf { id -> id.isNotBlank() }, it.name)) }
    return refs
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

/** Two releases are the same by title only when their type agrees, or one of them has none. */
private fun typeMatches(
    stored: String?,
    incoming: String?,
): Boolean {
    val left = stored?.trim()?.takeIf { it.isNotEmpty() }
    val right = incoming?.trim()?.takeIf { it.isNotEmpty() }
    return left == null || right == null || left.equals(right, ignoreCase = true)
}

/** Titles and artist names are cleaned once when an album enters the map, not for every stored release on every look. */
private class SeenIndex(
    private val seen: MutableList<SeenRelease>,
) {
    private val byId = HashMap<String, Int>()
    private val byKey = HashMap<AlbumKey, MutableList<Int>>()

    init {
        seen.indices.forEach(::register)
    }

    fun find(album: AlbumItem): Int {
        byId[album.id]?.let { return it }
        val key = albumKey(album) ?: return -1
        val indexes = byKey[key] ?: return -1
        return indexes.firstOrNull { typeMatches(seen[it].album.type, album.type) } ?: -1
    }

    fun add(entry: SeenRelease) {
        seen += entry
        register(seen.lastIndex)
    }

    fun register(index: Int) {
        val album = seen[index].album
        byId[album.id] = index
        val key = albumKey(album) ?: return
        byKey.getOrPut(key) { ArrayList() } += index
    }
}

/** The explicit copy is kept unless the owner hides explicit songs. */
private fun SeenRelease.withBetterAlbum(album: AlbumItem): SeenRelease =
    if (!old && album.isExplicit && !this.album.isExplicit) copy(album = album) else this

/** Old releases and expired news keep only what matching them again needs, so the saved store stays small. */
private fun SeenRelease.compacted(today: LocalDate): SeenRelease {
    val expired = !inNewsWindow(firstSeen, today)
    val settled = old && firstSeen.toEpochDays() < today.toEpochDays()
    return if (expired || settled) copy(album = album.slim()) else this
}

/** The type is kept: an album named after its single is a different release. */
private fun AlbumItem.slim(): AlbumItem =
    AlbumItem(
        id = id,
        title = title,
        thumbnail = null,
        artists = artists.take(1).map { ArtistTiny(it.id, it.name) },
        type = type,
    )

/** A release from an artist page is news this year, or last year until the end of January. */
private fun announcedFromArtistPage(
    year: Int?,
    today: LocalDate,
): Boolean = year == today.year || (year == today.year - 1 && today.monthNumber == 1)

private fun inNewsWindow(
    firstSeen: LocalDate,
    today: LocalDate,
): Boolean {
    val days = today.toEpochDays()
    return firstSeen.toEpochDays() in (days - (NEWS_DAYS - 1))..days
}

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
