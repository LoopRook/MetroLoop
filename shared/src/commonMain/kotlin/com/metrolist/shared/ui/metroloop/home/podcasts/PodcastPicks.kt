/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T56: the podcast side's plain rules. Everything here is a function of the phone's facts, the first-seen store and
 * the local day; no request and no clock is read.
 */

package com.metrolist.shared.ui.metroloop.home.podcasts

import com.metrolist.shared.model.EpisodeItem
import com.metrolist.shared.model.PodcastItem
import com.metrolist.shared.model.SongItem
import com.metrolist.shared.model.toSongItem
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Today and the six days before; an episode first seen in this window can be news. */
private const val NEWS_DAYS = 7

/** An unreadable date on a new episode uses the day it was first seen only this soon after the show's first check. */
private const val FIRST_DAY_GRACE = 1

internal val episodeStoreJson = Json { ignoreUnknownKeys = true }

/** An episode the store has seen, with the day the date text gave (or null) and the day it was first seen. */
@Serializable
data class SeenEpisode(
    val episode: Episode,
    val day: LocalDate?,
    val firstSeen: LocalDate,
    val old: Boolean,
)

/**
 * What the podcast side keeps between runs. [checked] holds the last day each saved show's first page was read;
 * [account] is the account it belongs to, null in a store saved before this field existed.
 */
@Serializable
data class EpisodeStore(
    val seen: List<SeenEpisode> = emptyList(),
    val checked: Map<String, LocalDate> = emptyMap(),
    // MetroLoop: T56 the store belongs to one account; another account throws it away.
    val account: String? = null,
)

/**
 * Reads one show's first page. On the first check the whole back catalogue is stored as old, so none of it is news.
 * A later check announces episodes it has not seen; an unreadable date uses the first-seen day only within a day of
 * the show's first check, and otherwise leaves the episode without a day so it goes last.
 */
fun EpisodeStore.withShowPage(
    showId: String,
    episodes: List<EpisodeItem>,
    today: LocalDate,
    time: LocalDateTime? = null,
): EpisodeStore {
    // An empty first page is not proof that the show has none: a changed response or a parser miss looks the same.
    // Leaving it unchecked keeps the whole back catalogue from turning into news on the next day's check.
    if (episodes.isEmpty()) return this
    val firstCheck = showId !in checked
    val firstChecked = checked[showId] ?: today
    val seen = seen.toMutableList()
    val index = HashMap<String, Int>()
    seen.forEachIndexed { position, entry -> index.putIfAbsent(entry.episode.song.id, position) }
    episodes.forEach { item ->
        val day = episodeDay(item.publishDateText, today, time)
        val found = index[item.id]
        if (found != null) {
            val stored = seen[found]
            val fresh = item.toEpisode(showId)
            seen[found] =
                stored.copy(
                    episode =
                        fresh.copy(
                            lengthMs = fresh.lengthMs ?: stored.episode.lengthMs,
                            positionMs = fresh.positionMs ?: stored.episode.positionMs,
                            lastPlayed = stored.episode.lastPlayed,
                        ),
                    day = stored.day ?: day,
                )
            return@forEach
        }
        val old = firstCheck
        val fallback =
            if (!old && day == null && today.toEpochDays() - firstChecked.toEpochDays() <= FIRST_DAY_GRACE) {
                today
            } else {
                null
            }
        index[item.id] = seen.size
        seen += SeenEpisode(item.toEpisode(showId), day ?: fallback, firstSeen = today, old = old)
    }
    return copy(
        seen = seen.map { it.compacted(today) },
        checked = checked + (showId to today),
    )
}

/** The latest play event first; an episode with an unknown length goes last with no time shown. */
fun carryOn(facts: PodcastFacts): List<Episode> =
    facts.unfinished
        .asSequence()
        .filter { it.hasShow }
        .filterNot { it.isFinished() }
        .distinctBy { it.song.id }
        .sortedWith(
            compareBy<Episode> { it.leftMs == null }
                .thenByDescending { it.lastPlayed ?: Long.MIN_VALUE }
                .thenBy { it.song.id },
        ).toList()

enum class TimeChoice { FIFTEEN, THIRTY, HOUR_PLUS }

/**
 * The episode to offer: unfinished first (in Carry on's order), then the newest from New episodes, then Saved
 * episodes. An unknown or zero length never fits; 60+ means an hour or more.
 */
fun fitsIn(
    choice: TimeChoice,
    facts: PodcastFacts,
    newest: List<Episode>,
): Episode? {
    val used = HashSet<String>()

    fun pick(episode: Episode): Episode? {
        if (!episode.hasShow) return null
        if (episode.isFinished()) return null
        if (!used.add(episode.song.id)) return null
        val left = episode.leftMs ?: return null
        val fits =
            when (choice) {
                TimeChoice.FIFTEEN -> left <= 15L * 60_000L
                TimeChoice.THIRTY -> left <= 30L * 60_000L
                TimeChoice.HOUR_PLUS -> left >= 60L * 60_000L
            }
        return episode.takeIf { fits }
    }
    for (episode in carryOn(facts)) pick(episode)?.let { return it }
    for (episode in newest) pick(episode)?.let { return it }
    for (episode in facts.saved) pick(episode)?.let { return it }
    return null
}

/** Episodes under one day, or the null day for those whose date could not be read. */
data class DayGroup(
    val day: LocalDate?,
    val episodes: List<Episode>,
)

/** The episode's own day decides when it is readable; an unreadable date falls back to the day it was first seen. */
private fun isRecent(
    entry: SeenEpisode,
    oldest: Long,
    today: LocalDate,
): Boolean {
    val days = today.toEpochDays()
    val day = entry.day
    return if (day != null) day.toEpochDays() in oldest..days else entry.firstSeen.toEpochDays() in oldest..days
}

/** News from the last seven days, newest day first; the unreadable day is last. */
fun newEpisodes(
    store: EpisodeStore,
    today: LocalDate,
): List<DayGroup> {
    val oldest = today.toEpochDays() - (NEWS_DAYS - 1)
    val recent =
        store.seen
            .filter { it.episode.hasShow && !it.old && isRecent(it, oldest, today) }
            .distinctBy { it.episode.song.id }
    val groups =
        recent
            .groupBy { it.day }
            .map { (day, entries) ->
                DayGroup(day, entries.sortedByDescending { it.firstSeen.toEpochDays() }.map { it.episode })
            }
    return groups.sortedWith(
        compareBy<DayGroup> { it.day == null }
            .thenByDescending { it.day?.toEpochDays() ?: Long.MIN_VALUE },
    )
}

/** Saved shows and bookmarked podcast channels: newest episode first (known days), then the rest as they were saved. */
fun yourShows(
    facts: PodcastFacts,
    store: EpisodeStore,
): List<Pair<PodcastItem, LocalDate?>> {
    val newest = HashMap<String, LocalDate>()
    for (entry in store.seen) {
        val day = entry.day ?: continue
        val showId = entry.episode.showId ?: entry.episode.song.podcastId ?: continue
        val known = newest[showId]
        if (known == null || day > known) newest[showId] = day
    }
    return facts.shows
        .distinctBy { it.id }
        .map { it to newest[it.id] }
        .sortedWith(
            compareBy<Pair<PodcastItem, LocalDate?>> { it.second == null }
                .thenByDescending { it.second?.toEpochDays() ?: Long.MIN_VALUE }
                .thenByDescending { it.first.libraryAddedAt ?: Long.MIN_VALUE }
                .thenBy { it.first.title },
        )
}

data class PodcastHomeState(
    val carryOn: List<Episode> = emptyList(),
    val newEpisodes: List<DayGroup> = emptyList(),
    val shows: List<Pair<PodcastItem, LocalDate?>> = emptyList(),
    val saved: List<Episode> = emptyList(),
    val loading: Boolean = false,
)

private fun EpisodeItem.toEpisode(showId: String): Episode {
    val song = toSongItem()
    val id = song.podcastId ?: podcastId ?: showId
    return Episode(
        song = song.copy(podcastId = id),
        showId = showId,
        lengthMs = duration?.takeIf { it > 0 }?.times(1_000L),
        positionMs = playbackPositionMs,
        lastPlayed = null,
    )
}

/** Old and expired episodes keep only what matching them again needs, so the saved store stays small. */
private fun SeenEpisode.compacted(today: LocalDate): SeenEpisode {
    val expired = today.toEpochDays() - firstSeen.toEpochDays() >= NEWS_DAYS
    if (!old && !expired) return this
    val id = episode.song.id
    return SeenEpisode(
        episode =
            Episode(
                song = SongItem(id = id, title = "", thumbnail = null, artists = emptyList(), album = null),
                showId = episode.showId,
                lengthMs = null,
                positionMs = null,
                lastPlayed = null,
            ),
        day = day,
        firstSeen = firstSeen,
        old = true,
    )
}
