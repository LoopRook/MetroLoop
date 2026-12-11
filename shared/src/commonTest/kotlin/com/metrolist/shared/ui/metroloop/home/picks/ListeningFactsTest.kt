/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T43: what counts as a song the owner knows, and how a grouped YouTube date is read.
 */

package com.metrolist.shared.ui.metroloop.home.picks

import com.metrolist.shared.model.ArtistTiny
import com.metrolist.shared.model.SongItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ListeningFactsTest {
    @Test
    fun likedButNeverPlayedIsKnown() {
        val liked = song("audio", "Song", "A")
        val facts = facts(listOf(known(liked, liked = true)))
        assertTrue(facts.knows(liked))
        assertTrue(facts.knows(song("other", "Song", "A")))
        assertTrue(facts.knowsArtist("UCA", "A"))
        assertFalse(facts.knows(song("other", "Different", "A")))
    }

    @Test
    fun sameSongUnderAnotherIdIsKnown() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertTrue(facts.knows(song("video", "Song (Official Video)", "A")))
        assertEquals("audio", facts.song(song("video", "Song (Official Video)", "A"))?.song?.id)
    }

    @Test
    fun sameTitleByAnotherArtistIsNotKnown() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertFalse(facts.knows(song("video", "Song", "B")))
    }

    @Test
    fun remixAndLiveAreDifferentSongs() {
        val facts = facts(listOf(known(song("audio", "Song", "A"))))
        assertFalse(facts.knows(song("live", "Song (Live)", "A")))
        assertFalse(facts.knows(song("remix", "Song (X Remix)", "A")))
        assertTrue(facts.knows(song("remastered", "Song (Remastered)", "A")))
    }

    @Test
    fun artistsAreKnownByNameToo() {
        val facts =
            facts(
                songs = emptyList(),
                artists = desiredArtists("A") + KnownArtist("", "B", null, 0, 0, 3),
            )
        assertTrue(facts.knowsArtist("UCA", "A"))
        assertTrue(facts.knowsArtist(null, " b "))
        assertTrue(facts.knowsArtist("", "B"))
        assertFalse(facts.knowsArtist("UCC", "C"))
    }

    @Test
    fun aMonthGroupedPlayIsDatedAsLateAsPossible() {
        val now = 1_800_000_000_000L
        val stored = 1_793_000_000_000L
        assertEquals(stored, latestPossiblePlayAt(stored, grouped = false, now))
        assertEquals(stored + 31L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now))
        assertEquals(stored + 31L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now = stored + 31L * DAY_MS + 1))
        assertEquals(stored + 10L * DAY_MS, latestPossiblePlayAt(stored, grouped = true, now = stored + 10L * DAY_MS))
    }

    @Test
    fun anEmptyHistoryHasNoCoveredSince() {
        assertEquals(null, facts(emptyList()).coveredSince)
    }

    private fun facts(
        songs: List<KnownSong>,
        artists: List<KnownArtist> = desiredArtists("A"),
        coveredSince: Long? = null,
    ) = ListeningFacts(songs, artists, coveredSince)
}

internal fun song(
    id: String,
    title: String,
    vararg artists: String,
): SongItem = SongItem(id, title, null, artists.map { ArtistTiny("UC$it", it) }, null)

internal fun desiredArtists(vararg names: String): List<KnownArtist> =
    names.map { KnownArtist("UC$it", it, null, 0, 0, 0) }

internal fun known(
    song: SongItem,
    plays: Int = 0,
    liked: Boolean = false,
    downloaded: Boolean = false,
    ids: Set<String> = setOf(song.id),
): KnownSong = KnownSong(song, ids, plays, null, liked, downloaded)
