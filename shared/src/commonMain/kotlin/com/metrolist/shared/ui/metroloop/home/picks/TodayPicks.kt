/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T44: three picks for today and the songs the owner used to play. Pure: the same facts and the same day always give
 * the same picks, and nothing here reads the clock, the settings or the network.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.AlbumItem
import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.ArtistPageResult
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.YTItem
import com.metrolist.shared.model.isVideoSong
import kotlinx.datetime.LocalDate
import kotlinx.datetime.serializers.LocalDateIso8601Serializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The three places under "Three for today". */
enum class PickKind {
    GO_DEEPER,
    SOMEWHERE_NEAR,
    COME_BACK,
}

/** Why this pick is here. Every part is true for this pick, and carries the numbers it says. */
@Serializable
sealed interface PickReason {
    /** The songs the owner knows by this artist, played or liked. */
    @Serializable
    data class FewSongs(
        val artist: String,
        val songs: Int,
    ) : PickReason

    @Serializable
    data class FansAlsoLike(
        val favouriteId: String,
        val favourite: String,
        val artist: String,
    ) : PickReason

    @Serializable
    data class PlayedALot(
        val plays: Int,
    ) : PickReason

    @Serializable
    data class FromRecap(
        val year: Int,
    ) : PickReason

    @Serializable
    data object YouTubeForgotten : PickReason

    @Serializable
    data object LikedNotRecent : PickReason
}

@Serializable
data class TodayPick(
    val kind: PickKind,
    val item: YTItem,
    val reason: PickReason,
)

/** One item the owner put away, out for [NOT_TODAY_DAYS] local days. */
@Serializable
data class NotToday(
    val itemId: String,
    @Serializable(with = LocalDateIso8601Serializer::class) val on: LocalDate,
)

/** How long "Not today" holds an item away. */
const val NOT_TODAY_DAYS = 30

/**
 * The JSON the picks are saved with. The class discriminator is not `type`, because [AlbumItem] has a property with
 * that name and the default would refuse to write it; the home page cache uses the same setting.
 */
val homePicksJson =
    Json {
        ignoreUnknownKeys = true
        classDiscriminator = "_type"
    }

/** True while an entry is still inside its window, so the item can not be offered. */
fun List<NotToday>.hides(
    itemId: String,
    date: LocalDate,
): Boolean = any { it.itemId == itemId && it.covers(date) }

/** Drops entries whose 30 days are over; saving these is what keeps the saved text small. */
fun List<NotToday>.prunedOn(date: LocalDate): List<NotToday> = filter { it.covers(date) }

private fun NotToday.covers(date: LocalDate): Boolean = date.toEpochDays() - on.toEpochDays() < NOT_TODAY_DAYS

/** One artist page, read by item type. [songs] is their popular list, not a video shelf. */
data class ArtistShelf(
    val artist: ArtistItem,
    val albums: List<AlbumItem>,
    val songs: List<SongItem>,
    val similar: List<ArtistItem>,
)

private const val ALBUM_FETCH_LIMIT = 6
private const val ALBUMS_PER_ARTIST = 2
private const val DEEPER_ARTIST_POOL = 20
private const val LEADER_WINDOW = 5
private const val SIXTY_DAYS_MS = 60L * DAY_MS
private const val LIKED_COVER_MS = 7L * DAY_MS
private const val USED_TO_PLAY_COUNT = 4

/**
 * Reads an artist page by item type, never by shelf title: YouTube translates the titles. The header, the latest
 * release copy, the library shelf and the artist themselves are left out, and so are videos.
 */
fun ArtistPageResult.toShelf(artist: ArtistItem): ArtistShelf {
    val skipped = setOf("header", "latest_release") + setOfNotNull(librarySection)
    val popularSection = popularSongsSection(skipped)
    val albums = LinkedHashMap<String, AlbumItem>()
    val similar = LinkedHashMap<String, ArtistItem>()
    for ((title, items) in sections) {
        if (title in skipped) continue
        for (item in items) {
            when (item) {
                is AlbumItem -> if (item.id.isNotBlank()) albums.getOrPut(item.id) { item }
                is ArtistItem -> if (item.id.isNotBlank() && item.id != artist.id) similar.getOrPut(item.id) { item }
                else -> Unit
            }
        }
    }
    val songs =
        sections[popularSection]
            .orEmpty()
            .filterIsInstance<SongItem>()
            .filter { !it.isUnavailable && !it.isVideoSong && !it.isPodcastOrEpisode() }
            .distinctBy { it.id }
    return ArtistShelf(artist, albums.values.toList(), songs, similar.values.toList())
}

/** The section `api/ArtistSongs.kt` would read, without its request: the top tracks, then the same fallbacks. */
private fun ArtistPageResult.popularSongsSection(skipped: Set<String>): String? {
    val candidates = sections.filterKeys { it !in skipped && it !in videoSections }
    topTracksSection?.let { if (it in candidates) return it }
    candidates.entries
        .firstOrNull { (_, items) ->
            items.filterIsInstance<SongItem>().any { !it.isVideoSong && !it.isPodcastOrEpisode() && it.album != null }
        }?.let { return it.key }
    return candidates.entries
        .firstOrNull { (_, items) ->
            items.isNotEmpty() && items.all { it is SongItem && !it.isVideoSong && !it.isPodcastOrEpisode() }
        }?.key
}

/** Artists the owner knows by one to three songs, the most played first. Their page can be opened. */
fun deeperArtists(facts: ListeningFacts): List<KnownArtist> {
    val counts = KnownSongCounts(facts.songs)
    return facts.artists
        .asSequence()
        .filter { it.id.startsWith("UC") }
        .filter { counts.of(it.id, it.name) in 1..3 }
        .sortedWith(
            compareByDescending<KnownArtist> { it.plays90 }
                .thenByDescending { it.likedSongs }
                .thenBy { it.name },
        ).toList()
}

/**
 * The artists whose pages are worth fetching today: the first [DEEPER_ARTIST_POOL] of [deeperArtists], in the day's
 * order, then [count] of them. Every one of the pool can come up on some day, not only the five most played.
 */
fun deeperArtistsToday(
    facts: ListeningFacts,
    date: LocalDate,
    count: Int = 5,
): List<KnownArtist> =
    deeperArtists(facts)
        .take(DEEPER_ARTIST_POOL)
        .inDayOrder(date, "deeper-artists") { it.id }
        .take(count)

/**
 * The favourite behind "Somewhere near": one of the top five leaders, in the day's order, and never the mix leader
 * while there is another one.
 */
fun nearFavourite(
    leaders: List<KnownArtist>,
    mixLeader: KnownArtist?,
    date: LocalDate,
): KnownArtist? {
    val top = leaders.take(LEADER_WINDOW)
    if (top.isEmpty()) return null
    val others = top.filterNot { it.id == mixLeader?.id }
    val pool = if (others.isEmpty()) top else others
    return pool.inDayOrder(date, "near-favourite") { it.id }.firstOrNull()
}

/**
 * Albums worth fetching for the shelves: the ones the owner has not put away, at most six, in order. Each artist gets
 * at most [ALBUMS_PER_ARTIST] before the rest is filled, so one artist with many albums can not use up every request.
 */
fun albumsToFetch(
    shelves: List<ArtistShelf>,
    hidden: List<NotToday>,
    date: LocalDate,
): List<AlbumItem> = fetchOrder(albumCandidates(shelves, hidden, date)).take(ALBUM_FETCH_LIMIT).map { it.album }

/**
 * An album of an artist the owner knows by a few songs, with no song of it known to them under any ID. The album's own
 * list must have been fetched: an album missing from [albumSongs] is not offered.
 */
fun goDeeper(
    shelves: List<ArtistShelf>,
    albumSongs: Map<String, List<SongItem>>,
    facts: ListeningFacts,
    hidden: List<NotToday>,
    date: LocalDate,
): TodayPick? {
    val counts = KnownSongCounts(facts.songs)
    for (candidate in fetchOrder(albumCandidates(shelves, hidden, date))) {
        val songs = albumSongs[candidate.album.id]?.filterNot { it.isUnavailable } ?: continue
        if (songs.isEmpty() || songs.any(facts::knows)) continue
        val artist = candidate.shelf.artist
        val known = counts.of(artist.id, artist.title)
        // The same rule as deeperArtists, so the reason can never name a number that is zero or too high.
        if (known !in 1..3) continue
        return TodayPick(PickKind.GO_DEEPER, candidate.album, PickReason.FewSongs(artist.title, known))
    }
    return null
}

/**
 * An artist the owner has never played, liked or saved, from the people fans of [favourite] like. Their newest album,
 * or their most popular song when they have none.
 */
fun somewhereNear(
    favourite: KnownArtist,
    strangers: List<ArtistShelf>,
    facts: ListeningFacts,
    hidden: List<NotToday>,
    date: LocalDate,
): TodayPick? {
    val candidates = ArrayList<Pair<ArtistShelf, YTItem>>()
    for (shelf in strangers) {
        val artist = shelf.artist
        if (artist.id.isBlank() || artist.id == favourite.id) continue
        if (facts.knowsArtist(artist.id, artist.title)) continue
        val item =
            shelf.albums.filterNot { hidden.hides(it.id, date) }.maxWithOrNull(compareBy { it.year?.toIntOrNull() })
                ?: shelf.songs.firstOrNull { !it.isUnavailable && !hidden.hides(it.id, date) }
                ?: continue
        candidates += shelf to item
    }
    val (shelf, item) = candidates.inDayOrder(date, "somewhere-near") { it.first.artist.id }.firstOrNull() ?: return null
    val reason = PickReason.FansAlsoLike(favourite.id, favourite.name, shelf.artist.title)
    return TodayPick(PickKind.SOMEWHERE_NEAR, item, reason)
}

/** The year of a YouTube Music Recap playlist, read from its name in any language, or null when it is not one. */
fun recapYear(
    playlistId: String,
    name: String,
): Int? {
    // The library list gives browse IDs, which start with "VL" ("VLLRYR..."); the database stores them without it.
    if (!playlistId.removePrefix("VL").startsWith("LRYR")) return null
    val value = YEAR_IN_NAME.find(name)?.value ?: return null
    val year = value.toIntOrNull() ?: return null
    return year.takeIf { it in 1900..2999 }
}

/**
 * The first of these that has something: a song played five times or more and not for 60 days, a song from an earlier
 * year's Recap, YouTube Music's own forgotten favourites, or a liked song with no play at all once the history covers
 * a week.
 */
fun comeBack(
    facts: ListeningFacts,
    recaps: Map<Int, List<SongItem>>,
    youTubeForgotten: List<SongItem>,
    hidden: List<NotToday>,
    now: Long,
    date: LocalDate,
): TodayPick? {
    val cutoff = now - SIXTY_DAYS_MS

    val played =
        facts.songs
            .filter { it.plays >= 5 && it.latestPossiblePlay != null && it.latestPossiblePlay <= cutoff }
            .filterNot { it.song.isUnavailable || hidden.hides(it.song.id, date) }
    val playedPick = played.inDayOrder(date, "come-back-played") { it.song.id }.firstOrNull()
    if (playedPick != null) return TodayPick(PickKind.COME_BACK, playedPick.song, PickReason.PlayedALot(playedPick.plays))

    val years = recaps.keys.filter { it < date.year }
    for (year in years.inDayOrder(date, "come-back-year") { it.toString() }) {
        val songs = recapSongs(recaps[year].orEmpty(), facts, hidden, date, cutoff)
        val pick = songs.inDayOrder(date, "come-back-recap-$year") { it.id }.firstOrNull()
        if (pick != null) return TodayPick(PickKind.COME_BACK, pick, PickReason.FromRecap(year))
    }

    val forgotten =
        youTubeForgotten
            .filter { it.id.isNotBlank() && !it.isUnavailable && !hidden.hides(it.id, date) }
            .filterNot { facts.playedSince(it, cutoff) }
            .distinctBy { dedupeKey(it) }
    val forgottenPick = forgotten.inDayOrder(date, "come-back-forgotten") { it.id }.firstOrNull()
    if (forgottenPick != null) return TodayPick(PickKind.COME_BACK, forgottenPick, PickReason.YouTubeForgotten)

    val coveredSince = facts.coveredSince
    if (coveredSince != null && now - coveredSince >= LIKED_COVER_MS) {
        val liked =
            facts.songs
                .filter { it.liked && it.latestPossiblePlay == null && !it.song.isUnavailable }
                .filterNot { hidden.hides(it.song.id, date) }
        val likedPick = liked.inDayOrder(date, "come-back-liked") { it.song.id }.firstOrNull()
        if (likedPick != null) return TodayPick(PickKind.COME_BACK, likedPick.song, PickReason.LikedNotRecent)
    }
    return null
}

/**
 * Four songs for "You used to play these": played a lot once, from an earlier Recap, or YouTube's forgotten
 * favourites. Liked alone is not a past play. [except] is today's Come back, which is not repeated here.
 */
fun usedToPlay(
    facts: ListeningFacts,
    recaps: Map<Int, List<SongItem>>,
    youTubeForgotten: List<SongItem>,
    now: Long,
    date: LocalDate,
    except: String?,
): List<SongItem> {
    val cutoff = now - SIXTY_DAYS_MS
    val exceptKey = except?.let { id -> facts.songs.firstOrNull { id in it.ids } }?.let { songKey(it.song) }

    fun keep(song: SongItem): Boolean = song.id != except && (exceptKey == null || songKey(song) != exceptKey)

    // One group per year, so the four span more than one year when more than one has something to give.
    val groups = LinkedHashMap<String, List<SongItem>>()
    for (year in recaps.keys.filter { it < date.year }) {
        groups["recap-$year"] = recapSongs(recaps[year].orEmpty(), facts, emptyList(), date, cutoff)
    }
    val played =
        facts.songs
            .filter { it.plays >= 5 && (it.latestPossiblePlay == null || it.latestPossiblePlay <= cutoff) }
            .map { it.song }
    val forgotten =
        youTubeForgotten
            .filter { it.id.isNotBlank() && !it.isUnavailable }
            .filterNot { facts.playedSince(it, cutoff) }
    groups["played"] = (played + forgotten).distinctBy { dedupeKey(it) }

    val keys = groups.keys.toList()
    val ordered = keys.inDayOrder(date, "used-to-play-groups") { it }
    val visible =
        ordered.mapNotNull { key ->
            val songs =
                groups
                    .getValue(key)
                    .filter(::keep)
                    .distinctBy { dedupeKey(it) }
                    .inDayOrder(date, "used-to-play-$key") { it.id }
            songs.ifEmpty { null }
        }
    val picked = ArrayList<SongItem>(USED_TO_PLAY_COUNT)
    val seen = HashSet<Any>()
    val rounds = visible.maxOfOrNull { it.size } ?: 0
    for (round in 0 until rounds) {
        for (songs in visible) {
            val song = songs.getOrNull(round) ?: continue
            if (!seen.add(dedupeKey(song))) continue
            picked += song
            if (picked.size == USED_TO_PLAY_COUNT) return picked
        }
    }
    return picked
}

/** A song from a Recap: playable, not put away, and not played in the last 60 days under any ID. */
private fun recapSongs(
    songs: List<SongItem>,
    facts: ListeningFacts,
    hidden: List<NotToday>,
    date: LocalDate,
    cutoff: Long,
): List<SongItem> =
    songs
        .filter { it.id.isNotBlank() && !it.isUnavailable && !hidden.hides(it.id, date) }
        .filterNot { facts.playedSince(it, cutoff) }
        .distinctBy { dedupeKey(it) }

/** The same song under two IDs is one song here, and a live or a remix stays its own. */
private fun dedupeKey(song: SongItem): Any = songKey(song) ?: song.id

/** A play in the last 60 days under any of the song's IDs. */
private fun ListeningFacts.playedSince(
    song: SongItem,
    cutoff: Long,
): Boolean = song(song)?.latestPossiblePlay?.let { it > cutoff } == true

private class AlbumCandidate(
    val album: AlbumItem,
    val shelf: ArtistShelf,
)

/**
 * Every album on the shelves in offer order: the artists in the order their pages were given, full albums before
 * singles and EPs, the day's own order inside each artist, and the same album only once.
 */
private fun albumCandidates(
    shelves: List<ArtistShelf>,
    hidden: List<NotToday>,
    date: LocalDate,
): List<AlbumCandidate> {
    val seen = HashSet<String>()
    return shelves.flatMap { shelf ->
        shelf.albums
            .filter { it.id.isNotBlank() && !hidden.hides(it.id, date) }
            .inDayOrder(date, "albums-${shelf.artist.id}") { it.id }
            .sortedWith(compareBy<AlbumItem> { if (it.isFullLength()) 0 else 1 })
            .filter { seen.add(it.id) }
            .map { AlbumCandidate(it, shelf) }
    }
}

/**
 * The offer order with a first pass of at most [ALBUMS_PER_ARTIST] albums each, then the rest. Both the fetch and the
 * pick walk this order, so a pick is always one of the albums [albumsToFetch] returned.
 */
private fun fetchOrder(candidates: List<AlbumCandidate>): List<AlbumCandidate> {
    val perArtist = HashMap<String, Int>()
    val first = ArrayList<AlbumCandidate>(candidates.size)
    val rest = ArrayList<AlbumCandidate>(candidates.size)
    for (candidate in candidates) {
        val shelfId = candidate.shelf.artist.id
        val key = if (shelfId.isNotBlank()) shelfId else candidate.album.id
        val taken = perArtist[key] ?: 0
        if (taken < ALBUMS_PER_ARTIST) {
            perArtist[key] = taken + 1
            first += candidate
        } else {
            rest += candidate
        }
    }
    return first + rest
}

/** YouTube names album types in English only; without a type, five songs or more is a full album. */
private fun AlbumItem.isFullLength(): Boolean =
    when (val cleaned = type?.trim()?.lowercase()) {
        null, "" -> (songCount ?: 0) >= 5
        else -> cleaned == "album"
    }

/**
 * The day's order of a place: every entry gets its own hashed place, so a long list keeps moving all year and hiding
 * one entry leaves the others where they were. [label] names the place, so two places order independently.
 */
internal fun <T> List<T>.inDayOrder(
    date: LocalDate,
    label: String,
    id: (T) -> String,
): List<T> {
    val days = date.toEpochDays().toString()
    return sortedWith(compareBy<T> { dayHash(label, id(it), days) }.thenBy(id))
}

private const val FNV_OFFSET = -3750763034362895579L
private const val FNV_PRIME = 1099511628211L

/** FNV-1a over the parts, with a final mix so the neighbouring days and IDs land far apart. Same on every platform. */
private fun dayHash(vararg parts: String): Long {
    var hash = FNV_OFFSET
    for (part in parts) {
        for (character in part) {
            hash = (hash xor character.code.toLong()) * FNV_PRIME
        }
        hash = (hash xor 0x1FL) * FNV_PRIME
    }
    hash = hash xor (hash ushr 33)
    hash *= -49064778989728563L
    hash = hash xor (hash ushr 33)
    hash *= -4265267296055464877L
    return hash xor (hash ushr 33)
}

/** How many songs the owner knows by each artist, played or liked, counted once per song. */
private class KnownSongCounts(
    songs: List<KnownSong>,
) {
    private val byId = HashMap<String, Int>()
    private val byName = HashMap<String, Int>()

    init {
        for (known in songs) {
            val ids = HashSet<String>()
            val names = HashSet<String>()
            for (artist in known.song.artists) {
                artist.id?.takeIf(String::isNotBlank)?.let(ids::add)
                cleanedArtistName(artist.name).takeIf(String::isNotEmpty)?.let(names::add)
            }
            ids.forEach { byId[it] = (byId[it] ?: 0) + 1 }
            names.forEach { byName[it] = (byName[it] ?: 0) + 1 }
        }
    }

    fun of(
        id: String,
        name: String,
    ): Int = maxOf(if (id.isBlank()) 0 else byId[id] ?: 0, byName[cleanedArtistName(name)] ?: 0)
}

private val YEAR_IN_NAME = Regex("""(?<!\d)\d{4}(?!\d)""")
