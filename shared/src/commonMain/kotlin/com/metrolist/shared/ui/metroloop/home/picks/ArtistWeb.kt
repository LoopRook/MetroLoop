/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T46: the artist web and its sample. Pure: the same facts and the same artists always give the same covers and the
 * same sample, and nothing here reads the clock, the settings or the network.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.ArtistItem
import com.metrolist.shared.model.SongItem
import kotlinx.serialization.Serializable

/** How many covers the web shows around the middle. */
private const val AROUND_SIZE = 5

/** How many start candidates the web tries when an artist's page has no usable similar artists. */
internal const val WEB_START_TRIES = 3

/** With no known song length, a sample starts this far in, so it never opens at the first note. */
private const val UNKNOWN_LENGTH_START_MS = 30_000L

/** Outcome of moving the web to a tapped artist. */
enum class WebMoveResult {
    MOVED,
    NO_SIMILAR,
    FAILED,
}

/** The artist in the middle of the web, and the covers around it, in the order they are shown. */
@Serializable
data class WebStop(
    val centre: ArtistItem,
    val around: List<ArtistItem>,
)

/** A sample of [song] from [startMs], playing for [lengthMs]. */
@Serializable
data class Sample(
    val song: SongItem,
    val startMs: Long,
    val lengthMs: Long,
)

/**
 * The web starts at the most played artist: the first leader, which is always one whose page can be opened. A phone
 * without any play starts at a liked artist instead, or has no web at all.
 */
fun webStart(facts: ListeningFacts): KnownArtist? = webStartCandidates(facts, 1).firstOrNull()

/** Up to [limit] candidate start artists, in leader order, so the day's web can fall back if one has no similar artists. */
fun webStartCandidates(
    facts: ListeningFacts,
    limit: Int = WEB_START_TRIES,
): List<KnownArtist> = mixLeaders(facts).take(limit.coerceAtLeast(0))

/**
 * Up to five artists around [centre], in YouTube Music's order: never the centre itself, and at most one of the top
 * nine leaders, so most of the web stays new. The artists already [visited] come last, so the owner can move on while
 * there is somewhere new, and still has covers left when the branch runs short. Fewer than five is fine.
 */
fun webStop(
    centre: ArtistItem,
    similar: List<ArtistItem>,
    facts: ListeningFacts,
    visited: List<String>,
): WebStop {
    val seen = visited.toHashSet()
    val leaderIds = mixLeaders(facts).mapTo(HashSet()) { it.id }
    val candidates =
        similar
            .filter { it.id.isNotBlank() && it.id != centre.id }
            .distinctBy { it.id }
    val unvisited = candidates.filterNot { it.id in seen }
    val alreadyVisited = candidates.filter { it.id in seen }
    val around = ArrayList<ArtistItem>(AROUND_SIZE)
    var favouriteTaken = false
    for (artist in unvisited + alreadyVisited) {
        if (artist.id in leaderIds) {
            if (favouriteTaken) continue
            favouriteTaken = true
        }
        around += artist
        if (around.size == AROUND_SIZE) break
    }
    return WebStop(centre, around)
}

/**
 * The first song of the popular list the owner does not know, or the first one when they know them all. The sample
 * starts a third of the way in, earlier when it would run past the end, and from the start when the song is no longer
 * than the sample. A song with no known length starts at 30 seconds. [SongItem.duration] is in seconds.
 */
fun sampleOf(
    songs: List<SongItem>,
    facts: ListeningFacts,
    seconds: Int,
): Sample? {
    val playable = songs.filter { it.id.isNotBlank() && !it.isUnavailable }
    val song = playable.firstOrNull { !facts.knows(it) } ?: playable.firstOrNull() ?: return null
    val sampleMs = seconds.coerceAtLeast(0) * 1000L
    val durationMs = song.duration?.takeIf { it > 0 }?.times(1000L) ?: return Sample(song, UNKNOWN_LENGTH_START_MS, sampleMs)
    val lengthMs = minOf(sampleMs, durationMs)
    val startMs = minOf(durationMs / 3, durationMs - lengthMs).coerceAtLeast(0)
    return Sample(song, startMs, lengthMs)
}
