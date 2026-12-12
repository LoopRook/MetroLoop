/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T43: who leads the mix, and the mix itself. Pure: the same facts and the same day always give the same songs.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.SongItem
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlin.random.Random

private const val LEADER_LIMIT = 9
private const val LEADER_DAYS = 5
private const val MIX_SIZE = 30
private const val GROUP_SIZE = 10

/** The most known songs the leader may have, top-ups included. */
private const val LEADER_SONG_LIMIT = 15

/** Up to nine artists, the most played first, then the most liked, then anyone played at all. */
fun mixLeaders(facts: ListeningFacts): List<KnownArtist> {
    // An artist without a real ID has no page to open, so they can lead nothing.
    val openable = facts.artists.filter { it.id.startsWith("UC") }
    val byPlays =
        compareByDescending<KnownArtist> { it.plays90 }
            .thenByDescending { it.likedSongs }
            .thenBy { it.name }
    val leaders =
        openable
            .filter { it.plays90 >= 3 }
            .sortedWith(byPlays)
            .take(LEADER_LIMIT)
            .toMutableList()
    if (leaders.size < LEADER_LIMIT) {
        val used = leaders.mapTo(HashSet()) { it.id }
        leaders +=
            openable
                .filter { it.id !in used && it.likedSongs > 0 }
                .sortedWith(
                    compareByDescending<KnownArtist> { it.likedSongs }
                        .thenByDescending { it.plays90 }
                        .thenBy { it.name },
                ).take(LEADER_LIMIT - leaders.size)
    }
    if (leaders.size < LEADER_LIMIT) {
        val used = leaders.mapTo(HashSet()) { it.id }
        leaders +=
            openable
                .filter { it.id !in used && it.plays90 > 0 }
                .sortedWith(byPlays)
                .take(LEADER_LIMIT - leaders.size)
    }
    return leaders
}

/** The leader moves through the top five by day number, so the first one comes round again on day six. */
fun leaderOfTheDay(
    leaders: List<KnownArtist>,
    date: LocalDate,
): KnownArtist? {
    if (leaders.isEmpty()) return null
    val count = minOf(LEADER_DAYS, leaders.size)
    val days = date.toEpochDays()
    return leaders[(((days % count) + count) % count).toInt()]
}

@Serializable
data class YourMix(
    val leaderId: String,
    val songs: List<SongItem>,
    val newIds: Set<String>,
) {
    /** Worked out from [newIds], so it is still right when a blocked song has been dropped from [songs]. */
    val newToYou: Int get() = songs.count { it.id in newIds }
}

/**
 * About thirty songs: ten the leader is known by, ten by the other leaders, ten never played. A short group is
 * topped up from new songs first, then from the leader, who never has more than fifteen, then from the others.
 * Offline, only downloaded songs are used and [fresh] is ignored.
 */
fun buildMix(
    leader: KnownArtist,
    leaders: List<KnownArtist>,
    facts: ListeningFacts,
    fresh: List<SongItem>,
    date: LocalDate,
    offline: Boolean,
): YourMix {
    val known =
        facts.songs
            .filter { !it.song.isUnavailable || it.downloaded }
            .filter { !offline || it.downloaded }

    val chosen = ArrayList<SongItem>(MIX_SIZE)
    val chosenIds = HashSet<String>(MIX_SIZE * 2)
    val chosenKeys = HashSet<SongKey>()

    fun isChosen(
        song: SongItem,
        ids: Set<String> = setOf(song.id),
    ): Boolean = ids.any { it in chosenIds } || (songKey(song)?.let { it in chosenKeys } == true)

    fun choose(
        song: SongItem,
        ids: Set<String>,
    ) {
        chosen += song
        chosenIds += ids
        chosenIds += song.id
        songKey(song)?.let { chosenKeys += it }
    }

    val leaderPool = known.filter { isLeaderSong(it.song, leader) }
    val leaderSongs = weightedPick(leaderPool, LEADER_SONG_LIMIT, picksRandom(date, "mix-leader"))
    val leaderDraw = leaderSongs.take(GROUP_SIZE)
    leaderDraw.forEach { choose(it.song, it.ids) }

    val otherIds = leaders.mapNotNullTo(HashSet()) { it.id.takeIf { id -> id.isNotBlank() && id != leader.id } }
    val otherPool =
        known.filter { !isChosen(it.song, it.ids) && it.song.artists.any { artist -> artist.id != null && artist.id in otherIds } }
    val otherSongs = weightedPick(otherPool, MIX_SIZE, picksRandom(date, "mix-others"))
    val otherDraw = otherSongs.take(GROUP_SIZE)
    otherDraw.forEach { choose(it.song, it.ids) }

    // Fresh arrives in order of fit. A song the owner already knows is not new, whatever ID it comes under.
    val newPool = ArrayList<SongItem>()
    if (!offline) {
        val seenKeys = HashSet(chosenKeys)
        for (song in fresh) {
            if (song.isUnavailable || facts.song(song) != null || song.id in chosenIds) continue
            val key = songKey(song)
            if (key != null && !seenKeys.add(key)) continue
            newPool += song
            chosenIds += song.id
        }
    }
    val newDraw = newPool.take(GROUP_SIZE)
    newDraw.forEach { choose(it, setOf(it.id)) }

    for (song in newPool.drop(GROUP_SIZE)) {
        if (chosen.size >= MIX_SIZE) break
        choose(song, setOf(song.id))
    }
    for (known in leaderSongs.drop(GROUP_SIZE) + otherSongs.drop(GROUP_SIZE)) {
        if (chosen.size >= MIX_SIZE) break
        if (!isChosen(known.song, known.ids)) choose(known.song, known.ids)
    }

    // Every mix opens with the leader: their known songs first, by the same weight, or their first fresh song.
    val opener = leaderSongs.firstOrNull()?.song ?: newPool.firstOrNull()
    val rest = if (opener == null) chosen else chosen.filterNot { it.id == opener.id }
    val shuffled = rest.shuffled(picksRandom(date, "mix-order"))
    val ordered = spaceArtists(if (opener == null) shuffled else listOf(opener) + shuffled, leader)
    val newIds = ordered.filter { facts.song(it) == null }.mapTo(LinkedHashSet()) { it.id }
    return YourMix(leader.id, ordered, newIds)
}

internal fun isLeaderSong(
    song: SongItem,
    leader: KnownArtist,
): Boolean =
    song.artists.any { artist ->
        artist.id == leader.id ||
            (artist.id.isNullOrBlank() && cleanedArtistName(artist.name) == cleanedArtistName(leader.name))
    }

/** Shuffled, then moved so no artist but the leader plays twice in a row. Where that can't be done, it is accepted. */
private fun spaceArtists(
    songs: List<SongItem>,
    leader: KnownArtist,
): List<SongItem> {
    val remaining = songs.toMutableList()
    val ordered = ArrayList<SongItem>(songs.size)
    var previous: String? = null
    while (remaining.isNotEmpty()) {
        val index =
            remaining.indexOfFirst { song ->
                val artist = song.firstArtistKey()
                previous == null || artist != previous || isLeaderSong(song, leader)
            }
        val next = remaining.removeAt(if (index >= 0) index else 0)
        ordered += next
        previous = next.firstArtistKey()
    }
    return ordered
}

private fun SongItem.firstArtistKey(): String? =
    artists.firstOrNull()?.let { artist -> artist.id?.takeIf { it.isNotBlank() } ?: cleanedArtistName(artist.name) }

/** Weighted by how much the owner has played a song, and whether they liked it. */
private fun weightedPick(
    candidates: List<KnownSong>,
    count: Int,
    random: Random,
): List<KnownSong> {
    if (candidates.isEmpty() || count <= 0) return emptyList()
    val remaining = candidates.toMutableList()
    val picked = ArrayList<KnownSong>(minOf(count, candidates.size))
    repeat(minOf(count, candidates.size)) {
        val weights = IntArray(remaining.size) { 1 + remaining[it].plays + if (remaining[it].liked) 2 else 0 }
        var ticket = random.nextInt(weights.sum())
        var index = 0
        while (ticket >= weights[index]) {
            ticket -= weights[index]
            index++
        }
        picked += remaining.removeAt(index)
    }
    return picked
}
